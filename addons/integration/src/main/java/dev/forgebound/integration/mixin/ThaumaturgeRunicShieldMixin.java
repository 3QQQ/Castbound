package dev.forgebound.integration.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.integration.RunicArmor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Uses the provider's own absorption and recharge, with 4R owning Forgebound charge when both are present. */
@Pseudo
@Mixin(targets = "com.leclowndu93150.thaumaturge.content.equipment.runic.RunicShielding",remap = false)
abstract class ThaumaturgeRunicShieldMixin {
    @WrapOperation(method = "worn",at = @At(value = "INVOKE",target =
            "Lcom/leclowndu93150/thaumaturge/content/infusion/InfusionRunicAugmentRecipe;charge(Lnet/minecraft/world/item/ItemStack;)I"),
            require = 0)
    private static int forgebound$effectiveRunicCharge(ItemStack stack,Operation<Integer> original,ServerPlayer player) {
        int charge = original.call(stack);
        int rank = RunicArmor.rank(stack);
        if (rank == 0) return charge;
        return charge - rank + (RunicArmor.usesThaumcraftShield() ? 0 : RunicArmor.capacity(player,stack));
    }
}
