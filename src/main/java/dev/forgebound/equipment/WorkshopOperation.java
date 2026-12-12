package dev.forgebound.equipment;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SolidBucketItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

record WorkshopOperation(ItemStack output,ItemStack returned,Status status,int restoredWear,List<ItemStack> byproducts,
                         Optional<Component> description,List<Integer> payments) {
    WorkshopOperation(ItemStack output, ItemStack returned, Status status) {
        this(output, returned, status, 0);
    }

    WorkshopOperation(ItemStack output,ItemStack returned,Status status,int restoredWear) {
        this(output,returned,status,restoredWear,List.of(),Optional.empty(),List.of());
    }
    enum Status { INPUT, MISMATCH, INVALID_TOOL, LOCKED, MODEL, TOO_WORN, READY, MODE,
        BINDING_REQUIRED, LEGACY_BINDING, CLEAR_BINDING, REPAIR_MATERIAL, UNDAMAGED, EXCESS_REPAIR, REPAIR_FIRST,
        FORGE_REQUIRED, FOUR_PARTS_REQUIRED, SINGLE_REPLACEMENT, DIAMOND_UNAVAILABLE, DIAMOND_ALREADY_APPLIED,
        MIXED_MODIFIER_INPUTS, MODIFIER_UNAVAILABLE, MODIFIER_SLOTS, MODIFIER_TIER_FULL, WRITABLE_IN_USE,
        MODIFIER_CONFLICT, MODIFIER_PREREQUISITE, MODIFIER_COMPLETE, FLUX_BATTERY, FLUX_CAPACITY,
        MODIFIER_REMOVE_SELECT, MODIFIER_REMOVE_REQUIRED, MODIFIER_REMOVE_NO_RECEIPT, FLUX_SOURCE_UNKNOWN, FLUX_CHARGE_RETURN,
        MODIFIER_RECIPE_PRIORITY, MODIFIER_FOCUSED_SLOT, MODIFIER_INPUTS_MISSING, MODIFIER_DONOR, AMMO_RESTOCK_FULL;

        private static final Status[] VALUES = values();

        static Status byId(int id) { return id >= 0 && id < VALUES.length ? VALUES[id] : INPUT; }

        boolean blocked() { return this != INPUT && this != READY; }

        Component warning() {
            return Component.translatable("container.forgebound.status." + name().toLowerCase(Locale.ROOT))
                    .withStyle(ChatFormatting.RED);
        }
    }

    static WorkshopOperation blocked(Status status) {
        return new WorkshopOperation(ItemStack.EMPTY, ItemStack.EMPTY, status);
    }

    static WorkshopOperation blocked(Status status,Component detail) {
        return new WorkshopOperation(ItemStack.EMPTY,ItemStack.EMPTY,status,0,List.of(),
                Optional.of(detail.copy().withStyle(ChatFormatting.YELLOW)),List.of());
    }

    static Component progressLimit(int available,int supplied) {
        return Component.translatable("container.forgebound.preview.modifier_progress_limit",available,supplied)
                .withStyle(ChatFormatting.YELLOW);
    }

    boolean ready() { return status == Status.READY; }

    boolean sameSettlement(WorkshopOperation other) {
        return other != null && status == other.status && restoredWear == other.restoredWear
                && ItemStack.matches(output, other.output) && ItemStack.matches(returned, other.returned)
                && ItemStack.listMatches(byproducts, other.byproducts) && payments.equals(other.payments)
                && servicePreview().equals(other.servicePreview());
    }

    Optional<Component> servicePreview() {
        if (description.isPresent() || !ready() || restoredWear <= 0) return description;
        var kind = EquipmentContent.gearKind(output);
        return Optional.of(Component.translatable(kind != null && kind.hasReserve()
                ? "container.forgebound.preview.restocked" : "container.forgebound.preview.repaired",restoredWear));
    }

    WorkshopOperation describedAs(Component detail) {
        return ready() ? new WorkshopOperation(output,returned,status,restoredWear,byproducts,Optional.of(detail),payments) : this;
    }

    WorkshopOperation withPaymentSummary(int occupiedSlots) {
        if (!ready()) return this;
        int count = payments.isEmpty() ? occupiedSlots : payments.stream().mapToInt(Integer::intValue).sum();
        if (count <= 0) return this;
        return servicePreview().map(detail->describedAs(detail.copy().append(" · ")
                .append(Component.translatable("container.forgebound.preview.repair_used",count)))).orElse(this);
    }

    WorkshopOperation withSlotSummary(ServerLevel level,ItemStack before) {
        if (!ready() || description.isEmpty()) return this;
        var changes = new ArrayList<Component>();
        int oldCommon = EquipmentStats.availableSlots(level,before);
        int newCommon = EquipmentStats.availableSlots(level,output);
        if (oldCommon >= 0 && newCommon >= 0 && oldCommon != newCommon) {
            changes.add(Component.translatable("container.forgebound.preview.common_slots",signed(newCommon-oldCommon)));
        }
        var beforeUsage = FocusedUpgradeSlots.usage(before);
        var afterUsage = FocusedUpgradeSlots.usage(output);
        for (var kind : TraitUpgradeDefinition.SlotKind.values()) {
            var old = beforeUsage.getOrDefault(kind,FocusedUpgradeSlots.Usage.EMPTY);
            var current = afterUsage.getOrDefault(kind,FocusedUpgradeSlots.Usage.EMPTY);
            int capacity = current.total()-old.total();
            if (capacity != 0) changes.add(Component.translatable("container.forgebound.preview.focused_capacity",kind.displayName(),signed(capacity)));
            int occupied = current.occupied()-old.occupied();
            if (occupied != 0) {
                var key = occupied > 0 ? "container.forgebound.preview.focused_used" : "container.forgebound.preview.focused_released";
                changes.add(Component.translatable(key,kind.displayName(),Math.abs(occupied)));
            }
        }
        if (changes.isEmpty()) return this;
        return describedAs(description.orElseThrow().copy().append(" · ").append(ComponentUtils.formatList(changes,Component.literal(" · "))));
    }

    private static String signed(int change) {
        return change > 0 ? "+" + change : Integer.toString(change);
    }

    WorkshopOperation withByproduct(ItemStack stack) {
        if (!ready() || stack.isEmpty()) return this;
        var results = new ArrayList<>(byproducts);
        results.add(stack.copy());
        return new WorkshopOperation(output,returned,status,restoredWear,List.copyOf(results),description,payments);
    }

    WorkshopOperation withPayments(List<Integer> counts) {
        return ready() ? new WorkshopOperation(output,returned,status,restoredWear,byproducts,description,List.copyOf(counts)) : this;
    }

    void spendPayment(Container container,int slot,int payment,ServerPlayer player) {
        int count = payments.isEmpty() ? 1 : payments.get(payment);
        for (int unit=0; unit<count; unit++) spendIngredient(container,slot,player);
    }

    static void spendIngredient(Container container,int slot,ServerPlayer player) {
        var paid = container.removeItem(slot,1);
        if (paid.isEmpty()) return;
        var remainder = paid.getCraftingRemainingItem();
        if (remainder.isEmpty() && paid.getItem() instanceof SolidBucketItem) remainder = Items.BUCKET.getDefaultInstance();
        if (remainder.isEmpty()) return;
        if (container.getItem(slot).isEmpty()) container.setItem(slot,remainder);
        else player.getInventory().placeItemBackInInventory(remainder);
    }

    void finish(ServerPlayer player) {
        if (restoredWear > 0) dev.forgebound.api.v1.CoreApi.repaired(player, output, restoredWear);
        for (var byproduct : byproducts) player.getInventory().placeItemBackInInventory(byproduct.copy());
    }
}
