package dev.forgebound.metallurgy;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.inventory.Slot;

import java.util.List;

/** Uses the existing four furnace bar sprites for heat and the reasons a slot pauses. */
record FoundryHeatBar(int offset) {
    private static final int WIDTH=3;
    private static final int HEIGHT=16;
    private static final int TEXTURE_TOP=150;
    private static final net.minecraft.resources.ResourceLocation ATLAS=MetallurgyContent.id("textures/gui/melter.png");

    void draw(GuiGraphics graphics,int left,int top,Slot slot,FoundrySlotStatus status) {
        if (status.state()==FoundrySlotStatus.State.EMPTY) return;
        int source = switch (status.state()) {
            case HEATING -> 176;
            case NO_FUEL, TOO_COLD -> 179;
            case NO_ROOM -> 182;
            default -> 185;
        };
        int height=switch (status.state()) {
            case HEATING, NO_FUEL -> 1+status.progress()*(HEIGHT-1)/100;
            default -> HEIGHT;
        };
        int placement=HEIGHT-height;
        graphics.blit(ATLAS,left+slot.x+offset,top+slot.y+placement,source,TEXTURE_TOP+placement,WIDTH,height);
    }

    FoundrySlotStatus hovered(FoundryInputMenu menu,List<Slot> slots,int x,int y) {
        for (var slot : slots) {
            int left=slot.x+offset;
            if (x>=left && x<left+WIDTH && y>=slot.y && y<slot.y+HEIGHT) return menu.inputStatus(slot);
        }
        return FoundrySlotStatus.EMPTY;
    }
}
