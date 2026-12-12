package dev.forgebound.processing;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** An inventory is released when its block is removed as an actual world change. */
public final class BlockInventoryDrops {
    private BlockInventoryDrops() {}

    public static boolean onRemoval(Level level, BlockState state, BlockState replacement) {
        return !level.isClientSide && !level.restoringBlockSnapshots && !state.is(replacement.getBlock());
    }
}
