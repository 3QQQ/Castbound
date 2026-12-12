package dev.forgebound.compat.recipes;

import dev.forgebound.equipment.WorkshopCraftingMenu;
import dev.forgebound.equipment.PortableWorkbenchMenu;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IStackHelper;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferInfo;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandlerHelper;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import mezz.jei.library.transfer.BasicRecipeTransferHandler;
import mezz.jei.neoforge.network.ConnectionToServer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.loading.FMLEnvironment;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Describe our slot layouts to JEI's counted recipe transfer handler. */
final class ForgeboundJeiTransfers {
    private ForgeboundJeiTransfers() {}

    static void register(IRecipeTransferRegistration registration, Map<BrowserRecipe.Category,RecipeType<BrowserRecipe>> types, boolean ownCategories) {
        layout(registration,WorkshopCraftingMenu.class,WorkshopCraftingMenu.registeredType(),RecipeTypes.CRAFTING,
                (menu,recipe) -> menu.recipeGridSlots(),WorkshopCraftingMenu::recipeSupplySlots,r -> true,"crafting",false);
        layout(registration,PortableWorkbenchMenu.class,PortableWorkbenchMenu.registeredType(),RecipeTypes.CRAFTING,
                (menu,recipe) -> menu.fits(recipe.id()) ? menu.recipeGridSlots() : List.of(),
                PortableWorkbenchMenu::recipeSupplySlots,r -> true,"crafting",false);
        if (ownCategories) {
            for (var plan : WorkshopRecipeTransfer.layouts()) register(registration,types,plan);
        }
    }

    private static <C extends AbstractContainerMenu> void register(IRecipeTransferRegistration registration,
            Map<BrowserRecipe.Category,RecipeType<BrowserRecipe>> types,WorkshopRecipeTransfer.Layout<C> plan) {
        for (var category : plan.categories()) {
            String problem = switch (category) {
                case PART_BUILDING -> "part";
                case STENCIL -> "stencil";
                case MELTING -> "melting";
                case FOUNDRY_FEED -> "alloy_charge";
                case CASTING -> "casting";
                case PRESSING -> "pressing";
                case HEATING -> "heating";
                case MODIFIERS -> "modifier";
                case TOOL_BUILDING -> "assembly";
                case MAINTENANCE -> "maintenance";
                default -> "crafting";
            };
            layout(registration,plan.container(),plan.type(),types.get(category),plan::slots,plan.supplies(),
                    recipe -> recipe.station().category == category && plan.supports(recipe),problem,
                    category == BrowserRecipe.Category.PART_BUILDING || category == BrowserRecipe.Category.PRESSING
                            || category == BrowserRecipe.Category.MODIFIERS);
        }
    }

    private static <C extends AbstractContainerMenu,R> void layout(IRecipeTransferRegistration registration, Class<C> container,
            MenuType<C> menuType, RecipeType<R> type, BiFunction<C,R,List<Slot>> targets, Function<C,List<Slot>> supplies,
            Predicate<R> recipeAllowed, String problem, boolean controlsBatchSize) {
        var helper = registration.getTransferHelper();
        var info = new IRecipeTransferInfo<C,R>() {
            @Override public Class<? extends C> getContainerClass() { return container; }
            @Override public Optional<MenuType<C>> getMenuType() { return Optional.of(menuType); }
            @Override public RecipeType<R> getRecipeType() { return type; }
            @Override public boolean canHandle(C menu, R recipe) { return recipeAllowed.test(recipe) && !targets.apply(menu,recipe).isEmpty(); }
            @Override public List<Slot> getRecipeSlots(C menu, R recipe) { return targets.apply(menu,recipe); }
            @Override public List<Slot> getInventorySlots(C menu, R recipe) { return supplies.apply(menu); }
            @Override public boolean requireCompleteSets(C menu, R recipe) {
                if (!(recipe instanceof BrowserRecipe row)) return true;
                if (row.inputs().stream().anyMatch(row::reusableInput)) return false;
                // JEI's complete-set limit uses the smallest stack capacity across the grid.
                return !(row.singleBatchTransfer() && row.modifierPayment().isPresent()
                        && row.inputs().stream().flatMap(input -> input.items().stream()).anyMatch(stock -> stock.getCount() > 1));
            }
            @Override public IRecipeTransferError getHandlingError(C menu, R recipe) {
                if (!recipeAllowed.test(recipe) || canHandle(menu,recipe)) return null;
                var generic = Component.translatable("recipe.forgebound.transfer." + problem);
                var detail = recipe instanceof BrowserRecipe row ? WorkshopRecipeTransfer.recipeWarning(menu, row) : Optional.<Component>empty();
                return helper.createUserErrorWithTooltip(detail.orElse(generic));
            }
        };
        if (controlsBatchSize) {
            var nativeHandler = helper.createUnregisteredRecipeTransferHandler(info);
            var stacks = "modifier".equals(problem) && FMLEnvironment.dist.isClient() ? registration.getJeiHelpers().getStackHelper() : null;
            registration.addRecipeTransferHandler(new CountedTransfer<>(info,nativeHandler,helper,stacks), type);
        } else if (PortableWorkbenchMenu.class.equals(container)) {
            var nativeHandler = helper.createUnregisteredRecipeTransferHandler(info);
            registration.addRecipeTransferHandler(new SmallGridTransfer<>(info,nativeHandler,helper),type);
        } else registration.addRecipeTransferHandler(info);
    }

