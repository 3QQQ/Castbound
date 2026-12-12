package dev.forgebound.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

final class PartStationBlockEntity extends BlockEntity implements MenuProvider {
    private record PlannedLane(PartProduction source, ToolPattern pattern, ItemStack stock, PartProduction.Selection selection) {}
    private final PlannedLane[] plans = new PlannedLane[2];
    final SimpleContainer items = new SimpleContainer(8);
    private int selected = ToolPattern.ROD.ordinal();

    PartStationBlockEntity(BlockPos pos, BlockState state) {
        super(PartStationContent.ENTITY.get(), pos, state);
        items.addListener(container -> setChanged());
    }

    boolean stencil() { return getBlockState().is(PartStationContent.STENCIL.get()); }
    int selection() { return selected; }

    boolean select(int index) {
        if (!stencil() || index < 0 || index >= ToolPattern.values().length || !ToolPattern.values()[index].cutAtStencilTable()) return false;
        selected = index;
        setChanged();
        return true;
    }

    ItemStack preview(int slot, ToolPattern pattern) {
        if (stencil()) {
            return items.getItem(0).is(PartStationContent.BLANK.get())
                    ? new ItemStack(PartStationContent.pattern(ToolPattern.values()[selected])) : ItemStack.EMPTY;
        }
        int lane = (slot - 4) / 2;
        if (committed(lane)) return items.getItem(slot).copy();
        var recipe = selection(lane, pattern).work();
        if (recipe == null) return ItemStack.EMPTY;
        return slot % 2 == 0 ? recipe.result().copy() : recipe.byproduct().copy();
    }

    ItemStack take(int slot, int amount, ToolPattern pattern) {
        if (amount <= 0) return ItemStack.EMPTY;
        if (stencil()) {
            var result = preview(slot, null);
            if (!result.isEmpty()) items.removeItem(0, 1);
            return result;
        }
        int lane = (slot - 4) / 2;
        if (!committed(lane)) {
            var recipe = selection(lane, pattern).work();
            if (recipe == null || slot % 2 != 0 && recipe.byproduct().isEmpty()) return ItemStack.EMPTY;
            // The first result taken commits both outputs and consumes the raw input once.
            items.removeItem(2 + lane, recipe.count());
            items.setItem(4 + lane * 2, recipe.result().copy());
            items.setItem(5 + lane * 2, recipe.byproduct().copy());
        }
        return items.removeItem(slot, amount);
    }

    boolean committed(int lane) {
        return !items.getItem(4 + lane * 2).isEmpty() || !items.getItem(5 + lane * 2).isEmpty();
    }

    boolean needsCasting(int lane, ToolPattern pattern) {
        return !committed(lane) && selection(lane, pattern).needsCasting();
    }

    int plannedCount(int lane, ToolPattern pattern) {
        if (committed(lane)) return 0;
        var work = selection(lane, pattern).work();
        return work == null ? 0 : work.count();
    }

    private PartProduction.Selection selection(int lane, ToolPattern pattern) {
        if (pattern == null || !(level instanceof ServerLevel server)) return PartProduction.Selection.NONE;
        var production = PartProduction.current(server);
        var stock = items.getItem(2 + lane);
        var previous = plans[lane];
        if (previous != null && previous.source() == production && previous.pattern() == pattern
                && ItemStack.matches(previous.stock(), stock)) return previous.selection();
        var resolved = production.resolve(server, pattern, stock);
        plans[lane] = new PlannedLane(production, pattern, stock.copy(), resolved);
        return resolved;
    }

    @Override public Component getDisplayName() { return getBlockState().getBlock().getName(); }
    @Override public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new PartStationMenu(id, inventory, stencil(), this);
    }

    @Override
    public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
        buffer.writeBoolean(stencil()).writeBoolean(((PartStationMenu) menu).hasPatternChest());
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        var saved = NonNullList.withSize(items.getContainerSize(), ItemStack.EMPTY);
        for (int slot = 0; slot < saved.size(); slot++) saved.set(slot, items.getItem(slot));
        ContainerHelper.saveAllItems(tag, saved, registries);
        tag.putInt("pattern", selected);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        var saved = NonNullList.withSize(items.getContainerSize(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, saved, registries);
        for (int slot = 0; slot < saved.size(); slot++) items.setItem(slot, saved.get(slot));
        selected = Math.clamp(tag.getInt("pattern"), 0, ToolPattern.values().length - 1);
        if (!ToolPattern.values()[selected].cutAtStencilTable()) selected = ToolPattern.ROD.ordinal();
    }
}
