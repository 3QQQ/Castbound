package dev.forgebound.highoven;

import dev.forgebound.metallurgy.MetallurgyClient;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = Metallurgy.ID, value = Dist.CLIENT)
final class HighOvenClient {
    @SubscribeEvent
    public static void fluids(net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent event) {
        MetallurgyClient.registerMetal(event,Metallurgy.SUPERALLOY,0xFF6290B5);
    }
    @SubscribeEvent
    public static void charges(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Item event) {
        var items=net.minecraft.core.registries.BuiltInRegistries.ITEM;
        event.register((stack, layer) -> 0xFFFF9858, items.get(Metallurgy.id("heated_steel_pickaxe_head")));
        event.register((stack, layer) -> 0xFF635758, items.get(Metallurgy.id("packed_steel_pickaxe_head")));
    }
    private HighOvenClient() {}

    @SubscribeEvent public static void screens(RegisterMenuScreensEvent event) {
        event.register(Metallurgy.OVEN_MENU.get(), Screen::new);
        event.register(Metallurgy.REFINING_MENU.get(), Screen::new);
    }

    @SubscribeEvent public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        MetallurgyClient.registerDeepTankRenderer(event, Metallurgy.DEEP_TANK_ENTITY.get());
    }

    private static final class Screen extends AbstractContainerScreen<HighOvenMenu> {
        private static final ResourceLocation FURNACE = ResourceLocation.withDefaultNamespace("textures/gui/container/blast_furnace.png");
        private static final ResourceLocation FLAME = ResourceLocation.withDefaultNamespace("container/blast_furnace/lit_progress");
        private static final ResourceLocation ARROW = ResourceLocation.withDefaultNamespace("container/blast_furnace/burn_progress");

        Screen(HighOvenMenu menu, Inventory inventory, Component title) { super(menu, inventory, title); }

        @Override protected void renderBg(GuiGraphics graphics, float partial, int mouseX, int mouseY) {
            graphics.blit(FURNACE, leftPos, topPos, 0, 0, imageWidth, imageHeight);
            if (menu.isLit()) {
                int flame = (int) Math.ceil(menu.getLitProgress() * 14);
                graphics.blitSprite(FLAME, 14, 14, 0, 14 - flame, leftPos + 56, topPos + 50 - flame, 14, flame);
            }
            int progress = (int) Math.ceil(menu.getBurnProgress() * 24);
            if (progress > 0) graphics.blitSprite(ARROW, 24, 16, 0, 0, leftPos + 79, topPos + 34, progress, 16);
        }

        @Override protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
            super.renderLabels(graphics, mouseX, mouseY);
            var status=menu.status();
            var reading=Component.translatable("forgebound_metallurgy.heat",status.heat());
            int temperatureX=166-font.width(reading);
            if (status.heat()>0) graphics.drawString(font,reading,temperatureX,65,0x404040,false);
            var phase=status.name();
            if (8+font.width(phase)<temperatureX-4) graphics.drawString(font,phase,8,65,status.blocked() ? 0x902222 : 0x404040,false);
        }

        @Override public void render(GuiGraphics graphics, int x, int y, float delta) {
            renderBackground(graphics, x, y, delta);
            super.render(graphics, x, y, delta);
            if (isHovering(79,34,24,16,x,y) || isHovering(8,64,158,10,x,y)) {
                graphics.renderTooltip(font,menu.status().tooltip(),java.util.Optional.empty(),x,y);
            } else renderTooltip(graphics,x,y);
        }
    }
}
