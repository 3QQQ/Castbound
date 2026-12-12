package dev.forgebound.equipment;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

import java.util.Optional;

final class ProcessLoadingScreen extends AbstractContainerScreen<ProcessLoadingMenu> {
    private static final ResourceLocation INVENTORY = ResourceLocation.withDefaultNamespace("textures/gui/container/hopper.png");
    private static final ResourceLocation SLOT = ResourceLocation.withDefaultNamespace("container/slot");
    private static final int METER_X=8;
    private static final int METER_Y=26;
    private static final int METER_WIDTH=30;

    ProcessLoadingScreen(ProcessLoadingMenu menu,Inventory player,Component title) {
        super(menu,player,title);
        imageHeight = 133;
        inventoryLabelY = 40;
    }

    @Override protected void renderBg(GuiGraphics graphics,float partialTick,int mouseX,int mouseY) {
        graphics.blit(INVENTORY,leftPos,topPos,0,0,imageWidth,imageHeight);
        graphics.fill(leftPos+31,topPos+18,leftPos+144,topPos+37,0xFFC6C6C6);
        for (int index=0;index<menu.inputCount();index++) {
            var slot = menu.getSlot(index);
            graphics.blitSprite(SLOT,leftPos+slot.x-1,topPos+slot.y-1,18,18);
        }
        var status=menu.status();
        int x=leftPos+METER_X, y=topPos+METER_Y;
        graphics.fill(x,y,x+METER_WIDTH,y+5,0xff505050);
        graphics.fill(x+1,y+1,x+METER_WIDTH-1,y+4,0xff858585);
        int done=status.fill(METER_WIDTH-2);
        if (done>0) graphics.fill(x+1,y+1,x+1+done,y+4,status.blocked() ? 0xffba634e : 0xffdab64a);
    }

    @Override protected void renderLabels(GuiGraphics graphics,int mouseX,int mouseY) {
        super.renderLabels(graphics,mouseX,mouseY);
        var status=menu.status();
        var phase=status.name();
        int start=imageWidth-8-font.width(phase);
        if (start>titleLabelX+font.width(title)+6) graphics.drawString(font,phase,start,titleLabelY,status.blocked() ? 0x902222 : 0x404040,false);
    }

    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partialTick) {
        super.render(graphics,mouseX,mouseY,partialTick);
        if (isHovering(METER_X,METER_Y,METER_WIDTH,5,mouseX,mouseY)) {
            graphics.renderTooltip(font,menu.status().tooltip(),Optional.empty(),mouseX,mouseY);
        } else renderTooltip(graphics,mouseX,mouseY);
    }
}
