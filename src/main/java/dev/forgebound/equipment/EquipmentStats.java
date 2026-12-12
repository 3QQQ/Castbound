package dev.forgebound.equipment;

import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.server.level.ServerLevel;
import dev.forgebound.material.MaterialReload;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.UUID;

final class EquipmentStats {
    private EquipmentStats() {}

    static List<Component> preview(ItemStack stack) {
        var lines = new ArrayList<Component>();
        lines.add(stack.getHoverName());
        appendStats(stack, lines, true);
        return lines;
    }

    static void overview(ItemStack stack,List<Component> lines) {
        if (!EquipmentContent.hasEquipmentBody(stack)) {
            lines.add(Component.translatable("tooltip.forgebound.unassembled"));
            return;
        }
        durability(stack,lines,EquipmentContent.gearKind(stack));
        lines.addAll(EquipmentTraitSummary.names(stack));
        appendModifiers(stack,lines,false);
    }

    private static void durability(ItemStack stack,List<Component> lines,ToolKind kind) {
        int maximum = stack.getMaxDamage();
        int remaining = Math.max(0, maximum - stack.getDamageValue());
        if (maximum > 0) lines.add(Component.translatable(kind.hasReserve() ? "tooltip.forgebound.ammo_reserve"
                : "tooltip.forgebound.remaining_durability", remaining, maximum));
        EquipmentTank.append(stack,lines);
        var flux = stack.get(EquipmentContent.FLUX_UPGRADE.get());
        if (flux != null) lines.add(flux.overflow() > 0
                ? Component.translatable("tooltip.forgebound.flux.overflow",flux.charge(),flux.capacity(),flux.overflow())
                : Component.translatable("tooltip.forgebound.flux",flux.charge(),flux.capacity()));
        var coatings = GearCoatings.points(stack);
        var limits = GearCoatings.limits(stack);
        for (var coating : dev.forgebound.material.TraitAction.Coating.values()) {
            int cap = limits.get(coating);
            int stored = coatings.get(coating);
            if (cap == 0 && stored == 0) continue;
            var name = Component.translatable("tooltip.forgebound.coating." + coating.getSerializedName());
            lines.add(stored > cap ? Component.translatable("tooltip.forgebound.coating_points.overflow",name,cap,cap,stored-cap)
                    : Component.translatable("tooltip.forgebound.coating_points",name,stored,cap));
        }
        if (coatings.sharedBarkskin() > 0) {
            lines.add(Component.translatable("tooltip.forgebound.shared_barkskin",coatings.sharedBarkskin()));
        }
        int moss = MendingMoss.stored(stack);
        if (moss > 0) lines.add(Component.translatable("tooltip.forgebound.moss_xp",moss));
        if (PickaxeCondition.get(stack).broken()) lines.add(Component.translatable("tooltip.forgebound.pickaxe_broken")
                .withStyle(ChatFormatting.DARK_RED,ChatFormatting.BOLD));
    }

