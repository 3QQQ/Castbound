package dev.forgebound.equipment;

import com.mojang.blaze3d.platform.InputConstants;
import dev.forgebound.Forgebound;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
public final class GearStorageClient {
    private static final KeyMapping LEGS = new KeyMapping("key.forgebound.leggings_interaction",
            InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_I,"key.categories.forgebound");
    private static final KeyMapping CHEST = new KeyMapping("key.forgebound.chest_interaction",
            InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_U,"key.categories.forgebound");
    private static final KeyMapping GOGGLES = new KeyMapping("key.forgebound.toggle_goggles",
            InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_G,"key.categories.forgebound");
    private static final KeyMapping HELMET = new KeyMapping("key.forgebound.helmet_interaction",
            InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_H,"key.categories.forgebound");
    private static final KeyMapping HELD = new KeyMapping("key.forgebound.held_equipment",
            InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_J,"key.categories.forgebound");

    private GearStorageClient() {}

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(LEGS);
        event.register(CHEST);
        event.register(GOGGLES);
        event.register(HELMET);
        event.register(HELD);
    }

    @SubscribeEvent
    public static void armorKeys(ClientTickEvent.Post event) {
        boolean useLegs = LEGS.consumeClick();
        boolean useChest = CHEST.consumeClick();
        boolean toggleGoggles = GOGGLES.consumeClick();
        boolean useHelmet = HELMET.consumeClick();
        boolean useHeld = HELD.consumeClick();
        if (!useLegs && !useChest && !toggleGoggles && !useHelmet && !useHeld) return;
        var game = Minecraft.getInstance();
        var player = game.player;
        if (player == null || player.isSpectator() || game.screen != null) return;
        var held = player.getMainHandItem();
        if (useHeld) {
            if (Screen.hasAltDown() && MaterialUtilities.hands(held).throwSpeed() > 0) send(GearStorage.Action.THROW_HELD);
            else if (Screen.hasControlDown() && GearStorage.limits(held).slime() > 0) send(GearStorage.Action.CYCLE_SLIME);
            else if (GearStorage.limits(held).crafting() >= 2 || GearStorage.hasHeldStorage(held)) send(GearStorage.Action.HELD_ACCESS);
        }
        if (toggleGoggles && EquipmentContent.gearKind(player.getItemBySlot(EquipmentSlot.HEAD)) == ToolKind.PLATE_HELMET)
            send(GearStorage.Action.TOGGLE_GOGGLES);
        var helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        if (useHelmet && EquipmentContent.gearKind(helmet) == ToolKind.PLATE_HELMET) {
            switch (HelmetFeatures.input(helmet,Screen.hasControlDown(),Screen.hasShiftDown(),Screen.hasAltDown())) {
                case STORAGE -> { if (GearStorage.active(helmet)) send(GearStorage.Action.OPEN_HEAD); }
                case CYCLE_MAP -> send(GearStorage.Action.CYCLE_HEAD_MAP);
                case ZOOM -> HelmetClient.toggleZoom(helmet);
                case FLUID -> send(GearStorage.Action.DRINK_HELMET);
            }
        }
        if (useLegs) {
            var legs = player.getItemBySlot(EquipmentSlot.LEGS);
            if (Screen.hasShiftDown() && GearStorage.active(legs)) send(GearStorage.Action.OPEN_LEGS);
            else if (Screen.hasControlDown() && GearStorage.limits(legs).belt() > 0) send(GearStorage.Action.SWAP_BELT);
            else if (GearStorage.limits(legs).strap() > 0) send(GearStorage.Action.SWAP_STRAP);
            else if (GearStorage.limits(legs).belt() > 0) send(GearStorage.Action.SWAP_BELT);
        }
        if (useChest) {
            var chest = player.getItemBySlot(EquipmentSlot.CHEST);
            if (Screen.hasShiftDown() && GearStorage.active(chest)) send(GearStorage.Action.OPEN_CHEST);
            else if (player.getMainHandItem().isEmpty() && GearStorage.limits(chest).sleeves() > 0)
                send(GearStorage.Action.THROW_SLEEVE);
        }
    }

    @SubscribeEvent
    public static void attackKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack() || event.getHand() != InteractionHand.MAIN_HAND) return;
        var game = Minecraft.getInstance();
        var player = game.player;
        if (player == null || player.isSpectator() || game.screen != null) return;
        if (Screen.hasAltDown() && HandheldCombat.offhandMode(player) != OffhandCooldown.Mode.NONE) {
            event.setCanceled(true);
            event.setSwingHand(false);
            send(GearStorage.Action.OFFHAND_STRIKE);
            return;
        }
        if (RangedUse.leftFireReady(player)) {
            event.setCanceled(true);
            event.setSwingHand(false);
            send(GearStorage.Action.FIRE_CROSSBOW);
            return;
        }
        var tool = player.getMainHandItem();
        var kind = EquipmentContent.gearKind(tool);
        if (kind != ToolKind.SHORTBOW && kind != ToolKind.LONGBOW) return;
        boolean open = player.isShiftKeyDown();
        if (open ? !GearStorage.active(tool) : GearStorage.limits(tool).trick() == 0) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        send(open ? GearStorage.Action.ACCESS : GearStorage.Action.CYCLE);
    }

    public static float attackProgress(float vanilla) {
        var player = Minecraft.getInstance().player;
        var received = cooldown(player);
        if (received == null) return vanilla;
        if (player.isUsingItem() || !GearStorage.canInteract(player)) return 0;
        return received.sample().progress(player.tickCount - received.tick(),HandheldCombat.attackTicks(player),0);
    }

    public static float attackDelay(float vanilla) {
        var received = cooldown(Minecraft.getInstance().player);
        return received == null ? vanilla : received.sample().vanillaDelay();
    }

    private static OffhandCooldown.Received cooldown(net.minecraft.client.player.LocalPlayer player) {
        if (player == null || !Screen.hasAltDown() || Minecraft.getInstance().screen != null) return null;
        return OffhandCooldown.received(player.connection.getConnection(),player);
    }

    private static void send(GearStorage.Action action) { PacketDistributor.sendToServer(new GearStorage.Input(action)); }
}
