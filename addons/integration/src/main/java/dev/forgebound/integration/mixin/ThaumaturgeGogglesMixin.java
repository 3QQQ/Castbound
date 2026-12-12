package dev.forgebound.integration.mixin;

import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Uses the same synchronized trait on both sides without writing a provider's component to the helmet. */
@Pseudo
@Mixin(targets = "com.leclowndu93150.thaumaturge.api.items.GogglesAccess", remap = false)
abstract class ThaumaturgeGogglesMixin {
    @Unique private static final ResourceLocation forgebound$vision = ResourceLocation.fromNamespaceAndPath(
            "forgebound_integration", "thaumic_vision");

    @Inject(method = "isRevealing", at = @At("HEAD"), cancellable = true, require = 0)
    private static void forgebound$revealing(ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        if (EquipmentContent.isWorkingGear(stack) && EquipmentContent.hasSynchronizedTrait(stack, forgebound$vision))
            result.setReturnValue(true);
    }
}
