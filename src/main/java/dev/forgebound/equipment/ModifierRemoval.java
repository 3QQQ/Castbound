package dev.forgebound.equipment;

import dev.forgebound.equipment.WorkshopOperation.Status;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;

final class ModifierRemoval {
    static final ResourceLocation ID = EquipmentContent.id("remove_upgrade");

    private ModifierRemoval() {}

    static boolean handles(String modifier) { return ID.toString().equals(modifier); }

    static List<Component> details() { return List.of(Component.translatable("recipe.forgebound.modifier_remove_upgrade")); }

    static List<String> candidates(ItemStack stack) {
        var result = new ArrayList<String>();
        TraitUpgrades.installed(stack).keySet().stream()
                .filter(id -> !CreativeSlotItem.grants(id) && EquipmentContent.externalUpgradeState(stack,id).isEmpty()).sorted()
                .map(ResourceLocation::toString).forEach(result::add);
        for (var finish : EquipmentFinish.values()) if (finish.applied(stack) != null) result.add(finish.id().toString());
        var classic = ClassicModifiers.get(stack);
        for (var kind : ClassicModifiers.Kind.values()) {
            if (classic.progress(kind)>0) result.add(kind.id());
        }
        var combat = ClassicCombatModifiers.get(stack);
        for (var kind : ClassicCombatModifiers.Kind.values()) {
            if (combat.units(kind)>0) result.add(kind.id());
        }
        var extras = ClassicExtras.get(stack);
        for (var kind : ClassicExtras.Upgrade.values()) {
            if (extras.level(kind)>0) result.add(kind.id());
        }
        if (stack.has(EquipmentContent.DIAMOND_UPGRADE.get())) result.add("diamond");
        if (FluxUpgrade.hasBattery(stack)) result.add("flux");
        return List.copyOf(result);
    }

    static final class Selection extends DataSlot {
        private static final int INACTIVE = -2;
        private int index = INACTIVE;
        private ItemStack subject = ItemStack.EMPTY;

        @Override public int get() { return index; }
        @Override public void set(int value) { index = value; }

        boolean active() { return index != INACTIVE; }
        int size(ItemStack gear) { return candidates(gear).size(); }

        boolean cycle(ItemStack gear,int direction) {
            if (!active()) return false;
            int count = size(gear);
            if (count == 0) return false;
            set(index < 0 ? (direction < 0 ? count - 1 : 0) : Math.floorMod(index + direction,count));
            return true;
        }

        @Nullable
        private String target(ItemStack gear) {
            var options = candidates(gear);
            return index >= 0 && index < options.size() ? options.get(index) : null;
        }

        Component label(ItemStack gear) {
            var selected = target(gear);
            return selected == null ? Component.translatable("container.forgebound.status.modifier_remove_select")
                    : ClassicModifierRecipe.modifierName(selected);
        }

        void clear() {
            set(INACTIVE);
            subject = ItemStack.EMPTY;
        }

        @Nullable
        WorkshopOperation plan(ServerLevel level,ItemStack gear,List<ItemStack> materials) {
            var stocked = materials.stream().filter(stack -> !stack.isEmpty()).toList();
            if (stocked.isEmpty() || !ToolMaintenance.canService(gear)) {
                clear();
                return null;
            }
            var tool = ToolMaintenance.serviceDefinition(level,gear);
            var recipe = ClassicModifierCatalog.current(level).removalRecipe(stocked,gear,tool);
            if (recipe == null) {
                clear();
                return null;
            }
            if (!active() || !ItemStack.matches(subject,gear)) {
                subject = gear.copy();
                set(size(gear) == 1 ? 0 : -1);
            }
            var selected = target(gear);
            var operation = ModifierRemoval.plan(level,gear,selected,recipe);
            if (!operation.ready()) return operation;
            var detail = Component.translatable("container.forgebound.preview.modifier_removed",label(gear));
            var id = TraitUpgrades.id(selected);
            if (id != null && !AttachedUpgradeItems.contains(operation.output(),id)) {
                var returned = AttachedUpgradeItems.get(level.registryAccess(),gear,id);
                if (!returned.isEmpty()) detail.append(" · ").append(Component.translatable("container.forgebound.preview.modifier_attachment_returned",returned.getHoverName()));
            }
            return operation.describedAs(detail).withSlotSummary(level,gear).withPaymentSummary(stocked.size());
        }
    }

    static WorkshopOperation plan(ServerLevel level,ItemStack base,@Nullable String selected,ClassicModifierRecipe recipe) {
        var tool = ToolMaintenance.serviceDefinition(level,base);
        if (tool == null || !ToolMaintenance.canService(base))
            return WorkshopOperation.blocked(Status.INVALID_TOOL);
        var available = candidates(base);
        if (available.isEmpty()) return WorkshopOperation.blocked(Status.MODIFIER_UNAVAILABLE);
        if (selected == null || !available.contains(selected)) return WorkshopOperation.blocked(Status.MODIFIER_REMOVE_SELECT);

        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var id = TraitUpgrades.id(selected);
        var finish = EquipmentFinish.byModifier(selected);
        if (finish != null) {
            var clean = base.copy();
            clean.remove(finish.component());
            return complete(level,rules,tool,base,clean,0,recipe.byproduct());
        }
        if (id == null) {
            if (selected.equals("flux")) return removeFlux(level,rules,tool,base,recipe);
            var extra = ClassicExtras.Upgrade.byId(selected);
            return extra != null || selected.equals("diamond") ? removeExtra(level,rules,tool,base,selected,extra,recipe)
                    : removeClassic(level,rules,tool,base,selected,recipe);
        }
        return removeTrait(level,rules,tool,base,id,recipe.byproduct());
    }

