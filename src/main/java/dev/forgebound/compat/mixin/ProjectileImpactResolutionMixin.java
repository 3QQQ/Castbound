package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.ProjectileRebounds;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Wait for all impact listeners before spending a rebound or changing projectile ownership. */
@Mixin(value = EventHooks.class, remap = false)
abstract class ProjectileImpactResolutionMixin {
    @Inject(method = "onProjectileImpact", at = @At("RETURN"), cancellable = true, require = 1)
    private static void forgebound$finishImpact(Projectile projectile, HitResult hit, CallbackInfoReturnable<Boolean> callback) {
        if (!callback.getReturnValueZ() && ProjectileRebounds.onAcceptedImpact(projectile, hit)) {
            callback.setReturnValue(true);
        }
    }
}
