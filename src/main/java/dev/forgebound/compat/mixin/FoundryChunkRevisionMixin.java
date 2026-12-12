package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.metallurgy.FoundryStructureSnapshot.ChunkRevision;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelChunk.class)
abstract class FoundryChunkRevisionMixin implements ChunkRevision {
    @Unique private boolean forgebound$watchedGeometry;
    @Unique private long forgebound$geometryVersion;

    @Override public long forgebound$watchGeometry() {
        forgebound$watchedGeometry = true;
        return forgebound$geometryVersion;
    }

    @WrapOperation(method = "setBlockState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState forgebound$geometryChanged(LevelChunkSection section, int x, int y, int z, BlockState next,
                                                   Operation<BlockState> original) {
        var previous = original.call(section, x, y, z, next);
        if (forgebound$watchedGeometry && previous != next && (previous.getBlock() != next.getBlock()
                || previous.isAir() != next.isAir() || previous.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                && previous.getValue(BlockStateProperties.HORIZONTAL_FACING) != next.getValue(BlockStateProperties.HORIZONTAL_FACING))) {
            forgebound$geometryVersion++;
        }
        return previous;
    }
}
