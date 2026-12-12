package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.EquipmentUseTime;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class EquipmentUseDurationMixin implements EquipmentUseTime.Access {
    @Shadow private ItemStack useItem;
    @Shadow private int useItemRemaining;
    @Unique private EquipmentUseTime.Started forgebound$startedUse;

    @Inject(method = {"startUsingItem", "onSyncedDataUpdated"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/entity/LivingEntity;useItemRemaining:I",
            opcode = Opcodes.PUTFIELD, ordinal = 0, shift = At.Shift.AFTER), require = 2)
    private void forgebound$captureUseTime(CallbackInfo callback) {
        forgebound$startedUse = useItemRemaining > 0 && EquipmentContent.gearKind(useItem) != null
                ? new EquipmentUseTime.Started(useItem, useItemRemaining) : null;
    }

    @Inject(method = "stopUsingItem", at = @At("RETURN"))
    private void forgebound$clearUseTime(CallbackInfo callback) {
        forgebound$startedUse = null;
    }

    @ModifyExpressionValue(method = "getTicksUsingItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getUseDuration(Lnet/minecraft/world/entity/LivingEntity;)I"))
    private int forgebound$elapsedFromAcceptedDuration(int nominal) {
        return forgebound$useDuration(nominal);
    }

    @ModifyExpressionValue(method = "isBlocking", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/Item;getUseDuration(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;)I"))
    private int forgebound$blockFromAcceptedDuration(int nominal) {
        return forgebound$useDuration(nominal);
    }

    @Unique
    private int forgebound$useDuration(int nominal) {
        if (forgebound$startedUse == null) return nominal;
        return forgebound$startedUse.stack() == useItem ? forgebound$startedUse.duration() : useItemRemaining;
    }

    @Override public EquipmentUseTime.Started forgebound$currentUse() { return forgebound$startedUse; }
}
