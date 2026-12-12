package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Adapted from Tinkers' Construct's SlotButtonItem and TinkerStationButtonsWidget.
 * Copyright (c) 2022 SlimeKnights, MIT. See META-INF/licenses/tinkers-construct.txt.
 */
final class StationModeButton extends Button {
    static final int SIZE = 18;
    private static final ResourceLocation BUTTONS =
            ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "textures/gui/icons.png");
    private static final int WOOD_BUTTON_ROW = 180;

    private final BooleanSupplier selected;
    private final Consumer<GuiGraphics> icon;

    StationModeButton(int x, int y, StationLayout layout, Component title,
                      Supplier<StationLayout> selected, OnPress onPress) {
        this(x, y, title, () -> selected.get() == layout, graphics -> renderIcon(graphics, layout, 0, 0), onPress);
    }

    StationModeButton(int x, int y, Component title, BooleanSupplier selected, Consumer<GuiGraphics> icon, OnPress onPress) {
        super(x, y, SIZE, SIZE, title, onPress, DEFAULT_NARRATION);
        this.selected = selected;
        this.icon = icon;
        setTooltip(Tooltip.create(title));
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = getX();
        int y = getY();
        int u;
        if (selected.getAsBoolean()) {
            u = 144;
        } else if (isHoveredOrFocused()) {
            u = 216;
        } else {
            u = 180;
        }
        if (!active) graphics.setColor(0.6F, 0.6F, 0.6F, 1.0F);
        graphics.blit(BUTTONS, x, y, u, WOOD_BUTTON_ROW, SIZE, SIZE);
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x + 1, y + 1, 0);
        icon.accept(graphics);
        pose.popPose();
        if (!active) graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    static void renderToolIcon(GuiGraphics graphics, ToolKind kind) {
        if (kind.isPlateArmor() || kind.isShield() || kind == ToolKind.BATTLESIGN) renderDefenseIcon(graphics, kind);
        else if (kind.isRanged()) renderRangedIcon(graphics, kind);
        else if (kind.requiresForge()) renderLargeToolIcon(graphics, kind);
        else if (kind == ToolKind.SHOVEL) renderShovelIcon(graphics);
        else if (kind.usesGuard()) renderSwordIcon(graphics, kind);
        else if (kind == ToolKind.PICKAXE) renderIcon(graphics, StationLayout.ASSEMBLE, 0, 0);
        else renderBasicToolIcon(graphics, kind);
    }

    static void renderIcon(GuiGraphics graphics, StationLayout layout, int x, int y) {
        ResourceLocation icon = switch (layout) {
            case ASSEMBLE -> PatternIcons.PICKAXE;
            case SWAP -> PatternIcons.PICK_HEAD;
            case REPAIR -> PatternIcons.REPAIR;
        };
        graphics.blit(icon, x, y, 0, 0, 16, 16, 16, 16);
    }

    static void renderShovelIcon(GuiGraphics graphics) {
        graphics.blit(PatternIcons.SHOVEL_HANDLE, 0, 0, 0, 0, 16, 16, 16, 16);
        graphics.blit(PatternIcons.SHOVEL_HEAD, 0, 0, 0, 0, 16, 16, 16, 16);
    }

    static void renderBasicToolIcon(GuiGraphics graphics, ToolKind kind) {
        if (kind == ToolKind.HATCHET) {
            renderLayers(graphics, "axe/_axe_handle.png", "axe/_axe_head.png");
        } else if (kind == ToolKind.MATTOCK) {
            renderLayers(graphics, "mattock/_mattock_handle.png", "mattock/_mattock_head.png", "mattock/_mattock_back.png");
        } else if (kind == ToolKind.FRYING_PAN) {
            renderLayers(graphics, "frypan/_frypan_handle.png", "frypan/_frypan_head.png");
        } else if (kind == ToolKind.CHISEL) {
            renderLayers(graphics, "chisel/_chisel_handle.png", "chisel/_chisel_head.png");
        } else {
            renderLayers(graphics, kind == ToolKind.HOE ? "hoe/modular_hoe.png" : "data_shears.png");
        }
    }

    static void renderLargeToolIcon(GuiGraphics graphics, ToolKind kind) {
        String[] layers = switch (kind) {
            case HAMMER, WARHAMMER -> PatternIcons.HAMMER_LAYERS;
            case EXCAVATOR -> PatternIcons.EXCAVATOR_LAYERS;
            case LUMBER_AXE -> PatternIcons.LUMBER_AXE_LAYERS;
            case SCYTHE -> PatternIcons.SCYTHE_LAYERS;
            case CLEAVER -> new String[]{"cleaver/_cleaver_handle.png", "cleaver/_cleaver_head.png",
                    "cleaver/_cleaver_shield.png", "cleaver/_cleaver_guard.png"};
            case BATTLEAXE -> new String[]{"battleaxe/_battleaxe_handle.png", "battleaxe/_battleaxe_fronthead.png",
                    "battleaxe/_battleaxe_backhead.png", "battleaxe/_battleaxe_binding.png"};
            case SPEAR -> new String[]{"javelin/handle_tconstruct_wood.png", "javelin/head_tconstruct_copper.png",
                    "javelin/guard_tconstruct_wood.png", "javelin/grip_tconstruct_wood.png"};
            default -> throw new IllegalArgumentException("Expected a large tool");
        };
        renderLayers(graphics, layers);
    }

    static void renderSwordIcon(GuiGraphics graphics, ToolKind kind) {
        if (kind == ToolKind.CUTLASS) {
            renderLayers(graphics, "cutlass/_cutlass_handle.png", "cutlass/_cutlass_blade.png", "cutlass/_cutlass_guard.png");
            return;
        }
        String prefix = switch (kind) {
            case BROADSWORD -> "broadsword/_sword_";
            case LONGSWORD -> "longsword/_longsword_";
            case RAPIER -> "rapier/_rapier_";
            case DAGGER -> "dagger/_dagger_";
            default -> throw new IllegalArgumentException("Expected a guarded weapon");
        };
        renderLayers(graphics, prefix + "handle.png", prefix + "blade.png", prefix + "accessory.png");
    }

    static void renderRangedIcon(GuiGraphics graphics, ToolKind kind) {
        switch (kind) {
            case SHORTBOW -> renderLayers(graphics, "shortbow/string_bowstring.png",
                    "shortbow/wood_bow_top.png", "shortbow/wood_bow_bottom.png");
            case LONGBOW -> renderLayers(graphics, "longbow/_bowstring.png", "longbow/wood_bow_top.png",
                    "longbow/wood_bow_bottom.png", "longbow/wood_bow_grip.png");
            case CROSSBOW -> renderLayers(graphics, "crossbow/wood_crossbow_body.png", "crossbow/wood_crossbow_bow.png",
                    "crossbow/_crossbow_string.png", "crossbow/wood_crossbow_binding.png");
            case SHURIKEN -> renderLayers(graphics, "shuriken/wood_shuriken.png", "shuriken/wood_shuriken_flip_x.png",
                    "shuriken/wood_shuriken_flip_y.png", "shuriken/wood_shuriken_flip_xy.png");
            case JAVELIN -> renderLayers(graphics, "javelin/wood_javelin_handle.png",
                    "javelin/wood_javelin_head.png", "javelin/wood_javelin_accessory.png");
            case ARROW -> renderLayers(graphics, "arrow/wood_arrow_shaft.png",
                    "arrow/wood_arrow_head.png", "arrow/feather_arrow_fletching.png");
            case BOLT -> renderLayers(graphics, "bolt/wood_bolt_shaft_feather.png", "bolt/copper_bolt_head.png");
            case THROWING_KNIFE -> renderLayers(graphics, "throwingknife/_knife_handle.png", "throwingknife/_knife_blade.png");
            default -> throw new IllegalArgumentException("Expected a ranged tool");
        }
    }

    static void renderDefenseIcon(GuiGraphics graphics, ToolKind kind) {
        if (kind.isPlateArmor()) {
            String folder = "defense/plate/" + DefenseContent.armorType(kind).getName() + "/";
            renderLayers(graphics, folder + "maille_tconstruct_leather.png", folder + "plating_tconstruct_copper.png");
        } else if (kind == ToolKind.BATTLESIGN) {
            renderLayers(graphics, "battlesign/_battlesign_handle.png", "battlesign/_battlesign_head.png");
        } else {
            if (kind == ToolKind.PLATE_SHIELD) {
                renderLayers(graphics, "defense/plate/shield/core_tconstruct_wood.png", "defense/plate/shield/plating_tconstruct_copper.png");
            } else renderLayers(graphics, "defense/travelers/shield/wood_tconstruct_wood.png",
                    "defense/travelers/shield/cuirass_tconstruct_leather.png");
        }
    }

    private static void renderLayers(GuiGraphics graphics, String... layers) {
        for (String path : layers) {
            graphics.blit(ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "textures/item/" + path),
                    0, 0, 0, 0, 16, 16, 16, 16);
        }
    }

    private static final class PatternIcons {
        private static final ResourceLocation PICKAXE =
                ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "textures/gui/tinker_pattern/pickaxe.png");
        private static final ResourceLocation PICK_HEAD =
                ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "textures/gui/tinker_pattern/pick_head.png");
        private static final ResourceLocation REPAIR =
                ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "textures/gui/tinker_pattern/button_repair.png");
        private static final ResourceLocation SHOVEL_HEAD =
                ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "textures/item/shovel/_shovel_head.png");
        private static final ResourceLocation SHOVEL_HANDLE =
                ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "textures/item/shovel/_shovel_handle.png");
        private static final String[] HAMMER_LAYERS = {
                "hammer/_hammer_handle.png", "hammer/_hammer_head.png", "hammer/_hammer_front.png", "hammer/_hammer_back.png"
        };
        private static final String[] EXCAVATOR_LAYERS = {
                "excavator/_excavator_handle.png", "excavator/_excavator_head.png",
                "excavator/_excavator_binding.png", "excavator/_excavator_grip.png"
        };
        private static final String[] LUMBER_AXE_LAYERS = {
                "lumberaxe/_lumberaxe_handle.png", "lumberaxe/_lumberaxe_head.png",
                "lumberaxe/_lumberaxe_shield.png", "lumberaxe/_lumberaxe_binding.png"
        };
        private static final String[] SCYTHE_LAYERS = {
                "scythe/_scythe_handle.png", "scythe/_scythe_head.png",
                "scythe/_scythe_binding.png", "scythe/_scythe_accessory.png"
        };
    }
}
