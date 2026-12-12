package dev.forgebound.equipment;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.UUID;

/** Applies signed contributions from fitted materials and active upgrades to accumulated wear. */
final class ClassicWearTraits {
    static final ResourceLocation STONEBOUND = EquipmentContent.id("stonebound");
    static final ResourceLocation JAGGED = EquipmentContent.id("jagged");
    private static final Cache<ItemStack, Checked> CHECKED = CacheBuilder.newBuilder().weakKeys().maximumSize(8192).build();

    private record Checked(UUID revision, EquippedToolParts fitted, Map<ResourceLocation, ToolPartDefinition> definitions,
                           Map<ResourceLocation,Integer> upgrades, ResourceLocation tool, MaterialEmbossing.Stamp embossing) {}

    private ClassicWearTraits() {}

    static boolean refresh(ServerLevel level, ItemStack stack) {
        if (!applies(stack) || !stack.has(DataComponents.TOOL)) return false;
        var resources = level.getServer().getResourceManager();
        var revision = MaterialReload.revision(resources);
        var fitted = EquippedToolParts.get(stack);
        if (fitted == null) return false;
        Map<ResourceLocation, ToolPartDefinition> definitions = stack.getOrDefault(EquipmentContent.INSTALLED_PARTS.get(), Map.of());
        var upgrades = TraitUpgrades.installed(stack);
        var checked = new Checked(revision,fitted,definitions,upgrades,EquipmentContent.definitionOf(stack),
                stack.get(EquipmentContent.EMBOSSING.get()));
        if (checked.equals(CHECKED.getIfPresent(stack))) return false;
        var parts = EquipmentContent.traitParts(stack);
        if (parts.size() != fitted.ids().size()) return false;

        var traits = MaterialReload.traitRules(resources);
        var materialLevels = traits.resolve(parts);
        double points = 0;
        for (int slot = 0; slot < parts.size(); slot++) {
            var ranks = traits.partTraits(parts.get(slot), slot);
            for (var entry : ranks.entrySet()) {
                if (!materialLevels.containsKey(entry.getKey())) continue;
                var action = traits.action(entry.getKey()).orElse(null);
                points += perRank(entry.getKey(),action) * limitedRank(entry.getValue(),action);
            }
        }
        var equipped = TraitUpgrades.combine(traits,stack,materialLevels,false);
        for (var entry : equipped.entrySet()) {
            var id = entry.getKey();
            var action = traits.action(id).orElse(null);
            int additional = limitedRank(entry.getValue(),action) - limitedRank(materialLevels.getOrDefault(id,0),action);
            points += perRank(id,action) * additional;
        }
        float coefficient = (float)(points / parts.size());
        CHECKED.put(stack,checked);
        var component = EquipmentContent.CLASSIC_WEAR_COEFFICIENT.get();
        if (Float.compare(coefficient, stack.getOrDefault(component, 0F)) == 0) return false;
        if (coefficient == 0F) stack.remove(component);
        else stack.set(component, coefficient);
        return true;
    }

    private static boolean applies(ItemStack stack) {
        return stack.getItem() instanceof ModularToolItem tool && supports(tool.kind());
    }

    static boolean supports(ToolKind kind) {
        return !kind.isRanged() && !kind.isShield() && !kind.isPlateArmor();
    }

    static boolean supports(ToolKind kind, ResourceLocation trait, MaterialTraits rules) {
        return supports(kind) && perRank(trait,rules.action(trait).orElse(null)) != 0;
    }

    private static int limitedRank(int rank,TraitAction action) {
        return action == null ? rank : Math.min(rank,action.levelCap());
    }

    private static double perRank(ResourceLocation id,TraitAction action) {
        if (action != null) return action.equipped().maintenance().wearCurve().orElse(0d);
        return STONEBOUND.equals(id) ? 1 : JAGGED.equals(id) ? -1 : 0;
    }

    static float coefficient(ItemStack stack) {
        return applies(stack) ? stack.getOrDefault(EquipmentContent.CLASSIC_WEAR_COEFFICIENT.get(), 0F) : 0F;
    }

    static double bonus(ItemStack stack) {
        float rank = coefficient(stack);
        if (rank == 0F || stack.getDamageValue() == 0 || PickaxeCondition.get(stack).broken()) return 0;
        int divisor = switch (EquipmentContent.gearKind(stack)) {
            case HAMMER, LUMBER_AXE, EXCAVATOR -> 216;
            default -> 72;
        };
        return bonus(stack.getDamageValue(), rank, divisor);
    }

    static double bonus(int wear, float coefficient, int divisor) {
        return 2 * coefficient * Math.log1p((double) wear / divisor);
    }

    static float miningSpeed(ItemStack stack, float speed) {
        double base = ToolDefinition.hasBladeMining(stack.get(net.minecraft.core.component.DataComponents.TOOL))
                ? speed : Math.max(0,ClassicExtras.get(stack).miningSpeed(speed) + bonus(stack));
        var resolved = base * (1+EquipmentTraitStats.get(stack).miningSpeed());
        if (!EquipmentOverrides.has(stack,EquipmentOverrides.Stat.MINING_SPEED)) return (float)resolved;
        return (float)Math.clamp(EquipmentOverrides.apply(stack,EquipmentOverrides.Stat.MINING_SPEED,resolved),0,Float.MAX_VALUE);
    }

    static double meleeDelta(ItemStack stack, double base) {
        double bonus = bonus(stack);
        return bonus == 0 ? 0 : Math.max(1, base - bonus) - base;
    }
}