    static void appendStats(ItemStack stack, List<Component> lines, boolean panel) {
        if (!(stack.getItem() instanceof ModularEquipment gear)) return;
        var kind = gear.kind();
        durability(stack,lines,kind);
        var ranged = RangedStats.effective(stack);
        if (ranged != null) {
            var effects = RangedTraitEffects.get(stack);
            if (ranged.drawTicks() > 0) add(lines, "draw_time", ranged.drawTicks(stack) / 20.0);
            if (ranged.velocity() > 0) add(lines,"projectile_speed",Math.min(32,ranged.launchVelocity() * (1 + effects.velocity())
                    * CrossbowCharge.velocityFactor(stack)));
            if (ranged.damage() > 0) add(lines,"projectile_damage",ranged.damage() * (1 + EquipmentTraitStats.get(stack).attack())
                    + ClassicModifiers.get(stack).attackBonus() + effects.damage());
            if (kind == ToolKind.ARROW || kind == ToolKind.BOLT) {
                add(lines, "projectile_weight", ranged.mass());
                add(lines, "accuracy", (1 - ranged.spread() * effects.spread()) * 100.0);
                add(lines, "break_chance", EquipmentTraitStats.get(stack).equipment().unbreakable() ? 0 : ranged.breakChance() * 100.0);
            }
            if (kind.hasReserve()) {
                double recovery = effects.returning() || EquipmentTraitStats.get(stack).equipment().unbreakable()
                        ? 1 : effects.impactSurvival();
                add(lines, "impact_survival", recovery * 100);
            }
            if (!stack.getOrDefault(DataComponents.CHARGED_PROJECTILES,
                    net.minecraft.world.item.component.ChargedProjectiles.EMPTY).isEmpty()) {
                lines.add(Component.translatable("tooltip.forgebound.loaded"));
                if (effects.warCapacity() > 0)
                    lines.add(Component.translatable("tooltip.forgebound.war_charge",CrossbowCharge.points(stack),effects.warCapacity()));
            }
        } else if (kind.isPlateArmor()) {
            if (panel) {
                var slot = DefenseContent.armorType(kind).getSlot();
                add(lines, "armor", effectiveAttribute(stack, Attributes.ARMOR, 0, slot));
                add(lines, "toughness", effectiveAttribute(stack, Attributes.ARMOR_TOUGHNESS, 0, slot));
                double resistance = effectiveAttribute(stack, Attributes.KNOCKBACK_RESISTANCE, 0, slot);
                if (resistance > 0) add(lines, "knockback_resistance", resistance * 100);
                double knockback = effectiveAttribute(stack,Attributes.ATTACK_KNOCKBACK,0,slot);
                if (knockback > 0) add(lines,"attack_knockback",knockback);
            }
        } else {
            var tool = stack.get(DataComponents.TOOL);
            if (tool != null && HarvestTiers.workshopDefault(kind, HarvestTiers.tag(0))) {
                var heads = stack.get(EquipmentContent.DUAL_HARVEST_TIERS.get());
                if (heads == null) {
                    tool.rules().stream().filter(rule -> !rule.correctForDrops().orElse(true))
                            .flatMap(rule -> rule.blocks().unwrapKey().stream())
                            .mapToInt(HarvestTiers::level).filter(tier -> tier >= 0).findFirst()
                            .ifPresent(tier -> lines.add(PartInformation.stat("harvest_level", tier)));
                } else {
                    if (heads.primary() >= 0) lines.add(PartInformation.stat("axe_harvest_level", heads.primary()));
                    if (heads.secondary() >= 0) lines.add(PartInformation.stat("shovel_harvest_level", heads.secondary()));
                }
                var speeds = tool.rules().stream().filter(rule -> rule.correctForDrops().orElse(false))
                        .flatMap(rule -> rule.speed().stream()).map(speed -> ClassicWearTraits.miningSpeed(stack, speed)).toList();
                float speed = speeds.isEmpty() ? tool.defaultMiningSpeed() : speeds.getFirst();
                add(lines, "speed", speed);
                if (kind == ToolKind.MATTOCK && speeds.size() >= 2) {
                    add(lines, "secondary_speed", speeds.get(1));
                }
            }
            double blockLimit = DefenseCombat.blockLimit(stack);
            if (blockLimit > 0) add(lines, "block_limit", blockLimit);
            if (kind.hasSwordGuard()) add(lines, "block_ratio", DefenseCombat.signBlockFraction(stack) * 100);
            if (panel && !kind.isShield()) {
                double melee = EquipmentTraitStats.get(stack).equipment().suppressMelee() ? 0
                        : effectiveAttribute(stack, Attributes.ATTACK_DAMAGE, 1, EquipmentSlot.MAINHAND);
                add(lines, "attack_damage", melee);
                add(lines, "attack_speed", effectiveAttribute(stack, Attributes.ATTACK_SPEED, 4, EquipmentSlot.MAINHAND));
                double knockback = effectiveAttribute(stack,Attributes.ATTACK_KNOCKBACK,0,EquipmentSlot.MAINHAND);
                if (knockback > 0) add(lines,"attack_knockback",knockback);
            }
        }
    }

