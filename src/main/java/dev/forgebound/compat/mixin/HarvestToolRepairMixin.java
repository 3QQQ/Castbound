package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.forgebound.equipment.MaterialWearActions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Work on the actual held tool after the harvest, rather than the copy used for loot. */
@Mixin(ServerPlayerGameMode.class)
abstract class HarvestToolRepairMixin {
    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/Block;playerDestroy(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/item/ItemStack;)V"), require = 1)
    private void forgebound$repairHarvestTool(Block block,Level level,Player player,BlockPos pos,BlockState state,
            @Nullable BlockEntity entity,ItemStack lootTool,Operation<Void> original,@Local(ordinal = 0) ItemStack liveTool) {
        original.call(block,level,player,pos,state,entity,lootTool);
        if (player instanceof ServerPlayer server) MaterialWearActions.afterMining(server,liveTool,state,pos);
    }
}
