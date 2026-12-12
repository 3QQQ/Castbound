package dev.forgebound.equipment;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.forgebound.Forgebound;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
public final class AssemblyScreen extends AbstractContainerScreen<AssemblyMenu> implements WorkshopScreenAreas {
    private static final ResourceLocation BACKGROUND =
            ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "textures/gui/tinker.png");
    private static final int TEXT_COLOR = 0x404040;
    private static final int INVENTORY_TOP = 83;
    private static final int SOURCE_INVENTORY_TOP = 101;
    private static final int BUTTON_SPACING = 4;
    private static final int BUTTON_STEP = StationModeButton.SIZE + 2;
    private static final int TOOL_ROWS = 5;
    private static final int PANEL_GAP = 6;
    private static final int PANEL_HEIGHT = 116;

    private StationInfoPanel info;
    private final Map<ToolKind,StationModeButton> toolButtons = new EnumMap<>(ToolKind.class);
    private final List<StationModeButton> swapButtons = new ArrayList<>();
    private List<ItemStack> swapIcons = List.of();
    private ItemStack shownSwapBase = ItemStack.EMPTY;
    private Button previousPage;
    private Button nextPage;
    private int railWidth;
    private int columns;
    private int toolPage;
    private int perPage;
    private ToolKind previewKind;
    private List<StationPartPreview> partPreviews = List.of();
    private WorkshopTabs workshopTabs;
    private WorkshopRemovalControls removal;

    AssemblyScreen(AssemblyMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        inventoryLabelY = 74;
    }

    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(EquipmentContent.ASSEMBLY_MENU.get(), AssemblyScreen::new);
        event.register(PartStationContent.MENU.get(), PartStationScreen::new);
        event.register(WorkshopStations.CRAFTING_MENU.get(), WorkshopCraftingScreen::new);
        event.register(PortableWorkbenchMenu.registeredType(),PortableWorkbenchScreen::new);
        event.register(WorkshopStations.PATTERN_MENU.get(), PatternChestScreen::new);
        event.register(ProcessLoadingMenu.registeredType(),ProcessLoadingScreen::new);
    }

    @Override
    protected void init() {
        super.init();
        columns = width >= 344 ? 4 : 3;
        railWidth = columns * BUTTON_STEP + BUTTON_SPACING;
        perPage = columns * TOOL_ROWS;
        int infoWidth = Math.min(126, Math.max(72, width - imageWidth - railWidth - PANEL_GAP - 2));
        int totalWidth = railWidth + imageWidth + PANEL_GAP + infoWidth;
        leftPos = (width - totalWidth) / 2 + railWidth;
        info = new StationInfoPanel(font, leftPos + imageWidth + PANEL_GAP, topPos, infoWidth, PANEL_HEIGHT);
        workshopTabs = new WorkshopTabs(menu.workshopLinks(), menu.containerId, leftPos + 8, topPos - 19, this::addRenderableWidget);
        int railLeft = leftPos - railWidth;
        for (StationLayout layout : StationLayout.values()) {
            int mode = layout.ordinal();
            addRenderableWidget(new StationModeButton(railLeft + mode * BUTTON_STEP, topPos + 8, layout, modeTitle(layout),
                    menu::layout, button -> sendButton(mode)));
        }
        // TinkerStationButtonsWidget lays out one button for each selectable station layout.
        toolButtons.clear();
        var order = ToolKind.stationOrder(menu.forge());
        for (int i = 0; i < order.size(); i++) {
            var kind = order.get(i);
            int index = i % perPage;
            var button = new StationModeButton(railLeft + index % columns * BUTTON_STEP, topPos + 33 + index / columns * BUTTON_STEP,
                    kind.displayName(), () -> menu.layout() == StationLayout.ASSEMBLE && menu.assemblyKind() == kind,
                    graphics -> StationModeButton.renderToolIcon(graphics, kind),
                    widget -> sendButton(AssemblyMenu.TOOL_BUTTON_START + kind.ordinal()));
            addRenderableWidget(button);
            toolButtons.put(kind,button);
        }
        swapButtons.clear();
        shownSwapBase = ItemStack.EMPTY;
        swapIcons = List.of();
        for (int i = 0; i <= AssemblyMenu.EXTRA_SLOT + 1; i++) {
            int slot = i - 1;
            var label = slot < 0 ? Component.translatable("container.forgebound.swap_auto")
                    : Component.translatable("container.forgebound.swap_slot_number",slot+1);
            var button = new StationModeButton(railLeft + i % columns * BUTTON_STEP,topPos + 33 + i / columns * BUTTON_STEP,
                    label,() -> menu.selectedSwapSlot() == slot,graphics -> {
                        if (slot < 0) StationModeButton.renderIcon(graphics,StationLayout.SWAP,0,0);
                        else if (slot < swapIcons.size()) graphics.renderItem(swapIcons.get(slot),0,0);
                    },widget -> sendButton(slot < 0 ? AssemblyMenu.SWAP_AUTO_BUTTON : AssemblyMenu.SWAP_SLOT_BUTTON+slot));
            swapButtons.add(addRenderableWidget(button));
        }
        previousPage = addRenderableWidget(Button.builder(Component.literal("‹"), button -> toolPage--)
                .bounds(railLeft, topPos + 136, 18, 18).build());
        previousPage.setTooltip(Tooltip.create(Component.translatable("container.forgebound.tools.previous")));
        nextPage = addRenderableWidget(Button.builder(Component.literal("›"), button -> toolPage++)
                .bounds(railLeft + (columns - 1) * BUTTON_STEP, topPos + 136, 18, 18).build());
        nextPage.setTooltip(Tooltip.create(Component.translatable("container.forgebound.tools.next")));
        removal = new WorkshopRemovalControls(leftPos,topPos,menu::removalLabel,() -> sendButton(AssemblyMenu.REMOVE_PREVIOUS),
                () -> sendButton(AssemblyMenu.REMOVE_NEXT),this::addRenderableWidget);
        updateToolButtons();
    }

    private void sendButton(int id) {
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    @Override public List<Rect2i> extraAreas() {
        if (info == null) return List.of();
        var areas = new ArrayList<>(workshopTabs.areas());
        areas.add(info.bounds());
        areas.add(new Rect2i(leftPos - railWidth, topPos + 8, railWidth, 146));
        return areas;
    }

    private void updateToolButtons() {
        int lastPage = (toolButtons.size() - 1) / perPage;
        toolPage = Math.clamp(toolPage, 0, lastPage);
        boolean assembling = menu.layout() == StationLayout.ASSEMBLE;
        previousPage.visible = assembling;
        nextPage.visible = assembling;
        previousPage.active = toolPage > 0;
        nextPage.active = toolPage < lastPage;
        var order = ToolKind.stationOrder(menu.forge());
        for (int i = 0; i < order.size(); i++) {
            var kind = order.get(i);
            var button = toolButtons.get(kind);
            button.visible = assembling && i / perPage == toolPage;
            if (!button.visible) continue;
            int index = i % perPage;
            button.setX(leftPos - railWidth + index % columns * BUTTON_STEP);
            button.setY(topPos + 33 + index / columns * BUTTON_STEP);
            boolean active = menu.canSelectKind(kind);
            if (button.active != active) {
                button.active = active;
                var explanation = kind.requiresForge() && !menu.forge()
                        ? "container.forgebound.tools.requires_forge" : "container.forgebound.tools.clear_inputs";
                button.setTooltip(Tooltip.create(active ? kind.displayName()
                        : kind.displayName().copy().append("\n").append(Component.translatable(explanation))));
            }
        }
        updateSwapButtons();
    }

    private void updateSwapButtons() {
        var base = menu.getSlot(AssemblyMenu.BASE_SLOT).getItem();
        var installed = menu.layout() == StationLayout.SWAP ? InstalledParts.read(base) : null;
        boolean visible = installed != null;
        if (visible && !ItemStack.isSameItemSameComponents(shownSwapBase,base)) {
            shownSwapBase = base.copy();
            swapIcons = installed.slots().stream().map(slot -> slot.part()==null ? ItemStack.EMPTY : slot.part().asItem()).toList();
            for (var slot : installed.slots()) {
                var label = Component.translatable("container.forgebound.swap_slot_choice",slot.index()+1,ToolPart.name(base,slot.id()));
                swapButtons.get(slot.index()+1).setTooltip(Tooltip.create(label));
            }
        }
        for (int i=0;i<swapButtons.size();i++) {
            var button = swapButtons.get(i);
            button.visible = visible && i<=installed.slots().size();
            button.active = button.visible && (!installed.kind().requiresForge() || menu.forge());
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        workshopTabs.update();
        updateToolButtons();
        removal.update(menu.layout() == StationLayout.REPAIR && menu.removingUpgrade(),menu.removalCount());
        menu.layout().moveInputs(menu);
        var kind = menu.assemblyKind();
        if (previewKind != kind) {
            previewKind = kind;
            partPreviews = StationPartPreview.forKind(kind);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
        removal.renderTooltip(graphics,font,mouseX,mouseY);
        if (menu.layout() == StationLayout.REPAIR && hoveredSlot != null && !hoveredSlot.hasItem()
                && menu.getCarried().isEmpty()) {
            if (hoveredSlot.index == AssemblyMenu.BASE_SLOT) {
                graphics.renderTooltip(font, Component.translatable("container.forgebound.swap_base"), mouseX, mouseY);
            } else if (menu.maintenancePayments().contains(hoveredSlot)) {
                graphics.renderTooltip(font, Component.translatable("container.forgebound.maintenance_material"), mouseX, mouseY);
            } else if (hoveredSlot.index == AssemblyMenu.RESULT_SLOT && menu.status().blocked()) {
                var warning = menu.servicePreview().orElseGet(menu.status()::warning);
                graphics.renderTooltip(font, font.split(warning, Math.min(200, width - 12)), mouseX, mouseY);
            }
        }
        if (menu.layout() == StationLayout.ASSEMBLE && menu.getCarried().isEmpty()) {
            for (int index = 0; index < partPreviews.size(); index++) {
                var slot = menu.getSlot(index);
                if (slot.x >= 0 && !slot.hasItem() && isHovering(slot.x, slot.y, 16, 16, mouseX, mouseY)) {
                    graphics.renderTooltip(font, partPreviews.get(index).tooltip(), mouseX, mouseY);
                    break;
                }
            }
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(BACKGROUND, leftPos, topPos, 0, 0, imageWidth, INVENTORY_TOP);
        graphics.blit(BACKGROUND, leftPos, topPos + INVENTORY_TOP, 0, SOURCE_INVENTORY_TOP,
                imageWidth, imageHeight - INVENTORY_TOP);
        // Reuse the atlas's blank cover to suppress the upstream equipment and off-hand slots.
        graphics.blit(BACKGROUND, leftPos + 149, topPos + 18, 176, 18, 21, 52);
        graphics.blit(BACKGROUND, leftPos + 129, topPos + 70, 176, 18, 41, 13);

        // The TinkerStationScreen places its layout icon beneath a translucent atlas cover.
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(leftPos + 12.5F, topPos + 22.0F, 0.0F);
        pose.scale(3.7F, 3.7F, 1.0F);
        if (menu.layout() == StationLayout.ASSEMBLE) {
            StationModeButton.renderToolIcon(graphics, menu.assemblyKind());
        } else {
            StationModeButton.renderIcon(graphics, menu.layout(), 0, 0);
        }
        pose.popPose();
        graphics.setColor(1.0F, 1.0F, 1.0F, 0.82F);
        graphics.blit(BACKGROUND, leftPos + 7, topPos + 18, 176, 18, 70, 64);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);

        for (int index = AssemblyMenu.BASE_SLOT; index <= AssemblyMenu.EXTRA_SLOT; index++) {
            drawInputSlot(graphics, menu.getSlot(index));
        }
        if (menu.layout() == StationLayout.REPAIR) {
            for (var slot : menu.maintenancePayments()) {
                if (slot.index > AssemblyMenu.RESULT_SLOT) drawInputSlot(graphics, slot);
            }
        }
        RenderSystem.disableBlend();
        info.setText(menu.layout() == StationLayout.ASSEMBLE ? menu.assemblyKind().displayName() : modeTitle(menu.layout()), infoLines());
        info.draw(graphics);
    }

    private void drawInputSlot(GuiGraphics graphics, Slot slot) {
        if (slot.x < 0) return;
        int x = leftPos + slot.x - 1;
        int y = topPos + slot.y - 1;
        graphics.setColor(1.0F, 1.0F, 1.0F, 0.28F);
        graphics.blit(BACKGROUND, x, y, 176, 0, 18, 18);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.blit(BACKGROUND, x, y, 194, 0, 18, 18);
        if (menu.layout() == StationLayout.ASSEMBLE && !slot.hasItem() && slot.index < partPreviews.size()) {
            graphics.renderFakeItem(partPreviews.get(slot.index).icon(), x + 1, y + 1);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 8, 7, TEXT_COLOR, false);
        if (assemblingShovel()) {
            graphics.drawString(font, Component.translatable("container.forgebound.shovel_head"), 8, 32, TEXT_COLOR, false);
            graphics.drawString(font, Component.translatable("container.forgebound.tool_rod"), 8, 50, TEXT_COLOR, false);
        } else if (menu.layout() == StationLayout.ASSEMBLE && !menu.assemblyKind().requiresForge()
                && !assemblingNewBasicTool() && !menu.assemblyKind().isRanged() && !assemblingDefense()) {
            graphics.drawString(font, Component.translatable("container.forgebound.head"), 8, 27, TEXT_COLOR, false);
            graphics.drawString(font, Component.translatable("container.forgebound.binding"), 55, 46, TEXT_COLOR, false);
            graphics.drawString(font, Component.translatable("container.forgebound.handle"), 36, 64, TEXT_COLOR, false);
        } else if (menu.layout() == StationLayout.SWAP && !(menu.forge() && menu.assemblyKind().requiresForge())) {
            graphics.drawString(font, Component.translatable("container.forgebound.swap_base"), 49, 60, TEXT_COLOR, false);
            graphics.drawString(font, Component.translatable("container.forgebound.swap_part"), 8, 60, TEXT_COLOR, false);
        }
        graphics.drawString(font, playerInventoryTitle, (imageWidth - font.width(playerInventoryTitle)) / 2,
                inventoryLabelY, TEXT_COLOR, false);
        removal.renderLabel(graphics,font,TEXT_COLOR);
    }

    private boolean assemblingShovel() {
        return menu.layout() == StationLayout.ASSEMBLE && menu.assemblyKind() == ToolKind.SHOVEL;
    }

    private boolean assemblingNewBasicTool() {
        return menu.layout() == StationLayout.ASSEMBLE && menu.assemblyKind().hasDedicatedHead();
    }

    private static Component modeTitle(StationLayout mode) {
        return Component.translatable(layoutKey("container.forgebound.mode.", mode));
    }

    private static String layoutKey(String prefix, StationLayout mode) {
        return prefix + mode.name().toLowerCase(Locale.ROOT);
    }

    private boolean assemblingDefense() {
        var kind = menu.assemblyKind();
        return menu.layout() == StationLayout.ASSEMBLE && (kind.isPlateArmor() || kind.isShield() || kind == ToolKind.BATTLESIGN);
    }

    private List<Component> infoLines() {
        ItemStack output = menu.getSlot(AssemblyMenu.RESULT_SLOT).getItem();
        if (output.isEmpty() || menu.status() != WorkshopOperation.Status.READY) {
            Component instruction = Component.translatable(menu.layout() == StationLayout.ASSEMBLE
                    ? switch (menu.assemblyKind()) {
                        case PICKAXE -> "container.forgebound.info.assemble";
                        case SHOVEL -> "container.forgebound.info.assemble_shovel";
                        case HAMMER -> "container.forgebound.info.assemble_hammer";
                        case EXCAVATOR -> "container.forgebound.info.assemble_excavator";
                        case LUMBER_AXE -> "container.forgebound.info.assemble_lumberaxe";
                        case SCYTHE -> "container.forgebound.info.assemble_scythe";
                        case HATCHET -> "container.forgebound.info.assemble_hatchet";
                        case MATTOCK -> "container.forgebound.info.assemble_mattock";
                        case HOE -> "container.forgebound.info.assemble_hoe";
                        case SHEARS -> "container.forgebound.info.assemble_shears";
                        case BROADSWORD, LONGSWORD, RAPIER, DAGGER, CUTLASS -> "container.forgebound.info.assemble_weapon";
                        case CLEAVER -> "container.forgebound.info.assemble_cleaver";
                        case BATTLEAXE -> "container.forgebound.info.assemble_battleaxe";
                        case SPEAR -> "container.forgebound.info.assemble_spear";
                        case WARHAMMER -> "container.forgebound.info.assemble_warhammer";
                        case SHORTBOW -> "container.forgebound.info.assemble_shortbow";
                        case LONGBOW -> "container.forgebound.info.assemble_longbow";
                        case CROSSBOW -> "container.forgebound.info.assemble_crossbow";
                        case SHURIKEN -> "container.forgebound.info.assemble_shuriken";
                        case JAVELIN -> "container.forgebound.info.assemble_javelin";
                        case ARROW -> "container.forgebound.info.assemble_arrow";
                        case BOLT -> "container.forgebound.info.assemble_bolt";
                        case PLATE_HELMET, PLATE_CHESTPLATE, PLATE_LEGGINGS, PLATE_BOOTS -> "container.forgebound.info.assemble_plate_armor";
                        case PLATE_SHIELD, TRAVELERS_SHIELD -> "container.forgebound.info.assemble_shield";
                        case BATTLESIGN -> "container.forgebound.info.assemble_battlesign";
                        case FRYING_PAN -> "container.forgebound.info.assemble_frying_pan";
                        case CHISEL -> "container.forgebound.info.assemble_chisel";
                        case THROWING_KNIFE -> "container.forgebound.info.assemble_throwing_knife";
                    }
                    : layoutKey("container.forgebound.info.", menu.layout()));
            if (!menu.status().blocked()) {
                var base = menu.getSlot(AssemblyMenu.BASE_SLOT).getItem();
                if (EquippedToolParts.get(base) == null
                        && (menu.layout() != StationLayout.REPAIR || AttachedUpgradeItems.upgrades(base).isEmpty())) return List.of(instruction);
                var lines = new ArrayList<Component>();
                lines.add(instruction);
                lines.add(Component.empty());
                if (menu.layout() == StationLayout.REPAIR) {
                    var materials = ClientWorkshopInfo.repairMaterials(base);
                    if (!materials.isEmpty()) {
                        lines.addAll(materials);
                        lines.add(Component.empty());
                    }
                }
                lines.addAll(ClientWorkshopInfo.preview(base));
                return lines;
            }
            var warning = menu.layout() == StationLayout.REPAIR ? menu.servicePreview().orElseGet(menu.status()::warning) : menu.status().warning();
            return List.of(instruction, Component.empty(), warning);
        }
        List<Component> lines = ClientWorkshopInfo.preview(output,false);
        if (menu.layout() == StationLayout.ASSEMBLE
                && output.getHoverName().getString().equals(menu.assemblyKind().displayName().getString())) {
            lines.removeFirst();
        }
        if (menu.layout() == StationLayout.SWAP) {
            var base = menu.getSlot(AssemblyMenu.BASE_SLOT).getItem();
            var before = EquippedToolParts.get(base);
            var after = EquippedToolParts.get(output);
            if (before != null && after != null) {
                before.displacedBy(after).ifPresent(id ->
                        lines.add(Component.translatable("container.forgebound.preview.returned", ToolPart.name(base, id))));
                if (before.binding().isEmpty() && after.binding().isPresent()) {
                    lines.add(Component.translatable("container.forgebound.preview.binding_added"));
                }
            }
        } else if (menu.layout() == StationLayout.REPAIR) {
            menu.servicePreview().ifPresent(detail -> lines.add(Math.min(1,lines.size()),detail));
        }
        lines.add(Component.translatable("container.forgebound.status.ready").withStyle(ChatFormatting.GREEN));
        return lines;
    }

    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int left, int top, int button) {
        boolean onRail = mouseX >= leftPos - railWidth && mouseX < leftPos && mouseY >= topPos
                && mouseY < topPos + imageHeight;
        return !onRail && !workshopTabs.contains(mouseX, mouseY) && (info == null || !info.contains(mouseX, mouseY))
                && super.hasClickedOutside(mouseX, mouseY, left, top, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return info != null && info.mouseScrolled(mouseX, mouseY, scrollY)
                || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }
}
