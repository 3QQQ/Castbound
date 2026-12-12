package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

@EventBusSubscriber(modid = Forgebound.MOD_ID,value = Dist.CLIENT)
final class HelmetClient {
    private static ItemStack zoomedHelmet = ItemStack.EMPTY;

    private HelmetClient() {}

    static void toggleZoom(ItemStack helmet) {
        zoomedHelmet = zoomedHelmet == helmet ? ItemStack.EMPTY : helmet;
    }

    @SubscribeEvent
    public static void fieldOfView(ComputeFovModifierEvent event) {
        var game = Minecraft.getInstance();
        var player = event.getPlayer();
        if (player != game.player || !game.options.getCameraType().isFirstPerson() || player.isSpectator()) return;
        var helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        var optics = HelmetFeatures.optics(helmet);
        if (zoomedHelmet != helmet || optics.zoom() == 0) zoomedHelmet = ItemStack.EMPTY;
        if (player.isUsingItem() && (player.getUseItem().is(Items.SPYGLASS)
                || RangedTraitEffects.get(player.getUseItem()).zoom() > 0)) return;
        event.setNewFovModifier(optics.fieldOfView(event.getNewFovModifier(),!zoomedHelmet.isEmpty()));
    }

    @SubscribeEvent
    public static void draw(RenderGuiEvent.Post event) {
        var game = Minecraft.getInstance();
        var player = game.player;
        if (player == null || player.isSpectator() || game.options.hideGui || game.screen != null
                || !game.options.getCameraType().isFirstPerson()) return;
        var helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        var map = HelmetFeatures.selectedMap(helmet);
        var graphics = event.getGuiGraphics();
        var mapData = MapItem.getSavedData(map,player.level());
        var mapId = map.get(DataComponents.MAP_ID);
        int itemY = 8;
        if (mapId != null && mapData != null) {
            var pose = graphics.pose();
            pose.pushPose();
            pose.translate(8,8,0);
            pose.scale(.5f,.5f,1);
            game.gameRenderer.getMapRenderer().render(pose,graphics.bufferSource(),mapId,mapData,false,LightTexture.FULL_BRIGHT);
            pose.popPose();
            graphics.flush();
            itemY += 68;
        }
        for (int index = 0; index < GearStorage.limits(helmet).display(); index++) {
            var item = HelmetFeatures.displayedItem(helmet,index);
            if (item.isEmpty()) continue;
            int x = 8 + 20*index;
            graphics.renderItem(player,item,x,itemY,index);
            graphics.renderItemDecorations(game.font,item,x,itemY);
        }
    }
}
