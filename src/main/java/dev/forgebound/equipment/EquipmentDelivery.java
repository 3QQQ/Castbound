package dev.forgebound.equipment;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.UUID;

/** Returns equipment only after the inventory or the world has accepted it. */
public final class EquipmentDelivery {
    private EquipmentDelivery() {}

    static boolean restoreSlot(ServerPlayer owner, ItemStack stack, int slot) {
        var inventory = owner.getInventory();
        if (stack.isEmpty() || !(slot >= 0 && slot < Inventory.INVENTORY_SIZE || slot == Inventory.SLOT_OFFHAND)
                || !inventory.getItem(slot).isEmpty()) return false;
        inventory.setItem(slot, stack);
        inventory.setChanged();
        return true;
    }

    static void fillInventory(ServerPlayer owner, ItemStack remainder) {
        var inventory = owner.getInventory();
        if (!owner.hasInfiniteMaterials()) {
            inventory.add(remainder);
            return;
        }

        // In Creative, Inventory#add may discard anything that does not fit.
        while (!remainder.isEmpty()) {
            int slot = inventory.getSlotWithRemainingSpace(remainder);
            if (slot < 0) slot = inventory.getFreeSlot();
            if (slot < 0) return;
            int before = inventory.getItem(slot).getCount();
            int offered = Math.min(remainder.getCount(), inventory.getMaxStackSize(remainder) - before);
            if (offered <= 0) return;
            inventory.add(slot, remainder.copyWithCount(offered));
            var accepted = inventory.getItem(slot);
            int added = accepted.getCount() - before;
            if (added <= 0 || !ItemStack.isSameItemSameComponents(accepted,remainder)) return;
            remainder.shrink(Math.min(offered, added));
        }
    }

    static boolean drop(ServerLevel level, Vec3 position, ItemStack stack, @Nullable UUID owner) {
        if (stack.isEmpty()) return false;
        var drop = new ItemEntity(level, position.x, position.y, position.z, stack.copy());
        drop.setDefaultPickUpDelay();
        if (owner != null) drop.setTarget(owner);
        return level.addFreshEntity(drop);
    }

    /** Return ordinary workshop goods, keeping a receipt if delivery is declined. */
    static void returnOrDefer(Player owner, ItemStack stack) {
        if (stack.isEmpty() || !(owner instanceof ServerPlayer player)) return;
        if (player.isAlive() && !player.hasDisconnected()) {
            fillInventory(player,stack);
            if (stack.isEmpty() || tossRecovery(player,stack)) return;
        }
        Soulbound.deferRecovery(player,stack);
    }

    static void returnCursor(AbstractContainerMenu menu, Player owner) {
        if (!(owner instanceof ServerPlayer)) return;
        var cursor = menu.getCarried();
        menu.setCarried(ItemStack.EMPTY);
        returnOrDefer(owner,cursor);
    }

    static void returnContents(ServerPlayer owner, Container container) {
        for (int slot = 0; slot < container.getContainerSize(); slot++)
            returnOrDefer(owner,container.removeItemNoUpdate(slot));
    }

    static boolean tossRecovery(ServerPlayer player, ItemStack stack) {
        if (player.captureDrops() != null) return false;
        player.captureDrops(new ArrayList<>(1));
        ItemEntity drop;
        try {
            drop = player.drop(stack.copy(), false, false);
        } finally {
            player.captureDrops(null);
        }
        if (drop == null) return false;

        var toss = new ItemTossEvent(drop, player);
        if (NeoForge.EVENT_BUS.post(toss).isCanceled()) return false;
        return player.serverLevel().addFreshEntity(toss.getEntity());
    }

    /** Preserve a grounded equipment payload if the expiry drop was refused. */
    public static boolean releaseExpiringArrow(AbstractArrow arrow) {
        return !(arrow instanceof ModularProjectile carried) || carried.releaseExpiredEquipment();
    }
}
