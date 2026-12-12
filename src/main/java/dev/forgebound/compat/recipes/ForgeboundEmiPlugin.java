package dev.forgebound.compat.recipes;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiInfoRecipe;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.render.EmiTexture;
import dev.emi.emi.api.stack.Comparison;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.ListEmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.api.widget.SlotWidget;
import dev.emi.emi.api.widget.WidgetHolder;
import dev.forgebound.equipment.WorkshopScreenAreas;
import dev.forgebound.equipment.CreativeSlotItem;
import dev.forgebound.metallurgy.ClientFoundryInformation;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Set;

@EmiEntrypoint
public final class ForgeboundEmiPlugin implements EmiPlugin {
    @Override public void register(EmiRegistry registry) {
        registry.addGenericExclusionArea((screen, add) -> {
            if (screen instanceof WorkshopScreenAreas workshop) {
                for (var area : workshop.extraAreas()) add.accept(new Bounds(area.getX(), area.getY(), area.getWidth(), area.getHeight()));
            }
        });
        var categories = new EnumMap<BrowserRecipe.Category, EmiRecipeCategory>(BrowserRecipe.Category.class);
        for (var definition : BrowserRecipe.Category.values()) {
            var stations = definition.workstations();
            if (stations.isEmpty()) continue;
            var category = new EmiRecipeCategory(definition.id, EmiStack.of(stations.getFirst())) {
                @Override public Component getName() { return definition.title(); }
            };
            categories.put(definition, category);
            registry.addCategory(category);
            stations.forEach(station -> registry.addWorkstation(category, EmiStack.of(station)));
        }
        var comparison = Comparison.compareData(stack -> BrowserPartIdentity.of(stack.getItemStack()));
        for (var item : BrowserPartIdentity.registeredItems()) {
            registry.setDefaultComparison(EmiStack.of(item), comparison);
        }
        var equipment = Comparison.compareData(stack -> BrowserPartIdentity.equipment(stack.getItemStack()));
        for (var item : BrowserPartIdentity.equipmentItems()) registry.setDefaultComparison(EmiStack.of(item),equipment);
        ForgeboundEmiTransfers.register(registry);
        var creativeSlots = CreativeSlotItem.variants().stream().map(EmiStack::of).toList();
        registry.setDefaultComparison(creativeSlots.getFirst(),Comparison.compareData(stack -> CreativeSlotItem.variantKey(stack.getItemStack())));
        creativeSlots.forEach(registry::addEmiStack);
        registry.addRecipe(new EmiInfoRecipe(List.copyOf(creativeSlots),List.of(CreativeSlotItem.instructions()),
                ResourceLocation.fromNamespaceAndPath("forgebound","/info/creative_slot")));
        var client = Minecraft.getInstance().getConnection();
        if (client == null) return;
        var recipes = BrowserSync.recipes(client.getConnection());
        BrowserLayout.displayParts(recipes).forEach(stack -> registry.addEmiStack(EmiStack.of(stack)));
        for (var recipe : recipes) {
            var category = categories.get(recipe.station().category);
            if (category != null) registry.addRecipe(new View(recipe, category));
        }
    }

    private static EmiIngredient ingredient(BrowserRecipe.Ingredient value) {
        return ingredient(value,false,Set.of());
    }

    private static EmiIngredient ingredient(BrowserRecipe.Ingredient value,boolean returned,Set<Item> exactItems) {
        if (!value.fluid().isEmpty()) {
            var fluid = value.fluid();
            return EmiStack.of(fluid.getFluid(), fluid.getComponentsPatch(), fluid.getAmount());
        }
        var items = value.items().stream().map(item -> {
            var stack = exactItems.contains(item.getItem()) ? ForgeboundEmiTransfers.exactStock(item).setAmount(1) : EmiStack.of(item);
            return returned ? stack.setRemainder(EmiStack.of(item)) : stack;
        }).toList();
        int count = value.items().getFirst().getCount();
        if (value.items().stream().anyMatch(item -> exactItems.contains(item.getItem())))
            return items.size() == 1 ? items.getFirst().setAmount(count) : new ListEmiIngredient(items,count);
        return EmiIngredient.of(items,count);
    }

    static final class View implements EmiRecipe {
        private final BrowserRecipe recipe;
        private final EmiRecipeCategory category;
        private final List<EmiIngredient> ingredients;
        private final List<EmiIngredient> inputs;
        private final List<EmiIngredient> catalysts;
        private final List<EmiIngredient> transferInputs;
        private final List<EmiIngredient> outputIngredients;
        private final List<EmiStack> outputs;

        View(BrowserRecipe recipe, EmiRecipeCategory category) {
            this(recipe,category,Set.of());
        }