    static WorkshopOperation removeCreative(ServerLevel level,ItemStack base,ToolDefinition tool,ResourceLocation id) {
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        int rank = TraitUpgrades.level(base,id);
        if (FocusedUpgradeSlots.occupied(base,id,rank)) {
            int free = FocusedUpgradeSlots.lastFreeRank(base,id);
            if (free == 0) return WorkshopOperation.blocked(Status.MODIFIER_REMOVE_REQUIRED);
            base = base.copy();
            if (!UpgradePayments.swapRanks(base,id,free,rank)) return WorkshopOperation.blocked(Status.MODIFIER_REMOVE_NO_RECEIPT);
            FocusedUpgradeSlots.swapRanks(base,id,free,rank);
        }
        return removeTrait(level,rules,tool,base,id,ItemStack.EMPTY);
    }

    static ItemStack external(ServerLevel level,ItemStack base,ResourceLocation id) {
        if (EquipmentContent.externalUpgradeState(base,id).isEmpty() || AttachedUpgradeItems.contains(base,id)) return ItemStack.EMPTY;
        var tool = ToolMaintenance.serviceDefinition(level,base);
        if (tool == null) return ItemStack.EMPTY;
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var result = base.copy();
        int ranks = TraitUpgrades.level(base,id);
        for (int rank = 0; rank < ranks; rank++) {
            result = removeTrait(level,rules,tool,result,id,ItemStack.EMPTY).output();
            if (result.isEmpty()) return ItemStack.EMPTY;
        }
        EquipmentContent.setExternalUpgradeState(result,id,null);
        return result;
    }

    private static WorkshopOperation removeTrait(ServerLevel level,MaterialTraits rules,ToolDefinition tool,ItemStack base,
                                                 ResourceLocation id,ItemStack byproduct) {
        var installed = TraitUpgrades.installed(base);
        int rank = installed.getOrDefault(id,0);
        if (rank == 0) return WorkshopOperation.blocked(Status.MODIFIER_UNAVAILABLE);
        var definition = rules.upgrades().get(id);
        var receipt = UpgradePayments.last(base,id);
        if (FocusedUpgradeSlots.occupied(base,id,rank)) return WorkshopOperation.blocked(Status.MODIFIER_REMOVE_REQUIRED);
        if (receipt.isEmpty() && (definition == null || definition.slotsGranted()>0
                || definition.grantsFocusedSlot().isPresent() || FocusedUpgradeSlots.grants(base,id,rank)))
            return WorkshopOperation.blocked(Status.MODIFIER_REMOVE_NO_RECEIPT);
        var attached = rank == 1 ? AttachedUpgradeItems.get(level.registryAccess(),base,id) : ItemStack.EMPTY;
        if (rank == 1 && attached.isEmpty() && AttachedUpgradeItems.contains(base,id))
            return WorkshopOperation.blocked(Status.MODIFIER_UNAVAILABLE);

        var result = base.copy();
        var kept = new TreeMap<>(installed);
        if (rank == 1) {
            kept.remove(id);
            clearDonor(result,id);
            if (!attached.isEmpty()) AttachedUpgradeItems.remove(result,id);
        } else kept.put(id,rank-1);
        if (kept.isEmpty()) result.remove(EquipmentContent.TRAIT_UPGRADES.get());
        else result.set(EquipmentContent.TRAIT_UPGRADES.get(),Map.copyOf(kept));
        UpgradePayments.removeLevel(result,id);
        FocusedUpgradeSlots.removeLevel(result,id,rank);
        return complete(level,rules,tool,base,result,receipt.orElse(0),byproduct).withByproduct(attached);
    }

    private static WorkshopOperation removeClassic(ServerLevel level,MaterialTraits rules,ToolDefinition tool,ItemStack base,
                                                   String selected,ClassicModifierRecipe recipe) {
        var result = base.copy();
        var kind = ClassicModifiers.Kind.byId(selected);
        if (kind != null) {
            var previous = ClassicModifiers.get(base);
            var trimmed = previous.removeLastTier(kind,tool.kind());
            trimmed.write(result);
            trimmed.applyStats(result,tool.kind(),previous);
        } else {
            var combat = ClassicCombatModifiers.Kind.byId(selected);
            if (combat == null) return WorkshopOperation.blocked(Status.MODIFIER_REMOVE_SELECT);
            var trimmed = ClassicCombatModifiers.get(base).removeLastTier(combat);
            if (trimmed.progress().isEmpty()) result.remove(EquipmentContent.COMBAT_MODIFIERS.get());
            else result.set(EquipmentContent.COMBAT_MODIFIERS.get(),trimmed);
        }
        boolean paid = UpgradePayments.hasClassicLevel(base,selected);
        if (paid) UpgradePayments.changeClassicLevels(result,selected,-1);
        return complete(level,rules,tool,base,result,paid ? 1 : 0,recipe.byproduct());
    }

