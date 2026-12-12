package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.MaterialWearActions;
import dev.forgebound.equipment.EquipmentContent;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Both the classic wear path and vanilla's ownerless ItemStack wear pass through this step once. */
@Mixin(EnchantmentHelper.class)
abstract class MaterialDurabilityMixin {
    @WrapOperation(method = "getRandomItemWith", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getOrDefault(Lnet/minecraft/core/component/DataComponentType;Ljava/lang/Object;)Ljava/lang/Object;"), require = 1)
    private static Object forgebound$includeGameplayMending(ItemStack stack,DataComponentType<?> component,Object fallback,
            Operation<Object> original,@Local(argsOnly = true) DataComponentType<?> effect,@Local(argsOnly = true) LivingEntity owner) {
        var kind = EquipmentContent.gearKind(stack);
        if (effect == EnchantmentEffectComponents.REPAIR_WITH_XP && kind != null && !kind.hasReserve()) {
            return stack.getAllEnchantments(owner.registryAccess().lookupOrThrow(Registries.ENCHANTMENT));
        }
        return original.call(stack,component,fallback);
    }

    @Inject(method = "processDurabilityChange", at = @At("RETURN"), cancellable = true)
    private static void forgebound$saveMaterialWear(ServerLevel level, ItemStack stack, int damage, CallbackInfoReturnable<Integer> result) {
        int wear = result.getReturnValueI();
        if (wear > 0) {
            int remaining = MaterialWearActions.preserve(level,stack,wear,level.random);
            if (remaining != wear) result.setReturnValue(remaining);
        }
    }
}
