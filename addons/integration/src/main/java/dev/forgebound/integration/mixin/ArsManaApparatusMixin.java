package dev.forgebound.integration.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.forgebound.integration.ArsManaArmor;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.crafting.recipes.EnchantmentRecipe",remap = false)
abstract class ArsManaApparatusMixin {
    @Shadow public abstract ResourceKey<Enchantment> enchantmentKey();
    @Shadow public abstract int enchantLevel();

    @WrapOperation(method = "doesReagentMatch",at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/enchantment/ItemEnchantments;getLevel(Lnet/minecraft/core/Holder;)I"),require = 0)
    private int forgebound$paidManaRank(ItemEnchantments levels,Holder<Enchantment> enchantment,Operation<Integer> nativeLevel,
                                       @Local ItemStack catalyst) {
        return ArsManaArmor.managed(catalyst,enchantmentKey())
                ? ArsManaArmor.level(catalyst,enchantmentKey()) : nativeLevel.call(levels,enchantment);
    }

    @WrapOperation(method = "doesReagentMatch",at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/enchantment/Enchantment;canEnchant(Lnet/minecraft/world/item/ItemStack;)Z"),require = 0)
    private boolean forgebound$manaArmorEligibility(Enchantment enchantment,ItemStack stack,Operation<Boolean> nativeCheck,
                                                    @Local(argsOnly = true) Level level) {
        return ArsManaArmor.managed(stack,enchantmentKey()) ? ArsManaArmor.accepts(level,stack,enchantmentKey(),enchantLevel())
                : nativeCheck.call(enchantment,stack);
    }

    @Inject(method = "assemble(Lcom/hollingsworth/arsnouveau/common/crafting/recipes/ApparatusRecipeInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("RETURN"),cancellable = true,require = 0)
    private void forgebound$settleManaUpgrade(CallbackInfoReturnable<ItemStack> result,@Local(ordinal = 0) ItemStack catalyst) {
        if (ArsManaArmor.managed(catalyst,enchantmentKey())) {
            result.setReturnValue(ArsManaArmor.apply(catalyst,result.getReturnValue(),enchantmentKey(),enchantLevel()));
        }
    }
}
