package dev.forgebound.integration.mixin;

import dev.forgebound.integration.EmbersInflictorSocket;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.rekindled.embers.EmbersEvents", remap = false)
abstract class EmbersArmorGemMixin {
    @Inject(method = "getInflictorGemResistance(Lnet/neoforged/neoforge/event/entity/living/LivingIncomingDamageEvent;Lnet/minecraft/world/item/ItemStack;)F",
            at = @At("RETURN"), cancellable = true, require = 0)
    private static void forgebound$addSocketedGem(LivingIncomingDamageEvent event, ItemStack armor, CallbackInfoReturnable<Float> result) {
        float resistance = EmbersInflictorSocket.resistance(event, armor);
        if (resistance > 0) result.setReturnValue(result.getReturnValueF() + resistance);
    }
}
