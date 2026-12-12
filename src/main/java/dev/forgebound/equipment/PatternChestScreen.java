package dev.forgebound.equipment;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

import java.util.List;

final class PatternChestScreen extends AbstractContainerScreen<PatternChestMenu> implements WorkshopScreenAreas {
    private static final ResourceLocation BACKGROUND = EquipmentContent.id("textures/gui/workshop/patternchest.png");
    private WorkshopTabs tabs;

    PatternChestScreen(PatternChestMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 194;
        imageHeight = 168;
        inventoryLabelX = 17;
        inventoryLabelY = 74;
    }

    @Override
    protected void init() {
        super.init();
        tabs = new WorkshopTabs(menu.links(), menu.containerId, leftPos + 8, topPos - 19, this::addRenderableWidget);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        tabs.update();
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(BACKGROUND, leftPos, topPos, 0, 0, imageWidth, imageHeight);
    }

    @Override
    protected boolean hasClickedOutside(double x, double y, int left, int top, int button) {
        return !tabs.contains(x, y) && super.hasClickedOutside(x, y, left, top, button);
    }

    @Override public List<Rect2i> extraAreas() { return tabs == null ? List.of() : tabs.areas(); }
}
