package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.metallurgy.CastingRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Expands shield plate casting for the available shield core templates. */
public final class ShieldCastingDefaults {
    private ShieldCastingDefaults() {}

    public record Plate(ResourceLocation fluid, ResourceLocation material, Optional<ResourceLocation> part) {
        static final Codec<Plate> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("fluid").forGetter(Plate::fluid),
                ResourceLocation.CODEC.fieldOf("material").forGetter(Plate::material),
                ResourceLocation.CODEC.optionalFieldOf("part").forGetter(Plate::part)
        ).apply(fields, Plate::new));
    }

    public record Profile(List<Plate> plates, Optional<ResourceLocation> metalsFrom, int amount, int coolingTicks) {
        public static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Plate.CODEC.listOf(0, 128).optionalFieldOf("plates", List.of()).forGetter(Profile::plates),
                ResourceLocation.CODEC.optionalFieldOf("metals_from").forGetter(Profile::metalsFrom),
                Codec.intRange(1, 10000).optionalFieldOf("amount", 432).forGetter(Profile::amount),
                Codec.intRange(1, 12000).optionalFieldOf("cooling_ticks", 100).forGetter(Profile::coolingTicks)
        ).apply(fields, Profile::new));
    }

    public static List<RecipeHolder<CastingRecipe>> generate(MaterialCatalog catalog, Map<ResourceLocation, Profile> profiles,
                                                            Map<ResourceLocation, ToolDefinition> tools,
                                                            Map<ResourceLocation, ToolPartDefinition> parts,
                                                            Map<ResourceLocation, WorkshopDefaults.Plan> plans,
                                                            Map<ResourceLocation, PartCastingDefaults.Profile> partProfiles) {
        var baseId = EquipmentContent.id("plate_shield");
        var shapeId = WorkshopDefaults.shapeId(baseId);
        if (profiles.isEmpty() || tools.containsKey(shapeId)) return List.of();
        var chassis = tools.get(baseId);
        if (chassis == null || chassis.kind() != ToolKind.PLATE_SHIELD) {
            throw new IllegalArgumentException("Shield casting requires a plate shield chassis");
        }
        var cores = new LinkedHashSet<>(chassis.assemblyHeads());
        plans.values().stream().filter(plan -> plan.pattern().equals("shield_core")).map(WorkshopDefaults.Plan::part)
                .forEach(cores::add);
        if (cores.isEmpty()) throw new IllegalArgumentException("Shield casting requires at least one core");
        var coreModels = new LinkedHashSet<ResourceLocation>();
        for (var core : cores) {
            var part = parts.get(core);
            if (part == null || part.role() != ToolPartDefinition.Role.HEAD) {
                throw new IllegalArgumentException("Invalid plate shield core " + core);
            }
            coreModels.add(part.model());
        }
        var plateModels = new LinkedHashSet<ResourceLocation>();
        var castFluids = new LinkedHashSet<ResourceLocation>();
        var recipes = new ArrayList<RecipeHolder<CastingRecipe>>();
        var templateCore = cores.iterator().next();
        var ordered = new TreeMap<>(profiles);
        var knownPlates = new java.util.HashMap<ResourceLocation, ResourceLocation>();
        ordered.values().forEach(profile -> profile.plates().forEach(plate ->
                plate.part().ifPresent(id -> knownPlates.putIfAbsent(plate.material(), id))));
        for (var entry : ordered.entrySet()) {
            var profile = entry.getValue();
            var plates = new ArrayList<>(profile.plates());
            var declaredFluids = new java.util.HashSet<ResourceLocation>();
            profile.plates().forEach(plate -> declaredFluids.add(plate.fluid()));
            profile.metalsFrom().ifPresent(id -> PartCastingDefaults.metals(partProfiles, id).forEach(metal -> {
                if (declaredFluids.add(metal.fluid())) {
                    plates.add(new Plate(metal.fluid(), metal.material(), Optional.ofNullable(knownPlates.get(metal.material()))));
                }
            }));
            for (var plate : plates) {
                var fluid = BuiltInRegistries.FLUID.getOptional(plate.fluid());
                if (fluid.isEmpty()) continue;
                if (!castFluids.add(plate.fluid())) {
                    throw new IllegalArgumentException(entry.getKey() + ": duplicate shield fluid " + plate.fluid());
                }
                var plateId = plate.part().orElseGet(() -> WorkshopDefaults.partId("shield_plate", plate.material()));
                if (plate.part().isEmpty()) {
                    parts.putIfAbsent(plateId, new ToolPartDefinition(ToolPartDefinition.Role.HANDLE,
                            plate.material(), EquipmentContent.id("workshop_shield_plate")));
                }
                var platePart = parts.get(plateId);
                if (platePart == null || platePart.role() != ToolPartDefinition.Role.HANDLE
                        || !platePart.material().equals(plate.material())
                        || !catalog.calculate(platePart.material(), platePart.model()).containsKey("durability")) {
                    throw new IllegalArgumentException(entry.getKey() + ": invalid shield plate " + plateId);
                }
                plateModels.add(platePart.model());
                var liquid = new FluidStack(fluid.orElseThrow(), profile.amount());
                var recipePath = "casting/shield/" + entry.getKey().getPath() + "/" + plate.fluid().getNamespace()
                        + "/" + plate.fluid().getPath() + "/";
                for (var core : cores) {
                    var mold = DataComponentIngredient.of(false, new ToolPart(core, parts.get(core), true).asItem());
                    var recipeId = entry.getKey().withPath(recipePath + "core/" + core.getNamespace() + "/" + core.getPath());
                    recipes.add(new RecipeHolder<>(recipeId, cast(mold, liquid, shapeId, core, plateId, profile.coolingTicks())));
                }
                var replating = Ingredient.of(EquipmentContent.createTool(shapeId, ToolKind.PLATE_SHIELD));
                recipes.add(new RecipeHolder<>(entry.getKey().withPath(recipePath + "replate"),
                        cast(replating, liquid, shapeId, templateCore, plateId, profile.coolingTicks())));
            }
        }
        if (!recipes.isEmpty()) tools.put(shapeId, chassis.forShieldWorkshop(cores, coreModels, plateModels));
        return List.copyOf(recipes);
    }

    private static CastingRecipe cast(Ingredient mold, FluidStack fluid, ResourceLocation shape, ResourceLocation core,
                                      ResourceLocation plate, int ticks) {
        var template = EquipmentContent.createTool(shape, ToolKind.PLATE_SHIELD);
        new EquippedToolParts(core, plate, List.of()).write(template);
        return new CastingRecipe(Optional.of(mold), fluid, template, false, true, ticks);
    }
}
