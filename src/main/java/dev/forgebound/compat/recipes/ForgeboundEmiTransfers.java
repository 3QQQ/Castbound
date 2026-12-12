package dev.forgebound.compat.recipes;

import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiPlayerInventory;
import dev.emi.emi.api.recipe.EmiCraftingRecipe;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.recipe.VanillaEmiRecipeCategories;
import dev.emi.emi.api.recipe.handler.EmiCraftContext;
import dev.emi.emi.api.recipe.handler.StandardRecipeHandler;
import dev.emi.emi.api.stack.Comparison;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.widget.Widget;
import dev.emi.emi.api.widget.WidgetHolder;
import dev.forgebound.equipment.WorkshopCraftingMenu;
import dev.forgebound.equipment.PortableWorkbenchMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

final class ForgeboundEmiTransfers {
    private ForgeboundEmiTransfers() {}

    static void register(EmiRegistry registry) {
        registry.addRecipeHandler(WorkshopCraftingMenu.registeredType(),new Transfer<>(WorkshopCraftingMenu::recipeSupplySlots,
                (menu,recipe) -> menu.recipeGridSlots(),menu -> menu.getSlot(0),
                recipe -> recipe.getCategory() == VanillaEmiRecipeCategories.CRAFTING && recipe.supportsRecipeTree()));
        registry.addRecipeHandler(PortableWorkbenchMenu.registeredType(),new Transfer<>(PortableWorkbenchMenu::recipeSupplySlots,
                (menu,recipe) -> menu.recipeGridSlots(),menu -> menu.getSlot(0),
                recipe -> recipe instanceof EmiCraftingRecipe crafting && crafting.canFit(2,2) && recipe.supportsRecipeTree()));
        for (var plan : WorkshopRecipeTransfer.layouts()) register(registry,plan);
    }

    private static <C extends AbstractContainerMenu> void register(EmiRegistry registry,WorkshopRecipeTransfer.Layout<C> plan) {
        registry.addRecipeHandler(plan.type(),new Transfer<>(plan.supplies(),
                (menu,recipe) -> plan.slots(menu,((ForgeboundEmiPlugin.View)recipe).row()),plan.output(),
                recipe -> recipe instanceof ForgeboundEmiPlugin.View view && plan.supports(view.row())));
    }

    private record Transfer<C extends AbstractContainerMenu>(Function<C,List<Slot>> supplies,
            BiFunction<C,EmiRecipe,List<Slot>> inputs,Function<C,Slot> output,Predicate<EmiRecipe> supported)
            implements StandardRecipeHandler<C> {
        @Override public List<Slot> getInputSources(C menu) { return supplies.apply(menu); }
        @Override public List<Slot> getCraftingSlots(C menu) { return List.of(); }
        @Override public List<Slot> getCraftingSlots(EmiRecipe recipe,C menu) {
            return supportsRecipe(recipe) ? inputs.apply(menu,recipe) : List.of();
        }
        @Override public Slot getOutputSlot(C menu) { return output.apply(menu); }
        @Override public boolean supportsRecipe(EmiRecipe recipe) { return supported.test(recipe); }

        @Override public boolean canCraft(EmiRecipe recipe,EmiCraftContext<C> context) {
            var payment = selectPayment(this,recipe,context.getScreenHandler());
            return payment != null && payment.available();
        }

        @Override public List<ClientTooltipComponent> getTooltip(EmiRecipe recipe, EmiCraftContext<C> context) {
            if (recipe instanceof ForgeboundEmiPlugin.View view) {
                if (view.row().modifierPayment().isPresent()) {
                    var payment = selectPayment(this,recipe,context.getScreenHandler());
                    if (payment != null && payment.available()) return payment.slots().getTooltip(payment.recipe(),context);
                }
                var warning = WorkshopRecipeTransfer.recipeWarning(context.getScreenHandler(), view.row());
                if (warning.isPresent()) return List.of(ClientTooltipComponent.create(warning.orElseThrow().getVisualOrderText()));
            }
            return StandardRecipeHandler.super.getTooltip(recipe, context);
        }

        @Override public boolean craft(EmiRecipe recipe,EmiCraftContext<C> context) {
            var payment = selectPayment(this,recipe,context.getScreenHandler());
            if (payment == null || !payment.available()) return false;
            int amount = recipe instanceof ForgeboundEmiPlugin.View view ? WorkshopRecipeTransfer.transferBatches(view.row(), context.getAmount())
                    : context.getAmount();
            if (recipe instanceof ForgeboundEmiPlugin.View view && view.row().station() == BrowserRecipe.Station.PART_BUILDER) {
                var client = net.minecraft.client.Minecraft.getInstance();
                var menu = context.getScreenHandler();
                var target = payment.slots().getCraftingSlots(menu).getFirst();
                if (!WorkshopRecipeTransfer.selectPartForTransfer(menu, view.row(), target, client.player,
                        button -> client.gameMode.handleInventoryButtonClick(menu.containerId, button))) return false;
            }
            return payment.slots().craft(payment.recipe(),new EmiCraftContext<>(context.getScreen(),payment.inventory(),
                    context.getType(),context.getDestination(),amount));
        }

        @Override public void render(EmiRecipe recipe,EmiCraftContext<C> context,List<Widget> widgets,GuiGraphics graphics) {
            if (recipe instanceof ForgeboundEmiPlugin.View view && view.row().modifierPayment().isPresent()) {
                var payment = selectPayment(this,recipe,context.getScreenHandler());
                if (payment != null && !payment.available())
                    StandardRecipeHandler.renderMissing(payment.recipe(),payment.inventory(),widgets,graphics);
                return;
            }
            var bound = bind(this,recipe,context.getScreenHandler());
            if (bound != null) StandardRecipeHandler.renderMissing(forTransfer(recipe,context.getScreenHandler()),
                    inventory(bound,context.getScreenHandler()),widgets,graphics);
        }
    }

