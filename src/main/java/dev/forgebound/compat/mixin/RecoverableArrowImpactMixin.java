package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.equipment.EquipmentDelivery;
import dev.forgebound.equipment.ProjectileRebounds;
import net.minecraft.world.entity.projectile.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractArrow.class)
abstract class RecoverableArrowImpactMixin {
    // The three discard branches handle exhausted piercing, a successful hit, and a failed hit.
    @WrapOperation(method = "onHitEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/AbstractArrow;discard()V", ordinal = 1), require = 1)
    private void forgebound$retainSuccessfulImpact(AbstractArrow arrow, Operation<Void> discard) {
        if (!ProjectileRebounds.retainSuccessfulImpact(arrow)) discard.call(arrow);
    }

    @WrapOperation(method = "tickDespawn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/AbstractArrow;discard()V"), require = 1)
    private void forgebound$handleExpiry(AbstractArrow arrow, Operation<Void> discard) {
        if (EquipmentDelivery.releaseExpiringArrow(arrow)) discard.call(arrow);
    }
}
