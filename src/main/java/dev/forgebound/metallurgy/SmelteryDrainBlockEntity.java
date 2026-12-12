package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

final class SmelteryDrainBlockEntity extends MetalBlockEntity {
    private BlockPos controllerPos;

    SmelteryDrainBlockEntity(BlockPos pos, BlockState state) {
        super(MetallurgyContent.DRAIN_ENTITY.get(), pos, state);
    }

    @Override boolean hasContents() { return false; }

    void connect(BlockPos controller) {
        if (!controller.equals(controllerPos)) {
            controllerPos = controller.immutable();
            setChanged();
        }
    }

    void disconnect(BlockPos controller) {
        if (controller.equals(controllerPos)) {
            controllerPos = null;
            setChanged();
        }
    }

    private FoundryController controller() {
        if (level == null || level.isClientSide || isRemoved() || controllerPos == null || !level.hasChunkAt(controllerPos)) {
            return null;
        }
        return level.getBlockEntity(controllerPos) instanceof FoundryController owner ? owner : null;
    }

    int comparatorSignal() {
        var owner = controller();
        return owner != null && owner.includesDrain(worldPosition) ? owner.tankSignal() : 0;
    }

    private FoundryController activeController() {
        var owner = controller();
        return owner != null && owner.canDrainAt(worldPosition) ? owner : null;
    }

    private SmelteryTank tank() {
        var owner = activeController();
        return owner == null ? null : owner.tank;
    }

    final IFluidHandler port = new IFluidHandler() {
        @Override public int getTanks() {
            var tank = tank();
            return tank == null ? 1 : tank.getTanks();
        }
        @Override public FluidStack getFluidInTank(int index) {
            var tank = tank();
            return tank == null ? FluidStack.EMPTY : tank.getFluidInTank(index);
        }
        @Override public int getTankCapacity(int index) {
            var tank = tank();
            return tank == null ? 0 : tank.getTankCapacity(index);
        }
        @Override public boolean isFluidValid(int index, FluidStack fluid) {
            return tank() != null && !fluid.isEmpty();
        }
        @Override public int fill(FluidStack fluid, FluidAction action) {
            var owner = activeController();
            return owner == null ? 0 : owner.fillFromDrain(fluid, action);
        }
        @Override public FluidStack drain(FluidStack fluid, FluidAction action) {
            var tank = tank();
            return tank == null || fluid.isEmpty() || !FluidStack.isSameFluidSameComponents(tank.getFluidInTank(0), fluid)
                    ? FluidStack.EMPTY : tank.drain(fluid.getAmount(), action);
        }
        @Override public FluidStack drain(int amount, FluidAction action) {
            var tank = tank();
            return tank == null ? FluidStack.EMPTY : tank.drain(amount, action);
        }
    };

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (controllerPos != null) tag.putLong("controller", controllerPos.asLong());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        controllerPos = tag.contains("controller") ? BlockPos.of(tag.getLong("controller")) : null;
    }
}