    private record Payment<C extends AbstractContainerMenu>(StandardRecipeHandler<C> slots,EmiRecipe recipe,
                                                             EmiPlayerInventory inventory,boolean available) {}

    private static <C extends AbstractContainerMenu> Payment<C> selectPayment(StandardRecipeHandler<C> handler,EmiRecipe recipe,C menu) {
        if (recipe instanceof ForgeboundEmiPlugin.View view && view.row().modifierPayment().isPresent()) {
            return view.row().selectPaymentLayout(layout -> WorkshopRecipeTransfer.paymentLayouts(menu,layout),
                    layout -> {
                        var types = WorkshopRecipeTransfer.exactPaymentItems(menu, layout);
                        var transfer = layout == view.row() && types.isEmpty() ? recipe : new ForgeboundEmiPlugin.View(layout,view.getCategory(),types);
                        return payment(handler,transfer,menu,types);
                    },Payment::available);
        }
        return payment(handler,recipe,menu,Set.of());
    }

    private static <C extends AbstractContainerMenu> Payment<C> payment(StandardRecipeHandler<C> handler,EmiRecipe recipe,C menu,Set<Item> exactTypes) {
        var slots = bind(handler,recipe,menu);
        if (slots == null) return null;
        var playerStock = inventory(slots,menu,exactTypes);
        var transfer = forTransfer(recipe,menu);
        return new Payment<>(slots,transfer,playerStock,playerStock.canCraft(transfer));
    }

    private static <C extends AbstractContainerMenu> EmiPlayerInventory inventory(StandardRecipeHandler<C> bound,C menu) {
        return inventory(bound,menu,Set.of());
    }

    private static <C extends AbstractContainerMenu> EmiPlayerInventory inventory(StandardRecipeHandler<C> bound,C menu,Set<Item> exactTypes) {
        var sources = bound.getInputSources(menu).stream().map(Slot::getItem)
                .map(stock -> exactTypes.contains(stock.getItem()) ? exactStock(stock) : EmiStack.of(stock)).toList();
        return new EmiPlayerInventory(sources);
    }

    static EmiStack exactStock(ItemStack stock) {
        return stock.isEmpty() ? EmiStack.EMPTY : EmiStack.of(stock).comparison(Comparison.compareComponents());
    }

    // EMI's client-side fallback clears the recipe-less slot list before inserting the selected ingredients.
    static <C extends AbstractContainerMenu> StandardRecipeHandler<C> bind(StandardRecipeHandler<C> handler,EmiRecipe recipe,C menu) {
        var inputs = handler.getCraftingSlots(recipe,menu);
        if (inputs.size() < forTransfer(recipe,menu).getInputs().size() || inputs.isEmpty()) return null;
        var sources = Stream.concat(handler.getInputSources(menu).stream(),inputs.stream()).distinct().toList();
        return new BoundTransfer<>(sources,inputs,handler.getOutputSlot(menu));
    }

    static EmiRecipe forTransfer(EmiRecipe recipe) {
        return recipe instanceof ForgeboundEmiPlugin.View view && view.transferInputs().size()!=view.getInputs().size()
                ? new LoadRecipe(view,view.transferInputs()) : recipe;
    }

    static EmiRecipe forTransfer(EmiRecipe recipe,AbstractContainerMenu menu) {
        if (!(menu instanceof PortableWorkbenchMenu) || !(recipe instanceof EmiCraftingRecipe crafting))
            return forTransfer(recipe);
        var input = recipe.getInputs();
        if (crafting.shapeless) return new LoadRecipe(recipe,input.stream().filter(ingredient -> !ingredient.isEmpty()).toList());
        return new LoadRecipe(recipe,WorkshopRecipeTransfer.smallGrid(input,EmiStack.EMPTY));
    }

    private record LoadRecipe(EmiRecipe recipe,List<EmiIngredient> getInputs) implements EmiRecipe {
        @Override public EmiRecipeCategory getCategory() { return recipe.getCategory(); }
        @Override public ResourceLocation getId() { return recipe.getId(); }
        @Override public List<EmiStack> getOutputs() { return recipe.getOutputs(); }
        @Override public int getDisplayWidth() { return recipe.getDisplayWidth(); }
        @Override public int getDisplayHeight() { return recipe.getDisplayHeight(); }
        @Override public void addWidgets(WidgetHolder widgets) { recipe.addWidgets(widgets); }
    }

    private record BoundTransfer<C extends AbstractContainerMenu>(List<Slot> sources,List<Slot> inputs,Slot output)
            implements StandardRecipeHandler<C> {
        @Override public List<Slot> getInputSources(C menu) { return sources; }
        @Override public List<Slot> getCraftingSlots(C menu) { return inputs; }
        @Override public Slot getOutputSlot(C menu) { return output; }
        @Override public boolean supportsRecipe(EmiRecipe recipe) { return true; }
    }
}