    private record SmallGridTransfer<C extends AbstractContainerMenu,R>(IRecipeTransferInfo<C,R> info,
            IRecipeTransferHandler<C,R> nativeHandler,IRecipeTransferHandlerHelper helper) implements IRecipeTransferHandler<C,R> {
        @Override public Class<? extends C> getContainerClass() { return info.getContainerClass(); }
        @Override public Optional<MenuType<C>> getMenuType() { return info.getMenuType(); }
        @Override public RecipeType<R> getRecipeType() { return info.getRecipeType(); }

        @Override public IRecipeTransferError transferRecipe(C menu,R recipe,IRecipeSlotsView view,
                                                             Player player,boolean maxTransfer,boolean doTransfer) {
            if (!info.canHandle(menu,recipe)) return info.getHandlingError(menu,recipe);
            var input = view.getSlotViews(RecipeIngredientRole.INPUT);
            if (input.size() > 4) {
                var accepted = WorkshopRecipeTransfer.SMALL_GRID_INPUTS;
                for (int index = 0; index < input.size(); index++) {
                    if (!accepted.contains(index) && !input.get(index).isEmpty())
                        return helper.createUserErrorWithTooltip(Component.translatable("jei.tooltip.error.recipe.transfer.too.large.player.inventory"));
                }
                view = helper.createRecipeSlotsView(WorkshopRecipeTransfer.smallGrid(input,null));
            }
            return nativeHandler.transferRecipe(menu,recipe,view,player,maxTransfer,doTransfer);
        }
    }

    private record CountedTransfer<C extends AbstractContainerMenu,R>(IRecipeTransferInfo<C,R> info,
                                                                       IRecipeTransferHandler<C,R> nativeHandler,
                                                                       IRecipeTransferHandlerHelper helper,IStackHelper stacks)
            implements IRecipeTransferHandler<C,R> {
        @Override public Class<? extends C> getContainerClass() { return info.getContainerClass(); }
        @Override public Optional<MenuType<C>> getMenuType() { return info.getMenuType(); }
        @Override public RecipeType<R> getRecipeType() { return info.getRecipeType(); }

        @Override public IRecipeTransferError transferRecipe(C menu, R recipe, IRecipeSlotsView slots,
                                                            Player player, boolean maxTransfer, boolean doTransfer) {
            boolean bulk = maxTransfer && (!(recipe instanceof BrowserRecipe row) || !row.singleBatchTransfer());
            if (doTransfer && recipe instanceof BrowserRecipe row && row.station() == BrowserRecipe.Station.PART_BUILDER) {
                var error = nativeHandler.transferRecipe(menu, recipe, slots, player, bulk, false);
                if (error != null) return error;
                var inputs = info.getRecipeSlots(menu, recipe);
                if (inputs.isEmpty() || !WorkshopRecipeTransfer.selectPartForTransfer(menu, row, inputs.getFirst(), player,
                        button -> net.minecraft.client.Minecraft.getInstance().gameMode.handleInventoryButtonClick(menu.containerId, button))) {
                    return info.getHandlingError(menu, recipe);
                }
            }
            if (recipe instanceof BrowserRecipe row && row.modifierPayment().isPresent())
                return transferPayment(menu,recipe,row,slots,player,bulk,doTransfer);
            return nativeHandler.transferRecipe(menu, recipe, slots, player, bulk, doTransfer);
        }

        @SuppressWarnings("unchecked")
        private IRecipeTransferError transferPayment(C menu,R recipe,BrowserRecipe row,IRecipeSlotsView slots,
                                                    Player player,boolean bulk,boolean doTransfer) {
            var payment = row.selectPaymentLayout(layout -> WorkshopRecipeTransfer.paymentLayouts(menu,layout),layout -> {
                if (layout == row) return new Payment<>(recipe,slots,transfer(menu,recipe,slots,player,bulk,false));
                var alternate = (R)layout;
                if (!info.canHandle(menu,alternate)) return null;
                var alternatives = layout.inputs().stream().<IRecipeSlotView>map(input->new PaymentSlot(input.items())).toList();
                var expandedView = helper.createRecipeSlotsView(alternatives);
                return new Payment<>(alternate,expandedView,transfer(menu,alternate,expandedView,player,bulk,false));
            }, candidate -> candidate.error() == null);
            if (payment == null) return info.getHandlingError(menu,recipe);
            if (payment.error() != null || !doTransfer) return payment.error();
            return transfer(menu,payment.recipe(),payment.slots(),player,bulk,true);
        }

        private IRecipeTransferError transfer(C menu,R recipe,IRecipeSlotsView slots,Player player,boolean bulk,boolean perform) {
            var handler = nativeHandler;
            if (stacks != null && recipe instanceof BrowserRecipe layout) {
                var types = WorkshopRecipeTransfer.exactPaymentItems(menu, layout);
                if (!types.isEmpty())
                    handler = new BasicRecipeTransferHandler<>(new ConnectionToServer(),new ExactModifierStack(stacks,types),helper,info);
            }
            return handler.transferRecipe(menu,recipe,slots,player,bulk,perform);
        }
    }

