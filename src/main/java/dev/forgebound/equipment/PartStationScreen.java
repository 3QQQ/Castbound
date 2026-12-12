package dev.forgebound.equipment;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

final class PartStationScreen extends AbstractContainerScreen<PartStationMenu> implements WorkshopScreenAreas {
    private static final net.minecraft.resources.ResourceLocation STENCIL = EquipmentContent.id("textures/gui/patternshaper.png");
    private static final net.minecraft.resources.ResourceLocation PARTS = EquipmentContent.id("textures/gui/toolparts.png");
    private static final net.minecraft.resources.ResourceLocation ICONS = EquipmentContent.id("textures/gui/classic_stencil_icons.png");
    private static final net.minecraft.resources.ResourceLocation CHEST = EquipmentContent.id("textures/gui/workshop/patternchestmini.png");
    private static final net.minecraft.resources.ResourceLocation DESCRIPTION = EquipmentContent.id("textures/gui/workshop/description.png");
    private static final int PAGE_SIZE = 30;
    private static final List<ToolPattern> PARTS_PICKER = List.of(ToolPattern.values());
    private static final List<ToolPattern> STENCIL_PICKER = PARTS_PICKER.stream().filter(ToolPattern::cutAtStencilTable).toList();
    private final List<PatternButton> picker = new ArrayList<>();
    private final List<LaneButton> laneButtons = new ArrayList<>();
    private WorkshopTabs tabs;
    private StationInfoPanel info;
    private Button previousPage;
    private Button nextPage;
    private Button chestToggle;
    private int page;
    private int selectedLane;
    private boolean chestShown;

    PartStationScreen(PartStationMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        if (menu.stencil()) titleLabelX = 50;
    }

    @Override
    protected void init() {
        super.init();
        int sideWidth = PartStationMenu.SIDE_WIDTH;
        int available = width - imageWidth - sideWidth - 4;
        int panelWidth = !menu.stencil() && available >= 64 ? Math.min(126, available) : 0;
        leftPos = (width - imageWidth - sideWidth - panelWidth) / 2 + sideWidth;
        info = panelWidth == 0 ? null : new StationInfoPanel(font, leftPos + imageWidth, topPos, panelWidth, imageHeight, DESCRIPTION);
        tabs = new WorkshopTabs(menu.links(), menu.containerId, leftPos + 8, topPos - 19, this::addRenderableWidget);
        picker.clear();
        laneButtons.clear();
        int side = leftPos - sideWidth;
        var patterns = menu.stencil() ? STENCIL_PICKER : PARTS_PICKER;
        for (int index = 0; index < patterns.size(); index++) {
            int cell = index % PAGE_SIZE;
            picker.add(addRenderableWidget(new PatternButton(patterns.get(index), side + 7 + cell % 6 * 18,
                    topPos + 18 + cell / 6 * 18)));
        }
        previousPage = addRenderableWidget(Button.builder(Component.literal("‹"), button -> page--)
                .bounds(side + 7, topPos + 115, 24, 18).build());
        previousPage.setTooltip(Tooltip.create(Component.translatable("container.forgebound.tools.previous")));
        nextPage = addRenderableWidget(Button.builder(Component.literal("›"), button -> page++)
                .bounds(side + 39, topPos + 115, 24, 18).build());
        nextPage.setTooltip(Tooltip.create(Component.translatable("container.forgebound.tools.next")));
        chestToggle = menu.hasPatternChest() ? addRenderableWidget(Button.builder(chestLabel(), button -> {
            chestShown = !chestShown;
            button.setMessage(chestLabel());
            updatePicker();
        }).bounds(side + 7, topPos + 136, 105, 18).build()) : null;
        if (!menu.stencil()) {
            for (int lane = 0; lane < 2; lane++) laneButtons.add(addRenderableWidget(new LaneButton(lane)));
        }
        updatePicker();
    }

    private Component chestLabel() {
        return chestShown ? Component.translatable("container.forgebound.part_picker") : WorkshopStations.PATTERN_CHEST.get().getName();
    }

