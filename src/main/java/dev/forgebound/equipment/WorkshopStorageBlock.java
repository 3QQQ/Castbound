package dev.forgebound.equipment;

import dev.forgebound.processing.BlockInventoryDrops;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

final class WorkshopStorageBlock extends BaseEntityBlock {
    private static final MapCodec<WorkshopStorageBlock> CODEC = simpleCodec(WorkshopStorageBlock::new);
    private static final VoxelShape PATTERN_CHEST_SHAPE = box(0, 0, 0, 16, 14, 16);

    WorkshopStorageBlock(Properties properties) { super(properties); }

    @Override protected MapCodec<WorkshopStorageBlock> codec() { return CODEC; }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WorkshopStorage(pos, state);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.is(WorkshopStations.PATTERN_CHEST.get()) ? PATTERN_CHEST_SHAPE : AssemblyBenchBlock.TABLE_SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide) player.openMenu(state.getMenuProvider(level, pos));
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (BlockInventoryDrops.onRemoval(level, state, next) && level.getBlockEntity(pos) instanceof WorkshopStorage storage) {
            Containers.dropContents(level, pos, storage);
        }
        super.onRemove(state, level, pos, next, moving);
    }
}
