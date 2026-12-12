package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.MaterialUtilities;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
abstract class MaterialPlacementMixin {
    @Inject(method = "place",at = @At("RETURN"))
    private void forgebound$shortenPlacementDelay(BlockPlaceContext context,CallbackInfoReturnable<InteractionResult> callback) {
        if (!context.getLevel().isClientSide || !callback.getReturnValue().consumesAction()) return;
        var minecraft = Minecraft.getInstance();
        var player = context.getPlayer();
        if (player == null || minecraft.player != player) return;
        var delay = (ClientPlacementDelayAccess)minecraft;
        int previous = delay.forgebound$placementDelay();
        if (previous > 1) {
            var otherHand = context.getHand() == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            delay.forgebound$placementDelay(MaterialUtilities.placementDelay(player.getItemInHand(otherHand),previous));
        }
    }
}