    private static WorkshopOperation removeFlux(ServerLevel level,MaterialTraits rules,ToolDefinition tool,ItemStack base,
                                               ClassicModifierRecipe recipe) {
        var result = base.copy();
        var detachment = FluxUpgrade.detachBattery(level,rules,result);
        if (detachment.status()!=Status.READY) return WorkshopOperation.blocked(detachment.status());
        boolean paid = UpgradePayments.hasClassicLevel(base,"flux");
        if (paid) UpgradePayments.changeClassicLevels(result,"flux",-1);
        return complete(level,rules,tool,base,result,paid ? 1 : 0,recipe.byproduct()).withByproduct(detachment.cell());
    }

    private static WorkshopOperation removeExtra(ServerLevel level,MaterialTraits rules,ToolDefinition tool,ItemStack base,
                                                 String selected,@Nullable ClassicExtras.Upgrade extra,ClassicModifierRecipe recipe) {
        boolean paid = UpgradePayments.hasClassicLevel(base,selected);
        boolean grant = extra != null && extra.slotFlag != 0;
        if (grant && !paid) return WorkshopOperation.blocked(Status.MODIFIER_REMOVE_NO_RECEIPT);
        var result = base.copy();
        if (extra == null) result.remove(EquipmentContent.DIAMOND_UPGRADE.get());
        else ClassicExtras.get(base).remove(extra).write(result);
        if (extra == ClassicExtras.Upgrade.SILKY) ClassicExtras.applySilkyAttack(result,ClassicModifiers.get(result).meleeBonus(result));
        if ((extra == null || extra == ClassicExtras.Upgrade.EMERALD)
                && (!ClassicExtras.restoreDurability(base,result) || !restoreHarvest(level,tool,result)))
            return WorkshopOperation.blocked(Status.MODEL);
        if (paid) UpgradePayments.changeClassicLevels(result,selected,-1);
        return complete(level,rules,tool,base,result,paid ? (grant ? -1 : 1) : 0,recipe.byproduct());
    }

    private static boolean restoreHarvest(ServerLevel level,ToolDefinition tool,ItemStack stack) {
        var kind = tool.kind();
        if (kind.isRanged() || kind.isPlateArmor() || kind.isShield()) return true;
        return HarvestFortification.refreshMining(level, tool, stack);
    }

    private static WorkshopOperation complete(ServerLevel level,MaterialTraits rules,ToolDefinition tool,ItemStack base,
                                              ItemStack result,int refund,ItemStack byproduct) {
        if (breaksPrerequisites(rules,tool,base,result)) return WorkshopOperation.blocked(Status.MODIFIER_REMOVE_REQUIRED);
        int before = ClassicModifiers.remainingSlots(base,tool.initialModifierSlots());
        long after = (long)before+refund;
        if (after<0 || after>Integer.MAX_VALUE) return WorkshopOperation.blocked(Status.MODIFIER_SLOTS);
        if (ClassicModifiers.remainingSlots(result,tool.initialModifierSlots())!=(int)after)
            ClassicModifiers.get(result).withRemainingSlots((int)after).write(result);
        EquipmentTraitStats.refresh(level,result);
        ClassicWearTraits.refresh(level,result);
        return new WorkshopOperation(result,ItemStack.EMPTY,Status.READY).withByproduct(byproduct);
    }

    private static void clearDonor(ItemStack stack,ResourceLocation removed) {
        var embossing = stack.get(EquipmentContent.EMBOSSING.get());
        if (embossing != null && embossing.operation().equals(removed)) stack.remove(EquipmentContent.EMBOSSING.get());
        var fortification = stack.get(EquipmentContent.HARVEST_FORTIFICATION.get());
        if (fortification != null && fortification.upgrade().equals(removed)) stack.remove(EquipmentContent.HARVEST_FORTIFICATION.get());
    }

    private static boolean breaksPrerequisites(MaterialTraits rules,ToolDefinition tool,ItemStack before,ItemStack after) {
        for (var id : TraitUpgrades.installed(after).keySet()) {
            var upgrade = rules.upgrades().get(id);
            if (upgrade != null && TraitUpgrades.requirementsMet(rules,before,upgrade)
                    && !TraitUpgrades.requirementsMet(rules,after,upgrade)) return true;
        }
        var config = tool.classicModifiers().orElse(null);
        return config != null && config.rules().keySet().stream().anyMatch(id ->
                ClassicModifiers.Configuration.level(after,id)>0 && !config.lacksPrerequisite(rules,before,id)
                        && config.lacksPrerequisite(rules,after,id));
    }
}
