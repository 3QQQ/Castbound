package dev.forgebound.integration.mixin;

import dev.forgebound.processing.MachineWork;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.fish_dan_.data_energistics.common.part.dataripper.DataRipperPart", remap = false)
abstract class DataRipperBatchMixin {
    @Shadow private boolean invokeBlockEntityTickSafely(BlockEntity blockEntity, Runnable tick) {
        throw new AssertionError();
    }

    @Inject(method = "performBlockEntityTicks", at = @At("HEAD"), cancellable = true, require = 0)
    private void forgebound$advancePaidMachineTicks(BlockEntity machine, BlockEntityTicker<?> ticker, int multiplier, CallbackInfo callback) {
        if (multiplier <= 1 || !(machine instanceof MachineWork.BatchTicks batch) || !batch.supportsBatchTicks()) return;
        // This native method is reached after the ripper checks the target and charges its Data Flow.
        invokeBlockEntityTickSafely(machine, () -> batch.advanceAdditionalTicks(multiplier - 1));
        callback.cancel();
    }
}
