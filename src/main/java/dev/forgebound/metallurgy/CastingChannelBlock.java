package dev.forgebound.metallurgy;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;
import java.util.Map;

final class CastingChannelBlock extends BaseEntityBlock {
    private static final MapCodec<CastingChannelBlock> CODEC = simpleCodec(CastingChannelBlock::new);
    private static final VoxelShape SHAPE = box(0, 6, 0, 16, 10, 16);
    private static final double EDGE = 5 / 16.0;
    private static final BooleanProperty MIRRORED = BooleanProperty.create("mirrored");
    private static final Map<Direction, BooleanProperty> CONNECTIONS = Map.of(
            Direction.NORTH, BlockStateProperties.NORTH, Direction.SOUTH, BlockStateProperties.SOUTH,
            Direction.WEST, BlockStateProperties.WEST, Direction.EAST, BlockStateProperties.EAST,
            Direction.DOWN, BlockStateProperties.DOWN);

    CastingChannelBlock(Properties properties) {
        super(properties);
        var state = stateDefinition.any();
        for (var connection : CONNECTIONS.values()) state = state.setValue(connection, false);
        registerDefaultState(state.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH).setValue(MIRRORED, false));
    }

    @Override protected MapCodec<CastingChannelBlock> codec() { return CODEC; }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> states) {
        states.add(BlockStateProperties.HORIZONTAL_FACING, MIRRORED);
        CONNECTIONS.values().forEach(states::add);
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        var rotated = state.setValue(BlockStateProperties.HORIZONTAL_FACING,
                rotation.rotate(state.getValue(BlockStateProperties.HORIZONTAL_FACING)));
        for (var side : CastingChannelBlockEntity.LATERAL) rotated = connected(rotated, rotation.rotate(side), connected(state, side));
        return rotated;
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        if (mirror == Mirror.NONE) return state;
        var mirrored = state.setValue(BlockStateProperties.HORIZONTAL_FACING,
                mirror.mirror(state.getValue(BlockStateProperties.HORIZONTAL_FACING))).cycle(MIRRORED);
        for (var side : CastingChannelBlockEntity.LATERAL) mirrored = connected(mirrored, mirror.mirror(side), connected(state, side));
        return mirrored;
    }

    static Direction localSide(BlockState state, Direction worldSide) {
        return reflect(state, turn(worldSide, -quarterTurns(state)));
    }

    static Direction worldSide(BlockState state, Direction localSide) {
        return turn(reflect(state, localSide), quarterTurns(state));
    }

    private static int quarterTurns(BlockState state) {
        return state.getValue(BlockStateProperties.HORIZONTAL_FACING).get2DDataValue() - Direction.NORTH.get2DDataValue();
    }

    private static Direction turn(Direction side, int quarterTurns) {
        return side.getAxis().isHorizontal()
                ? Direction.from2DDataValue(Math.floorMod(side.get2DDataValue() + quarterTurns, 4)) : side;
    }

    private static Direction reflect(BlockState state, Direction side) {
        return state.getValue(MIRRORED) ? Mirror.FRONT_BACK.mirror(side) : side;
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new CastingChannelBlockEntity(pos, state); }

    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, MetallurgyContent.CHANNEL_ENTITY.get(), CastingChannelBlockEntity::tick);
    }

    @Override protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, BlockPos from, boolean moving) {
        if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof CastingChannelBlockEntity channel) {
            channel.refreshConnections(server);
        }
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player.getMainHandItem().is(asItem())) return InteractionResult.PASS;
        var side = selectedOutlet(hit);
        if (side == null) return InteractionResult.PASS;
        if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof CastingChannelBlockEntity channel) {
            return channel.toggle(server, side) ? InteractionResult.CONSUME : InteractionResult.PASS;
        }
        return InteractionResult.SUCCESS;
    }

    private static Direction selectedOutlet(BlockHitResult hit) {
        var at = hit.getLocation().subtract(hit.getBlockPos().getX(), hit.getBlockPos().getY(), hit.getBlockPos().getZ());
        var xSide = at.x < EDGE ? Direction.WEST : at.x > 1 - EDGE ? Direction.EAST : null;
        var zSide = at.z < EDGE ? Direction.NORTH : at.z > 1 - EDGE ? Direction.SOUTH : null;
        return switch (hit.getDirection().getAxis()) {
            case X -> zSide;
            case Z -> xSide;
            case Y -> xSide != null && zSide == null ? xSide : zSide != null && xSide == null ? zSide
                    : xSide == null && zSide == null && hit.getDirection() == Direction.DOWN ? Direction.DOWN : null;
        };
    }

    static BlockState connected(BlockState state, Direction side, boolean connected) {
        return state.setValue(CONNECTIONS.get(side), connected);
    }

    static boolean connected(BlockState state, Direction side) { return state.getValue(CONNECTIONS.get(side)); }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        var drops = MetalBlockEntity.preserveContents(super.getDrops(state, builder), this, builder);
        if (quarterTurns(state) != 0 || state.getValue(MIRRORED)) {
            for (var stack : drops) {
                if (stack.is(asItem()) && stack.has(DataComponents.BLOCK_ENTITY_DATA)) {
                    var orientation = stack.getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY);
                    stack.set(DataComponents.BLOCK_STATE, orientation.with(BlockStateProperties.HORIZONTAL_FACING, state).with(MIRRORED, state));
                }
            }
        }
        return drops;
    }
}
