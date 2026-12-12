package dev.forgebound.equipment;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** The same compact selector fits beneath both workshop result slots. */
final class WorkshopRemovalControls {
    private static final int X = 82;
    private static final int Y = 58;
    private static final int BUTTON_WIDTH = 14;
    private static final int LABEL_WIDTH = 56;
    private final Button previous;
    private final Button next;
    private final Supplier<Component> label;
    private final int labelLeft;
    private final int labelTop;
    private boolean visible;

    WorkshopRemovalControls(int left,int top,Supplier<Component> label,Runnable back,Runnable forward,Consumer<Button> add) {
        this.label = label;
        labelLeft = left + X + BUTTON_WIDTH;
        labelTop = top + Y;
        previous = button(left + X,labelTop,"‹",back,"container.forgebound.workshop.remove_previous");
        next = button(labelLeft + LABEL_WIDTH,labelTop,"›",forward,"container.forgebound.workshop.remove_next");
        add.accept(previous);
        add.accept(next);
        update(false,0);
    }

    private static Button button(int x,int y,String symbol,Runnable action,String tooltip) {
        return Button.builder(Component.literal(symbol),ignored -> action.run()).bounds(x,y,BUTTON_WIDTH,BUTTON_WIDTH)
                .tooltip(Tooltip.create(Component.translatable(tooltip))).build();
    }

    void update(boolean active,int count) {
        visible = active && count > 0;
        previous.visible = next.visible = visible && count > 1;
    }

    void renderLabel(GuiGraphics graphics,Font font,int color) {
        if (!visible) return;
        var text = font.plainSubstrByWidth(label.get().getString(),LABEL_WIDTH - 2);
        graphics.drawString(font,text,X + BUTTON_WIDTH + (LABEL_WIDTH - font.width(text)) / 2,Y + 3,color,false);
    }

    void renderTooltip(GuiGraphics graphics,Font font,int mouseX,int mouseY) {
        if (visible && mouseX >= labelLeft && mouseX < labelLeft + LABEL_WIDTH
                && mouseY >= labelTop && mouseY < labelTop + BUTTON_WIDTH) {
            graphics.renderTooltip(font,label.get(),mouseX,mouseY);
        }
    }
}
