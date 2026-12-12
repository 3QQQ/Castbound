package dev.forgebound.equipment;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.List;

final class WorkshopCraftingScreen extends AbstractContainerScreen<WorkshopCraftingMenu> implements WorkshopScreenAreas {
    private static final ResourceLocation MAIN = EquipmentContent.id("textures/gui/workshop/tinkertable.png");
    private static final ResourceLocation CHEST = EquipmentContent.id("textures/gui/workshop/chestside.png");
    private static final ResourceLocation DESCRIPTION = EquipmentContent.id("textures/gui/workshop/description.png");
    private WorkshopTabs tabs;
    private StationInfoPanel info;

    WorkshopCraftingScreen(WorkshopCraftingMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override
    protected void init() {
        super.init();
        int chestWidth = menu.chestSize() == 0 ? 0 : WorkshopCraftingMenu.SIDE_WIDTH;
        int panelWidth = panelWidth();
        leftPos = (width - imageWidth - chestWidth - panelWidth) / 2 + chestWidth;
        info = panelWidth == 0 ? null : new StationInfoPanel(font, leftPos + imageWidth, topPos, panelWidth, 172, DESCRIPTION);
        tabs = new WorkshopTabs(menu.links(), menu.containerId, leftPos + 8, topPos - 19, this::addRenderableWidget);
    }

    private int panelWidth() {
        int chestWidth = menu.chestSize() == 0 ? 0 : WorkshopCraftingMenu.SIDE_WIDTH;
        int available = width - imageWidth - chestWidth - 4;
        return menu.showsToolStats() && available >= 64 ? Math.min(126, available) : 0;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if ((info != null) != (panelWidth() != 0)) rebuildWidgets();
        tabs.update();
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(MAIN, leftPos, topPos, 0, 0, imageWidth, imageHeight);
        if (menu.chestSize() > 0) {
            graphics.blit(CHEST, leftPos - WorkshopCraftingMenu.SIDE_WIDTH, topPos,
                    menu.chestSize() == 54 ? 125 : 0, 0, 122, chestHeight());
        }
        if (info != null) {
            info.setText(Component.translatable("container.forgebound.workshop.stats"), inspectionLines());
            info.draw(graphics);
        }
    }

    private List<Component> inspectionLines() {
        var stack = menu.inspectedStack();
        if (stack.getItem() instanceof ModularEquipment && EquipmentContent.gearDefinition(stack) != null) {
            var lines = ClientWorkshopInfo.preview(stack,!menu.getSlot(0).hasItem());
            if (!ClientWorkshopInfo.hasInspection(stack) && menu.inspectedFreeSlots() >= 0 && !EquipmentStats.hasSavedSlots(stack)) {
                lines.add(Component.translatable("tooltip.forgebound.modifier_slots", menu.inspectedFreeSlots()));
            }
            return lines;
        }
        if (ToolPart.roleOf(stack) != null) {
            var lines = new ArrayList<Component>();
            lines.add(stack.getHoverName());
            var details = ClientWorkshopInfo.lines(stack);
            if (ClientWorkshopInfo.hasInspection(stack)) {
                lines.addAll(details);
                return lines;
            }
            for (int i = 0; i < WorkshopCraftingMenu.INSPECTED_PART_STATS.size(); i++) {
                float value = menu.inspectedPartStat(i);
                if (!Float.isFinite(value)) continue;
                lines.add(PartInformation.stat(WorkshopCraftingMenu.INSPECTED_PART_STATS.get(i), value));
            }
            lines.addAll(details);
            return lines;
        }
        return List.of(Component.translatable("container.forgebound.workshop.stats_hint"));
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderLabels(graphics, mouseX, mouseY);
        if (menu.chestSize() > 0) {
            graphics.drawString(font, Component.translatable("block.minecraft.chest"),
                    8 - WorkshopCraftingMenu.SIDE_WIDTH, 6, 0x404040, false);
        }
    }

    private int chestHeight() { return menu.chestSize() == 54 ? 187 : 114; }

    @Override public List<Rect2i> extraAreas() {
        if (tabs == null) return List.of();
        var areas = new ArrayList<>(tabs.areas());
        if (info != null) areas.add(info.bounds());
        if (menu.chestSize() > 0) areas.add(new Rect2i(leftPos - WorkshopCraftingMenu.SIDE_WIDTH, topPos, 122, chestHeight()));
        return areas;
    }

    @Override
    protected boolean hasClickedOutside(double x, double y, int left, int top, int button) {
        if (tabs.contains(x, y) || info != null && info.contains(x, y)) return false;
        if (menu.chestSize() > 0 && x >= leftPos - WorkshopCraftingMenu.SIDE_WIDTH && x < leftPos
                && y >= topPos && y < topPos + chestHeight()) return false;
        return super.hasClickedOutside(x, y, left, top, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        return info != null && info.mouseScrolled(x, y, scrollY) || super.mouseScrolled(x, y, scrollX, scrollY);
    }
}
