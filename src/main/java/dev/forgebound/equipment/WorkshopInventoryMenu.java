package dev.forgebound.equipment;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Shared player inventory slots and checked Shift transfers for workshop menus. */
public abstract class WorkshopInventoryMenu extends AbstractContainerMenu {
    protected WorkshopInventoryMenu(MenuType<?> type, int id) { super(type, id); }

    protected static boolean canUseOwner(Player player, @Nullable BlockEntity owner, float extraReach) {
        return owner == null || !owner.isRemoved() && owner.getLevel() == player.level()
                && player.level().hasChunkAt(owner.getBlockPos()) && Container.stillValidBlockEntity(owner, player, extraReach);
    }

    protected final void addPlayerSlots(Inventory inventory, int x, int gridY, int hotbarY) {
        addPlayerSlots(inventory,x,gridY,hotbarY,null);
    }

    protected final void addPlayerSlots(Inventory inventory,int x,int gridY,int hotbarY,@Nullable Predicate<ItemStack> mayTake) {
        for (int index = 0; index < 27; index++) {
            addSlot(playerSlot(inventory,index+9,x+index%9*18,gridY+index/9*18,mayTake));
        }
        for (int index = 0; index < 9; index++) {
            addSlot(playerSlot(inventory,index,x+index*18,hotbarY,mayTake));
        }
    }

    private static Slot playerSlot(Inventory inventory,int index,int x,int y,@Nullable Predicate<ItemStack> mayTake) {
        if (mayTake == null) return new Slot(inventory,index,x,y);
        return new Slot(inventory,index,x,y) {
            @Override public boolean mayPickup(Player player) { return mayTake.test(getItem()) && super.mayPickup(player); }
        };
    }

    @Nullable
    final Slot transferSource(Player player, int index) {
        if (index < 0 || index >= slots.size() || !stillValid(player)) return null;
        var slot = getSlot(index);
        return slot.isActive() && slot.mayPickup(player) ? slot : null;
    }

    protected final ItemStack shiftStack(Player player, int index, Predicate<ItemStack> route) {
        var slot = transferSource(player, index);
        if (slot == null) return ItemStack.EMPTY;
        var stack = slot.getItem();
        if (stack.isEmpty()) return ItemStack.EMPTY;
        var before = stack.copy();
        if (!route.test(stack) || before.getCount() == stack.getCount()) return ItemStack.EMPTY;
        finishSlot(slot, stack);
        slot.onTake(player, stack);
        return before;
    }

    final ItemStack shiftPreparedOutput(Player player, int index, int from, int end) {
        var slot = transferSource(player, index);
        if (slot == null) return ItemStack.EMPTY;
        var shown = slot.getItem().copy();
        if (shown.isEmpty()) return ItemStack.EMPTY;
        var moving = shown.copy();
        if (!moveItemStackTo(moving, from, end, true)) return ItemStack.EMPTY;
        slot.onTake(player, slot.remove(shown.getCount() - moving.getCount()));
        return shown;
    }

    /** Keep staged stacks among the targets so the recipe viewer can use them as supplies. */
    static List<Slot> selectPaymentSlots(List<Slot> available, int count) {
        if (count < 1 || count > available.size()) return List.of();
        int occupied = (int)available.stream().filter(Slot::hasItem).count();
        if (occupied > count) return List.of();
        int empty = count - occupied;
        var selected = new ArrayList<Slot>(count);
        for (var slot : available) {
            if (slot.hasItem()) selected.add(slot);
            else if (empty > 0) {
                selected.add(slot);
                empty--;
            }
        }
        return List.copyOf(selected);
    }

    static void finishSlot(Slot slot, ItemStack stack) {
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
    }
}
