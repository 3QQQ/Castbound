package dev.forgebound.integration.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.integration.IronOrbArmor;
import dev.forgebound.integration.IronSpellImbuement;
import dev.forgebound.integration.IronUpgradeViews;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.gui.arcane_anvil.ArcaneAnvilMenu",remap = false)
abstract class IronArcaneAnvilMixin {
    @Shadow @Final private List<ItemStack> additionalDrops;

    @WrapMethod(method = "createResult",require = 0)
    private void forgebound$readPaidReceipts(Operation<Void> original) {
        IronUpgradeViews.withReceipts(original::call);
    }

    @Inject(method = "createResult",at = @At("RETURN"),require = 0)
    private void forgebound$settlePortableOrbs(CallbackInfo callback) {
        var menu = (AbstractContainerMenu)(Object)this;
        var base = menu.getSlot(0).getItem();
        var material = menu.getSlot(1).getItem();
        var result = menu.getSlot(2);
        var preview = result.getItem();
        if (preview.isEmpty() || EquipmentContent.gearKind(base) == null) return;

        ItemStack committed;
        if (IronOrbArmor.isOrb(material)) {
            committed = IronOrbArmor.applied(base,material,preview);
        } else if (IronSpellImbuement.isScroll(material)) {
            committed = IronSpellImbuement.applied(base,material,preview);
        } else return;
        if (committed == preview) return;
        if (committed.isEmpty()) additionalDrops.clear();
        result.set(committed);
    }
}
