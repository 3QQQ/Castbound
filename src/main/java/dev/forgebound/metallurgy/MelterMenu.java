package dev.forgebound.metallurgy;

import dev.forgebound.equipment.WorkshopInventoryMenu;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

import java.util.function.IntSupplier;

public final class MelterMenu extends WorkshopInventoryMenu implements FoundryInputMenu {
    private final Player player;
    private final MelterBlockEntity server;
    private final DataSlot[] states = new DataSlot[MelterBlockEntity.SLOTS];
    private final DataSlot fluid, amount, lava;
    private boolean fuelReady;

    MelterMenu(int id, Inventory inv) {
        this(id, inv, null);
    }

    MelterMenu(int id, Inventory inv, MelterBlockEntity melter) {
        super(MetallurgyContent.MELTER_MENU.get(), id);
        player = inv.player;
        server = melter;
        fuelReady = melter!=null && melter.hasFuel();
        var inputs = melter == null ? new ItemStackHandler(MelterBlockEntity.SLOTS) {
            @Override public int getSlotLimit(int slot) { return 1; }
        } : melter.inventory;
        for (int i = 0; i < MelterBlockEntity.SLOTS; i++) {
            addSlot(new SlotItemHandler(inputs, i, 22, 16 + i * 18) {
                @Override public boolean mayPlace(ItemStack stack) { return stillValid(player) && super.mayPlace(stack); }
                @Override public boolean mayPickup(Player actor) { return stillValid(actor) && super.mayPickup(actor); }
            });
            int index = i;
            states[i] = track(melter,() -> melter.status(index,fuelReady).pack());
        }
        fluid = track(melter, () -> BuiltInRegistries.FLUID.getId(melter.tank.getFluid().getFluid()));
        amount = track(melter, () -> melter.tank.getFluidAmount());
        lava = track(melter, melter == null ? () -> 0 : melter::lavaStored);
        addPlayerSlots(inv, 8, 84, 142);
    }

    private DataSlot track(MelterBlockEntity melter, IntSupplier serverValue) {
        return addDataSlot(melter == null ? DataSlot.standalone() : new DataSlot() {
            @Override public int get() { return serverValue.getAsInt(); }
            @Override public void set(int value) {}
        });
    }

    Fluid fluid() { return BuiltInRegistries.FLUID.byId(fluid.get()); }
    int amount() { return amount.get(); }
    int lava() { return lava.get(); }
    FoundrySlotStatus status(int slot) { return FoundrySlotStatus.unpack(states[slot].get()); }

    @Override public FoundrySlotStatus inputStatus(Slot slot) {
        return slot.index>=0 && slot.index<states.length && slots.get(slot.index)==slot ? status(slot.index) : FoundrySlotStatus.EMPTY;
    }

    @Override public void broadcastChanges() {
        if (server != null && stillValid(player)) fuelReady = server.hasFuel();
        super.broadcastChanges();
    }

    public static net.minecraft.world.inventory.MenuType<MelterMenu> registeredType() { return MetallurgyContent.MELTER_MENU.get(); }
    public java.util.List<Slot> meltingSlots() {
        return stillValid(player) ? slots.subList(0, MelterBlockEntity.SLOTS) : java.util.List.of();
    }
    public java.util.List<Slot> recipeSupplySlots() {
        return stillValid(player) ? slots.subList(MelterBlockEntity.SLOTS, slots.size()) : java.util.List.of();
    }

    @Override
    public boolean stillValid(Player actor) {
        return actor == player && canUseOwner(actor, server, 4);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        int count = MelterBlockEntity.SLOTS;
        return shiftStack(player, index, stack -> index < count ? moveItemStackTo(stack, count, slots.size(), true)
                : moveItemStackTo(stack, 0, count, false));
    }
}
