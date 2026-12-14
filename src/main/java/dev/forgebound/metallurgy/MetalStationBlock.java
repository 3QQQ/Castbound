package dev.forgebound.metallurgy;

import com.mojang.serialization.MapCodec;
import dev.forgebound.processing.HorizontalMachineBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.fluids.FluidUtil;

import java.util.List;

final class MetalStationBlock extends HorizontalMachineBlock {
    enum Kind { MELTER, TANK, TABLE, BASIN, CONTROLLER, DRAIN }

    static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    static final BooleanProperty LIT = BlockStateProperties.LIT;
    static final BooleanProperty FORMED = BooleanProperty.create("formed");
    // Original TiC 3 casting shapes. Copyright SlimeKnights, MIT.
    private static final VoxelShape TABLE = Shapes.join(Shapes.block(), Shapes.or(
            box(4, 0, 0, 12, 10, 16), box(0, 0, 4, 16, 10, 12), box(1, 15, 1, 15, 16, 15)), BooleanOp.ONLY_FIRST);
    private static final VoxelShape BASIN = Shapes.join(Shapes.block(), Shapes.or(
            box(0, 0, 5, 16, 2, 11), box(5, 0, 0, 11, 2, 16), box(2, 4, 2, 14, 16, 14)), BooleanOp.ONLY_FIRST);

    private final Kind kind;

    MetalStationBlock(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
        registerDefaultState(defaultBlockState().setValue(LIT, false).setValue(FORMED, false));
    }

    @Override protected MapCodec<MetalStationBlock> codec() {
        return simpleCodec(properties -> new MetalStationBlock(kind, properties));
    }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LIT, FORMED);
    }

    @Override protected boolean hasAnalogOutputSignal(BlockState state) {
        return kind == Kind.TANK || kind == Kind.CONTROLLER || kind == Kind.DRAIN
                || kind == Kind.TABLE || kind == Kind.BASIN;
    }

    @Override protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return switch (level.getBlockEntity(pos)) {
            case MetalTankBlockEntity tank -> MetalBlockEntity.liquidSignal(tank.tank.getFluidAmount(), tank.tank.getCapacity());
            case SmelteryBlockEntity smeltery -> smeltery.inputSignal();
            case SmelteryDrainBlockEntity drain -> drain.comparatorSignal();
            case CastingBlockEntity casting -> casting.outputSignal();
            case null, default -> 0;
        };
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (kind) {
            case TABLE -> TABLE;
            case BASIN -> BASIN;
            default -> Shapes.block();
        };
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return switch (kind) {
            case MELTER -> new MelterBlockEntity(pos, state);
            case TANK -> new MetalTankBlockEntity(pos, state);
            case TABLE, BASIN -> new CastingBlockEntity(pos, state);
            case CONTROLLER -> new SmelteryBlockEntity(pos, state);
            case DRAIN -> new SmelteryDrainBlockEntity(pos, state);
        };
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return switch (kind) {
            case MELTER -> createTickerHelper(type, MetallurgyContent.MELTER_ENTITY.get(), (world, pos, block, melter) -> {
                if (world.getGameTime() % MeltingCycle.HEAT_INTERVAL == 0) melter.work();
            });
            case TABLE, BASIN -> createTickerHelper(type, MetallurgyContent.CASTING_ENTITY.get(),
                    (world, pos, block, casting) -> casting.cool());
            case CONTROLLER -> createTickerHelper(type, MetallurgyContent.SMELTERY_ENTITY.get(), (world, pos, block, smeltery) -> {
                if (world.getGameTime() % MeltingCycle.HEAT_INTERVAL == 0) smeltery.work();
            });
            case TANK, DRAIN -> null;
        };
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        var blockEntity = level.getBlockEntity(pos);
        if (blockEntity instanceof CastingBlockEntity casting) {
            if (level.isClientSide || casting.interact(player, stack)) {
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
        } else if (blockEntity instanceof MetalTankBlockEntity tank) {
            if (level.isClientSide || FluidUtil.interactWithFluidHandler(player, hand, tank.tank)) {
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
        } else if (blockEntity instanceof SmelteryDrainBlockEntity drain && hit.getDirection() == state.getValue(FACING)
                && FluidUtil.getFluidHandler(stack).isPresent()
                && (level.isClientSide || FluidUtil.interactWithFluidHandler(player, hand, drain.port))) {
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (kind == Kind.DRAIN) return InteractionResult.PASS;
        if (!level.isClientSide) {
            var blockEntity = level.getBlockEntity(pos);
            if (blockEntity instanceof MelterBlockEntity melter) {
                player.openMenu(melter);
            } else if (blockEntity instanceof SmelteryBlockEntity smeltery && player instanceof ServerPlayer server) {
                smeltery.refreshStructure();
                server.openMenu(smeltery, data -> data.writeBlockPos(pos).writeVarInt(smeltery.columns()));
            } else if (blockEntity instanceof CastingBlockEntity casting) {
                var hand = player.getMainHandItem();
                if (!casting.interact(player,hand) && hand.isEmpty() && player instanceof ServerPlayer server) casting.openLoading(server);
            } else if (blockEntity instanceof MetalTankBlockEntity tank) {
                player.displayClientMessage(Component.translatable("container.forgebound.metal_tank",
                        tank.tank.getFluid().isEmpty() ? Component.translatable("container.forgebound.empty")
                                : tank.tank.getFluid().getHoverName(),
                        tank.tank.getFluidAmount(), tank.tank.getCapacity()), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moved) {
        if (kind == Kind.CONTROLLER) FoundryController.disconnectRemovedController(level, pos, state, replacement);
        super.onRemove(state, level, pos, replacement, moved);
        if ((kind == Kind.TABLE || kind == Kind.BASIN) && !state.is(replacement.getBlock()))
            level.updateNeighbourForOutputSignal(pos, this);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        return MetalBlockEntity.preserveContents(super.getDrops(state, builder), this, builder);
    }
}
