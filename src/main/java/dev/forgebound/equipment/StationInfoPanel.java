package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * Adapted from Tinkers' Construct's InfoPanelScreen wood border and text layout.
 * Copyright (c) 2022 SlimeKnights, MIT. See META-INF/licenses/tinkers-construct.txt.
 */
final class StationInfoPanel {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "textures/gui/panel.png");
    private static final int BORDER = 4;
    private static final int PADDING = 5;
    private static final int SKIN_WIDTH = 118;
    private static final int SKIN_HEIGHT = 75;
    private static final int WOOD_OFFSET = SKIN_WIDTH + 2 * BORDER;
    private static final int BODY_Y = 18;
    private static final int TEXT_COLOR = 0xfff0f0f0;

    private final Font font;
    private final int x;
    private final int y;
    private final int width;
    private final int height;
    private final ResourceLocation classicBackground;
    private Component caption = Component.empty();
    private List<Component> text = List.of();
    private List<FormattedCharSequence> lines = List.of();
    private int scroll;

    StationInfoPanel(Font font, int x, int y, int width, int height) {
        this(font, x, y, width, height, null);
    }

    StationInfoPanel(Font font, int x, int y, int width, int height, ResourceLocation classicBackground) {
        this.font = font;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.classicBackground = classicBackground;
    }

    void setText(Component caption, List<Component> text) {
        if (this.caption.equals(caption) && this.text.equals(text)) {
            return;
        }
        if (!this.caption.equals(caption)) {
            scroll = 0;
        }
        this.caption = caption;
        this.text = List.copyOf(text);
        this.lines = wrap(width - PADDING * 2);
        if (maxScroll() > 0) {
            this.lines = wrap(width - PADDING * 2 - 5);
        }
        scroll = Math.min(scroll, maxScroll());
    }

    private List<FormattedCharSequence> wrap(int width) {
        List<FormattedCharSequence> wrapped = new ArrayList<>();
        for (Component textComponent : text) {
            if (textComponent.getString().isEmpty()) {
                wrapped.add(Component.empty().getVisualOrderText());
                continue;
            }
            wrapped.addAll(font.split(textComponent, width));
        }
        return wrapped;
    }

    boolean contains(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    Rect2i bounds() { return new Rect2i(x, y, width, height); }

    boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (!contains(mouseX, mouseY) || maxScroll() == 0 || delta == 0) {
            return false;
        }
        scroll = Mth.clamp(scroll - (int) Math.signum(delta), 0, maxScroll());
        return true;
    }

    private int visibleLines() {
        return (height - BODY_Y - PADDING) / (font.lineHeight + 1);
    }

    private int maxScroll() {
        return Math.max(0, lines.size() - visibleLines());
    }

    void draw(GuiGraphics graphics) {
        drawFrame(graphics);
        graphics.drawString(font, caption, x + (width - font.width(caption)) / 2, y + PADDING, TEXT_COLOR, true);
        for (int line = 0; line < visibleLines() && scroll + line < lines.size(); line++) {
            graphics.drawString(font, lines.get(scroll + line), x + PADDING,
                    y + BODY_Y + line * (font.lineHeight + 1), TEXT_COLOR, true);
        }
        if (maxScroll() > 0) {
            int travel = height - BODY_Y - PADDING - 5;
            graphics.blit(TEXTURE, x + width - 7, y + BODY_Y + travel * scroll / maxScroll(), 6, 83, 3, 5);
        }
    }

    private void drawFrame(GuiGraphics graphics) {
        if (classicBackground != null) {
            graphics.blit(classicBackground, x, y, width, height, 0, 0, 126, 172, 256, 256);
            return;
        }
        int middleWidth = width - 2 * BORDER;
        int middleHeight = height - 2 * BORDER;
        int right = x + width - BORDER;
        int bottom = y + height - BORDER;
        int skinRight = WOOD_OFFSET + BORDER + SKIN_WIDTH;
        int skinBottom = BORDER + SKIN_HEIGHT;

        blit(graphics, x, y, BORDER, BORDER, WOOD_OFFSET, 0, BORDER, BORDER);
        blit(graphics, right, y, BORDER, BORDER, skinRight, 0, BORDER, BORDER);
        blit(graphics, x, bottom, BORDER, BORDER, WOOD_OFFSET, skinBottom, BORDER, BORDER);
        blit(graphics, right, bottom, BORDER, BORDER, skinRight, skinBottom, BORDER, BORDER);
        blit(graphics, x + BORDER, y, middleWidth, BORDER, WOOD_OFFSET + BORDER, 0, SKIN_WIDTH, BORDER);
        blit(graphics, x + BORDER, bottom, middleWidth, BORDER, WOOD_OFFSET + BORDER, skinBottom, SKIN_WIDTH, BORDER);
        blit(graphics, x, y + BORDER, BORDER, middleHeight, WOOD_OFFSET, BORDER, BORDER, SKIN_HEIGHT);
        blit(graphics, right, y + BORDER, BORDER, middleHeight, skinRight, BORDER, BORDER, SKIN_HEIGHT);
        blit(graphics, x + BORDER, y + BORDER, middleWidth, middleHeight, BORDER, BORDER, SKIN_WIDTH, SKIN_HEIGHT);
    }

    private static void blit(GuiGraphics graphics, int x, int y, int width, int height,
                             int u, int v, int sourceWidth, int sourceHeight) {
        graphics.blit(TEXTURE, x, y, width, height, u, v, sourceWidth, sourceHeight, 256, 256);
    }
}
