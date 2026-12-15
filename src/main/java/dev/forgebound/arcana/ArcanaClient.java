package dev.forgebound.arcana;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

@EventBusSubscriber(modid = dev.forgebound.Forgebound.MOD_ID, value = Dist.CLIENT)
final class ArcanaClient {
    private ArcanaClient() {}

    @SubscribeEvent
    public static void register(RegisterClientExtensionsEvent event) {
        event.registerFluidType(new IClientFluidTypeExtensions() {
            @Override public ResourceLocation getStillTexture() { return ResourceLocation.parse("forgebound:block/metallurgy/liquid_gold"); }
            @Override public ResourceLocation getFlowingTexture() { return ResourceLocation.parse("forgebound:block/metallurgy/liquid_gold_flow"); }
            @Override public int getTintColor() { return 0xFFD6B6FF; }
        }, Arcana.ASTRAL_TYPE.get());
    }
}
