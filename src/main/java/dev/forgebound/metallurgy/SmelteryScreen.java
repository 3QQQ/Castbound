package dev.forgebound.metallurgy;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;
import java.util.Optional;

/** Ports the panel and slot coordinates from the original 1.7.10 SmelteryGui. */
final class SmelteryScreen extends AbstractContainerScreen<SmelteryMenu> {
    private static final net.minecraft.resources.ResourceLocation BASE = MetallurgyContent.id("textures/gui/smeltery.png");
    private static final net.minecraft.resources.ResourceLocation SIDE = MetallurgyContent.id("textures/gui/smelteryside.png");
    private static final FoundryHeatBar BAR = new FoundryHeatBar(-4);
    private final int extra;

    SmelteryScreen(SmelteryMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        extra = (menu.columns() - 3) * 22;
        imageWidth = 254 + extra;
        titleLabelX = 90 + extra;
        inventoryLabelX = 90 + extra;
    }

    @Override
    public void render(GuiGraphics graphics, int x, int y, float partialTick) {
        super.render(graphics, x, y, partialTick);
        var state=BAR.hovered(menu,menu.visibleInputs(),x-leftPos,y-topPos);
        if (state.state()!=FoundrySlotStatus.State.EMPTY) {
            graphics.renderTooltip(font,state.tooltip(),Optional.empty(),x,y);
            return;
        }
        renderTooltip(graphics, x, y);
        if (isHovering(153 + extra, 16, 12, 52, x, y)) {
            graphics.renderTooltip(font, MetallurgyInformation.fuel(menu.lava()), Optional.empty(), x, y);
            return;
        }
        var smeltery = menu.smeltery();
        if (smeltery == null || !isHovering(90 + extra, 16, 52, 52, x, y)) return;
        int layer = layerAt(x, y);
        var liquid = layer >= 0 ? layers().get(layer) : FluidStack.EMPTY;
        graphics.renderTooltip(font,MetallurgyInformation.liquid(liquid,smeltery.tank.volume(),smeltery.capacity(),
                        ClientFoundryInformation.units(liquid),layer==0,Screen.hasShiftDown()),
                Optional.empty(), x, y);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int x, int y) {
        super.renderLabels(graphics, x, y);
        if (!menu.formed()) {
            graphics.drawString(font, Component.translatable("container.forgebound.smeltery_unformed"), 148 + extra,
                    20, 0x404040, false);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int x, int y) {
        graphics.blit(BASE, leftPos + 82 + extra, topPos, 0, 0, 176, imageHeight);
        int bottom = 68;
        for (var fluid : layers()) {
            int height = layerHeight(fluid, bottom);
            drawFluid(graphics, fluid, 90 + extra, bottom - height, 52, height);
            bottom -= height;
        }
        int fuel = Math.min(menu.lava(), 4000) * 52 / 4000;
        if (fuel > 0) drawFluid(graphics, new FluidStack(Fluids.LAVA, menu.lava()), 153 + extra, 68 - fuel, 12, fuel);
        graphics.blit(BASE, leftPos + 90 + extra, topPos + 16, 176, 76, 52, 52);
        drawInputs(graphics);
    }

    private void drawInputs(GuiGraphics graphics) {
        int rows = (menu.visible() + menu.columns() - 1) / menu.columns();
        if (rows == 0) return;
        int panel = rows == SmelteryMenu.ROWS ? 158 : rows * 18 - 11;
        graphics.blit(SIDE, leftPos - 10, topPos, 0, 0, 72, panel);
        if (extra > 0) graphics.blit(SIDE, leftPos + 62, topPos, 50, 0, 22, panel);
        graphics.blit(SIDE, leftPos + 62 + extra, topPos, 72, 0, 25, panel);
        if (rows < SmelteryMenu.ROWS) {
            graphics.blit(SIDE, leftPos - 10, topPos + panel, 0, 133, 72, 25);
            if (extra > 0) graphics.blit(SIDE, leftPos + 62, topPos + panel, 50, 133, 22, 25);
            graphics.blit(SIDE, leftPos + 62 + extra, topPos + panel, 72, 133, 25, 25);
        }
        int maxRow = menu.maxRow();
        int scroll = maxRow == 0 ? 0 : menu.row() * 127 / maxRow;
        graphics.blit(SIDE, leftPos + 68 + extra, topPos + 8 + scroll, maxRow == 0 ? 110 : 98, 0, 12, 15);
        for (int index = 0; index < rows * menu.columns(); index++) {
            var slot = menu.getSlot(index);
            if (!slot.isActive()) {
                graphics.blit(SIDE, leftPos + slot.x - 6, topPos + slot.y - 1, 98, 47, 22, 18);
            } else {
                BAR.draw(graphics,leftPos,topPos,slot,menu.status(index));
            }
        }
    }

    private List<FluidStack> layers() {
        return menu.smeltery() == null ? List.of() : menu.smeltery().tank.layers();
    }

    private int layerHeight(FluidStack fluid, int bottom) {
        var smeltery = menu.smeltery();
        int max = Math.max(smeltery.capacity(), smeltery.tank.volume());
        return Math.min(bottom - 16, (int) Math.max(1L, 52L * fluid.getAmount() / max));
    }

    private void drawFluid(GuiGraphics graphics, FluidStack fluid, int x, int y, int width, int height) {
        if (height <= 0) return;
        var texture = IClientFluidTypeExtensions.of(fluid.getFluid()).getStillTexture(fluid);
        if (texture == null) return;
        var sprite = minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(texture);
        for (int v = 0; v < height; v += 16) {
            for (int u = 0; u < width; u += 16) {
                graphics.blit(leftPos + x + u, topPos + y + v, 0, Math.min(width - u, 16), Math.min(height - v, 16), sprite);
            }
        }
    }

    private int layerAt(double x, double y) {
        if (x < leftPos + 90 + extra || x >= leftPos + 142 + extra) return -1;
        int bottom = 68;
        var fluids = layers();
        for (int i = 0; i < fluids.size(); i++) {
            int height = layerHeight(fluids.get(i), bottom);
            if (y >= topPos + bottom - height && y < topPos + bottom) return i;
            bottom -= height;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) {
            int layer = layerAt(x, y);
            if (layer >= 0) {
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, ~layer);
                return true;
            }
            if (moveScrollbar(x, y)) return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return button == 0 && moveScrollbar(x, y) || super.mouseDragged(x, y, button, dx, dy);
    }

    private boolean moveScrollbar(double x, double y) {
        int max = menu.maxRow();
        if (max == 0 || x < leftPos + 68 + extra || x >= leftPos + 80 + extra
                || y < topPos + 8 || y >= topPos + 150) return false;
        int row = Math.clamp((int) Math.round((y - topPos - 15.5) * max / 127), 0, max);
        if (row != menu.row()) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, row);
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        int requested = Math.clamp(menu.row() - (int) Math.signum(scrollY), 0, menu.maxRow());
        if (requested == menu.row()) return super.mouseScrolled(x, y, scrollX, scrollY);
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, requested);
        return true;
    }
}
