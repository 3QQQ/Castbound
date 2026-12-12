package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.metallurgy.CastingRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** Compiles the shared rod and molten shell lists into ordinary casting recipes and parts. */
public final class BoltCastingDefaults {
    private static final String PREFIX = "workshop/bolt_core/";
    private static final String CORE_SEPARATOR = "/with_core/";

    private BoltCastingDefaults() {}

    public record Shell(ResourceLocation fluid, ResourceLocation head) {
        static final Codec<Shell> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("fluid").forGetter(Shell::fluid),
                ResourceLocation.CODEC.fieldOf("head").forGetter(Shell::head)
        ).apply(fields, Shell::new));
    }

    public record Insert(ResourceLocation rod, ResourceLocation model) {
        static final Codec<Insert> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("rod").forGetter(Insert::rod),
                ResourceLocation.CODEC.fieldOf("model").forGetter(Insert::model)
        ).apply(fields, Insert::new));
    }

    public record Profile(List<Shell> shells, List<Insert> rods, Optional<ResourceLocation> metalsFrom,
                          Optional<ResourceLocation> rodsFrom, int amount, int coolingTicks) {
        public static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Shell.CODEC.listOf(0, 128).optionalFieldOf("shells", List.of()).forGetter(Profile::shells),
                Insert.CODEC.listOf(0, 128).optionalFieldOf("rods", List.of()).forGetter(Profile::rods),
                ResourceLocation.CODEC.optionalFieldOf("metals_from").forGetter(Profile::metalsFrom),
                ResourceLocation.CODEC.optionalFieldOf("rods_from").forGetter(Profile::rodsFrom),
                Codec.intRange(1, 10000).optionalFieldOf("amount", 144).forGetter(Profile::amount),
                Codec.intRange(1, 12000).optionalFieldOf("cooling_ticks", 150).forGetter(Profile::coolingTicks)
        ).apply(fields, Profile::new));
    }

    private record Input(ResourceLocation fluid, ResourceLocation rod) {}

    public static List<RecipeHolder<CastingRecipe>> generate(MaterialCatalog catalog, Map<ResourceLocation, Profile> profiles,
                                                            Map<ResourceLocation, ToolDefinition> tools,
                                                            Map<ResourceLocation, ToolPartDefinition> parts,
                                                            Map<ResourceLocation, PartCastingDefaults.Profile> partProfiles) {
        var baseId = EquipmentContent.id("bolt");
        var shapeId = WorkshopDefaults.shapeId(baseId);
        if (profiles.isEmpty() || tools.containsKey(shapeId)) return List.of();
        var chassis = tools.get(baseId);
        if (chassis == null || chassis.kind() != ToolKind.BOLT) {
            throw new IllegalArgumentException("Bolt casting requires a bolt chassis");
        }

        var nativeParts = EquipmentContent.nativeParts();
        var builtInHeads = new HashMap<ToolPartDefinition, ResourceLocation>();
        for (var head : chassis.assemblyHeads()) {
            var part = parts.get(head);
            if (part != null && part.core().isPresent()) builtInHeads.putIfAbsent(part, head);
        }
        var generatedHeads = new LinkedHashSet<ResourceLocation>();
        var models = new LinkedHashSet<ResourceLocation>();
        var seen = new HashSet<Input>();
        var results = new ArrayList<RecipeHolder<CastingRecipe>>();
        var ordered = new TreeMap<>(profiles);
        var knownHeads = new HashMap<ResourceLocation, ResourceLocation>();
        ordered.values().forEach(profile -> profile.shells().forEach(shell -> {
            var head = nativeParts.getOrDefault(shell.head(), parts.get(shell.head()));
            if (head != null) knownHeads.putIfAbsent(head.material(), shell.head());
        }));
        for (var entry : ordered.entrySet()) {
            var profile = entry.getValue();
            var rods = new ArrayList<>(profile.rods());
            var declaredRods = new HashSet<ResourceLocation>();
            rods.forEach(rod -> declaredRods.add(rod.rod()));
            profile.rodsFrom().ifPresent(id -> {
                var source = profiles.get(id);
                if (source == null || source.rodsFrom().isPresent() || source.rods().isEmpty()) {
                    throw new IllegalArgumentException(entry.getKey() + ": expected directly declared bolt rods in " + id);
                }
                for (var rod : source.rods()) if (declaredRods.add(rod.rod())) rods.add(rod);
            });
            var shells = new ArrayList<>(profile.shells());
            var declaredFluids = new HashSet<ResourceLocation>();
            shells.forEach(shell -> declaredFluids.add(shell.fluid()));
            profile.metalsFrom().ifPresent(id -> PartCastingDefaults.metals(partProfiles, id).forEach(metal -> {
                var defaultHead = WorkshopDefaults.partId("arrowhead", metal.material());
                var head = knownHeads.getOrDefault(metal.material(), metal.parts().getOrDefault(ToolPattern.ARROWHEAD, defaultHead));
                if (head.equals(defaultHead) && !metal.parts().containsKey(ToolPattern.ARROWHEAD)
                        && !parts.containsKey(head) && !nativeParts.containsKey(head)) return;
                if (declaredFluids.add(metal.fluid())) {
                    shells.add(new Shell(metal.fluid(), head));
                }
            }));
            for (var rod : rods) {
                var nativeRod = nativeParts.get(rod.rod());
                var insertPart = nativeRod == null ? parts.get(rod.rod()) : nativeRod;
                if (insertPart == null || insertPart.role() != ToolPartDefinition.Role.HANDLE
                        || !catalog.partStatNames(rod.model()).contains("handle_multiplier")) {
                    throw new IllegalArgumentException(entry.getKey() + ": invalid bolt rod " + rod.rod());
                }
                var insert = new ToolPartDefinition.Core(insertPart.material(), rod.model());
                catalog.calculate(insert.material(), insert.model());
                var rodStack = new ToolPart(rod.rod(), insertPart, nativeRod == null).asItem();
                var mold = nativeRod == null ? DataComponentIngredient.of(false, rodStack) : Ingredient.of(rodStack);
                for (var shell : shells) {
                    var fluid = BuiltInRegistries.FLUID.getOptional(shell.fluid());
                    if (fluid.isEmpty()) continue;
                    var outer = nativeParts.getOrDefault(shell.head(), parts.get(shell.head()));
                    if (outer == null || outer.role() != ToolPartDefinition.Role.HEAD || outer.core().isPresent()) {
                        throw new IllegalArgumentException(entry.getKey() + ": invalid bolt shell " + shell.head());
                    }
                    if (!seen.add(new Input(shell.fluid(), rod.rod()))) {
                        throw new IllegalArgumentException(entry.getKey() + ": duplicate bolt cast " + shell.fluid() + " on " + rod.rod());
                    }
                    var part = new ToolPartDefinition(ToolPartDefinition.Role.HEAD, outer.material(), outer.model(), Optional.of(insert));
                    var existing = builtInHeads.get(part);
                    var partId = existing == null ? partId(outer.material(), insert.material()) : existing;
                    if (existing == null) {
                        var previous = parts.putIfAbsent(partId, part);
                        if (previous != null && !previous.equals(part)) {
                            throw new IllegalArgumentException(entry.getKey() + ": conflicting bolt materials " + partId);
                        }
                        generatedHeads.add(partId);
                        models.add(part.model());
                    }
                    var output = new ToolPart(partId, part, true).asItem();
                    var recipe = new CastingRecipe(Optional.of(mold), new FluidStack(fluid.orElseThrow(), profile.amount()),
                            output, false, true, profile.coolingTicks());
                    var recipeId = entry.getKey().withPath("casting/bolt/" + entry.getKey().getPath() + "/"
                            + shell.fluid().getNamespace() + "/" + shell.fluid().getPath() + "/on/"
                            + rod.rod().getNamespace() + "/" + rod.rod().getPath());
                    results.add(new RecipeHolder<>(recipeId, recipe));
                }
            }
        }
        if (!generatedHeads.isEmpty()) tools.put(shapeId, chassis.forWorkshop(generatedHeads, models, Set.of()));
        return List.copyOf(results);
    }

    static ResourceLocation partId(ResourceLocation outer, ResourceLocation insert) {
        if (("/" + outer.getPath() + "/").contains(CORE_SEPARATOR)
                || ("/" + insert.getPath() + "/").contains(CORE_SEPARATOR)) {
            throw new IllegalArgumentException("Reserved path segment in bolt materials " + outer + " or " + insert);
        }
        return EquipmentContent.id(PREFIX + outer.getNamespace() + "/" + outer.getPath() + CORE_SEPARATOR
                + insert.getNamespace() + "/" + insert.getPath());
    }

    static Component name(ResourceLocation id) {
        if (!WorkshopDefaults.generated(id) || !id.getPath().startsWith(PREFIX)) return null;
        var materials = id.getPath().substring(PREFIX.length()).split(CORE_SEPARATOR, 2);
        if (materials.length != 2) return null;
        var shell = materialId(materials[0]);
        var core = materialId(materials[1]);
        return shell == null || core == null ? null
                : Component.translatable("part.forgebound.composite_bolt", ToolPart.materialName(shell), ToolPart.materialName(core));
    }

    private static ResourceLocation materialId(String path) {
        var segments = path.split("/", 2);
        return segments.length == 2 ? ResourceLocation.tryBuild(segments[0], segments[1]) : null;
    }
}