        View(BrowserRecipe recipe,EmiRecipeCategory category,Set<Item> exactItems) {
            this.recipe = recipe;
            this.category = category;
            ingredients = recipe.inputs().stream().map(input -> ingredient(input,recipe.reusableInput(input),exactItems)).toList();
            inputs = java.util.stream.IntStream.range(0, ingredients.size())
                    .filter(index -> !recipe.inputs().get(index).catalyst() || recipe.reusableInput(recipe.inputs().get(index)))
                    .mapToObj(ingredients::get).toList();
            catalysts = java.util.stream.IntStream.range(0, ingredients.size())
                    .filter(index -> recipe.inputs().get(index).catalyst() && !recipe.reusableInput(recipe.inputs().get(index)))
                    .mapToObj(ingredients::get).toList();
            transferInputs = java.util.stream.IntStream.range(0,ingredients.size())
                    .filter(index -> recipe.transferable(recipe.inputs().get(index))).mapToObj(ingredients::get).toList();
            outputIngredients = recipe.outputs().stream().map(ForgeboundEmiPlugin::ingredient).toList();
            outputs = outputIngredients.stream().flatMap(value -> value.getEmiStacks().stream()).toList();
        }

        BrowserRecipe row() { return recipe; }
        List<EmiIngredient> transferInputs() { return transferInputs; }

        @Override public ResourceLocation getId() { return recipe.id(); }
        @Override public EmiRecipeCategory getCategory() { return category; }
        @Override public List<EmiIngredient> getInputs() { return inputs; }
        @Override public List<EmiIngredient> getCatalysts() { return catalysts; }
        @Override public List<EmiStack> getOutputs() { return outputs; }
        @Override public int getDisplayWidth() { return BrowserLayout.WIDTH; }
        @Override public int getDisplayHeight() { return BrowserLayout.height(recipe.station().category); }
        @Override public boolean supportsRecipeTree() { return recipe.station().category!=BrowserRecipe.Category.MAINTENANCE
                && recipe.station().category!=BrowserRecipe.Category.FOUNDRY_FEED && !recipe.maximumYield() && !outputs.isEmpty()
                && (recipe.station()!=BrowserRecipe.Station.MELTER || MetallurgyContent.canHeatInFoundry(recipe.temperature())); }

        @Override public void addWidgets(WidgetHolder widgets) {
            for (int i = 0; i < ingredients.size(); i++) {
                var display = slot(widgets,ingredients.get(i),recipe.inputs().get(i).fluid(),BrowserLayout.inputX(recipe,i),BrowserLayout.inputY(recipe,i));
                if (recipe.inputs().get(i).catalyst()) {
                    display.catalyst(true).appendTooltip(recipe.catalystTooltip());
                }
            }
            int index=0;
            for (int i=0;i<outputIngredients.size();i++) {
                for (var output : outputIngredients.get(i).getEmiStacks()) {
                    slot(widgets,output,recipe.outputs().get(i).fluid(),BrowserLayout.OUTPUT_X,BrowserLayout.outputY(recipe,index++)).recipeContext(this);
                }
            }
            if (BrowserLayout.modifierGrid(recipe)) {
                widgets.addSlot(EmiStack.EMPTY, BrowserLayout.modifierEquipmentX(), BrowserLayout.modifierEquipmentY())
                        .catalyst(true).appendTooltip(recipe.modifierEquipmentHint());
            }
            if (!outputs.isEmpty()) widgets.addTexture(EmiTexture.EMPTY_ARROW, BrowserLayout.ARROW_X, BrowserLayout.ARROW_Y);
            widgets.addSlot(EmiStack.of(recipe.station().stack()), BrowserLayout.OUTPUT_X, BrowserLayout.stationY(recipe)).catalyst(true);
            int y = BrowserLayout.notesY(recipe);
            for (var note : BrowserLayout.noteLines(recipe, Minecraft.getInstance().font)) {
                widgets.addText(note, 2, y, 0x404040, false);
                y += 10;
            }
        }
    }

    private static SlotWidget slot(WidgetHolder widgets,EmiIngredient ingredient,FluidStack fluid,int x,int y) {
        return fluid.isEmpty() ? widgets.addSlot(ingredient,x,y) : widgets.add(new SlotWidget(ingredient,x,y) {
            @Override public List<ClientTooltipComponent> getTooltip(int mouseX,int mouseY) {
                if (getStack().isEmpty()) return List.of();
                var tooltip=fluidTooltip(getStack().getEmiStacks().getFirst(),ClientFoundryInformation.recipeAmount(fluid));
                addSlotTooltip(tooltip);
                return tooltip;
            }
        });
    }

    static List<ClientTooltipComponent> fluidTooltip(EmiStack original,List<Component> amount) {
        // EMI suppresses its quantity line for an amount of one. A copy keeps the recipe stack intact.
        var tooltip=new ArrayList<>(original.copy().setAmount(1).getTooltip());
        var converted=amount.stream().map(line -> ClientTooltipComponent.create(line.getVisualOrderText())).toList();
        tooltip.addAll(Math.min(1,tooltip.size()),converted);
        return tooltip;
    }
}
