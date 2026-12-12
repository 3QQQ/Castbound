package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalFloatRef;
import dev.forgebound.equipment.WearerMaterialTraits;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class EquipmentProtectionMixin {
    @ModifyExpressionValue(method = "getDamageAfterMagicAbsorb", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getDamageProtection(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;)F"),
            require = 1)
    private float forgebound$equipmentProtection(float vanilla, DamageSource source, float damage,
                                                  @Share("protectionCap") LocalFloatRef protectionCap) {
        if (!((Object)this instanceof ServerPlayer player)) return vanilla;
        var protection = WearerMaterialTraits.enchantmentProtection(player,source);
        protectionCap.set(protection.capBonus());
        return vanilla + protection.points();
    }

    @WrapOperation(method = "getDamageAfterMagicAbsorb", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/damagesource/CombatRules;getDamageAfterMagicAbsorb(FF)F"), require = 1)
    private float forgebound$extendedCap(float damage, float points, Operation<Float> original,
                                         @Share("protectionCap") LocalFloatRef protectionCap) {
        float vanillaCap = WearerMaterialTraits.BASE_PROTECTION_CAP;
        float bonus = protectionCap.get();
        if (points <= vanillaCap || bonus <= 0 || ModList.get().isLoaded("apothic_attributes")) return original.call(damage,points);
        float cap = vanillaCap + bonus * WearerMaterialTraits.PROTECTION_POINTS;
        return damage * (1 - Math.min(points,cap) / WearerMaterialTraits.PROTECTION_POINTS);
    }
}
