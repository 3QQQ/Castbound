package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.forgebound.equipment.EquipmentContent;
import dev.shadowsoffire.apotheosis.AdventureEvents;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = AdventureEvents.class, remap = false)
abstract class ApotheosisProjectileMixin {
    @ModifyExpressionValue(method = "fireProjectile", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getUseItem()Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack forgebound$useProjectileWeapon(ItemStack held, EntityJoinLevelEvent event) {
        var weapon = forgebound$modularWeapon(event);
        return weapon.isEmpty() ? held : weapon;
    }

    @Inject(method = "fireProjectile", at = @At("HEAD"), cancellable = true)
    private void forgebound$keepSavedProjectileEffects(EntityJoinLevelEvent event, CallbackInfo callback) {
        if (event.loadedFromDisk() && !forgebound$modularWeapon(event).isEmpty()) callback.cancel();
    }

    private static ItemStack forgebound$modularWeapon(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof AbstractArrow arrow) {
            var weapon = arrow.getWeaponItem();
            if (weapon != null && EquipmentContent.gearKind(weapon) != null) return weapon;
        }
        return ItemStack.EMPTY;
    }
}
