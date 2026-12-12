package dev.forgebound.integration.mixin;

import dev.forgebound.integration.IronOrbArmor;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.api.item.UpgradeData",remap = false)
abstract class IronUpgradeDataMixin {
    @Inject(method = "getUpgradeData",at = @At("HEAD"),cancellable = true,require = 0)
    private static void forgebound$portableOrbView(ItemStack stack,CallbackInfoReturnable<Object> result) {
        var view = IronOrbArmor.nativeView(stack);
        if (view != null) result.setReturnValue(view);
    }

    @Inject(method = "hasUpgradeData",at = @At("RETURN"),cancellable = true,require = 0)
    private static void forgebound$portableOrbPresence(ItemStack stack,CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ() && IronOrbArmor.hasVisibleOrbs(stack)) result.setReturnValue(true);
    }
}
