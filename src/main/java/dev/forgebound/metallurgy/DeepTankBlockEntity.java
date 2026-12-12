package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Passive sealed chamber using the same ordered storage and drains as the smeltery. */
public final class DeepTankBlockEntity extends FoundryController {
    static final int CELL_CAPACITY = 4000;

    public DeepTankBlockEntity(BlockPos pos, BlockState state) {
        super(((DeepTankBlock) state.getBlock()).entityType(), pos, state, SmelteryStructure.Profile.DEEP_TANK,
                CELL_CAPACITY, "cells");
    }

    @Override boolean hasContents() { return !tank.isEmpty(); }
}
