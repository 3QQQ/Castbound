package dev.forgebound.metallurgy;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

final class FaucetBlock extends HorizontalDirectionalBlock implements EntityBlock {
    static final MapCodec<FaucetBlock> CODEC = simpleCodec(FaucetBlock::new);
    private static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    private static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    // Original TiC 3 faucet shapes. Copyright SlimeKnights, MIT.
    private static final VoxelShape NORTH = Shapes.join(box(4, 4, 10, 12, 10, 16),
            box(6, 6, 10, 10, 10, 16), BooleanOp.ONLY_FIRST);
    private static final VoxelShape SOUTH = Shapes.join(box(4, 4, 0, 12, 10, 6),
            box(6, 6, 0, 10, 10, 6), BooleanOp.ONLY_FIRST);
    private static final VoxelShape WEST = Shapes.join(box(10, 4, 4, 16, 10, 12),
            box(10, 6, 6, 16, 10, 10), BooleanOp.ONLY_FIRST);
    private static final VoxelShape EAST = Shapes.join(box(0, 4, 4, 6, 10, 12),
            box(0, 6, 6, 6, 10, 10), BooleanOp.ONLY_FIRST);

    FaucetBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)
                .setValue(OPEN, false).setValue(POWERED, false));
    }

    @Override protected MapCodec<FaucetBlock> codec() { return CODEC; }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new FaucetBlockEntity(pos, state); }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, OPEN, POWERED);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        return defaultBlockState().setValue(FACING, face.getAxis().isHorizontal() ? face
                : context.getHorizontalDirection().getOpposite());
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> SOUTH;
            case EAST -> EAST;
            case WEST -> WEST;
            default -> NORTH;
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown()) return InteractionResult.PASS;
        if (level instanceof ServerLevel server) toggle(server, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override public boolean canConnectRedstone(BlockState state, BlockGetter level, BlockPos pos, Direction side) { return true; }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        if (!(level instanceof ServerLevel server)) return;
        boolean powered = server.hasNeighborSignal(pos);
        if (powered != state.getValue(POWERED)) {
            server.setBlock(pos, state.setValue(POWERED, powered), UPDATE_CLIENTS);
            if (powered) toggle(server, pos);
        }
    }

    private void toggle(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!state.is(this) || !(level.getBlockEntity(pos) instanceof FaucetBlockEntity faucet)) return;
        if (state.getValue(OPEN)) {
            level.setBlock(pos, state.setValue(OPEN, false), UPDATE_CLIENTS);
        } else if (faucet.canOpen(level.getGameTime())) {
            var opened = state.setValue(OPEN, true);
            level.setBlock(pos, opened, UPDATE_CLIENTS);
            pour(opened, level, pos, faucet);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(OPEN) && level.getBlockEntity(pos) instanceof FaucetBlockEntity faucet) pour(state, level, pos, faucet);
    }

    private void pour(BlockState state, ServerLevel level, BlockPos pos, FaucetBlockEntity faucet) {
        long now = level.getGameTime();
        int wait = faucet.readyIn(now);
        if (wait > 0) {
            level.scheduleTick(pos, this, wait);
            return;
        }
        var face = state.getValue(FACING);
        var sourcePos = pos.relative(face.getOpposite());
        var destPos = pos.below();
        boolean buffered = faucet.hasContents();
        if (!level.hasChunkAt(destPos) || (!buffered && !level.hasChunkAt(sourcePos))) {
            level.scheduleTick(pos, this, FaucetBlockEntity.FULL_BATCH_TICKS);
            return;
        }
        var source = buffered ? null : FoundryTransfer.port(level, sourcePos, face);
        var destination = FoundryTransfer.port(level, destPos, Direction.UP);
        int amount = faucet.transfer(source, destination, now);
        var current = level.getBlockState(pos);
        if (!current.is(this) || !current.getValue(OPEN) || level.getBlockEntity(pos) != faucet) return;
        if (amount == 0) {
            level.setBlock(pos, current.setValue(OPEN, false), UPDATE_CLIENTS);
        } else {
            level.scheduleTick(pos, this, faucet.readyIn(now));
        }
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        return MetalBlockEntity.preserveContents(super.getDrops(state, builder), this, builder);
    }
}
