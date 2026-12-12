package dev.forgebound.equipment;

import dev.forgebound.processing.BlockInventoryDrops;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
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

final class PartStationBlock extends BaseEntityBlock {
    private static final MapCodec<PartStationBlock> CODEC = simpleCodec(PartStationBlock::new);

    PartStationBlock(Properties properties) { super(properties); }
    @Override protected MapCodec<PartStationBlock> codec() { return CODEC; }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos position, CollisionContext context) {
        return AssemblyBenchBlock.TABLE_SHAPE;
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PartStationBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer server && level.getBlockEntity(pos) instanceof PartStationBlockEntity station) {
            server.openMenu(station);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replaced, boolean moving) {
        if (BlockInventoryDrops.onRemoval(level, state, replaced) && level.getBlockEntity(pos) instanceof PartStationBlockEntity station) {
            Containers.dropContents(level, pos, station.items);
        }
        super.onRemove(state, level, pos, replaced, moving);
    }
}
