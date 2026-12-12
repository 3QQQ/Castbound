package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.equipment.WearerMaterialTraits;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.shadowsoffire.apothic_attributes.api.ALCombatRules", remap = false)
abstract class ApothicProtectionMixin {
    @Unique private static final float forgebound$baseLimit = .85F;
    @Unique private static final float forgebound$protectionPerPoint = .025F;

    /** Adjusts the stock cap after Apothic Attributes applies protection shred and penetration. */
    @WrapOperation(method = "getDamageAfterProtection", at = @At(value = "INVOKE",
            target = "Ldev/shadowsoffire/apothic_attributes/api/ALCombatRules;getProtDamageReduction(F)F", remap = false),
            remap = false)
    private static float forgebound$extendStockCap(float points, Operation<Float> original,
                                                   LivingEntity wearer, DamageSource source) {
        float remaining = original.call(points);
        float protection = points * forgebound$protectionPerPoint;
        if (protection <= forgebound$baseLimit || !(wearer instanceof ServerPlayer player)
                || ApothicProtectionConfigAccess.forgebound$protectionExpression().isPresent()) return remaining;
        float bonus = WearerMaterialTraits.enchantmentProtection(player,source).capBonus();
        if (bonus <= 0) return remaining;
        float cap = Math.min(.95F,forgebound$baseLimit + bonus);
        return Math.min(remaining,1 - Math.min(protection,cap));
    }
}
