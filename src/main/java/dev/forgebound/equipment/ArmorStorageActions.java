package dev.forgebound.equipment;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;

/** Actions on worn storage use the same sections as the storage menu. */
final class ArmorStorageActions {
    private ArmorStorageActions() {}

    static boolean handle(ServerPlayer player,GearStorage.Action action) {
        if (!GearStorage.canInteract(player)) return false;
        boolean chest = action == GearStorage.Action.OPEN_CHEST || action == GearStorage.Action.THROW_SLEEVE;
        var slot = chest ? EquipmentSlot.CHEST : EquipmentSlot.LEGS;
        var armor = player.getItemBySlot(slot);
        var expected = chest ? ToolKind.PLATE_CHESTPLATE : ToolKind.PLATE_LEGGINGS;
        if (EquipmentContent.gearKind(armor) != expected) return false;
        EquipmentTraitStats.refresh(player.serverLevel(),armor);
        return switch (action) {
            case OPEN_CHEST, OPEN_LEGS -> GearStorage.open(player,owner -> owner.getItemBySlot(slot));
            case SWAP_BELT -> belt(player,armor);
            case SWAP_STRAP -> strap(player,armor);
            case THROW_SLEEVE -> sleeve(player,armor);
            default -> false;
        };
    }

    private static boolean belt(ServerPlayer player,ItemStack leggings) {
        var section = GearStorage.Section.BELT;
        int capacity = GearStorage.limits(leggings).belt();
        if (capacity == 0) return false;
        var inventory = player.getInventory();
        var changed = new ArrayList<GearStorage.Cell>();
        var stored = new ArrayList<ItemStack>();
        var outgoing = new ArrayList<ItemStack>();
        for (int slot = 0; slot < capacity; slot++) {
            var cell = new GearStorage.Cell(section,slot,true);
            var held = inventory.getItem(slot);
            if (!held.isEmpty() && !cell.accepts(held)) continue;
            var carried = GearStorage.get(leggings,cell.address());
            if (held.isEmpty() && carried.isEmpty()) continue;
            changed.add(cell);
            stored.add(held);
            outgoing.add(carried);
        }
        if (changed.isEmpty()) return true;
        player.stopUsingItem();
        GearStorage.store(leggings,changed,stored);
        for (int index = 0; index < changed.size(); index++) inventory.setItem(changed.get(index).index(),outgoing.get(index));
        changed(player);
        return true;
    }

    private static boolean strap(ServerPlayer player,ItemStack leggings) {
        var section = GearStorage.Section.STRAP;
        int capacity = GearStorage.limits(leggings).strap();
        if (capacity == 0) return false;
        var offhand = player.getOffhandItem();
        if (!offhand.isEmpty() && !new GearStorage.Cell(section,0,true).accepts(offhand)) return false;
        var slots = new ArrayList<GearStorage.Cell>(capacity);
        var stored = new ArrayList<ItemStack>(capacity);
        for (int index = 0; index < capacity; index++) {
            slots.add(new GearStorage.Cell(section,index,true));
            stored.add(index == capacity - 1 ? offhand : GearStorage.get(leggings,section.start + index + 1));
        }
        var replacement = GearStorage.get(leggings,section.start);
        if (replacement.isEmpty() && stored.stream().allMatch(ItemStack::isEmpty)) return true;
        player.stopUsingItem();
        GearStorage.store(leggings,slots,stored);
        player.setItemInHand(InteractionHand.OFF_HAND,replacement);
        changed(player);
        return true;
    }

    private static boolean sleeve(ServerPlayer player,ItemStack chestplate) {
        if (!player.getMainHandItem().isEmpty() || player.isUsingItem()) return false;
        var section = GearStorage.Section.SLEEVES;
        int capacity = GearStorage.limits(chestplate).sleeves();
        for (int index = 0; index < capacity; index++) {
            var cell = new GearStorage.Cell(section,index,true);
            var stock = GearStorage.get(chestplate,cell.address());
            if (!stock.isEmpty() && cell.accepts(stock) && !player.getCooldowns().isOnCooldown(stock.getItem()))
                return useStored(player,chestplate,cell,stock);
        }
        return false;
    }

    private static boolean useStored(ServerPlayer player,ItemStack carrier,GearStorage.Cell cell,ItemStack stock) {
        if (!GearStorage.replace(carrier,cell.address(),stock,ItemStack.EMPTY)) return false;
        var inHand = stock.copy();
        var remaining = inHand;
        player.setItemInHand(InteractionHand.MAIN_HAND,inHand);
        try {
            var result = inHand.use(player.serverLevel(),player,InteractionHand.MAIN_HAND);
            remaining = result.getObject();
            return result.getResult().consumesAction();
        } finally {
            if (player.isUsingItem()) player.stopUsingItem();
            var held = player.getMainHandItem();
            if (held == inHand || held == remaining) player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            if (!player.isAlive() || player.getItemBySlot(EquipmentSlot.CHEST) != carrier
                    || !GearStorage.replace(carrier,cell.address(),ItemStack.EMPTY,remaining)) {
                EquipmentDelivery.returnOrDefer(player,remaining);
            }
            player.getInventory().setChanged();
        }
    }

    private static void changed(ServerPlayer player) {
        player.getInventory().setChanged();
        player.serverLevel().playSound(null,player.blockPosition(),SoundEvents.ARMOR_EQUIP_GENERIC.value(),SoundSource.PLAYERS,1F,1F);
    }
}
