package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
final class GearMobilityClient {
    private static boolean previouslyHeld;

    private GearMobilityClient() {}

    @SubscribeEvent
    public static void detectJump(ClientTickEvent.Pre event) {
        var game = Minecraft.getInstance();
        boolean pressed = game.options.keyJump.isDown();
        boolean started = pressed && !previouslyHeld;
        previouslyHeld = pressed;
        var player = game.player;
        if (!started || player == null || game.screen != null || !GearMobility.canAttemptJump(player)) return;
        boolean glidingWins = player.getItemBySlot(EquipmentSlot.CHEST).canElytraFly(player) && !player.isShiftKeyDown();
        if (!glidingWins) PacketDistributor.sendToServer(GearMobility.Jump.INSTANCE);
    }
}
