package dev.forgebound.engineering;

import dev.forgebound.processing.BlockInventoryDrops;
import dev.forgebound.processing.HorizontalMachineBlock;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.StatefulBlockDrops;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;

final class MachineBlock extends HorizontalMachineBlock {
    enum Kind implements StringRepresentable {
        PUMP, COLLECTOR, PRESS, CONTINUOUS_CASTING;
        @Override public String getSerializedName() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    private static final MapCodec<MachineBlock> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            StringRepresentable.fromEnum(Kind::values).fieldOf("kind").forGetter(MachineBlock::kind),
            propertiesCodec()
    ).apply(instance, MachineBlock::new));
    private final Kind kind;

    MachineBlock(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    Kind kind() { return kind; }
    @Override protected MapCodec<MachineBlock> codec() { return CODEC; }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new MachineEntity(pos, state); }

    @Override protected boolean hasAnalogOutputSignal(BlockState state) { return true; }

    @Override protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof MachineEntity machine ? machine.outputSignal() : 0;
    }

    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                       Player player, InteractionHand hand, BlockHitResult hit) {
        if (kind != Kind.PRESS || !(level.getBlockEntity(pos) instanceof MachineEntity machine)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        boolean die = machine.acceptsDie(stack);
        if (!die && !machine.accepts(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && !machine.loadInput(player, hand, die ? MachineEntity.DIE_SLOT : 0)) return ItemInteractionResult.FAIL;
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof MachineEntity machine)) return InteractionResult.PASS;
        if (player instanceof ServerPlayer server && !machine.collect(player) && !player.isShiftKeyDown()
                && player.getMainHandItem().isEmpty()) machine.openLoading(server);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moved) {
        if (BlockInventoryDrops.onRemoval(level, state, replacement) && level.getBlockEntity(pos) instanceof MachineEntity machine) {
            machine.dropInventory();
        }
        super.onRemove(state, level, pos, replacement, moved);
        if (!state.is(replacement.getBlock())) level.updateNeighbourForOutputSignal(pos, this);
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        var drops = super.getDrops(state, builder);
        if (builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof MachineEntity machine) {
            return machine.hasBufferedFluid() ? StatefulBlockDrops.preserveOne(drops, asItem(),
                    stack -> machine.storeBuffer(stack, builder.getLevel().registryAccess())) : drops;
        }
        return drops;
    }

    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, Engineering.ENTITY.get(), MachineEntity::tick);
    }
}
