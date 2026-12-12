package dev.forgebound.equipment;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

final class AssemblyBenchBlock extends Block {
    private static final MapCodec<AssemblyBenchBlock> CODEC = simpleCodec(AssemblyBenchBlock::new);
    // Tabletop and corner legs from Tinkers' Construct 1 TableRender.
    static final VoxelShape TABLE_SHAPE = Shapes.or(
            box(0, 12, 0, 16, 16, 16),
            box(0, 0, 0, 4, 12, 4),
            box(12, 0, 0, 16, 12, 4),
            box(0, 0, 12, 4, 12, 16),
            box(12, 0, 12, 16, 12, 16));

    AssemblyBenchBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<AssemblyBenchBlock> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos position, CollisionContext context) {
        return TABLE_SHAPE;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos position,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        player.openMenu(state.getMenuProvider(level, position));
        return InteractionResult.CONSUME;
    }

    @Override
    protected MenuProvider getMenuProvider(BlockState state, Level level, BlockPos position) {
        boolean forge = state.is(EquipmentContent.FORGE.get());
        return new SimpleMenuProvider(
                (id, inventory, player) -> new AssemblyMenu(id, inventory, ContainerLevelAccess.create(level, position), forge),
                getName());
    }
}
