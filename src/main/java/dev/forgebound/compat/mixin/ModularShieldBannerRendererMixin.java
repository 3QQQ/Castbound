package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.forgebound.equipment.EquipmentDecorations;
import dev.forgebound.equipment.DefenseClient;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockEntityWithoutLevelRenderer.class)
abstract class ModularShieldBannerRendererMixin {
    @WrapOperation(method = "renderByItem",at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z"))
    private boolean forgebound$renderDecoratedShield(ItemStack stack,Item kind,Operation<Boolean> original) {
        return original.call(stack,kind) || kind == Items.SHIELD && EquipmentDecorations.hasBanner(stack);
    }

    @WrapOperation(method = "renderByItem",at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/geom/ModelPart;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;II)V"))
    private void forgebound$tintShieldHandle(ModelPart part, PoseStack pose, VertexConsumer buffer, int light, int overlay,
                                            Operation<Void> original, @Local(argsOnly = true) ItemStack stack) {
        int color = EquipmentDecorations.hasBanner(stack) ? DefenseClient.shieldHandleColor(stack) : -1;
        if (color == -1) original.call(part,pose,buffer,light,overlay);
        else part.render(pose,buffer,light,overlay,color);
    }
}
