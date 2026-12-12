package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.EquipmentWear;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(ItemStack.class)
abstract class ModularWearMixin {
    @Inject(method = "hurtAndBreak(ILnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void forgebound$applyModularWear(int amount, ServerLevel level, LivingEntity holder,
                                            Consumer<Item> broken, CallbackInfo callback) {
        if (EquipmentWear.handleNativeWear(level, (ItemStack)(Object)this, holder, amount)) callback.cancel();
    }
}
