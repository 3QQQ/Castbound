package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.equipment.ToolInteractionEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbultimine.FTBUltimine", remap = false)
abstract class FtbUltimineCropHarvestMixin {
    // The default single-crop shortcut defers to the tool's harvest action.
    @WrapOperation(method = "blockRightClick", at = @At(value = "INVOKE",
            target = "Ldev/ftb/mods/ftbultimine/crops/CropLikeRegistry;checkForSingleCropHarvesting(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;)Z",
            remap = false), remap = false, require = 0)
    private boolean forgebound$deferSingleHarvest(Player cropPlayer, BlockPos pos, Operation<Boolean> original,
                                                  Player clicker, InteractionHand hand) {
        return !ToolInteractionEffects.handlesCropHarvest(clicker,hand,pos) && original.call(cropPlayer,pos);
    }
}
