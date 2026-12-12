package dev.forgebound.metallurgy;

import dev.forgebound.Forgebound;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
public final class MetallurgyClient {
    private MetallurgyClient() {}

    @SubscribeEvent
    public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(MetallurgyContent.MELTER_MENU.get(), MelterScreen::new);
        event.register(MetallurgyContent.SMELTERY_MENU.get(), SmelteryScreen::new);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(MetallurgyContent.MELTER_ENTITY.get(), MetalStationRenderer::new);
        event.registerBlockEntityRenderer(MetallurgyContent.TANK_ENTITY.get(), MetalStationRenderer::new);
        event.registerBlockEntityRenderer(MetallurgyContent.CASTING_ENTITY.get(), MetalStationRenderer::new);
        event.registerBlockEntityRenderer(MetallurgyContent.CHANNEL_ENTITY.get(), MetalStationRenderer::new);
        event.registerBlockEntityRenderer(MetallurgyContent.SMELTERY_ENTITY.get(), MetalStationRenderer::new);
    }

    public static void registerDeepTankRenderer(EntityRenderersEvent.RegisterRenderers event, BlockEntityType<DeepTankBlockEntity> type) {
        event.registerBlockEntityRenderer(type, MetalStationRenderer::new);
    }

    @SubscribeEvent
    public static void registerFluids(RegisterClientExtensionsEvent event) {
        for (var metal : MetallurgyContent.METALS) {
            registerMetal(event,metal);
        }
    }

    public static void registerMetal(RegisterClientExtensionsEvent event, MetallurgyContent.Metals metal) {
        registerMetal(event,metal,0xFFFFFFFF);
    }

    public static void registerMetal(RegisterClientExtensionsEvent event, MetallurgyContent.Metals metal, int tint) {
            var still = MetallurgyContent.id("block/metallurgy/liquid_" + metal.texture);
            var flowing = MetallurgyContent.id("block/metallurgy/liquid_" + metal.texture + "_flow");
            event.registerFluidType(new IClientFluidTypeExtensions() {
                @Override public ResourceLocation getStillTexture() { return still; }
                @Override public ResourceLocation getFlowingTexture() { return flowing; }
                @Override public int getTintColor() { return tint; }
            }, metal.type.get());
    }
}
