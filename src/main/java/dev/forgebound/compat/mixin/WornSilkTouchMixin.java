package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.ToolHarvestModifiers;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.Map;

@Mixin(LootParams.Builder.class)
abstract class WornSilkTouchMixin {
    @ModifyArg(method = "create",at = @At(value = "INVOKE",target =
            "Lnet/minecraft/world/level/storage/loot/LootParams;<init>(Lnet/minecraft/server/level/ServerLevel;Ljava/util/Map;Ljava/util/Map;F)V"),index = 1)
    private Map<LootContextParam<?>,Object> forgebound$wornSilkTouch(Map<LootContextParam<?>,Object> parameters) {
        return ToolHarvestModifiers.withWornSilkTouch(parameters);
    }
}
