package dev.forgebound.compat.recipes;

import com.mojang.datafixers.util.Either;
import dev.forgebound.metallurgy.ClientFoundryInformation;
import dev.forgebound.equipment.WorkshopScreenAreas;
import dev.forgebound.equipment.CreativeSlotItem;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.ingredients.subtypes.ISubtypeInterpreter;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.IExtraIngredientRegistration;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import mezz.jei.api.registration.ISubtypeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.neoforged.fml.ModList;

import java.util.EnumMap;
import java.util.List;

@JeiPlugin
public final class ForgeboundJeiPlugin implements IModPlugin {
    private final EnumMap<BrowserRecipe.Category, RecipeType<BrowserRecipe>> types = new EnumMap<>(BrowserRecipe.Category.class);

    public ForgeboundJeiPlugin() {
        for (var category : BrowserRecipe.Category.values()) {
            types.put(category, RecipeType.create(category.id.getNamespace(), category.id.getPath(), BrowserRecipe.class));
        }
    }

    @Override public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("forgebound", "recipe_browser");
    }

    @Override public void registerItemSubtypes(ISubtypeRegistration registration) {
        var interpreter = new ISubtypeInterpreter<ItemStack>() {
            @Override public Object getSubtypeData(ItemStack stack, UidContext context) {
                var identity = BrowserPartIdentity.of(stack);
                return identity == null || identity.fluid() != null ? identity : identity.part();
            }

            @Override public String getLegacyStringSubtypeInfo(ItemStack stack, UidContext context) {
                var id = BrowserPartIdentity.of(stack);
                return id == null ? "" : id.legacyKey();
            }
        };
        for (var item : BrowserPartIdentity.registeredItems()) {
            registration.registerSubtypeInterpreter(item, interpreter);
        }
        var equipment = new ISubtypeInterpreter<ItemStack>() {
            @Override public Object getSubtypeData(ItemStack stack, UidContext context) { return BrowserPartIdentity.equipment(stack); }
            @Override public String getLegacyStringSubtypeInfo(ItemStack stack, UidContext context) {
                return BrowserPartIdentity.equipmentLegacy(stack);
            }
        };
        for (var item : BrowserPartIdentity.equipmentItems()) registration.registerSubtypeInterpreter(item,equipment);
        registration.registerSubtypeInterpreter(CreativeSlotItem.variants().getFirst().getItem(),new ISubtypeInterpreter<ItemStack>() {
            @Override public Object getSubtypeData(ItemStack stack, UidContext context) { return CreativeSlotItem.variantKey(stack); }
            @Override public String getLegacyStringSubtypeInfo(ItemStack stack, UidContext context) { return CreativeSlotItem.variantKey(stack); }
        });
    }

    @Override public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        var areas = new IGuiContainerHandler<AbstractContainerScreen<?>>() {
            @Override public List<Rect2i> getGuiExtraAreas(AbstractContainerScreen<?> screen) {
                return screen instanceof WorkshopScreenAreas workshop ? workshop.extraAreas() : List.of();
            }
        };
        for (var screen : WorkshopScreenAreas.screens()) registration.addGuiContainerHandler(screen, areas);
    }

    @Override public void registerCategories(IRecipeCategoryRegistration registration) {
        if (ModList.get().isLoaded("emi")) return;
        var gui = registration.getJeiHelpers().getGuiHelper();
        types.forEach((category, type) -> {
            if (!category.workstations().isEmpty()) registration.addRecipeCategories(new Category(category, type, gui));
        });
    }

    @Override public void registerExtraIngredients(IExtraIngredientRegistration registration) {
        if (!ModList.get().isLoaded("emi")) {
            var additions = new java.util.ArrayList<>(BrowserLayout.displayParts(recipes()));
            additions.addAll(CreativeSlotItem.variants());
            registration.addExtraItemStacks(additions);
        }
    }

    @Override public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        var craftingStation = ResourceLocation.fromNamespaceAndPath("forgebound", "crafting_station");
        registration.addRecipeCatalyst(BuiltInRegistries.ITEM.get(craftingStation).getDefaultInstance(), RecipeTypes.CRAFTING);
        if (ModList.get().isLoaded("emi")) return;
        types.forEach((category, type) -> category.workstations()
                .forEach(station -> registration.addRecipeCatalyst(station, type)));
    }

    @Override public void registerRecipes(IRecipeRegistration registration) {
        if (ModList.get().isLoaded("emi")) return;
        registration.addIngredientInfo(CreativeSlotItem.variants(),VanillaTypes.ITEM_STACK,CreativeSlotItem.instructions());
        var recipes = recipes();
        types.forEach((category, type) -> {
            if (!category.workstations().isEmpty()) {
                registration.addRecipes(type, recipes.stream().filter(recipe -> recipe.station().category == category).toList());
            }
        });
    }

    @Override public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration) {
        ForgeboundJeiTransfers.register(registration,types,!ModList.get().isLoaded("emi"));
    }

    private static List<BrowserRecipe> recipes() {
        var client = Minecraft.getInstance().getConnection();
        return client == null ? List.of() : BrowserSync.recipes(client.getConnection());
    }

    private record Category(BrowserRecipe.Category category, RecipeType<BrowserRecipe> type, IGuiHelper gui)
            implements IRecipeCategory<BrowserRecipe> {
        @Override public RecipeType<BrowserRecipe> getRecipeType() { return type; }
        @Override public Component getTitle() { return category.title(); }
        @Override public IDrawable getIcon() { return gui.createDrawableItemStack(category.workstations().getFirst()); }
        @Override public int getWidth() { return BrowserLayout.WIDTH; }
        @Override public int getHeight() { return BrowserLayout.height(category); }
        @Override public ResourceLocation getRegistryName(BrowserRecipe recipe) { return recipe.id(); }

        @Override public void setRecipe(IRecipeLayoutBuilder layout, BrowserRecipe recipe, IFocusGroup focuses) {
            for (int i = 0; i < recipe.inputs().size(); i++) {
                var input = recipe.inputs().get(i);
                boolean directFluid = recipe.station().category==BrowserRecipe.Category.CASTING && !input.fluid().isEmpty();
                var role = directFluid || input.catalyst() && !recipe.reusableInput(input)
                        ? RecipeIngredientRole.CATALYST : RecipeIngredientRole.INPUT;
                var slot = layout.addSlot(role, BrowserLayout.inputX(recipe,i), BrowserLayout.inputY(recipe,i)).setStandardSlotBackground();
                ingredient(slot, input);
                if (input.catalyst()) slot.addRichTooltipCallback((view, tooltip) -> tooltip.add(recipe.catalystTooltip()));
            }
            if (BrowserLayout.modifierGrid(recipe)) {
                layout.addSlot(RecipeIngredientRole.RENDER_ONLY, BrowserLayout.modifierEquipmentX(), BrowserLayout.modifierEquipmentY())
                        .setStandardSlotBackground()
                        .addRichTooltipCallback((view, tooltip) -> tooltip.add(recipe.modifierEquipmentHint()));
            }
            for (int i = 0; i < recipe.outputs().size(); i++) {
                ingredient(layout.addOutputSlot(BrowserLayout.OUTPUT_X, BrowserLayout.outputY(recipe,i)).setOutputSlotBackground(),
                        recipe.outputs().get(i));
            }
            layout.addSlot(RecipeIngredientRole.RENDER_ONLY, BrowserLayout.OUTPUT_X, BrowserLayout.stationY(recipe))
                    .setStandardSlotBackground().addItemStack(recipe.station().stack());
        }

        private static void ingredient(IRecipeSlotBuilder slot, BrowserRecipe.Ingredient value) {
            if (value.fluid().isEmpty()) {
                slot.addItemStacks(value.items());
            } else {
                var fluid = value.fluid();
                slot.setFluidRenderer(fluid.getAmount(), false, 16, 16)
                        .addFluidStack(fluid.getFluid(), fluid.getAmount(), fluid.getComponentsPatch());
                slot.addRichTooltipCallback((view,tooltip) -> replaceFluidAmount(tooltip,ClientFoundryInformation.recipeAmount(fluid)));
            }
        }

        @Override public void draw(BrowserRecipe recipe, IRecipeSlotsView slots, GuiGraphics graphics, double mx, double my) {
            if (!recipe.outputs().isEmpty()) gui.getRecipeArrow().draw(graphics, BrowserLayout.ARROW_X, BrowserLayout.ARROW_Y);
            int y = BrowserLayout.notesY(recipe);
            for (var note : BrowserLayout.noteLines(recipe, Minecraft.getInstance().font)) {
                graphics.drawString(Minecraft.getInstance().font, note, 2, y, 0x404040, false);
                y += 10;
            }
        }
    }

    static void replaceFluidAmount(ITooltipBuilder tooltip,List<Component> amount) {
        var lines=tooltip.getLines();
        int position=lines.size();
        for (int index=0;index<lines.size();) {
            if (lines.get(index).left().filter(ForgeboundJeiPlugin::nativeFluidAmount).isPresent()) {
                position=Math.min(position,index);
                lines.remove(index);
            } else index++;
        }
        lines.addAll(position,amount.stream().map(Either::<FormattedText,TooltipComponent>left).toList());
    }

    private static boolean nativeFluidAmount(FormattedText line) {
        return line instanceof Component component && component.getContents() instanceof TranslatableContents text && (text.getKey().equals("jei.tooltip.liquid.amount")
                || text.getKey().equals("jei.tooltip.liquid.amount.with.capacity"));
    }
}