    private void updatePicker() {
        menu.showLinkedPatterns(chestShown);
        for (int index = 0; index < picker.size(); index++) {
            var button = picker.get(index);
            button.visible = !chestShown && index / PAGE_SIZE == page;
            button.updateAvailable();
        }
        for (var button : laneButtons) button.visible = !menu.getSlot(button.lane).hasItem();
        previousPage.visible = nextPage.visible = !chestShown && picker.size() > PAGE_SIZE;
        previousPage.active = page > 0;
        nextPage.active = (page + 1) * PAGE_SIZE < picker.size();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        tabs.update();
        updatePicker();
        super.render(graphics, mouseX, mouseY, partialTick);
        if (info == null && !menu.stencil() && hoveredSlot != null && (hoveredSlot.index == 2 || hoveredSlot.index == 3)
                && hoveredSlot.hasItem() && menu.getCarried().isEmpty()) {
            var material = hoveredSlot.getItem();
            var lines = new ArrayList<>(getTooltipFromContainerItem(material));
            if (menu.needsCasting(hoveredSlot.index - 2)) lines.add(Component.translatable("container.forgebound.part_requires_casting"));
            lines.addAll(ClientWorkshopInfo.lines(material));
            graphics.renderTooltip(font, lines, material.getTooltipImage(), mouseX, mouseY);
        } else {
            renderTooltip(graphics, mouseX, mouseY);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        var texture = menu.stencil() ? STENCIL : PARTS;
        graphics.blit(texture, leftPos, topPos, 0, 0, imageWidth, imageHeight);
        graphics.blit(CHEST, leftPos - PartStationMenu.SIDE_WIDTH, topPos, 0, 0, 122, 114);
        if (menu.stencil()) {
            if (!menu.getSlot(0).hasItem()) graphics.blit(texture, leftPos + 47, topPos + 34, 176, 0, 18, 18);
        } else {
            graphics.blit(texture, leftPos + 39, topPos + 26, 0, 166, 98, 36);
            for (int lane = 0; lane < 2; lane++) {
                int y = topPos + 26 + lane * 18;
                if (!menu.getSlot(2 + lane).hasItem()) graphics.blit(texture, leftPos + 57, y, 176, 18 + lane * 18, 18, 18);
            }
            if (info != null) {
                info.setText(Component.translatable("container.forgebound.part_information"), materialLines());
                info.draw(graphics);
            }
        }
    }

    private int focusedLane;

    private List<Component> materialLines() {
        var lines = new ArrayList<Component>();
        if (hoveredSlot != null && hoveredSlot.index >= 0 && hoveredSlot.index < 8) {
            int lane = hoveredSlot.index < 4 ? hoveredSlot.index % 2 : (hoveredSlot.index-4)/2;
            if (!laneItem(lane).isEmpty()) focusedLane = lane;
        }
        var stack = laneItem(focusedLane);
        if (stack.isEmpty()) {
            focusedLane = 1-focusedLane;
            stack = laneItem(focusedLane);
        }
        if (stack.isEmpty()) return List.of(Component.translatable("container.forgebound.part_information_hint"));
        lines.add(stack.getHoverName());
        if (menu.needsCasting(focusedLane)) lines.add(Component.translatable("container.forgebound.part_requires_casting"));
        lines.addAll(ClientWorkshopInfo.lines(stack));
        return lines;
    }

    private net.minecraft.world.item.ItemStack laneItem(int lane) {
        var result = menu.getSlot(4+lane*2).getItem();
        return result.isEmpty() ? menu.getSlot(2+lane).getItem() : result;
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderLabels(graphics, mouseX, mouseY);
        graphics.drawString(font, chestShown ? WorkshopStations.PATTERN_CHEST.get().getName()
                        : Component.translatable("container.forgebound.part_picker"),
                8 - PartStationMenu.SIDE_WIDTH, 6, 0x404040, false);
    }

    @Override
    protected boolean hasClickedOutside(double x, double y, int left, int top, int button) {
        if (tabs.contains(x, y) || info != null && info.contains(x, y)) return false;
        if (inPicker(x, y)) return false;
        return super.hasClickedOutside(x, y, left, top, button);
    }

    @Override public List<Rect2i> extraAreas() {
        if (tabs == null) return List.of();
        var areas = new ArrayList<>(tabs.areas());
        if (info != null) areas.add(info.bounds());
        areas.add(new Rect2i(leftPos - PartStationMenu.SIDE_WIDTH, topPos, 122, chestToggle == null ? 134 : 155));
        return areas;
    }

    private boolean inPicker(double x, double y) {
        return x >= leftPos - PartStationMenu.SIDE_WIDTH && x < leftPos && y >= topPos && y < topPos + 155;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (inPicker(x, y) && !chestShown && scrollY != 0) {
            page = Math.clamp(page + (scrollY < 0 ? 1 : -1), 0, (picker.size() - 1) / PAGE_SIZE);
            updatePicker();
            return true;
        }
        return info != null && info.mouseScrolled(x, y, scrollY) || super.mouseScrolled(x, y, scrollX, scrollY);
    }

    private void drawPattern(GuiGraphics graphics, ToolPattern pattern, int x, int y) {
        if (pattern.iconX >= 0) graphics.blit(ICONS, x, y, pattern.iconX * 18, pattern.iconY * 18, 18, 18);
        else graphics.renderItem(new ItemStack(PartStationContent.pattern(pattern)), x + 1, y + 1);
    }

    private final class PatternButton extends AbstractButton {
        private final ToolPattern pattern;

        PatternButton(ToolPattern pattern, int x, int y) {
            super(x, y, 18, 18, PartStationContent.pattern(pattern).getDescription());
            this.pattern = pattern;
            setTooltip(Tooltip.create(getMessage()));
        }

        @Override public void onPress() {
            int button = menu.stencil() ? pattern.ordinal() : PartStationMenu.partButton(selectedLane, pattern);
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, button);
        }

        void updateAvailable() {
            boolean available = menu.stencil() || menu.knows(pattern);
            if (available == active) return;
            active = available;
            setTooltip(Tooltip.create(available ? getMessage() : getMessage().copy().append("\n")
                    .append(Component.translatable(pattern.cutAtStencilTable() ? "container.forgebound.pattern_locked"
                            : "container.forgebound.pattern_locked_loot"))));
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            boolean chosen = menu.stencil() ? menu.selection() == pattern.ordinal() : menu.activePattern(selectedLane) == pattern;
            int frame = chosen ? 144 : isHoveredOrFocused() && active ? 216 : 180;
            graphics.blit(ICONS, getX(), getY(), frame, 234, 18, 18);
            drawPattern(graphics, pattern, getX(), getY());
            if (!active) graphics.fill(getX() + 1, getY() + 1, getX() + 17, getY() + 17, 0x96000000);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput narration) {
            defaultButtonNarrationText(narration);
        }
    }

    private final class LaneButton extends AbstractButton {
        final int lane;

        LaneButton(int lane) {
            super(leftPos + 39, topPos + 26 + lane * 18, 18, 18,
                    Component.translatable("container.forgebound.pattern_lane", lane + 1));
            this.lane = lane;
            setTooltip(Tooltip.create(getMessage()));
        }

        @Override public void onPress() {
            selectedLane = focusedLane = lane;
            chestShown = false;
            if (chestToggle != null) chestToggle.setMessage(chestLabel());
            updatePicker();
        }

        @Override protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            var pattern = menu.activePattern(lane);
            int frame = selectedLane == lane ? 144 : isHoveredOrFocused() ? 216 : 180;
            graphics.blit(ICONS, getX(), getY(), frame, 234, 18, 18);
            if (pattern != null) drawPattern(graphics, pattern, getX(), getY());
            else graphics.renderItem(new ItemStack(PartStationContent.BLANK.get()), getX() + 1, getY() + 1);
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput narration) {
            defaultButtonNarrationText(narration);
        }
    }
}
