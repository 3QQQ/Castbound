package dev.forgebound.equipment;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

final class PortableWorkbenchScreen extends AbstractContainerScreen<PortableWorkbenchMenu> {
    private static final ResourceLocation TEXTURE = ResourceLocation.withDefaultNamespace("textures/gui/container/crafting_table.png");

    PortableWorkbenchScreen(PortableWorkbenchMenu menu,Inventory inventory,Component title) { super(menu,inventory,title); }

    @Override protected void renderBg(GuiGraphics graphics,float tick,int mouseX,int mouseY) {
        graphics.blit(TEXTURE,leftPos,topPos,0,0,imageWidth,imageHeight);
        graphics.blit(TEXTURE,leftPos+29,topPos+16,54,54,12,12,1,1,256,256);
        for (int row = 0; row < 2; row++)
            for (int col = 0; col < 2; col++)
                graphics.blit(TEXTURE,leftPos+38+col*18,topPos+25+row*18,29,16,18,18);
    }

    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float tick) {
        super.render(graphics,mouseX,mouseY,tick);
        renderTooltip(graphics,mouseX,mouseY);
    }
}
