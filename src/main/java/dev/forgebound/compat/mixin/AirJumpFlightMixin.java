package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.GearMobility;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class AirJumpFlightMixin {
    @Inject(method = "tryToStartFallFlying",at = @At("HEAD"),cancellable = true)
    private void forgebound$preferExtraJumpWhenSneaking(CallbackInfoReturnable<Boolean> result) {
        if (GearMobility.prefersAirJump((Player)(Object)this)) result.setReturnValue(false);
    }
}
