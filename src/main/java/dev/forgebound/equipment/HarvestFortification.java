package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/** A consumed head supplies its harvest tier without becoming an installed tool part. */
final class HarvestFortification {
    record Source(ResourceLocation upgrade, ResourceLocation material, ResourceLocation model) {
        static final Codec<Source> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("upgrade").forGetter(Source::upgrade),
                ResourceLocation.CODEC.fieldOf("material").forGetter(Source::material),
                ResourceLocation.CODEC.fieldOf("model").forGetter(Source::model)
        ).apply(fields, Source::new));
    }

    private HarvestFortification() {}

    static int applied(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.APPLIED_HARVEST_FLOOR.get(), 0);
    }

    static boolean supports(ToolKind kind) {
        return HarvestTiers.workshopDefault(kind, HarvestTiers.tag(0));
    }

    static boolean supports(ToolDefinition tool) {
        return supports(tool.kind()) && (tool.harvest().materialBased().orElse(false)
                || HarvestTiers.level(tool.incorrectForDrops()) >= 0
                || tool.secondaryHead().flatMap(ToolDefinition.SecondaryHead::incorrectForDrops)
                        .filter(tag -> HarvestTiers.level(tag) >= 0).isPresent());
    }

    @Nullable
    static Source donor(ServerLevel level, ResourceLocation upgrade, @Nullable ItemStack payment) {
        if (payment == null || ToolPart.roleOf(payment) != ToolPartDefinition.Role.HEAD) return null;
        var resources = level.getServer().getResourceManager();
        var part = ToolPart.fromInput(resources, payment);
        if (part == null || tier(MaterialReload.get(resources), part.material(), part.model()) == 0) return null;
        var definition = MaterialReload.traitRules(resources).upgrades().get(upgrade);
        if (definition == null || !acceptsMaterial(definition,part.material())) return null;
        return new Source(upgrade, part.material(), part.model());
    }

    static boolean acceptsMaterial(TraitUpgradeDefinition definition, ResourceLocation material) {
        var allowed = definition.requirements().donorMaterials();
        return allowed.isEmpty() || allowed.contains(material);
    }

    static boolean improves(ServerLevel level, ItemStack stack, ToolDefinition tool, Source donor) {
        return usableDonor(level,stack,tool).test(donor);
    }

    static Predicate<Source> usableDonor(ServerLevel level,ItemStack stack,ToolDefinition tool) {
        var catalog = MaterialReload.get(level.getServer().getResourceManager());
        var stats = assemblyStats(catalog, stack);
        if (stats == null) return donor -> false;
        int floor = tool.minimumHarvestTier(stack,stats);
        return donor -> tier(catalog,donor.material(),donor.model()) > floor;
    }

    private static int tier(MaterialCatalog catalog, ResourceLocation material, ResourceLocation model) {
        try {
            var value = catalog.calculate(material, model).get("harvest_level");
            return value == null ? 0 : Math.clamp((int) Math.floor(value.result()), 0, HarvestTiers.MAX_LEVEL);
        } catch (IllegalArgumentException unavailableMaterial) {
            return 0;
        }
    }

    private static int resolve(MaterialCatalog catalog, MaterialTraits rules, ItemStack stack, int traitFloor) {
        if (!supports(EquipmentContent.gearKind(stack))) return 0;
        var donor = stack.get(EquipmentContent.HARVEST_FORTIFICATION.get());
        var definition = donor == null ? null : rules.upgrades().get(donor.upgrade());
        if (definition == null || !definition.fortifyPart() || !definition.supports(EquipmentContent.gearKind(stack))
                || !TraitUpgrades.acceptsPrimary(definition,stack) || !acceptsMaterial(definition,donor.material())) return traitFloor;
        return Math.max(traitFloor, tier(catalog, donor.material(), donor.model()));
    }

    static void rebuild(MaterialCatalog catalog, MaterialTraits rules, ItemStack stack) {
        if (!supports(EquipmentContent.gearKind(stack))) return;
        writeFloor(stack, resolve(catalog, rules, stack, EquipmentTraitStats.get(stack).equipment().minimumHarvestLevel()));
    }

    static boolean refresh(ServerLevel level, ItemStack stack, MaterialTraits rules, int traitFloor) {
        if (!supports(EquipmentContent.gearKind(stack)) || !stack.has(DataComponents.TOOL)) return false;
        int previous = applied(stack);
        if (previous == 0 && traitFloor == 0 && !stack.has(EquipmentContent.HARVEST_FORTIFICATION.get())) return false;
        var resources = level.getServer().getResourceManager();
        var catalog = MaterialReload.get(resources);
        int floor = resolve(catalog, rules, stack, traitFloor);
        if (floor == previous) return false;
        var id = EquipmentContent.definitionOf(stack);
        if (id == null) return false;
        var definition = MaterialReload.tools(resources).get(id);
        var stats = definition == null ? null : assemblyStats(catalog, stack);
        if (stats == null) return false;
        writeFloor(stack, floor);
        definition.refreshMining(stack, stats, level.registryAccess().registryOrThrow(Registries.BLOCK));
        return true;
    }

    static boolean refreshMining(ServerLevel level, ToolDefinition tool, ItemStack stack) {
        var catalog = MaterialReload.get(level.getServer().getResourceManager());
        var stats = assemblyStats(catalog, stack);
        if (stats == null || !stack.has(DataComponents.TOOL)) return false;
        tool.refreshMining(stack, stats, level.registryAccess().registryOrThrow(Registries.BLOCK));
        return true;
    }

    private static void writeFloor(ItemStack stack, int floor) {
        var component = EquipmentContent.APPLIED_HARVEST_FLOOR.get();
        if (floor == 0) stack.remove(component);
        else stack.set(component, floor);
    }

    @Nullable
    static ToolAssemblyStats assemblyStats(MaterialCatalog catalog,ItemStack stack) {
        var parts = InstalledParts.read(stack);
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null || parts == null || parts.slots().size() != kind.roles().size()
                || parts.slots().stream().anyMatch(slot -> slot.part() == null))
            return null;
        try {
            return ToolAssemblyStats.calculate(kind, parts.slots().stream()
                    .map(slot -> catalog.calculate(slot.part().material(), slot.part().model())).toList());
        } catch (IllegalArgumentException unavailablePart) {
            return null;
        }
    }

    static Map<ResourceLocation,ItemStack> samples(ServerLevel level) {
        var catalogue = ForgeboundApi.catalog(level);
        var catalog = MaterialReload.get(level.getServer().getResourceManager());
        var sample = new LinkedHashMap<ResourceLocation, ItemStack>();
        var ordered = catalogue.parts().values().stream().filter(part -> part.role().equals("head"))
                .sorted(Comparator.comparing((ForgeboundApi.Part part) -> !WorkshopDefaults.patternOf(part.id()).equals("pickaxe"))
                        .thenComparing(ForgeboundApi.Part::id))
                .toList();
        for (var part : ordered) {
            if (sample.containsKey(part.material())
                    || tier(catalog, part.material(), part.model()) == 0) continue;
            catalogue.partStack(part.id()).ifPresent(stack -> sample.put(part.material(), stack));
        }
        return Collections.unmodifiableMap(sample);
    }
}
