package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

final class TraitUpgrades {
    private static final String CLASSIC_RECIPES = "classic_modifiers/";
    static final Codec<Map<ResourceLocation, Integer>> INSTALLED =
            Codec.unboundedMap(ResourceLocation.CODEC, Codec.intRange(1, 64)).xmap(Map::copyOf, Map::copyOf);

    private record SlotPlan(WorkshopOperation.Status status,int netCost,int remaining,List<ResourceLocation> replaced,
                            boolean rebalances,@Nullable FocusedUpgradeSlots.Address focus) {}

    private TraitUpgrades() {}

    @Nullable
    static ResourceLocation id(String value) {
        return value.indexOf(':') > 0 ? ResourceLocation.tryParse(value) : null;
    }

    static Map<ResourceLocation, Integer> installed(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.TRAIT_UPGRADES.get(), Map.of());
    }

    static int level(ItemStack stack, ResourceLocation id) {
        return installed(stack).getOrDefault(id, 0);
    }

    static boolean supports(MaterialTraits rules, @Nullable ToolDefinition tool, @Nullable ResourceLocation equipment,
                            ResourceLocation id, TraitUpgradeDefinition upgrade) {
        if (tool == null || !upgrade.supports(tool.kind()) || !upgrade.acceptsEquipment(equipment)) return false;
        if (tool.classicModifiers().flatMap(ClassicModifiers.Configuration::traitUpgrades)
                .filter(allowed -> !allowed.contains(id)).isPresent()) return false;
        if (upgrade.fortifyPart()) return HarvestFortification.supports(tool);
        if (upgrade.slotsGranted() > 0 || upgrade.embossPart() || upgrade.grantsFocusedSlot().isPresent()
                || upgrade.boostPrimaryTrait()) return true;
        if (!upgrade.installs()) return upgrade.refill().isPresent() && !tool.kind().hasReserve();
        return upgrade.traits().keySet().stream().anyMatch(trait -> EquipmentActions.supports(tool.kind(), trait, rules));
    }

    static WorkshopOperation.Status status(MaterialTraits rules, ItemStack stack, @Nullable ToolDefinition tool, ResourceLocation id) {
        var upgrade = rules.upgrades().get(id);
        if (upgrade == null || !supports(rules, tool, EquipmentContent.definitionOf(stack), id, upgrade))
            return WorkshopOperation.Status.MODIFIER_UNAVAILABLE;
        var restriction = ToolMaintenance.modifierRestriction(rules,tool.classicModifiers().orElse(null),stack,id.toString());
        if (restriction != null) return restriction;
        if (!EdibleEquipment.acceptsUpgrade(rules,stack,tool.kind(),upgrade)) return WorkshopOperation.Status.MODIFIER_UNAVAILABLE;
        if (hasClassicExclusion(stack,upgrade)
                || installed(stack).keySet().stream().anyMatch(other -> !id.equals(other) && !sameVariantGroup(rules,upgrade,other) && conflicts(rules,id,other)))
            return WorkshopOperation.Status.MODIFIER_CONFLICT;
        if (!acceptsGuardTarget(rules, stack, upgrade) || !requirementsMet(rules,stack,upgrade)) {
            return WorkshopOperation.Status.MODIFIER_PREREQUISITE;
        }
        if (!upgrade.installs()) {
            var refill = upgrade.refill().orElseThrow();
            var limits = GearCoatings.capacities(rules,stack,EquipmentContent.traitParts(stack));
            if (limits.get(refill.coating()) == 0) return WorkshopOperation.Status.MODIFIER_UNAVAILABLE;
            return GearCoatings.canRefill(stack,limits,refill.coating()) ? WorkshopOperation.Status.READY
                    : WorkshopOperation.Status.MODIFIER_COMPLETE;
        }
        if (!upgrade.fortifyPart() && level(stack, id) >= upgrade.maxLevel()
                || upgrade.embossPart() && stack.has(EquipmentContent.EMBOSSING.get()))
            return WorkshopOperation.Status.MODIFIER_COMPLETE;
        if (upgrade.boostPrimaryTrait() && primaryTrait(rules,stack,tool.kind()) == null)
            return WorkshopOperation.Status.MODIFIER_UNAVAILABLE;
        return slotPlan(rules,tool,upgrade,stack,id).status();
    }

    private static boolean conflicts(MaterialTraits rules,ResourceLocation first,ResourceLocation second) {
        var left = rules.upgrades().get(first);
        var right = rules.upgrades().get(second);
        return left != null && left.conflicts().contains(second) || right != null && right.conflicts().contains(first);
    }

    static boolean excludesClassic(MaterialTraits rules,ItemStack stack,String classic) {
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null) return false;
        var recipe = EquipmentContent.id(CLASSIC_RECIPES+classic);
        var equipment = EquipmentContent.definitionOf(stack);
        return installed(stack).keySet().stream().map(rules.upgrades()::get)
                .anyMatch(definition -> definition != null && definition.supports(kind)
                        && definition.acceptsEquipment(equipment) && definition.conflicts().contains(recipe));
    }

    private static boolean hasClassicExclusion(ItemStack stack,TraitUpgradeDefinition upgrade) {
        for (var id : upgrade.conflicts()) {
            var classic = classicId(id);
            if (classic == null) continue;
            if (ClassicModifiers.Configuration.level(stack,classic)>0) return true;
            if (classic.equals("silky") && ToolHarvestModifiers.hasStoredSilkTouch(stack)) return true;
            if (classic.equals("luck") && stack.getTagEnchantments().keySet().stream().anyMatch(enchantment ->
                    enchantment.is(Enchantments.FORTUNE) || enchantment.is(Enchantments.LOOTING))) return true;
        }
        return false;
    }

    @Nullable
    private static String classicId(ResourceLocation conflict) {
        if (!conflict.getNamespace().equals("forgebound") || !conflict.getPath().startsWith(CLASSIC_RECIPES)) return null;
        var name = conflict.getPath().substring(CLASSIC_RECIPES.length());
        return ClassicModifiers.Configuration.IDS.contains(name) ? name : null;
    }

    static String conflictName(ResourceLocation conflict) {
        var classic = classicId(conflict);
        return classic == null ? conflict.toString() : classic;
    }

    private static boolean sameVariantGroup(MaterialTraits rules,TraitUpgradeDefinition upgrade,ResourceLocation id) {
        var existing = rules.upgrades().get(id);
        return upgrade.variantGroup().isPresent() && existing != null && existing.variantGroup().equals(upgrade.variantGroup());
    }

    private static SlotPlan slotPlan(MaterialTraits rules,ToolDefinition tool,TraitUpgradeDefinition upgrade,ItemStack stack,ResourceLocation upgradeId) {
        int remaining = ClassicModifiers.remainingSlots(stack,tool.initialModifierSlots());
        var replaced = upgrade.variantGroup().isEmpty() ? List.<ResourceLocation>of()
                : installed(stack).keySet().stream().filter(id -> sameVariantGroup(rules,upgrade,id)).sorted().toList();
        if (replaced.stream().anyMatch(id -> FocusedUpgradeSlots.occupied(stack,id) || AttachedUpgradeItems.contains(stack,id))) {
            return new SlotPlan(WorkshopOperation.Status.MODIFIER_REMOVE_REQUIRED,0,remaining,replaced,false,null);
        }
        boolean rebalances = upgrade.rebalanceSlots() || replaced.stream().anyMatch(id -> rules.upgrades().get(id).rebalanceSlots());
        if (!rebalances && !replaced.isEmpty()) {
            return new SlotPlan(WorkshopOperation.Status.READY,0,remaining,replaced,false,null);
        }
        long available = remaining;
        if (!replaced.isEmpty()) {
            var old = replaced.getFirst();
            var payment = UpgradePayments.last(stack,old);
            if (replaced.size() != 1 || level(stack,old) != 1 || payment.isEmpty()) {
                return new SlotPlan(WorkshopOperation.Status.MODIFIER_REMOVE_NO_RECEIPT,0,remaining,replaced,true,null);
            }
            available += payment.getAsInt();
        }
        int baseCost = upgrade.slotCost(level(stack,upgradeId));
        var focus = baseCost == 0 ? null : FocusedUpgradeSlots.available(stack,upgrade,replaced);
        if (upgrade.slotPayment().requiresFocusedSlot() && focus == null) {
            return new SlotPlan(WorkshopOperation.Status.MODIFIER_FOCUSED_SLOT,0,remaining,replaced,rebalances,null);
        }
        int cost = baseCost - (focus == null ? 0 : 1);
        int netCost = cost - upgrade.slotsGranted();
        long after = available - netCost;
        if (available < cost || after > Integer.MAX_VALUE) {
            return new SlotPlan(WorkshopOperation.Status.MODIFIER_SLOTS,netCost,remaining,replaced,rebalances,focus);
        }
        return new SlotPlan(WorkshopOperation.Status.READY,netCost,(int)after,replaced,rebalances,focus);
    }

    private static int prerequisiteLevel(MaterialTraits rules, ItemStack stack, String name,
                                         Map<ResourceLocation, Integer> available) {
        var id = id(name);
        if (id == null) return ClassicModifiers.Configuration.level(stack, name);
        var upgrade = rules.upgrades().get(id);
        if (upgrade == null || upgrade.variantGroup().isEmpty()) return available.getOrDefault(id, 0);
        return available.entrySet().stream().filter(entry -> sameVariantGroup(rules, upgrade, entry.getKey()))
                .mapToInt(Map.Entry::getValue).max().orElse(0);
    }

    static boolean requirementsMet(MaterialTraits rules, ItemStack stack, TraitUpgradeDefinition upgrade) {
        return requirementsMet(rules, stack, upgrade, upgrade.requirements().active()
                ? activeLevels(rules, stack) : installed(stack));
    }

    private static boolean requirementsMet(MaterialTraits rules, ItemStack stack, TraitUpgradeDefinition upgrade,
                                           Map<ResourceLocation, Integer> available) {
        var requirements = upgrade.requirements();
        return acceptsPrimary(upgrade, stack) && meets(rules, stack, requirements.all(), available)
                && (requirements.any().isEmpty()
                || requirements.any().stream().anyMatch(group -> meets(rules, stack, group, available)));
    }

    static boolean acceptsPrimary(TraitUpgradeDefinition upgrade, ItemStack stack) {
        var materials = upgrade.requirements().primaryMaterials();
        if (materials.isEmpty()) return true;
        var parts = EquipmentContent.traitParts(stack);
        return !parts.isEmpty() && materials.contains(parts.getFirst().material());
    }

    static boolean acceptsGuardTarget(MaterialTraits rules, ItemStack stack, TraitUpgradeDefinition upgrade) {
        var kind = EquipmentContent.gearKind(stack);
        return kind != null && (!upgrade.needsGuardTrait(kind) || hasGuardTrait(rules, stack, kind, activeLevels(rules, stack)));
    }

    private static boolean hasGuardTrait(MaterialTraits rules, ItemStack stack, ToolKind kind,
                                         Map<ResourceLocation, Integer> active) {
        var material = rules.resolve(EquipmentContent.traitParts(stack));
        return material.keySet().stream().anyMatch(trait -> grantsGuard(rules, kind, trait))
                || active.keySet().stream().map(rules.upgrades()::get).flatMap(upgrade -> upgrade.traits().keySet().stream())
                        .anyMatch(trait -> grantsGuard(rules, kind, trait));
    }

    private static boolean grantsGuard(MaterialTraits rules, ToolKind kind, ResourceLocation trait) {
        var rule = rules.action(trait).orElse(null);
        return rule != null && (rule.kind() == TraitAction.Kind.BLOCKING
                || rule.kind() == TraitAction.Kind.PARRYING && rule.chance() > 0)
                && EquipmentActions.supportsAction(kind, rule);
    }

    static boolean meets(MaterialTraits rules, ItemStack stack, Map<String, Integer> group,
                         Map<ResourceLocation, Integer> available) {
        return group.entrySet().stream().allMatch(entry ->
                prerequisiteLevel(rules, stack, entry.getKey(), available) >= entry.getValue());
    }

    static Map<ResourceLocation, Integer> activeLevels(MaterialTraits rules, ItemStack stack) {
        var kind = EquipmentContent.gearKind(stack);
        var upgrades = installed(stack);
        if (kind == null || upgrades.isEmpty()) return Map.of();
        var equipment = EquipmentContent.definitionOf(stack);
        var active = new TreeMap<ResourceLocation, Integer>();
        var pending = new TreeMap<ResourceLocation, Integer>();
        upgrades.forEach((id, savedLevel) -> {
            var definition = rules.upgrades().get(id);
            if (definition == null || !definition.supports(kind) || !definition.acceptsEquipment(equipment)
                    || hasClassicExclusion(stack, definition)) return;
            int level = Math.min(savedLevel, definition.maxLevel());
            if (definition.requirements().active() || definition.needsGuardTrait(kind)) pending.put(id, level);
            else active.put(id, level);
        });
        // Start with independently active upgrades so a cycle cannot activate itself.
        while (!pending.isEmpty()) {
            boolean changed = false;
            for (var iterator = pending.entrySet().iterator(); iterator.hasNext();) {
                var entry = iterator.next();
                var definition = rules.upgrades().get(entry.getKey());
                var available = definition.requirements().active() ? active : upgrades;
                if (!requirementsMet(rules, stack, definition, available)
                        || definition.needsGuardTrait(kind) && !hasGuardTrait(rules, stack, kind, active)) continue;
                active.put(entry.getKey(), entry.getValue());
                iterator.remove();
                changed = true;
            }
            if (!changed) break;
        }
        return active;
    }

    static boolean hasActiveGrant(MaterialTraits rules,ItemStack stack,ResourceLocation trait) {
        return activeLevels(rules,stack).entrySet().stream().anyMatch(entry -> entry.getValue() > 0
                && rules.upgrades().get(entry.getKey()).traits().getOrDefault(trait,0) > 0);
    }

    static java.util.Set<ResourceLocation> conflictingUpgrades(MaterialTraits rules,ResourceLocation id) {
        var result = new TreeSet<ResourceLocation>();
        var upgrade = rules.upgrades().get(id);
        if (upgrade != null) upgrade.conflicts().stream().filter(ref -> classicId(ref)!=null).forEach(result::add);
        rules.upgrades().keySet().stream().filter(other -> !id.equals(other) && conflicts(rules,id,other)
                && (upgrade == null || !sameVariantGroup(rules,upgrade,other))).forEach(result::add);
        return result;
    }

    static WorkshopOperation apply(ServerLevel level, ItemStack base, @Nullable ToolDefinition tool, ResourceLocation id, @Nullable ItemStack donor) {
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var status = status(rules, base, tool, id);
        if (status != WorkshopOperation.Status.READY) return WorkshopOperation.blocked(status);
        var upgrade = rules.upgrades().get(id);
        var imprint = upgrade.embossPart() ? MaterialEmbossing.prepare(level,rules,tool,id,donor) : null;
        if (upgrade.embossPart() && imprint == null) return WorkshopOperation.blocked(WorkshopOperation.Status.MISMATCH);
        var fortification = upgrade.fortifyPart() ? HarvestFortification.donor(level, id, donor) : null;
        if (upgrade.fortifyPart()) {
            if (fortification == null) return WorkshopOperation.blocked(WorkshopOperation.Status.MISMATCH);
            if (!HarvestFortification.improves(level, base, tool, fortification))
                return WorkshopOperation.blocked(WorkshopOperation.Status.MODIFIER_COMPLETE);
        }
        var result = base.copy();
        if (upgrade.installs()) {
            var upgrades = new TreeMap<>(installed(base));
            var plan = slotPlan(rules,tool,upgrade,base,id);
            if (fortification != null) {
                var previous = result.set(EquipmentContent.HARVEST_FORTIFICATION.get(), fortification);
                if (previous != null) {
                    upgrades.remove(previous.upgrade());
                    UpgradePayments.removeLevel(result,previous.upgrade());
                }
                upgrades.put(id, 1);
                UpgradePayments.record(result,id,plan.netCost());
            } else {
                plan.replaced().forEach(upgrades::remove);
                if (plan.replaced().isEmpty() || plan.rebalances()) {
                    for (var previous : plan.replaced()) {
                        UpgradePayments.removeLevel(result,previous);
                        FocusedUpgradeSlots.removeLevel(result,previous,1);
                    }
                    UpgradePayments.record(result,id,plan.netCost());
                } else {
                    UpgradePayments.replace(result,id,plan.replaced());
                    FocusedUpgradeSlots.replaceClaim(result,plan.replaced(),id);
                }
                int rank = upgrades.merge(id,1,Integer::sum);
                if (plan.focus() != null) FocusedUpgradeSlots.claim(result,plan.focus(),id,rank);
                upgrade.grantsFocusedSlot().ifPresent(kind -> FocusedUpgradeSlots.install(result,id,rank,kind));
            }
            result.set(EquipmentContent.TRAIT_UPGRADES.get(), Map.copyOf(upgrades));
            int slots = ClassicModifiers.remainingSlots(base, tool.initialModifierSlots());
            if (slots != plan.remaining()) {
                ClassicModifiers.get(base).withRemainingSlots(plan.remaining()).write(result);
            }
        }
        if (imprint != null) result.set(EquipmentContent.EMBOSSING.get(),imprint);
        upgrade.refill().ifPresent(refill -> GearCoatings.refill(result,
                GearCoatings.capacities(rules,result,EquipmentContent.traitParts(result)),refill.coating(),refill.amount()));
        EquipmentTraitStats.refresh(level, result);
        ClassicWearTraits.refresh(level,result);
        return new WorkshopOperation(result, ItemStack.EMPTY, WorkshopOperation.Status.READY);
    }

    static Map<ResourceLocation, Integer> combine(MaterialTraits rules, ItemStack stack, Map<ResourceLocation, Integer> levels,
                                                 boolean nativeOnly) {
        var upgrades = installed(stack);
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null) return levels;
        var equipment = rules.equipmentLevels(EquipmentContent.definitionOf(stack));
        boolean trim = kind.isPlateArmor() && stack.has(DataComponents.TRIM)
                && (!nativeOnly || rules.action(EquipmentDecorations.ARMOR_TRIM).isEmpty());
        if (upgrades.isEmpty() && !trim && equipment.isEmpty()) return levels;
        var active = new TreeMap<>(levels);
        equipment.forEach((trait, rank) -> {
            if ((!nativeOnly || rules.action(trait).isEmpty()) && EquipmentActions.supports(kind,trait,rules)) {
                active.merge(trait,rank,Math::max);
            }
        });
        if (trim) active.merge(EquipmentDecorations.ARMOR_TRIM,1,Math::max);
        activeLevels(rules, stack).forEach((id, rank) -> {
            var definition = rules.upgrades().get(id);
            if (definition.embossPart()) MaterialEmbossing.merge(rules,stack,kind,id,active,nativeOnly);
            if (definition.boostPrimaryTrait()) {
                var trait = primaryTrait(rules,stack,kind);
                if (trait != null && (!nativeOnly || rules.action(trait).isEmpty())) {
                    active.computeIfPresent(trait, (key, existingRank) -> Math.min(Integer.MAX_VALUE - 1, existingRank) + 1);
                }
            }
            definition.traits().forEach((trait, perLevel) -> {
                var mode = rules.assemblyMode(trait);
                if ((mode == MaterialTraits.AssemblyStatMode.FULL_SET || mode == MaterialTraits.AssemblyStatMode.PRIMARY_MATERIAL)
                        && !levels.containsKey(trait)) return;
                if ((!nativeOnly || rules.action(trait).isEmpty()) && EquipmentActions.supports(kind, trait, rules)) {
                    int points = rank * perLevel;
                    if (rules.assemblyMode(trait) == MaterialTraits.AssemblyStatMode.DUPLICATE_MATERIAL) {
                        points = MaterialTraits.duplicateMaterialRank(EquipmentContent.traitParts(stack),points);
                    }
                    if (points > 0) active.merge(trait,points,(first,second) -> (int)Math.min(Integer.MAX_VALUE,(long)first + second));
                }
            });
        });
        return java.util.Collections.unmodifiableMap(active);
    }

    @Nullable
    private static ResourceLocation primaryTrait(MaterialTraits rules,ItemStack stack,ToolKind kind) {
        var parts = EquipmentContent.traitParts(stack);
        if (parts.isEmpty()) return null;
        return rules.partTraits(parts.getFirst(),0).entrySet().stream().filter(entry -> entry.getValue() > 0
                        && (ClassicWearTraits.supports(kind,entry.getKey(),rules) || MaterialEmbossing.transferable(rules,entry.getKey()))
                        && EquipmentActions.supports(kind,entry.getKey(),rules))
                .sorted(Map.Entry.<ResourceLocation,Integer>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

}