    static void appendModifiers(ItemStack stack, List<Component> lines, boolean expanded) {
        var embossing = stack.get(EquipmentContent.EMBOSSING.get());
        if (embossing != null) lines.add(Component.translatable("tooltip.forgebound.embossing_material",ToolPart.materialName(embossing.material())));
        var fortification = stack.get(EquipmentContent.HARVEST_FORTIFICATION.get());
        int floor = HarvestFortification.applied(stack);
        if (fortification != null && floor > EquipmentTraitStats.get(stack).equipment().minimumHarvestLevel())
            lines.add(Component.translatable("tooltip.forgebound.fortification_material", ToolPart.materialName(fortification.material()),
                    PartInformation.harvestTier(floor)));
        float coefficient = ClassicWearTraits.coefficient(stack);
        if (coefficient != 0F) {
            var trait = coefficient > 0 ? ClassicWearTraits.STONEBOUND : ClassicWearTraits.JAGGED;
            if (stack.get(EquipmentContent.EQUIPMENT_TRAITS.get()) == null) {
                lines.add(Component.translatable("tooltip.forgebound.wear_trait",
                        PartInformation.traitName(trait,1,null),number(Math.abs(coefficient))));
            }
            if (expanded) {
                double delta = ClassicWearTraits.bonus(stack);
                if (delta != 0 && HarvestTiers.workshopDefault(EquipmentContent.gearKind(stack), HarvestTiers.tag(0))) {
                    lines.add(Component.translatable("tooltip.forgebound.wear_mining", signed(delta)));
                }
                double damage = ClassicWearTraits.meleeDelta(stack, baseMeleeDamage(stack));
                if (damage != 0) lines.add(Component.translatable("tooltip.forgebound.wear_attack", signed(damage)));
            }
        }
        if (stack.has(EquipmentContent.DIAMOND_UPGRADE.get())) {
            var kind = EquipmentContent.gearKind(stack);
            lines.add((kind != null && kind.hasReserve()
                    ? Component.translatable("tooltip.forgebound.diamond_reserve", DiamondUpgrade.BONUS / kind.durabilityPerRound())
                    : Component.translatable("tooltip.forgebound.diamond_upgrade", DiamondUpgrade.BONUS)).withColor(0xa1fbe8));
        }
        ClassicModifiers.get(stack).appendTooltips(lines, stack);
        ClassicExtras.get(stack).appendTooltips(lines);
        ClassicCombatModifiers.get(stack).appendTooltips(lines);
        var summary = stack.get(EquipmentContent.EQUIPMENT_TRAITS.get());
        if (summary != null && !summary.limitedUpgradeLevels().isEmpty()) appendLimitedUpgrades(stack,lines,summary);
        int souls = stack.getOrDefault(EquipmentContent.MATERIAL_SOULS.get(),0);
        int capacity = summary == null ? 0 : summary.soulCapacity();
        if (capacity > 0) lines.add(Component.translatable("tooltip.forgebound.material_souls_capacity",souls,capacity));
        else if (souls > 0) lines.add(Component.translatable("tooltip.forgebound.material_souls",souls));
        int arrows = stack.getOrDefault(EquipmentContent.CAUGHT_ARROWS.get(), 0);
        if (arrows > 0) lines.add(Component.translatable("tooltip.forgebound.caught_arrows", arrows).withStyle(ChatFormatting.GOLD));
        if (stack.has(EquipmentContent.MATERIAL_COOLING.get())) lines.add(Component.translatable("tooltip.forgebound.material_cooling"));
        var charge = stack.get(EquipmentContent.STOCK_CHARGE.get());
        boolean charges = summary == null ? charge != null : summary.chargesStock();
        if (charges) lines.add(Component.translatable("tooltip.forgebound.stock_charge",charge == null ? 0 : charge,StockTraits.FULL_CHARGE));
        int materialSlots = MaterialSlots.accounted(stack);
        if (materialSlots > 0) lines.add(Component.translatable("tooltip.forgebound.material_slots",materialSlots));
        if (hasSavedSlots(stack)) {
            lines.add(Component.translatable("tooltip.forgebound.modifier_slots", ClassicModifiers.remainingSlots(stack, 0)));
        }
        FocusedUpgradeSlots.append(stack,lines);
        EquipmentFinish.append(stack,lines);
        EquipmentOverrides.append(stack,lines,expanded);
    }

    private static void appendLimitedUpgrades(ItemStack stack,List<Component> lines,EquipmentTraitSummary summary) {
        new TreeMap<>(summary.limitedUpgradeLevels()).forEach((id,effective) -> {
            if (AttachedUpgradeItems.contains(stack,id)) return;
            int paid = TraitUpgrades.level(stack,id);
            if (effective >= paid) return;
            var name = ClassicModifierRecipe.modifierName(id.toString());
            var line = effective == 0 ? Component.translatable("tooltip.forgebound.upgrade_rank_paused",name,paid)
                    : Component.translatable("tooltip.forgebound.upgrade_rank_limited",name,effective,paid);
            lines.add(line.withStyle(ChatFormatting.GRAY));
        });
    }

