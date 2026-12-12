package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.GearMobility;
import net.minecraft.client.renderer.entity.layers.ElytraLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ElytraLayer.class)
abstract class ArmorWingsLayerMixin {
    @Inject(method = "shouldRender",at = @At("HEAD"),cancellable = true)
    private void forgebound$renderWornWings(ItemStack stack,LivingEntity wearer,CallbackInfoReturnable<Boolean> result) {
        if (GearMobility.showsWings(stack)) result.setReturnValue(true);
    }
}
