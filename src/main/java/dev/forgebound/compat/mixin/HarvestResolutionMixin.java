package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.equipment.MaterialRewardTraits;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Resolve harvest effects after the final drop veto and before vanilla emits the items. */
@Mixin(value = CommonHooks.class, remap = false)
abstract class HarvestResolutionMixin {
    @WrapOperation(method = "handleBlockDrops", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/event/level/BlockDropsEvent;isCanceled()Z"), require = 1)
    private static boolean forgebound$finishHarvest(BlockDropsEvent event, Operation<Boolean> original) {
        boolean canceled = original.call(event);
        if (!canceled) MaterialRewardTraits.confirmBlockDrops(event);
        return canceled;
    }
}
