package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.equipment.CrossbowCharge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerPlayerGameMode.class)
abstract class CrossbowMiningChargeMixin {
    @Shadow @Final protected ServerPlayer player;

    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayerGameMode;removeBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Z"))
    private boolean forgebound$chargeOnlyAfterRemoval(ServerPlayerGameMode mode, BlockPos pos, BlockState block,
                                                       boolean harvestable,Operation<Boolean> original) {
        var held = player.getMainHandItem();
        boolean removed = original.call(mode,pos,block,harvestable);
        if (removed) CrossbowCharge.recordBreak(player,held,pos,block);
        return removed;
    }
}
