package dev.forgebound.integration.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentActions;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets a spiritual blade qualify for the Lich's own magic shield reaction. */
@Pseudo
@Mixin(targets = "twilightforest.entity.boss.Lich", remap = false)
abstract class TwilightLichSpiritMixin {
    @Unique private static final ResourceLocation forgebound$spirit = ResourceLocation.fromNamespaceAndPath("forgebound_integration", "spirit");
    @Unique private static final ResourceLocation forgebound$lichShields = ResourceLocation.fromNamespaceAndPath("twilightforest", "breaks_lich_shields");

    @WrapOperation(method = "hurt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/damagesource/DamageSource;is(Lnet/minecraft/tags/TagKey;)Z"), require = 0)
    private boolean forgebound$qualifySpiritStrike(DamageSource source, TagKey<DamageType> tag, Operation<Boolean> original,
                                                 @Share("forgebound$spiritWear") LocalRef<ItemStack> spiritWear) {
        if (original.call(source, tag)) return true;
        if (!tag.location().equals(forgebound$lichShields) || !source.is(DamageTypes.PLAYER_ATTACK)
                || !(source.getEntity() instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return false;
        var attack = EquipmentActions.playerAttack(source);
        if (attack == null || attack.ranged() || !EquipmentContent.isWorkingGear(attack.gear())
                || !ForgeboundApi.traitLevels(player.serverLevel(), attack.gear()).containsKey(forgebound$spirit)) return false;
        var registry = player.serverLevel().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE);
        if (registry.getHolder(DamageTypes.MAGIC).filter(holder -> holder.is(tag)).isEmpty()) return false;
        spiritWear.set(attack.gear());
        return true;
    }

    @Inject(method = "hurt", at = @At(value = "INVOKE", target = "Ltwilightforest/entity/boss/Lich;setShieldStrength(I)V",
            shift = At.Shift.AFTER), require = 0)
    private void forgebound$wearBladeOnShieldBreak(DamageSource source, float damage, CallbackInfoReturnable<Boolean> result,
                                                 @Share("forgebound$spiritWear") LocalRef<ItemStack> spiritWear) {
        var gear = spiritWear.get();
        if (gear != null && source.getEntity() instanceof ServerPlayer player) EquipmentContent.spendGearWear(gear, player, 1);
    }
}
