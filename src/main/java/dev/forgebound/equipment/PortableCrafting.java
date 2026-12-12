package dev.forgebound.equipment;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

final class PortableCrafting {
    record Access(ServerPlayer owner,ItemStack carrier,ServerLevel level,int width) {
        boolean valid(Player player) {
            if (player != owner || player.level() != level || !player.isAlive() || player.isSpectator()
                    || player.getMainHandItem() != carrier || !EquipmentContent.isWorkingGear(carrier)) return false;
            EquipmentTraitStats.refresh(level,carrier);
            return GearStorage.limits(carrier).crafting() == width;
        }

        boolean anchor(Slot slot) { return slot.getItem() == carrier; }

        boolean blocks(AbstractContainerMenu menu,int index,int button,ClickType type) {
            return index >= 0 && index < menu.slots.size() && anchor(menu.getSlot(index))
                    || type == ClickType.SWAP && (Inventory.isHotbarSlot(button) || button == 40)
                        && owner.getInventory().getItem(button) == carrier;
        }
    }

    private PortableCrafting() {}

    static boolean open(ServerPlayer player,ItemStack gear,int width) {
        var access = new Access(player,gear,player.serverLevel(),width);
        if (!access.valid(player)) return false;
        player.stopUsingItem();
        var key = width == 2 ? "container.forgebound.portable_workbench" : "container.forgebound.portable_crafting_table";
        return player.openMenu(new SimpleMenuProvider((id,inventory,user) -> width == 2
                ? new PortableWorkbenchMenu(id,inventory,access) : new Table(id,inventory,access),
                Component.translatable(key))).isPresent();
    }

    private static final class Table extends CraftingMenu {
        private final Access access;

        private Table(int id,Inventory inventory,Access access) {
            super(id,inventory,ContainerLevelAccess.create(access.level(),inventory.player.blockPosition()));
            this.access = access;
        }

        @Override public boolean stillValid(Player player) { return access.valid(player); }

        @Override public void removed(Player player) {
            EquipmentDelivery.returnCursor(this,player);
            super.removed(player);
        }

        @Override protected void clearContainer(Player player, Container container) {
            if (player instanceof ServerPlayer server) EquipmentDelivery.returnContents(server,container);
            else super.clearContainer(player,container);
        }

        @Override public void clicked(int slot,int button,ClickType type,Player player) {
            if (stillValid(player) && !access.blocks(this,slot,button,type)) super.clicked(slot,button,type,player);
        }

        @Override public ItemStack quickMoveStack(Player player,int slot) {
            return stillValid(player) && slot >= 0 && slot < slots.size() && !access.anchor(getSlot(slot))
                    ? super.quickMoveStack(player,slot) : ItemStack.EMPTY;
        }

        @Override public boolean canTakeItemForPickAll(ItemStack stack,Slot slot) {
            return !access.anchor(slot) && super.canTakeItemForPickAll(stack,slot);
        }
    }
}
