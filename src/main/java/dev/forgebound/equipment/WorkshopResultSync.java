package dev.forgebound.equipment;

import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/** Associates each published workshop result with the menu's native inventory state. */
final class WorkshopResultSync {
    private final int slot;
    private boolean pending;

    WorkshopResultSync(int slot) { this.slot = slot; }

    void changed() { pending = true; }

    boolean isCurrent(AbstractContainerMenu menu, int state) { return !pending && state == menu.getStateId(); }

    int beforeBroadcast(AbstractContainerMenu menu) {
        // Resend the result when settlement changed but the item still looks the same.
        if (pending) {
            if (menu.getSlot(slot).hasItem()) menu.setRemoteSlot(slot, ItemStack.EMPTY);
            else published();
        }
        return menu.getStateId();
    }

    void afterBroadcast(AbstractContainerMenu menu, int before) {
        // Vanilla can suppress outgoing slot updates while handling an inventory click.
        if (menu.getStateId() != before) published();
    }

    void published() { pending = false; }
}
