package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.GearMobility;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class WaterWalkMixin {
    @Inject(method = "canStandOnFluid",at = @At("HEAD"),cancellable = true)
    private void forgebound$walkOnSourceWater(FluidState fluid, CallbackInfoReturnable<Boolean> result) {
        if (GearMobility.canStandOnWater((LivingEntity)(Object)this,fluid)) result.setReturnValue(true);
    }
}
