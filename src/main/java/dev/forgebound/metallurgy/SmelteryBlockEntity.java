package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.RangedWrapper;


import static dev.forgebound.metallurgy.MeltingCycle.*;

final class SmelteryBlockEntity extends FoundryController implements MenuProvider {
    static final int CELL_CAPACITY = 10 * 144;
    private final MeltingCycle melting = new MeltingCycle(() -> level,
            slot -> refreshStructure() && slot >= 0 && slot < activeSlots(), this::setChanged);
    final ItemStackHandler inventory = melting.inventory;

    SmelteryBlockEntity(BlockPos pos, BlockState state) {
        super(MetallurgyContent.SMELTERY_ENTITY.get(), pos, state, SmelteryStructure.Profile.SMELTERY,
                CELL_CAPACITY, "active_slots");
    }

    @Override void chamberChanged(int size) { melting.grow(size); }
    int activeSlots() { return cells(); }
    int columns() { return structure() != null && structure().footprint() >= 16 ? 4 : 3; }

    int inputSignal() {
        return structure() == null ? 0 : ItemHandlerHelper.calcRedstoneFromInventory(chamberInventory());
    }

    private RangedWrapper chamberInventory() { return new RangedWrapper(inventory, 0, activeSlots()); }

    int accessibleSlots() {
        for (int i = inventory.getSlots() - 1; i >= activeSlots(); i--) {
            if (!inventory.getStackInSlot(i).isEmpty()) return i + 1;
        }
        return activeSlots();
    }

    FoundrySlotStatus status(int slot,boolean fuel) { return melting.status(slot,activeSlots(),structure()!=null,fuel,tank); }

    boolean hasFuel() {
        return melting.burning() || structure()!=null && structure().fuelTanks().stream().anyMatch(pos -> fuelAvailable(fuelAt(level,pos)));
    }

    int lavaStored() {
        if (structure() == null) return 0;
        return structure().fuelTanks().stream().mapToInt(pos -> MeltingCycle.lavaStored(fuelAt(level, pos))).sum();
    }

    void work() {
        if (!(level instanceof ServerLevel server) || !refreshStructure()) return;
        if (server.getGameTime() % 60 == 0) {
            if (tank.isEmpty()) collectDroppedInputs(server);
            else SmelteryEntityMelting.melt(server, this);
        }
        if (isRemoved() || structure() == null) return;
        boolean burning = melting.tick(activeSlots(), tank,
                () -> structure().fuelTanks().stream().anyMatch(pos -> useFuel(fuelAt(level, pos))));
        var state = getBlockState();
        if (state.getValue(MetalStationBlock.LIT) != burning) {
            level.setBlock(worldPosition, state.setValue(MetalStationBlock.LIT, burning), Block.UPDATE_CLIENTS);
        }
        if (burning) setChanged();
        mixAlloys(server);
    }

    @Override int fillFromDrain(FluidStack fluid, FluidAction action) {
        int accepted = super.fillFromDrain(fluid, action);
        if (accepted > 0 && action.execute() && level instanceof ServerLevel server) mixAlloys(server);
        return accepted;
    }

    private void mixAlloys(ServerLevel server) {
        if (tank.getTanks() > 1) {
            MetallurgyContent.activeAlloys(server).forEach(holder -> tank.alloy(holder.value()));
        }
    }

    private void collectDroppedInputs(ServerLevel server) {
        var intake = chamberInventory();
        for (var entity : server.getEntitiesOfClass(ItemEntity.class, structure().interior(), ItemEntity::isAlive)) {
            var input = entity.getItem();
            if (MetallurgyContent.activeMelting(server, input.copyWithCount(1)).isEmpty()) continue;
            var remainder = ItemHandlerHelper.insertItem(intake, input, false);
            if (remainder.isEmpty()) entity.discard();
            else if (remainder.getCount() != input.getCount()) entity.setItem(remainder);
        }
    }

    @Override boolean hasContents() { return !tank.isEmpty() || melting.hasContents(); }

    @Override public Component getDisplayName() { return Component.translatable("block.forgebound.smeltery_controller"); }

    @Override public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        return new SmelteryMenu(id, playerInventory, worldPosition, columns(), this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return chamberData(registries); }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        melting.save(tag, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("items", Tag.TAG_COMPOUND)) melting.load(tag, registries, 0, MAX_CELLS);
    }
}
