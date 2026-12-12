package dev.forgebound.equipment;

import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.processing.ProcessReadout;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Access to existing input slots for workstations normally operated by hand. */
public final class ProcessLoadingMenu extends WorkshopInventoryMenu {
    public enum Kind {
        CASTING_TABLE(BrowserRecipe.Station.CASTING_TABLE,0),
        CASTING_BASIN(BrowserRecipe.Station.CASTING_BASIN,0),
        PRESS(BrowserRecipe.Station.PRESS,0,2);

        private final BrowserRecipe.Station station;
        private final int[] slots;

        Kind(BrowserRecipe.Station station,int... slots) {
            this.station = station;
            this.slots = slots;
        }
    }

    private final BlockEntity owner;
    private final Player player;
    private final Kind kind;
    private final DataSlot idle;
    private final ProcessReadout.Data readout;

    ProcessLoadingMenu(int id,Inventory player,RegistryFriendlyByteBuf buffer) {
        this(id,player,buffer.readEnum(Kind.class),null,new ItemStackHandler(3),() -> false,null);
    }

    private ProcessLoadingMenu(int id,Inventory playerInventory,Kind kind,BlockEntity owner,IItemHandlerModifiable inventory,
                               BooleanSupplier canLoad,Supplier<ProcessReadout> status) {
        super(registeredType(),id);
        this.kind = kind;
        this.owner = owner;
        player = playerInventory.player;
        idle = addDataSlot(owner == null ? DataSlot.standalone() : new DataSlot() {
            @Override public int get() { return canLoad.getAsBoolean() ? 1 : 0; }
            @Override public void set(int value) {}
        });
        readout=new ProcessReadout.Data(status);
        addDataSlots(readout);
        for (int i=0;i<kind.slots.length;i++) {
            int input = kind.slots[i];
            int x = kind.slots.length == 1 ? 80 : 53+i*54;
            addSlot(new SlotItemHandler(inventory,input,x,20) {
                @Override public int getMaxStackSize() { return input == 0 && kind == Kind.PRESS ? 64 : 1; }
                @Override public int getMaxStackSize(ItemStack stack) { return Math.min(getMaxStackSize(),stack.getMaxStackSize()); }
                @Override public boolean mayPlace(ItemStack stack) {
                    return stillValid(player) && idle.get()!=0 && inventory.isItemValid(input,stack);
                }
                @Override public boolean mayPickup(Player actor) { return stillValid(actor) && idle.get()!=0; }
                @Override public void setChanged() { if (owner != null) owner.setChanged(); }
            });
        }
        addPlayerSlots(playerInventory,8,51,109);
    }

    public static MenuType<ProcessLoadingMenu> registeredType() { return EquipmentContent.PROCESS_LOADING_MENU.get(); }

    public static boolean open(ServerPlayer user,BlockEntity owner,Kind kind,IItemHandlerModifiable inventory,BooleanSupplier canLoad) {
        return open(user,owner,kind,inventory,canLoad,() -> ProcessReadout.phase(ProcessReadout.Phase.WAITING_INPUT));
    }

    public static boolean open(ServerPlayer user,BlockEntity owner,Kind kind,IItemHandlerModifiable inventory,BooleanSupplier canLoad,
                               Supplier<ProcessReadout> status) {
        if (!canUseOwner(user, owner, 0)) return false;
        var provider = new SimpleMenuProvider((id,player,actor) -> new ProcessLoadingMenu(id,player,kind,owner,inventory,canLoad,status),
                owner.getBlockState().getBlock().getName());
        return user.openMenu(provider,buffer -> buffer.writeEnum(kind)).isPresent();
    }

    public List<Slot> recipeSupplySlots() { return stillValid(player) ? slots.subList(kind.slots.length,slots.size()) : List.of(); }
    int inputCount() { return kind.slots.length; }

    public ProcessReadout status() { return readout.read(); }

    @Override public void broadcastChanges() {
        readout.refresh();
        super.broadcastChanges();
    }

    public List<Slot> recipeSlots(BrowserRecipe.Station station,List<BrowserRecipe.Ingredient> items) {
        if (!stillValid(player) || kind.station != station || idle.get()==0 || items.isEmpty() || items.size()>kind.slots.length) return List.of();
        for (int index=0;index<kind.slots.length;index++) {
            var slot = getSlot(index);
            if (index>=items.size() || index==0) {
                if (slot.hasItem()) return List.of();
            } else if (slot.hasItem() && items.get(index).items().stream()
                    .noneMatch(stack -> ItemStack.isSameItemSameComponents(stack,slot.getItem()))) return List.of();
        }
        return slots.subList(0,items.size());
    }

    @Override public boolean stillValid(Player actor) {
        return actor == player && canUseOwner(actor, owner, 0);
    }

    @Override public ItemStack quickMoveStack(Player actor,int index) {
        if (idle.get()==0) return ItemStack.EMPTY;
        var slot = transferSource(actor,index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        var before = slot.getItem().copy();
        var remaining = before.copy();
        int size = kind.slots.length;
        if (!(index<size ? moveItemStackTo(remaining,size,slots.size(),true) : moveItemStackTo(remaining,0,size,false))) return ItemStack.EMPTY;
        slot.setByPlayer(remaining);
        slot.onTake(actor,remaining);
        return before;
    }
}
