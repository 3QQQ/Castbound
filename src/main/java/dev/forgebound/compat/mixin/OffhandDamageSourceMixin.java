package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.HandheldCombat;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DamageSource.class)
abstract class OffhandDamageSourceMixin {
    @Inject(method = "getWeaponItem",at = @At("HEAD"),cancellable = true)
    private void forgebound$offhandWeapon(CallbackInfoReturnable<ItemStack> result) {
        HandheldCombat.offhandFor((DamageSource)(Object)this).ifPresent(result::setReturnValue);
    }
}