    private record Payment<R>(R recipe,IRecipeSlotsView slots,IRecipeTransferError error) {}

    private record PaymentSlot(List<ItemStack> items) implements IRecipeSlotView {
        @Override public Stream<ITypedIngredient<?>> getAllIngredients() { return items.stream().map(PaymentIngredient::new); }
        public List<ITypedIngredient<?>> getAllIngredientsList() { return getAllIngredients().toList(); }
        @Override public Optional<ITypedIngredient<?>> getDisplayedIngredient() { return getAllIngredients().findFirst(); }
        public Stream<ITypedIngredient<?>> getDisplayedIngredients() { return getDisplayedIngredient().stream(); }
        public Optional<TagKey<?>> getTagKey() { return Optional.empty(); }
        @Override public RecipeIngredientRole getRole() { return RecipeIngredientRole.INPUT; }
        @Override public void drawHighlight(GuiGraphics graphics,int color) {}
        @Override public Optional<String> getSlotName() { return Optional.empty(); }
    }

    private record PaymentIngredient(ItemStack getIngredient) implements ITypedIngredient<ItemStack> {
        @Override public IIngredientType<ItemStack> getType() { return VanillaTypes.ITEM_STACK; }
        public ITypedIngredient<ItemStack> normalize(IIngredientHelper<ItemStack> helper) {
            return new PaymentIngredient(getIngredient.copyWithCount(1));
        }
    }

    /** JEI's search subtypes may group different stored charges or names under one display item. */
    record ExactModifierStack(IStackHelper normal,Set<Item> types) implements IStackHelper {
        @Override
        public Object getUidForStack(ItemStack stack,UidContext context) {
            return types.contains(stack.getItem()) ? List.of(stack.getItem(),stack.getComponentsPatch()) : normal.getUidForStack(stack,context);
        }

        @Override
        public Object getUidForStack(ITypedIngredient<ItemStack> ingredient,UidContext context) {
            var stack = ingredient.getIngredient();
            return types.contains(stack.getItem()) ? getUidForStack(stack,context) : normal.getUidForStack(ingredient,context);
        }

        @Override
        public boolean isEquivalent(ItemStack first,ItemStack second,UidContext context) {
            return types.contains(first.getItem()) || types.contains(second.getItem()) ? ItemStack.isSameItemSameComponents(first,second)
                    : normal.isEquivalent(first,second,context);
        }

        @Override
        @SuppressWarnings("removal")
        public String getUniqueIdentifierForStack(ItemStack stack,UidContext context) {
            return types.contains(stack.getItem()) ? getUidForStack(stack,context).toString() : normal.getUniqueIdentifierForStack(stack,context);
        }
    }
}
