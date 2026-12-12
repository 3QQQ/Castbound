package dev.forgebound.metallurgy;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.Optional;

final class MelterScreen extends AbstractContainerScreen<MelterMenu> {
    private static final net.minecraft.resources.ResourceLocation BACKGROUND = MetallurgyContent.id("textures/gui/melter.png");
    private static final FoundryHeatBar BAR = new FoundryHeatBar(-4);

    MelterScreen(MelterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        var state=BAR.hovered(menu,menu.meltingSlots(),mouseX-leftPos,mouseY-topPos);
        if (state.state()!=FoundrySlotStatus.State.EMPTY) {
            graphics.renderTooltip(font,state.tooltip(),Optional.empty(),mouseX,mouseY);
            return;
        }
        renderTooltip(graphics, mouseX, mouseY);
        if (isHovering(90, 16, 52, 52, mouseX, mouseY)) {
            var liquid = new FluidStack(menu.fluid(), menu.amount());
            graphics.renderTooltip(font,MetallurgyInformation.liquid(liquid,menu.amount(),MelterBlockEntity.CAPACITY,
                            ClientFoundryInformation.units(liquid),false,Screen.hasShiftDown()),
                    Optional.empty(), mouseX, mouseY);
        } else if (isHovering(153, 32, 12, 36, mouseX, mouseY)) {
            graphics.renderTooltip(font, MetallurgyInformation.fuel(menu.lava()), Optional.empty(), mouseX, mouseY);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(BACKGROUND, leftPos, topPos, 0, 0, imageWidth, imageHeight);
        graphics.blit(BACKGROUND, leftPos + 152, topPos + 31, 194, 52, 14, 38);
        drawFluid(graphics, menu.fluid(), 90, 16, 52, 52, menu.amount(), MelterBlockEntity.CAPACITY);
        drawFluid(graphics, Fluids.LAVA, 153, 32, 12, 36, Math.min(menu.lava(), 4000), 4000);
        graphics.blit(BACKGROUND, leftPos + 90, topPos + 16, 176, 0, 52, 52);
        for (int slot = 0; slot < MelterBlockEntity.SLOTS; slot++) {
            BAR.draw(graphics,leftPos,topPos,menu.getSlot(slot),menu.status(slot));
        }
    }

    private void drawFluid(GuiGraphics graphics, Fluid fluid, int x, int y, int w, int h, int amount, int capacity) {
        if (amount <= 0 || fluid == Fluids.EMPTY) return;
        var texture = IClientFluidTypeExtensions.of(fluid).getStillTexture();
        if (texture == null) return;
        var sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(texture);
        int fill = Math.clamp(amount * h / capacity, 1, h);
        graphics.blit(leftPos + x, topPos + y + h - fill, 0, w, fill, sprite);
    }

}
