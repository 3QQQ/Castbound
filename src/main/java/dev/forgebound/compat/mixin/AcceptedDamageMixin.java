package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.forgebound.equipment.DefenseCombat;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.WearerMaterialTraits;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Stack;

@Mixin(LivingEntity.class)
abstract class AcceptedDamageMixin {
    @Shadow protected Stack<DamageContainer> damageContainers;

    @WrapOperation(method = "hurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;hurtHelmet(Lnet/minecraft/world/damagesource/DamageSource;F)V"),
            require = 1)
    private void forgebound$holdHelmetWear(LivingEntity defender, DamageSource source, float amount, Operation<Void> original,
                                          @Share("helmetWear") LocalRef<Runnable> pending) {
        var helmet = defender.getItemBySlot(EquipmentSlot.HEAD);
        if (EquipmentContent.gearKind(helmet) == null) {
            original.call(defender,source,amount);
            return;
        }
        pending.set(() -> {
            if (defender.getItemBySlot(EquipmentSlot.HEAD) == helmet) original.call(defender,source,amount);
        });
    }

    // The stronger-hit branch has accepted its invulnerability reduction. The regular branch
    // is about to update lastHurt and the invulnerability timer for a new hit.
    @Inject(method = "hurt", at = {
            @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/damagesource/DamageContainer;setReduction(Lnet/neoforged/neoforge/common/damagesource/DamageContainer$Reduction;F)V",
                    ordinal = 0, shift = At.Shift.AFTER),
            @At(value = "FIELD", target = "Lnet/minecraft/world/entity/LivingEntity;lastHurt:F",
                    opcode = Opcodes.PUTFIELD, ordinal = 1)
    }, cancellable = true, require = 2)
    private void forgebound$defendAcceptedHit(DamageSource source, float amount, CallbackInfoReturnable<Boolean> callback,
                                            @Share("helmetWear") LocalRef<Runnable> pending) {
        var damage = damageContainers.peek();
        float remaining = damage.getNewDamage();
        if (remaining <= 0) return;
        var defender = (LivingEntity) (Object) this;
        if (WearerMaterialTraits.evadeAcceptedHit(defender, source, remaining)
                || DefenseCombat.deflectSignArrow(defender, source, remaining)) {
            damageContainers.remove(damage);
            callback.setReturnValue(false);
        } else if (pending.get() != null) {
            pending.get().run();
        }
    }
}
