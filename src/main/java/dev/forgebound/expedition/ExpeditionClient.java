package dev.forgebound.expedition;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.layers.ElytraLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = dev.forgebound.Forgebound.MOD_ID, value = Dist.CLIENT)
public final class ExpeditionClient {
    private static final ResourceLocation GLIDER = ResourceLocation.fromNamespaceAndPath(Expedition.ID, "textures/entity/travel_glider.png");

    private ExpeditionClient() {}

    @SubscribeEvent
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) {
            PlayerRenderer renderer = event.getSkin(skin);
            if (renderer == null) continue;
            renderer.addLayer(new ElytraLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>(renderer, event.getEntityModels()) {
                @Override
                public boolean shouldRender(ItemStack stack, AbstractClientPlayer player) {
                    return stack.is(Expedition.GLIDER.get());
                }

                @Override
                public ResourceLocation getElytraTexture(ItemStack stack, AbstractClientPlayer player) {
                    return GLIDER;
                }
            });
        }
    }
}
