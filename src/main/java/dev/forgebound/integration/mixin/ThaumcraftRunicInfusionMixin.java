package dev.forgebound.integration.mixin;

import dev.forgebound.integration.RunicArmor;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/** Retains the native infusion ingredients, research and escalating runic cost. */
@Pseudo
@Mixin(targets = "dev.tc4port.thaumcraft.recipe.InfusionRecipe",remap = false)
abstract class ThaumcraftRunicInfusionMixin {
    @Shadow public abstract Map<String,Integer> inputPatch();

    @Inject(method = "runicCharge",at = @At("RETURN"),cancellable = true,require = 0)
    private static void forgebound$paidRunicRank(ItemStack stack,CallbackInfoReturnable<Integer> result) {
        int rank = RunicArmor.rank(stack);
        if (rank > 0) result.setReturnValue(result.getReturnValueI() + rank);
    }

    @Inject(method = "supportsRunicOutput",at = @At("RETURN"),cancellable = true,require = 0)
    private void forgebound$checkRunicSlots(ItemStack stack,CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && RunicArmor.owns(stack)
                && !RunicArmor.canInfuse(stack,inputPatch().getOrDefault("runic_hardening_increment",0))) {
            result.setReturnValue(false);
        }
    }

    @Inject(method = "assembleFromCentral",at = @At("RETURN"),cancellable = true,require = 0)
    private void forgebound$commitRunicSlots(ItemStack stack,HolderLookup.Provider registries,CallbackInfoReturnable<ItemStack> result) {
        var increment = inputPatch().get("runic_hardening_increment");
        if (increment != null && RunicArmor.owns(stack)) {
            result.setReturnValue(RunicArmor.infused(stack,result.getReturnValue(),increment,RunicArmor.THAUMCRAFT_HARDENING));
        }
    }
}
