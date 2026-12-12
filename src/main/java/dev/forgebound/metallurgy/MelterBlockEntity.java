package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.ItemStackHandler;

import static dev.forgebound.metallurgy.MeltingCycle.*;

final class MelterBlockEntity extends MetalBlockEntity implements MenuProvider {
    static final int SLOTS = 3;
    static final int CAPACITY = 24 * 144;
    private final MeltingCycle melting = new MeltingCycle(() -> level, slot -> slot >= 0 && slot < SLOTS, this::contentsChanged);
    final ItemStackHandler inventory = melting.inventory;

    final FluidTank tank = new FluidTank(CAPACITY) {
        @Override protected void onContentsChanged() { contentsChanged(); }
    };
    private final IFluidHandler output = new IFluidHandler() {
        @Override public int getTanks() { return 1; }
        @Override public FluidStack getFluidInTank(int slot) { return tank.getFluid().copy(); }
        @Override public int getTankCapacity(int slot) { return CAPACITY; }
        @Override public boolean isFluidValid(int slot, FluidStack stack) { return false; }
        @Override public int fill(FluidStack resource, FluidAction action) { return 0; }
        @Override public FluidStack drain(FluidStack resource, FluidAction action) { return tank.drain(resource, action); }
        @Override public FluidStack drain(int amount, FluidAction action) { return tank.drain(amount, action); }
    };

    MelterBlockEntity(BlockPos pos, BlockState state) {
        super(MetallurgyContent.MELTER_ENTITY.get(), pos, state);
        melting.grow(SLOTS);
    }

    IFluidHandler outputFluid() { return output; }

    @Override boolean hasContents() { return !tank.isEmpty() || melting.hasContents(); }

    FoundrySlotStatus status(int slot,boolean fuel) { return melting.status(slot,SLOTS,true,fuel,tank); }

    boolean hasFuel() { return melting.burning() || fuelAvailable(fuelAt(level,worldPosition.below())); }

    int lavaStored() { return MeltingCycle.lavaStored(fuelAt(level, worldPosition.below())); }

    void work() {
        boolean burning = melting.tick(SLOTS, tank, () -> useFuel(fuelAt(level, worldPosition.below())));
        BlockState state = getBlockState();
        if (state.getValue(MetalStationBlock.LIT) != burning) {
            level.setBlock(worldPosition, state.setValue(MetalStationBlock.LIT, burning), Block.UPDATE_CLIENTS);
        }
        if (burning) setChanged();
    }

    @Override public Component getDisplayName() { return Component.translatable("block.forgebound.seared_melter"); }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory playerInventory, Player player) {
        return new MelterMenu(id, playerInventory, this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("tank", tank.writeToNBT(registries, new CompoundTag()));
        melting.save(tag, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        tank.readFromNBT(registries, tag.getCompound("tank"));
        melting.load(tag, registries, SLOTS, SLOTS);
    }
}
