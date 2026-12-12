package dev.forgebound.compat.mixin;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.stln.magitech.content.item.energy.ManaChargedFluoriteItem", remap = false)
abstract class MagitechChargedFluoriteMixin {
    @Inject(method = "useOn", at = @At(value = "FIELD", target = "Lnet/stln/magitech/feature/element/Element;MANA:Lnet/stln/magitech/feature/element/Element;"),
            cancellable = true, require = 1)
    private void forgebound$keepChargeParticlesOnClient(UseOnContext context, CallbackInfoReturnable<InteractionResult> callback) {
        if (!context.getLevel().isClientSide) callback.setReturnValue(InteractionResult.SUCCESS);
    }
}
