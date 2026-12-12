package dev.forgebound.guide;

import dev.forgebound.compat.recipes.BrowserLayout;
import dev.forgebound.compat.recipes.BrowserRecipe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.function.Consumer;

/** Draws the recipe-viewer slots on printed pages and in the encyclopedia. */
final class GuideRecipeDiagram {
    static final int WIDTH = BrowserLayout.WIDTH;
    static final int ASSEMBLY_HEIGHT = 64;
    private static final int GRID_SLOT = 19;
    static final int GRID_PREVIEW_HEIGHT = 3 * GRID_SLOT + 3 + 11;

    record Slot(int x, int y, ItemStack stack, FluidStack fluid, boolean retained) {}

    private GuideRecipeDiagram() {}

    static int height(BrowserRecipe recipe) {
        if (recipe.assemblyKind() != null) return ASSEMBLY_HEIGHT;
        int height = recipe.outputs().isEmpty() ? 24 : BrowserLayout.ARROW_Y + 15;
        if (BrowserLayout.modifierGrid(recipe)) height = Math.max(height, BrowserLayout.modifierEquipmentY() + 18);
        for (int index = 0; index < recipe.inputs().size(); index++) height = Math.max(height, BrowserLayout.inputY(recipe, index) + 18);
        for (int index = 0; index < recipe.outputs().size(); index++) height = Math.max(height, BrowserLayout.outputY(recipe, index) + 18);
        return height;
    }

    static void draw(GuiGraphics graphics, Font font, BrowserRecipe recipe, int left, int top, int ink, int phase, Consumer<Slot> hover) {
        for (int index = 0; index < recipe.inputs().size(); index++) {
            drawSlot(graphics, font, hover, recipe.inputs().get(index), phase, left + BrowserLayout.inputX(recipe, index),
                    top + BrowserLayout.inputY(recipe, index));
        }
        if (BrowserLayout.modifierGrid(recipe)) {
            int x = left + BrowserLayout.modifierEquipmentX();
            int y = top + BrowserLayout.modifierEquipmentY();
            graphics.fill(x - 1, y - 1, x + 17, y + 17, 0x4379624b);
            hover.accept(new Slot(x, y, ItemStack.EMPTY, FluidStack.EMPTY, false));
        }
        if (!recipe.outputs().isEmpty()) {
            graphics.drawString(font, "→", left + BrowserLayout.ARROW_X, top + BrowserLayout.ARROW_Y + 4, ink, false);
            for (int index = 0; index < recipe.outputs().size(); index++) {
                drawSlot(graphics, font, hover, recipe.outputs().get(index), phase, left + BrowserLayout.OUTPUT_X,
                        top + BrowserLayout.outputY(recipe, index));
            }
        }
    }

    static int gridHeight(GuideData.RecipeGrid grid) {
        return grid.height() * GRID_SLOT + 3 + (showShapeless(grid) ? 11 : 0);
    }

    static void drawGrid(GuiGraphics graphics, Font font, GuideData.RecipeGrid grid, int left, int top, int ink,
                         int phase, Consumer<Slot> hover) {
        for (int index = 0; index < grid.cells().size(); index++) {
            int x = left + 4 + index % grid.width() * GRID_SLOT;
            int y = top + 1 + index / grid.width() * GRID_SLOT;
            graphics.fill(x - 1, y - 1, x + 17, y + 17, 0x4379624b);
            var choices = grid.cells().get(index).items();
            if (!choices.isEmpty()) drawItem(graphics, font, hover, choices.get(Math.floorMod(phase, choices.size())), false, x, y);
        }
        int middle = top + (grid.height() * GRID_SLOT - 16) / 2;
        graphics.drawString(font, "→", left + 76, middle + 4, ink, false);
        drawItem(graphics, font, hover, grid.result(), false, left + 108, middle);
        if (showShapeless(grid)) {
            graphics.drawString(font, GuideCatalog.label("book.shapeless"), left, top + grid.height() * GRID_SLOT + 3, ink, false);
        }
    }

    private static boolean showShapeless(GuideData.RecipeGrid grid) {
        return grid.shapeless() && grid.cells().size() > 1;
    }

    private static void drawSlot(GuiGraphics graphics, Font font, Consumer<Slot> hover, BrowserRecipe.Ingredient slot, int phase, int x, int y) {
        graphics.fill(x - 1, y - 1, x + 17, y + 17, 0x4379624b);
        var fluid = slot.fluid();
        if (!fluid.isEmpty()) {
            drawFluid(graphics, fluid, x, y);
            hover.accept(new Slot(x, y, ItemStack.EMPTY, fluid, slot.catalyst()));
        } else if (!slot.items().isEmpty()) {
            var stack = slot.items().get(Math.floorMod(phase, slot.items().size()));
            drawItem(graphics, font, hover, stack, slot.catalyst(), x, y);
        }
    }

    private static void drawItem(GuiGraphics graphics, Font font, Consumer<Slot> hover, ItemStack stack, boolean retained, int x, int y) {
        graphics.renderItem(stack, x, y);
        graphics.renderItemDecorations(font, stack, x, y);
        hover.accept(new Slot(x, y, stack, FluidStack.EMPTY, retained));
    }

    static void drawFluid(GuiGraphics graphics, FluidStack liquid, int x, int y) {
        var fluid = IClientFluidTypeExtensions.of(liquid.getFluid());
        var texture = fluid.getStillTexture(liquid);
        if (texture == null) return;
        var sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(texture);
        int argb = fluid.getTintColor(liquid);
        graphics.setColor((argb >> 16 & 255) / 255F, (argb >> 8 & 255) / 255F, (argb & 255) / 255F, (argb >>> 24) / 255F);
        graphics.blit(x, y, 0, 16, 16, sprite);
        graphics.setColor(1F, 1F, 1F, 1F);
    }

    static Component fluidLabel(FluidStack fluid) {
        return fluid.getHoverName().copy().append(Component.literal(" · " + fluid.getAmount() + " mB"));
    }
}
