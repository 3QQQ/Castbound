package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Resolved trait names and display limits from the active server rules. */
record EquipmentTraitSummary(Map<ResourceLocation,Integer> levels,Map<ResourceLocation,Integer> colors,
                             Map<ResourceLocation,StrikeLimit> strikeLimits,int soulCapacity,boolean chargesStock,
                             boolean inspectsBlocks,List<ResourceLocation> activeUpgrades,
                             Map<ResourceLocation,Integer> limitedUpgradeLevels) {
    record StrikeLimit(TraitAction.Kind kind,int hits) {
        private static final Codec<StrikeLimit> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                StringRepresentable.fromEnum(TraitAction.Kind::values).fieldOf("action").forGetter(StrikeLimit::kind),
                Codec.intRange(1,32).fieldOf("hits").forGetter(StrikeLimit::hits)
        ).apply(fields,StrikeLimit::new));
    }

    static final Codec<EquipmentTraitSummary> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(1,Integer.MAX_VALUE)).fieldOf("levels").forGetter(EquipmentTraitSummary::levels),
            Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(0,0xffffff)).optionalFieldOf("colors",Map.of()).forGetter(EquipmentTraitSummary::colors),
            Codec.unboundedMap(ResourceLocation.CODEC,StrikeLimit.CODEC).optionalFieldOf("strike_limits",Map.of())
                    .forGetter(EquipmentTraitSummary::strikeLimits),
            Codec.intRange(0,1024).optionalFieldOf("soul_capacity",0).forGetter(EquipmentTraitSummary::soulCapacity),
            Codec.BOOL.optionalFieldOf("charges_stock",false).forGetter(EquipmentTraitSummary::chargesStock),
            Codec.BOOL.optionalFieldOf("inspects_blocks",false).forGetter(EquipmentTraitSummary::inspectsBlocks),
            ResourceLocation.CODEC.listOf().optionalFieldOf("active_upgrades",List.of()).forGetter(EquipmentTraitSummary::activeUpgrades),
            Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(0,64)).optionalFieldOf("limited_upgrade_levels",Map.of())
                    .forGetter(EquipmentTraitSummary::limitedUpgradeLevels)
    ).apply(fields,EquipmentTraitSummary::new));

    EquipmentTraitSummary {
        levels = Map.copyOf(levels);
        colors = Map.copyOf(colors);
        strikeLimits = Map.copyOf(strikeLimits);
        activeUpgrades = List.copyOf(activeUpgrades);
        limitedUpgradeLevels = Map.copyOf(limitedUpgradeLevels);
    }

    static boolean refresh(ItemStack stack,MaterialTraits rules,List<ForgeboundApi.Part> parts) {
        var active = EquipmentActions.equipmentTraits(rules,stack,parts,false);
        boolean featuresChanged = GearStorage.refresh(stack,rules,active);
        featuresChanged |= GearMobility.refresh(stack,rules,active);
        featuresChanged |= EquipmentTank.refresh(stack,rules,parts,active);
        featuresChanged |= HelmetFeatures.refresh(stack,rules,active);
        var component = EquipmentContent.EQUIPMENT_TRAITS.get();
        var strikeLimits = new TreeMap<ResourceLocation,StrikeLimit>();
        int soulCapacity = 0;
        for (var id : active.keySet()) {
            var action = rules.action(id).orElse(null);
            if (action == null) continue;
            if (action.kind().countsStrikes()) {
                strikeLimits.put(id,new StrikeLimit(action.kind(),action.combat().hits()));
            } else if (action.kind() == TraitAction.Kind.SOUL_COLLECT) {
                soulCapacity = Math.max(soulCapacity,action.reserve().capacity());
            }
        }
        boolean chargesStock = StockTraits.chargesWith(EquipmentContent.gearKind(stack),rules,active);
        boolean inspects = EquipmentInspection.enabled(rules,active);
        var upgrades = TraitUpgrades.activeLevels(rules,stack);
        var limited = new TreeMap<ResourceLocation,Integer>();
        TraitUpgrades.installed(stack).forEach((id,paid) -> {
            int effective = upgrades.getOrDefault(id,0);
            if (effective < paid) limited.put(id,effective);
        });
        var next = new EquipmentTraitSummary(active,TraitColors.contributors(rules,parts,active.keySet()),strikeLimits,
                soulCapacity,chargesStock,inspects,upgrades.keySet().stream().sorted().toList(),limited);
        if (next.equals(stack.get(component))) return featuresChanged;
        stack.set(component,next);
        return true;
    }

    static List<Component> names(ItemStack stack) {
        var summary = stack.get(EquipmentContent.EQUIPMENT_TRAITS.get());
        if (summary == null) return List.of();
        return new TreeMap<>(summary.levels()).entrySet().stream()
                .map(entry->PartInformation.traitName(entry.getKey(),entry.getValue(),summary.colors().get(entry.getKey()))).toList();
    }

    static boolean includes(ItemStack stack,ResourceLocation trait) {
        var summary = stack.get(EquipmentContent.EQUIPMENT_TRAITS.get());
        return summary != null && summary.levels().containsKey(trait);
    }

    static boolean hasActiveUpgrade(ItemStack stack,ResourceLocation upgrade) {
        var summary = stack.get(EquipmentContent.EQUIPMENT_TRAITS.get());
        return summary != null && summary.activeUpgrades().contains(upgrade);
    }

    static int activeUpgradeLevel(ItemStack stack,ResourceLocation upgrade) {
        var summary = stack.get(EquipmentContent.EQUIPMENT_TRAITS.get());
        return summary == null || !summary.activeUpgrades().contains(upgrade) ? 0
                : summary.limitedUpgradeLevels().getOrDefault(upgrade,TraitUpgrades.level(stack,upgrade));
    }
}
