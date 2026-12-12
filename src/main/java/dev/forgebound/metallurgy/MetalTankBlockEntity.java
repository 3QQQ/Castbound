package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

final class MetalTankBlockEntity extends MetalBlockEntity {
    final FluidTank tank = new FluidTank(4000) {
        @Override
        protected void onContentsChanged() {
            contentsChanged();
        }
    };

    MetalTankBlockEntity(BlockPos pos, BlockState state) {
        super(MetallurgyContent.TANK_ENTITY.get(), pos, state);
    }

    @Override boolean hasContents() { return !tank.isEmpty(); }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("tank", tank.writeToNBT(registries, new CompoundTag()));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        tank.readFromNBT(registries, tag.getCompound("tank"));
    }
}
