package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.forgebound.equipment.EquipmentWear;
import dev.forgebound.equipment.MendingMoss;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;
import java.util.function.Predicate;

@Mixin(ExperienceOrb.class)
abstract class MendingMossMixin {
    @WrapOperation(method = "repairPlayerItems", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/enchantment/EnchantmentHelper;getRandomItemWith(Lnet/minecraft/core/component/DataComponentType;Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Predicate;)Ljava/util/Optional;"), require = 1)
    private Optional<EnchantedItemInUse> forgebound$selectRestockableGear(DataComponentType<?> effect,LivingEntity wearer,
            Predicate<ItemStack> eligible,Operation<Optional<EnchantedItemInUse>> original,@Local(argsOnly = true) ServerPlayer player) {
        return original.call(effect,wearer,eligible.and(stack -> EquipmentWear.automaticRepairRoom(player.serverLevel(),stack)>0));
    }

    @WrapOperation(method = "repairPlayerItems", at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"), require = 1)
    private int forgebound$limitMendingWear(int points,int wear,Operation<Integer> original,
                                         @Local ItemStack gear,@Local(argsOnly = true) ServerPlayer player) {
        return original.call(points,EquipmentWear.automaticRepairRoom(player.serverLevel(),gear));
    }

    @WrapOperation(method = "repairPlayerItems", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;setDamageValue(I)V"), require = 1)
    private void forgebound$restoreMendedGear(ItemStack gear,int wear,Operation<Void> original) {
        int previousWear = gear.getDamageValue();
        original.call(gear,wear);
        EquipmentWear.finishExternalRepair(gear,previousWear);
    }

    @WrapOperation(method = "playerTouch", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;giveExperiencePoints(I)V"))
    private void forgebound$storeMossExperience(Player player,int amount,Operation<Void> original) {
        int remaining = MendingMoss.capture(player,amount);
        if (remaining > 0) original.call(player,remaining);
    }
}
