package dev.forgebound.equipment;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.List;
import java.util.function.Function;
import java.util.stream.IntStream;

/** Uses the vanilla chest screen, with the live carrier kept out of its own storage. */
final class GearStorageMenu extends WorkshopInventoryMenu {
    private static final List<MenuType<?>> TYPES = List.of(MenuType.GENERIC_9x1,MenuType.GENERIC_9x2,
            MenuType.GENERIC_9x3,MenuType.GENERIC_9x4,MenuType.GENERIC_9x5,MenuType.GENERIC_9x6);
    private final Player owner;
    private final ItemStack carrier;
    private final Function<Player,ItemStack> anchor;
    private final GearStorage.Limits openedLimits;
    private final int boundary;
    private ItemContainerContents committed;

    GearStorageMenu(int id, Inventory inventory, Function<Player,ItemStack> anchor, ItemStack carrier, List<GearStorage.Cell> cells) {
        super(TYPES.get(Math.ceilDiv(cells.size(),9)-1),id);
        this.owner = inventory.player;
        this.anchor = anchor;
        this.carrier = carrier;
        openedLimits = GearStorage.limits(carrier);
        committed = GearStorage.contents(carrier);
        int rows = Math.ceilDiv(cells.size(),9);
        boundary = rows * 9;
        var storage = new SimpleContainer(boundary);
        for (int index = 0; index < cells.size(); index++) storage.setItem(index,GearStorage.get(carrier,cells.get(index).address()));
        for (int slot = 0; slot < boundary; slot++) {
            var cell = slot < cells.size() ? cells.get(slot) : null;
            addSlot(new Slot(storage,slot,8 + slot%9*18,18 + slot/9*18) {
                @Override public boolean mayPlace(ItemStack stack) {
                    return stillValid(owner) && cell != null && cell.accepts(stack)
                            && (cell.section() != GearStorage.Section.SLIME
                                || owner.level() instanceof net.minecraft.server.level.ServerLevel server && SlimeShots.accepts(server,stack));
                }
                @Override public int getMaxStackSize(ItemStack stack) {
                    return mayPlace(stack) ? cell.maxStack(stack) : getItem().getCount();
                }
            });
        }
        addPlayerSlots(inventory,8,rows * 18 + 31,rows * 18 + 89);
        storage.addListener(changed -> {
            if (!stillValid(owner)) return;
            GearStorage.store(carrier,cells,IntStream.range(0,cells.size()).mapToObj(changed::getItem).toList());
            committed = GearStorage.contents(carrier);
            inventory.setChanged();
        });
    }

    @Override public boolean stillValid(Player player) {
        return player == owner && player.isAlive() && !player.isSpectator() && !carrier.isEmpty()
                && anchor.apply(player) == carrier && openedLimits.equals(GearStorage.limits(carrier))
                && committed.equals(GearStorage.contents(carrier));
    }

    @Override public void clicked(int index,int button,ClickType type,Player player) {
        if (!stillValid(player) || locks(index)) return;
        if (type == ClickType.SWAP && (button == 40 || Inventory.isHotbarSlot(button))
                && player.getInventory().getItem(button) == carrier) return;
        super.clicked(index,button,type,player);
    }

    @Override public boolean canTakeItemForPickAll(ItemStack stack,Slot slot) {
        return slot.getItem() != carrier && super.canTakeItemForPickAll(stack,slot);
    }

    @Override public ItemStack quickMoveStack(Player player,int index) {
        if (locks(index)) return ItemStack.EMPTY;
        return shiftStack(player,index,stack -> index < boundary
                ? moveItemStackTo(stack,boundary,slots.size(),true)
                : moveItemStackTo(stack,0,boundary,false));
    }

    private boolean locks(int index) {
        return index >= boundary && index < slots.size() && getSlot(index).getItem() == carrier;
    }
}
