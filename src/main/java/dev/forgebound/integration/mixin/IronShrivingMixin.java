package dev.forgebound.integration.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.forgebound.integration.IronOrbArmor;
import dev.forgebound.integration.IronSpellImbuement;
import dev.forgebound.integration.IronUpgradeViews;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Settles the same portable receipts whenever the provider accepts a Shriving Stone. */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.api.util.Utils",remap = false)
abstract class IronShrivingMixin {
    @WrapMethod(method = "handleShriving",require = 0)
    private static ItemStack forgebound$readPaidReceipts(ItemStack stack,Operation<ItemStack> original) {
        return IronUpgradeViews.withReceipts(() -> original.call(stack));
    }

    @Inject(method = "handleShriving",at = @At("RETURN"),cancellable = true,require = 0)
    private static void forgebound$recoverSlots(ItemStack original,CallbackInfoReturnable<ItemStack> result) {
        var preview = result.getReturnValue();
        if (preview.isEmpty()) return;
        var committed = IronOrbArmor.managed(original) ? IronOrbArmor.shriven(preview) : preview;
        if (!committed.isEmpty() && IronSpellImbuement.managed(original)) committed = IronSpellImbuement.shriven(committed);
        if (committed != preview) result.setReturnValue(committed);
    }
}
