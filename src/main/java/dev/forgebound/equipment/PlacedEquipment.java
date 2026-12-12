package dev.forgebound.equipment;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

/** Places a single fitted tool into its world block. */
interface PlacedEquipment {
    void receive(ItemStack tool, Player placer);

    static InteractionResult place(UseOnContext context, BlockState state) {
        var player = context.getPlayer();
        var side = context.getClickedFace();
        var level = context.getLevel();
        var clicked = context.getClickedPos();
        var target = clicked.relative(side);
        var stack = context.getItemInHand();
        if (player == null || !player.isShiftKeyDown() || side == Direction.DOWN
                || !level.getBlockState(clicked).isFaceSturdy(level, clicked, side) || !level.isEmptyBlock(target)
                || !level.mayInteract(player, target) || !player.mayUseItemAt(target, side, stack)) return InteractionResult.PASS;
        if (!(level instanceof ServerLevel server)) return InteractionResult.SUCCESS;
        var snapshot = BlockSnapshot.create(server.dimension(), server, target);
        if (!server.setBlockAndUpdate(target, state)) return InteractionResult.FAIL;
        if (!(server.getBlockEntity(target) instanceof PlacedEquipment placed)
                || !server.captureBlockSnapshots && EventHooks.onBlockPlace(player, snapshot, side)) {
            boolean restoring = server.restoringBlockSnapshots;
            server.restoringBlockSnapshots = true;
            try {
                snapshot.restore();
            } finally {
                server.restoringBlockSnapshots = restoring;
            }
            return InteractionResult.FAIL;
        }
        placed.receive(stack.copyWithCount(1), player);
        stack.consume(1, player);
        return InteractionResult.CONSUME;
    }
}
