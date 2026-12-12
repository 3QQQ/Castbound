package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.equipment.HelmetFeatures;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

@Mixin(MapItemSavedData.class)
abstract class HelmetMapTrackingMixin {
    @WrapOperation(method = "tickCarriedBy",at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Inventory;contains(Ljava/util/function/Predicate;)Z"))
    private boolean forgebound$includeHelmetMap(Inventory inventory,Predicate<ItemStack> match,Operation<Boolean> original) {
        return original.call(inventory,match) || HelmetFeatures.containsTrackedMap(inventory.player,match);
    }
}
