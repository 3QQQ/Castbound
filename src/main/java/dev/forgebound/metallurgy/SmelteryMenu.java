package dev.forgebound.metallurgy;

import dev.forgebound.equipment.WorkshopInventoryMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

import java.util.function.IntSupplier;

public final class SmelteryMenu extends WorkshopInventoryMenu implements FoundryInputMenu {
    static final int ROWS = 8;
    private static final int MAX_COLUMNS = 4;
    public static final int MAX_VISIBLE_INPUTS = ROWS*MAX_COLUMNS;
    private final SmelteryBlockEntity smeltery;
    private final Player player;
    private final boolean serverMenu;
    private final int columns;
    private final int window;
    private final DataSlot row = DataSlot.standalone();
    private final DataSlot available, active, maxRow, lava, formed;
    private final DataSlot[] states;
    private boolean fuelReady;

    SmelteryMenu(int id, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(id, inventory, data.readBlockPos(), data.readVarInt(), null);
    }

    SmelteryMenu(int id, Inventory inventory, BlockPos pos, int columns, SmelteryBlockEntity server) {
        super(MetallurgyContent.SMELTERY_MENU.get(), id);
        player = inventory.player;
        serverMenu = server != null;
        this.columns = Math.clamp(columns,3,MAX_COLUMNS);
        this.window = this.columns * ROWS;
        this.smeltery = server != null ? server : inventory.player.level().getBlockEntity(pos) instanceof SmelteryBlockEntity entity
                ? entity : null;
        fuelReady = server!=null && server.hasFuel();
        addDataSlot(row);
        available = track(server, this::serverVisible);
        active = track(server,() -> Math.clamp(server.activeSlots()-row.get()*this.columns,0,window));
        maxRow = track(server, this::serverMaxRow);
        lava = track(server, () -> server.lavaStored());
        formed = track(server, () -> server.activeSlots() > 0 ? 1 : 0);
        states = new DataSlot[window];
        var input = server != null ? new PagedInputs(server) : new ItemStackHandler(window) {
            @Override public int getSlotLimit(int slot) { return 1; }
        };
        for (int i = 0; i < window; i++) {
            int slot = i;
            states[i] = track(server,() -> server.status(row.get()*this.columns+slot,fuelReady).pack());
            addSlot(new SlotItemHandler(input, i, 2 + i % this.columns * 22, 8 + i / this.columns * 18) {
                @Override public boolean isActive() { return slot < available.get(); }
                @Override public boolean mayPlace(ItemStack stack) {
                    return stillValid(player) && slot < active.get() && super.mayPlace(stack);
                }
                @Override public boolean mayPickup(Player actor) { return stillValid(actor) && super.mayPickup(actor); }
            });
        }
        int playerX = 90 + (this.columns - 3) * 22;
        addPlayerSlots(inventory, playerX, 84, 142);
    }

    SmelteryBlockEntity smeltery() { return smeltery; }
    int columns() { return columns; }
    int window() { return window; }
    int visible() { return available.get(); }
    int row() { return row.get() & 0xFFFF; }
    int maxRow() { return maxRow.get() & 0xFFFF; }
    int lava() { return lava.get(); }
    FoundrySlotStatus status(int slot) { return FoundrySlotStatus.unpack(states[slot].get()); }
    boolean formed() { return formed.get() != 0; }

    public static net.minecraft.world.inventory.MenuType<SmelteryMenu> registeredType() { return MetallurgyContent.SMELTERY_MENU.get(); }
    public java.util.List<Slot> meltingSlots() {
        return stillValid(player) && formed() ? slots.subList(0, Math.min(visible(), active.get())) : java.util.List.of();
    }
    java.util.List<Slot> visibleInputs() { return slots.subList(0,visible()); }
    public java.util.List<Slot> recipeSupplySlots() {
        return stillValid(player) ? slots.subList(window, slots.size()) : java.util.List.of();
    }

    @Override public FoundrySlotStatus inputStatus(Slot slot) {
        return slot.index>=0 && slot.index<visible() && slots.get(slot.index)==slot ? status(slot.index) : FoundrySlotStatus.EMPTY;
    }

    private DataSlot track(SmelteryBlockEntity server, IntSupplier supplier) {
        return addDataSlot(server == null ? DataSlot.standalone() : new DataSlot() {
            @Override public int get() { return supplier.getAsInt(); }
            @Override public void set(int value) {}
        });
    }

    private int serverMaxRow() {
        return Math.max(0, (smeltery.accessibleSlots() + columns - 1) / columns - ROWS);
    }

    private int serverVisible() {
        return Math.clamp(smeltery.accessibleSlots() - row.get() * columns, 0, window);
    }

    @Override
    public void broadcastChanges() {
        if (serverMenu && stillValid(player)) {
            fuelReady=smeltery.hasFuel();
            if (row.get()>serverMaxRow()) row.set(serverMaxRow());
        }
        super.broadcastChanges();
    }

    @Override
    public boolean clickMenuButton(Player player, int button) {
        if (!serverMenu || !stillValid(player)) return false;
        if (button >= 0) {
            if (button > serverMaxRow()) return false;
            row.set(button);
            broadcastChanges();
            return true;
        }
        return smeltery.refreshStructure() && smeltery.tank.select(~button);
    }

    @Override public boolean stillValid(Player actor) {
        return actor == player && (!serverMenu || canUseOwner(actor, smeltery, 4));
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        return shiftStack(player, index, stack -> index < window ? moveItemStackTo(stack, window, slots.size(), true)
                : moveItemStackTo(stack, 0, Math.min(visible(), active.get()), false));
    }

    private final class PagedInputs implements IItemHandlerModifiable {
        private final SmelteryBlockEntity controller;

        PagedInputs(SmelteryBlockEntity controller) { this.controller = controller; }

        private int index(int slot) { return row.get() * columns + slot; }
        private boolean stored(int slot) { return index(slot) < controller.inventory.getSlots(); }
        @Override public int getSlots() { return window; }
        @Override public int getSlotLimit(int slot) { return 1; }
        @Override public ItemStack getStackInSlot(int slot) {
            return stored(slot) ? controller.inventory.getStackInSlot(index(slot)) : ItemStack.EMPTY;
        }
        @Override public void setStackInSlot(int slot, ItemStack stack) {
            if (stored(slot)) controller.inventory.setStackInSlot(index(slot), stack);
        }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return stored(slot) && controller.inventory.isItemValid(index(slot), stack);
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return stored(slot) ? controller.inventory.insertItem(index(slot), stack, simulate) : stack;
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return stored(slot) ? controller.inventory.extractItem(index(slot), amount, simulate) : ItemStack.EMPTY;
        }
    }
}
