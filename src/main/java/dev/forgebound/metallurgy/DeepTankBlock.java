package dev.forgebound.metallurgy;

import com.mojang.serialization.MapCodec;
import dev.forgebound.processing.HorizontalMachineBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;
import java.util.function.Supplier;

/** Registered by the optional metallurgy module. */
public final class DeepTankBlock extends HorizontalMachineBlock {
    private final Supplier<BlockEntityType<DeepTankBlockEntity>> entityType;

    public DeepTankBlock(Properties properties, Supplier<BlockEntityType<DeepTankBlockEntity>> entityType) {
        super(properties);
        this.entityType = entityType;
        registerDefaultState(defaultBlockState().setValue(MetalStationBlock.FORMED, false));
    }

    BlockEntityType<DeepTankBlockEntity> entityType() { return entityType.get(); }
    @Override protected MapCodec<DeepTankBlock> codec() { return simpleCodec(properties -> new DeepTankBlock(properties, entityType)); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(MetalStationBlock.FORMED);
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new DeepTankBlockEntity(pos, state); }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, entityType(), (world, pos, block, tank) -> {
            if (world.getGameTime() % 10 == 0) tank.refreshStructure();
        });
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof DeepTankBlockEntity tank) {
            if (tank.refreshStructure()) {
                if (player.isShiftKeyDown()) tank.tank.rotateBottom();
                var bottom = tank.tank.getFluidInTank(0);
                player.displayClientMessage(Component.translatable("container.forgebound_metallurgy.deep_tank",
                        tank.tank.volume(), tank.capacity(), bottom.isEmpty()
                                ? Component.translatable("container.forgebound.empty") : bottom.getHoverName()), true);
            } else {
                player.displayClientMessage(Component.translatable("container.forgebound_metallurgy.deep_tank_unformed"), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moved) {
        FoundryController.disconnectRemovedController(level, pos, state, replacement);
        super.onRemove(state, level, pos, replacement, moved);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        return MetalBlockEntity.preserveContents(super.getDrops(state, builder), this, builder);
    }
}
