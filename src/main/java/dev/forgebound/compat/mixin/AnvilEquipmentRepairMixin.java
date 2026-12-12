package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.equipment.EquipmentWear;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AnvilMenu.class)
abstract class AnvilEquipmentRepairMixin extends ItemCombinerMenu {
    protected AnvilEquipmentRepairMixin(MenuType<?> type,int id,Inventory inventory,ContainerLevelAccess access) {
        super(type,id,inventory,access);
    }

    @WrapOperation(method = "createResult", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/Item;isValidRepairItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z"), require = 1)
    private boolean forgebound$travelerRepairStock(Item item,ItemStack base,ItemStack stock,Operation<Boolean> original) {
        return player.level() instanceof ServerLevel level
                ? EquipmentWear.anvilMaterial(level,base,stock,() -> original.call(item,base,stock)) : original.call(item,base,stock);
    }

    @Inject(method = "createResult", at = @At("RETURN"), require = 1)
    private void forgebound$restoreRepairedPreview(CallbackInfo callback) {
        if (player.level() instanceof ServerLevel) EquipmentWear.finishAnvilRepair(inputSlots.getItem(0),resultSlots.getItem(0));
    }
}
