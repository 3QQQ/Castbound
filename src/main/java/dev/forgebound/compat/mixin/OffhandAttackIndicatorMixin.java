package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.forgebound.equipment.GearStorageClient;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Gui.class)
abstract class OffhandAttackIndicatorMixin {
    @ModifyExpressionValue(method = {"renderCrosshair", "renderItemHotbar"},at = @At(value = "INVOKE",target =
            "Lnet/minecraft/client/player/LocalPlayer;getAttackStrengthScale(F)F"))
    private float forgebound$attackProgress(float vanilla) {
        return GearStorageClient.attackProgress(vanilla);
    }

    @ModifyExpressionValue(method = "renderCrosshair",at = @At(value = "INVOKE",target =
            "Lnet/minecraft/client/player/LocalPlayer;getCurrentItemAttackStrengthDelay()F"))
    private float forgebound$attackDelay(float vanilla) {
        return GearStorageClient.attackDelay(vanilla);
    }
}
