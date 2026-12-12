package dev.forgebound.equipment;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

final class PatternChestMenu extends WorkshopInventoryMenu {
    private final WorkshopStorage storage;
    private final WorkshopLinks links;

    PatternChestMenu(int id, Inventory inventory) { this(id, inventory, null); }

    PatternChestMenu(int id, Inventory inventory, WorkshopStorage storage) {
        super(WorkshopStations.PATTERN_MENU.get(), id);
        this.storage = storage;
        links = new WorkshopLinks(inventory.player, storage == null ? ContainerLevelAccess.NULL
                : ContainerLevelAccess.create(inventory.player.level(), storage.getBlockPos()));
        addDataSlot(links.mask());
        var owned = storage == null ? new SimpleContainer(WorkshopStations.PATTERN_SLOTS) : storage;
        for (int i = 0; i < WorkshopStations.PATTERN_SLOTS; i++) {
            addSlot(new Slot(owned, i, 8 + i % 10 * 18, 18 + i / 10 * 18) {
                @Override public boolean mayPlace(ItemStack stack) { return WorkshopStations.isPattern(stack); }
            });
        }
        addPlayerSlots(inventory, 17, 86, 144);
    }

    WorkshopLinks links() { return links; }

    @Override public boolean stillValid(Player player) { return storage == null || storage.stillValid(player); }

    @Override public boolean clickMenuButton(Player player, int id) {
        return stillValid(player) && WorkshopLinks.isNavigation(id) && links.open(player, id);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        int boundary = WorkshopStations.PATTERN_SLOTS;
        return shiftStack(player, index, stack -> index < boundary
                ? moveItemStackTo(stack, boundary, slots.size(), true)
                : WorkshopStations.isPattern(stack) && moveItemStackTo(stack, 0, boundary, false));
    }
}
