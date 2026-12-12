package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

final class MaterialSlots {
    static final int MAX = 32;
    private static final ResourceLocation LEGACY_PAPER = EquipmentContent.id("paper");
    private record Grant(ResourceLocation trait,int slots,int partsPerSlot,int fullSetSlots) {
        double valuePerPart() { return (double)slots / partsPerSlot; }
    }
    private static final Comparator<Grant> GRANT_ORDER = Comparator.comparingDouble(Grant::valuePerPart)
            .thenComparingInt(Grant::slots).thenComparing(Grant::trait);

    private MaterialSlots() {}

    static int accounted(ItemStack stack) {
        var saved = stack.get(EquipmentContent.MATERIAL_SLOTS.get());
        if (saved != null) return saved;
        if (!(stack.getItem() instanceof ModularToolItem)) return 0;
        var fitted = InstalledParts.read(stack);
        if (fitted == null) return 0;
        // Older stacks already included paper in their saved free slots before the material ledger was written.
        return fitted.slots().stream().mapToInt(slot -> legacyPaperSlots(fitted.kind(), slot.index(), slot.part())).sum();
    }

    static boolean update(MaterialTraits rules,ItemStack stack,ToolKind kind,List<ToolPart> parts) {
        return account(stack, count(rules, kind, parts));
    }

    static boolean refresh(MaterialTraits rules,ItemStack stack) {
        var kind = EquipmentContent.gearKind(stack);
        var parts = ToolAssembly.installedParts(stack);
        if (kind == null || parts.isEmpty()) return false;
        int expected = count(rules, kind, parts);
        boolean needsLedger = expected > 0 && !stack.has(EquipmentContent.MATERIAL_SLOTS.get());
        return (expected != accounted(stack) || needsLedger) && account(stack,expected);
    }

    private static int count(MaterialTraits rules, ToolKind kind, List<ToolPart> parts) {
        int slots = 0;
        if (rules == null) {
            if (!kind.isPlateArmor()) {
                for (int index = 0; index < parts.size(); index++) slots += legacyPaperSlots(kind, index, parts.get(index));
            }
            return slots;
        }
        var grants = new HashMap<Grant,Integer>();
        var setGrants = new HashMap<Grant,Integer>();
        var bodyMaterials = new HashSet<ResourceLocation>();
        int bodyParts = 0;
        for (int index=0; index<parts.size(); index++) {
            var fitted = parts.get(index);
            var part = new ForgeboundApi.Part(fitted.id(),fitted.role().getSerializedName(),fitted.material(),fitted.model());
            boolean primaryHead = index == 0 && fitted.role() == ToolPartDefinition.Role.HEAD;
            boolean body = MaterialTraits.countsForFullSet(part.role());
            if (body) {
                bodyParts++;
                bodyMaterials.add(part.material());
            }
            var best = rules.partTraits(part,index).keySet().stream()
                    .flatMap(id -> rules.action(id).filter(action -> action.kind() == TraitAction.Kind.PART_SLOTS
                                    && EquipmentActions.supportsAction(kind, action))
                            .map(action -> grant(id,action,parts.size(),primaryHead)).stream())
                    .max(GRANT_ORDER).orElse(null);
            if (best == null) continue;
            grants.merge(best,1,Integer::sum);
            if (body && best.fullSetSlots() > 0) setGrants.merge(best,1,Integer::sum);
        }
        for (var entry : grants.entrySet()) {
            var grant = entry.getKey();
            boolean fullSet = grant.fullSetSlots() > 0 && bodyMaterials.size() == 1 && setGrants.getOrDefault(grant,0) == bodyParts;
            slots += fullSet ? grant.fullSetSlots() : Math.ceilDiv(entry.getValue(),grant.partsPerSlot()) * grant.slots();
        }
        return Math.min(MAX,slots);
    }

    private static int legacyPaperSlots(ToolKind kind, int index, ToolPart part) {
        if (part == null || !LEGACY_PAPER.equals(part.material())) return 0;
        return kind.roles().size() == 2 && index == 0 ? 2 : 1;
    }

    private static Grant grant(ResourceLocation id,TraitAction action,int fittedParts,boolean primaryHead) {
        var maintenance = action.equipped().maintenance();
        int bonus = primaryHead && fittedParts == 2 ? maintenance.twoPartHeadBonus() : 0;
        return new Grant(id,(int)action.amount()+bonus,maintenance.partsPerSlot(fittedParts),maintenance.fullSetSlots().orElse(0));
    }

    private static boolean account(ItemStack stack,int expected) {
        int delta = expected-accounted(stack);
        var classic = stack.get(EquipmentContent.CLASSIC_MODIFIERS.get());
        if (delta != 0 && classic != null) {
            int remaining = ClassicModifiers.addSlots(classic.remainingSlots(),delta);
            if (remaining < 0) return false;
            classic.withRemainingSlots(remaining).write(stack);
        }
        var component = EquipmentContent.MATERIAL_SLOTS.get();
        // Record a legacy slot before its material can change, even if the new total is the same.
        if (delta != 0 || (expected > 0 && !stack.has(component))) stack.set(component,expected);
        return true;
    }
}
