package dev.forgebound.integration.mixin;

import dev.forgebound.integration.IronSpellImbuement;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.api.spells.ISpellContainer",remap = false)
interface IronSpellContainerMixin {
    @Inject(method = "isSpellContainer",at = @At("RETURN"),cancellable = true,require = 0)
    private static void forgebound$hasImbuement(ItemStack stack,CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ() && IronSpellImbuement.hasVisibleImbuement(stack)) result.setReturnValue(true);
    }

    @Inject(method = "get",at = @At("HEAD"),cancellable = true,require = 0)
    private static void forgebound$readImbuement(ItemStack stack,CallbackInfoReturnable<Object> result) {
        var view = IronSpellImbuement.nativeView(stack,false);
        if (view != null) result.setReturnValue(view);
    }

    @Inject(method = "getOrCreate",at = @At("HEAD"),cancellable = true,require = 0)
    private static void forgebound$imbuementSlot(ItemStack stack,CallbackInfoReturnable<Object> result) {
        var view = IronSpellImbuement.nativeView(stack,true);
        if (view != null) result.setReturnValue(view);
    }
}
