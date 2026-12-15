package dev.forgebound.integration.mixin;

import dev.forgebound.integration.RunicArmor;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adapts the native runic infusion to Forgebound's common slot receipt. */
@Pseudo
@Mixin(targets = "com.leclowndu93150.thaumaturge.content.infusion.InfusionRunicAugmentRecipe",remap = false)
abstract class ThaumaturgeRunicInfusionMixin {
    @Inject(method = "charge",at = @At("RETURN"),cancellable = true,require = 0)
    private static void forgebound$paidRunicRank(ItemStack stack,CallbackInfoReturnable<Integer> result) {
        int rank = RunicArmor.rank(stack);
        if (rank > 0) result.setReturnValue(result.getReturnValueI() + rank);
    }

    @Inject(method = "isShieldable",at = @At("RETURN"),cancellable = true,require = 0)
    private static void forgebound$checkRunicSlots(ItemStack stack,CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && RunicArmor.owns(stack) && !RunicArmor.canInfuse(stack,1)) result.setReturnValue(false);
    }

    @Inject(method = "augmentedResult",at = @At("RETURN"),cancellable = true,require = 0)
    private void forgebound$commitRunicSlots(ItemStack stack,CallbackInfoReturnable<ItemStack> result) {
        if (RunicArmor.owns(stack)) {
            result.setReturnValue(RunicArmor.infused(stack,result.getReturnValue(),1,RunicArmor.THAUMATURGE_CHARGE));
        }
    }
}
