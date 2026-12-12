package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.EquipmentInspection;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mcjty.theoneprobe.items.ModItems", remap = false)
abstract class TheOneProbeEquipmentMixin {
    /** The native 1.21 probe check uses item tags. This upgrade belongs to an individual stack. */
    @Inject(method = "hasAProbeSomewhere", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private static void forgebound$hasFittedProbe(Player player, CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValue() && EquipmentInspection.equipped(player)) result.setReturnValue(true);
    }
}
