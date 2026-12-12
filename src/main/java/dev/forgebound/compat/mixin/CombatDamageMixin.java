package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.equipment.DefenseCombat;
import dev.forgebound.equipment.MaterialMemory;
import dev.forgebound.equipment.MaterialRewardTraits;
import dev.forgebound.equipment.MaterialStrikeTraits;
import dev.forgebound.equipment.WearerMaterialTraits;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

/** Resolve equipment effects at the completion of each native damage stage. */
@Mixin(value = CommonHooks.class, remap = false)
abstract class CombatDamageMixin {
    @Inject(method = "onLivingDamagePre", at = @At("RETURN"), cancellable = true, require = 1)
    private static void forgebound$finishDamagePre(LivingEntity defender, DamageContainer damage,
                                                    CallbackInfoReturnable<Float> callback) {
        float amount = callback.getReturnValueF();
        float prepared = MaterialStrikeTraits.preparePayment(defender, damage, amount);
        float remaining = WearerMaterialTraits.chargeCoatings(defender, damage.getSource(), prepared);
        if (remaining != amount) {
            damage.setNewDamage(remaining);
            callback.setReturnValue(remaining);
        }
    }

    @Inject(method = "onLivingDamagePost", at = @At("HEAD"), require = 1)
    private static void forgebound$commitDamageCosts(LivingEntity defender, DamageContainer damage, CallbackInfo callback) {
        MaterialStrikeTraits.commitPayment(damage);
    }

    @Inject(method = "onLivingDeath", at = @At("RETURN"), cancellable = true, require = 1)
    private static void forgebound$finishDeath(LivingEntity victim, DamageSource source, CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValueZ()) return;
        if (WearerMaterialTraits.preventDeath(victim,source)) {
            callback.setReturnValue(true);
            return;
        }
        MaterialRewardTraits.confirmDeath(victim, source);
        MaterialMemory.confirmDeath(victim);
    }

    @Inject(method = "onLivingKnockBack", at = @At("RETURN"), require = 1)
    private static void forgebound$finishKnockback(CallbackInfoReturnable<LivingKnockBackEvent> callback) {
        WearerMaterialTraits.finishKnockback(callback.getReturnValue());
    }

    @WrapOperation(method = "onLivingFall", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;"),
            require = 1)
    private static Event forgebound$finishLanding(IEventBus bus, Event event, Operation<Event> post) {
        var resolved = post.call(bus,event);
        if (resolved instanceof LivingFallEvent landing && !landing.isCanceled()) WearerMaterialTraits.finishLanding(landing);
        return resolved;
    }

    @Inject(method = "onLivingDrops", at = @At("RETURN"), require = 1)
    private static void forgebound$finishLivingDrops(LivingEntity victim, DamageSource source, Collection<ItemEntity> drops,
                                                    boolean recentlyHit, CallbackInfoReturnable<Boolean> callback) {
        MaterialRewardTraits.finishDrops(victim, source, drops, !callback.getReturnValueZ());
    }

    @Inject(method = "onDamageBlock", at = @At("RETURN"), require = 1)
    private static void forgebound$finishShieldBlock(CallbackInfoReturnable<LivingShieldBlockEvent> callback) {
        DefenseCombat.finishBlock(callback.getReturnValue());
    }
}