    static void appendStrikeProgress(ItemStack stack,List<Component> lines,UUID viewer,long tick) {
        var summary = stack.get(EquipmentContent.EQUIPMENT_TRAITS.get());
        var progress = stack.get(EquipmentContent.MATERIAL_STRIKES.get());
        if (summary == null || progress == null || !progress.owner().equals(viewer) || !EquipmentContent.isWorkingGear(stack)) return;
        for (var entry : new TreeMap<>(progress.streaks()).entrySet()) {
            var id = entry.getKey();
            var limit = summary.strikeLimits().get(id);
            var streak = entry.getValue();
            if (limit == null || !streak.active(limit.kind(),tick)) continue;
            int hits = Math.min(streak.hits(),limit.hits());
            var name = PartInformation.traitName(id,summary.levels().getOrDefault(id,1),summary.colors().get(id));
            boolean ready = limit.kind().charged() && hits >= limit.hits();
            var key = ready ? "tooltip.forgebound.strike_ready" : "tooltip.forgebound.strike_progress";
            lines.add(Component.translatable(key,name,hits,limit.hits()).withStyle(ready ? ChatFormatting.GOLD : ChatFormatting.GRAY));
        }
    }

    static boolean hasSavedSlots(ItemStack stack) {
        return stack.has(EquipmentContent.CLASSIC_MODIFIERS.get()) || stack.has(EquipmentContent.DIAMOND_UPGRADE.get());
    }

    static int availableSlots(ServerLevel level, ItemStack stack) {
        if (EquipmentContent.gearKind(stack) == null) return -1;
        if (hasSavedSlots(stack)) return ClassicModifiers.remainingSlots(stack, 0);
        var resources = level.getServer().getResourceManager();
        var definition = ToolMaintenance.serviceDefinition(level, stack);
        if (definition == null) return -1;
        if (definition.classicModifiers().isEmpty() && definition.diamondUpgrade().isEmpty()) {
            var rules = MaterialReload.traitRules(resources);
            var equipment = EquipmentContent.definitionOf(stack);
            if (rules.upgrades().entrySet().stream().noneMatch(entry ->
                    TraitUpgrades.supports(rules,definition,equipment,entry.getKey(),entry.getValue()))) return -1;
        }
        return ClassicModifiers.remainingSlots(stack, definition.initialModifierSlots());
    }

    static double effectiveAttribute(ItemStack stack, Holder<Attribute> attribute, double base, EquipmentSlot slot) {
        var modifiers = ItemAttributeModifiers.builder();
        stack.forEachModifier(slot, (key, modifier) -> {
            if (key.equals(attribute)) modifiers.add(key, modifier, EquipmentSlotGroup.bySlot(slot));
        });
        return attribute.value().sanitizeValue(modifiers.build().compute(base, slot));
    }

    private static void add(List<Component> lines, String stat, double value) {
        lines.add(Component.translatable("container.forgebound.preview." + stat, number(value)));
    }

    static double attackSpeed(ItemStack stack) {
        double speed = attributeStat(stack,Attributes.ATTACK_SPEED,4,EquipmentSlot.MAINHAND);
        return EquipmentOverrides.has(stack,EquipmentOverrides.Stat.ATTACK_SPEED)
                ? Attributes.ATTACK_SPEED.value().sanitizeValue(EquipmentOverrides.apply(stack,EquipmentOverrides.Stat.ATTACK_SPEED,speed))
                : speed;
    }

    static double baseMeleeDamage(ItemStack stack) { return attributeStat(stack, Attributes.ATTACK_DAMAGE, 1, EquipmentSlot.MAINHAND); }

    static double struckDamage(ItemStack stack) {
        double base = baseMeleeDamage(stack);
        double worn = base+ClassicWearTraits.meleeDelta(stack,base);
        double factor = 1+EquipmentTraitStats.get(stack).attack();
        return EquipmentOverrides.has(stack,EquipmentOverrides.Stat.ATTACK_DAMAGE)
                ? Attributes.ATTACK_DAMAGE.value().sanitizeValue(EquipmentOverrides.apply(stack,EquipmentOverrides.Stat.ATTACK_DAMAGE,worn)*factor)
                : worn*factor;
    }

    private static double attributeStat(ItemStack stack, Holder<Attribute> attribute, double base, EquipmentSlot slot) {
        var modifiers = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers();
        var stat = new ItemAttributeModifiers(modifiers.stream().filter(entry -> entry.attribute().equals(attribute)).toList(), false);
        return attribute.value().sanitizeValue(stat.compute(base, slot));
    }

    static String number(double value) { return String.format(Locale.ROOT, "%.2f", value); }
    private static String signed(double value) { return String.format(Locale.ROOT, "%+.2f", value); }
}
