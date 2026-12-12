package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.List;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
final class WorkshopShowcaseClient {
    private static List<ItemStack> displayed = List.of();

    private WorkshopShowcaseClient() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        var listener = client.getConnection();
        if (listener == null || client.player == null || client.level == null) return;
        var examples = WorkshopShowcase.received(listener.getConnection());
        if (displayed == examples) return;
        displayed = examples;
        WorkshopCreativeTab.refreshExamples(new CreativeModeTab.ItemDisplayParameters(client.level.enabledFeatures(),
                client.player.canUseGameMasterBlocks(), client.level.registryAccess()), examples);
        if (client.screen instanceof CreativeModeInventoryScreen screen) screen.resize(client, screen.width, screen.height);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        displayed = List.of();
        WorkshopCreativeTab.clearExamples();
    }
}
