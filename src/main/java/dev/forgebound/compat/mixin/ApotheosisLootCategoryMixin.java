package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.EquipmentCompatibility;
import dev.shadowsoffire.apotheosis.Apoth;
import dev.shadowsoffire.apotheosis.loot.LootCategory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LootCategory.class, remap = false)
abstract class ApotheosisLootCategoryMixin {
    // Apotheosis handles its per-item data map before the first category predicate.
    @Inject(method = "forItem", at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;"),
            cancellable = true)
    private static void forgebound$equipmentCategory(ItemStack stack, CallbackInfoReturnable<LootCategory> result) {
        var category = EquipmentCompatibility.apotheosisCategory(stack);
        if (category != null) result.setReturnValue(Apoth.BuiltInRegs.LOOT_CATEGORY.get(category));
    }
}
