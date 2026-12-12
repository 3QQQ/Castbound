package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.SlimeRenderer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.monster.Slime;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
final class RangedClient {
    private RangedClient() {}

    @SubscribeEvent
    public static void scope(ComputeFovModifierEvent event) {
        var player = event.getPlayer();
        if (!player.isUsingItem()) return;
        double zoom = RangedTraitEffects.get(player.getUseItem()).zoom();
        if (zoom > 0) event.setNewFovModifier((float)(event.getNewFovModifier() * (1 - zoom)));
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        EntityRendererProvider<ModularProjectile> renderer = context -> new ThrownItemRenderer<>(context, 0.75F, false);
        event.registerEntityRenderer(EquipmentContent.PROJECTILE.get(), renderer);
        event.registerEntityRenderer(EquipmentContent.ARROW_PROJECTILE.get(), renderer);
        event.registerEntityRenderer(EquipmentContent.SLIME_PROJECTILE.get(),ThrownItemRenderer::new);
        event.registerEntityRenderer(ClassicMaterials.blueSlime(), context -> new SlimeRenderer(context) {
            @Override
            public ResourceLocation getTextureLocation(Slime slime) {
                return EquipmentContent.id("textures/entity/blue_slime.png");
            }
        });
    }
}
