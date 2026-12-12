package dev.forgebound.compat.recipes;

import dev.forgebound.compat.recipes.BrowserRecipe.Station;
import dev.forgebound.equipment.AssemblyMenu;
import dev.forgebound.equipment.ClassicModifierRecipe;
import dev.forgebound.equipment.PartStationMenu;
import dev.forgebound.equipment.ProcessLoadingMenu;
import dev.forgebound.equipment.WorkshopCraftingMenu;
import dev.forgebound.metallurgy.MelterMenu;
import dev.forgebound.metallurgy.MetallurgyContent;
import dev.forgebound.metallurgy.SmelteryMenu;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Viewer adapters use the same input slots, context checks, and supply inventories. */
final class WorkshopRecipeTransfer {
    static final List<Integer> SMALL_GRID_INPUTS = List.of(0,1,3,4);

    static <T> List<T> smallGrid(List<T> input,T empty) {
        return SMALL_GRID_INPUTS.stream().map(index -> index < input.size() ? input.get(index) : empty).toList();
    }
    record Layout<C extends AbstractContainerMenu>(Class<C> container,MenuType<C> type,List<Station> stations,
            BiFunction<C,BrowserRecipe,List<Slot>> inputs,Function<C,List<Slot>> supplies,Function<C,Slot> output) {
        Layout(Class<C> container,MenuType<C> type,List<Station> stations,
               BiFunction<C,BrowserRecipe,List<Slot>> inputs,Function<C,List<Slot>> supplies) {
            this(container,type,stations,inputs,supplies,menu -> null);
        }

        boolean supports(BrowserRecipe recipe) {
            return stations.contains(recipe.station()) && recipe.inputs().stream().anyMatch(recipe::transferable)
                    && (recipe.station()!=Station.MELTER || MetallurgyContent.canHeatInFoundry(recipe.temperature()));
        }

        List<Slot> slots(C menu,BrowserRecipe recipe) {
            return supports(recipe) ? inputs.apply(menu,recipe) : List.of();
        }

        List<BrowserRecipe.Category> categories() {
            return stations.stream().map(station -> station.category).distinct().toList();
        }
    }

    private WorkshopRecipeTransfer() {}

    static int transferBatches(BrowserRecipe recipe, int requested) {
        return recipe.singleBatchTransfer() ? 1 : requested;
    }

    static boolean selectPartForTransfer(AbstractContainerMenu menu, BrowserRecipe recipe, Slot target,
                                         Player player, IntConsumer sendButton) {
        if (!(menu instanceof PartStationMenu builder) || recipe.station() != Station.PART_BUILDER) return true;
        int button = builder.partRecipeButton(recipe, target);
        if (button < 0) return true;
        if (player instanceof ServerPlayer) return builder.clickMenuButton(player, button);
        sendButton.accept(button);
        return true;
    }

    static List<Layout<?>> layouts() {
        var layouts = new ArrayList<Layout<?>>();
        layouts.add(new Layout<>(PartStationMenu.class,PartStationMenu.registeredType(),List.of(Station.PART_BUILDER,Station.STENCIL),
                WorkshopRecipeTransfer::patterns,PartStationMenu::recipeSupplySlots,PartStationMenu::stencilRecipeOutput));
        layouts.add(new Layout<>(AssemblyMenu.class,AssemblyMenu.registeredType(),List.of(Station.BENCH_BUILDING,
                Station.FORGE_BUILDING,Station.ASSEMBLY,Station.FORGE_MODIFIERS,Station.REPAIR,Station.REPLACE,Station.FORGE_REPLACE),
                WorkshopRecipeTransfer::assembly,AssemblyMenu::recipeSupplySlots,menu -> menu.getSlot(AssemblyMenu.RESULT_SLOT)));
        layouts.add(new Layout<>(WorkshopCraftingMenu.class,WorkshopCraftingMenu.registeredType(),
                List.of(Station.CRAFTING_DECORATION),
                (menu,recipe) -> decorationSlots(menu.recipeGridSlots(),recipe.inputs().size()),
                WorkshopCraftingMenu::recipeSupplySlots,menu -> menu.getSlot(0)));
        layouts.add(new Layout<>(CraftingMenu.class,MenuType.CRAFTING,List.of(Station.CRAFTING_DECORATION),
                (menu,recipe) -> decorationSlots(menu.slots.subList(1,10),recipe.inputs().size()),
                menu -> menu.slots.subList(10,menu.slots.size()),menu -> menu.getSlot(0)));
        layouts.add(new Layout<>(SmithingMenu.class,MenuType.SMITHING,List.of(Station.SMITHING_DECORATION),
                (menu,recipe) -> decorationSlots(menu.slots.subList(0,3),recipe.inputs().size()),
                menu -> menu.slots.subList(4,menu.slots.size()),menu -> menu.getSlot(3)));
        layouts.add(new Layout<>(MelterMenu.class,MelterMenu.registeredType(),List.of(Station.MELTER),
                (menu,recipe) -> meltingSlots(menu.meltingSlots(),1),MelterMenu::recipeSupplySlots));
        layouts.add(new Layout<>(SmelteryMenu.class,SmelteryMenu.registeredType(),List.of(Station.MELTER,Station.ALLOY_FEED),
                (menu,recipe) -> meltingSlots(menu.meltingSlots(),recipe.transferInputs().size()),SmelteryMenu::recipeSupplySlots));
        layouts.add(new Layout<>(ProcessLoadingMenu.class,ProcessLoadingMenu.registeredType(),
                List.of(Station.CASTING_TABLE,Station.CASTING_BASIN,Station.PRESS),
                (menu,recipe) -> menu.recipeSlots(recipe.station(),recipe.transferInputs()),ProcessLoadingMenu::recipeSupplySlots));
        furnace("high_oven",List.of(Station.HIGH_OVEN,Station.SHARED_HEATING),layouts);
        furnace("refining_furnace",List.of(Station.REFINING_FURNACE,Station.SHARED_HEATING),layouts);
        return List.copyOf(layouts);
    }

    private static List<Slot> decorationSlots(List<Slot> grid,int count) {
        if (count > grid.size() || grid.subList(count,grid.size()).stream().anyMatch(Slot::hasItem)) return List.of();
        return grid.subList(0,count);
    }

    private static List<Slot> patterns(PartStationMenu menu,BrowserRecipe recipe) {
        if (recipe.station()==Station.STENCIL && !recipe.outputs().isEmpty() && !recipe.outputs().getFirst().items().isEmpty()) {
            return menu.stencilRecipeSlots(recipe.outputs().getFirst().items().getFirst());
        }
        if (recipe.station()==Station.PART_BUILDER && recipe.inputs().size()==2) {
            return menu.partRecipeSlots(recipe);
        }
        return List.of();
    }

    private static List<Slot> assembly(AssemblyMenu menu,BrowserRecipe recipe) {
        return switch (recipe.station().category) {
            case TOOL_BUILDING -> menu.assemblyRecipeSlots(recipe);
            case MAINTENANCE -> recipe.maintenanceSlots(menu);
            case MODIFIERS -> menu.modifierRecipeSlots(recipe);
            default -> List.of();
        };
    }

    static Optional<Component> recipeWarning(AbstractContainerMenu menu, BrowserRecipe recipe) {
        if (recipe.station() == Station.PART_BUILDER && menu instanceof PartStationMenu builder && recipe.inputs().size() == 2) {
            return builder.partRecipeWarning(recipe);
        }
        if (!(menu instanceof AssemblyMenu assembly)) return Optional.empty();
        return switch (recipe.station().category) {
            case TOOL_BUILDING -> assembly.assemblyRecipeWarning(recipe);
            case MAINTENANCE -> recipe.maintenanceWarning(assembly);
            case MODIFIERS -> assembly.modifierRecipeWarning(recipe);
            default -> Optional.empty();
        };
    }

    static List<BrowserRecipe> paymentLayouts(AbstractContainerMenu menu,BrowserRecipe recipe) {
        if (menu instanceof AssemblyMenu assembly && recipe.modifierPayment().isPresent()) {
            var layouts = assembly.modifierPaymentLayouts(recipe);
            var definition = assembly.modifierDefinition(recipe);
            if (definition.isEmpty()) return layouts;
            var qualified = qualifiedPaymentItems(definition.get());
            if (qualified.isEmpty()) return layouts;
            return layouts.stream().map(layout -> includeQualifiedStock(assembly, layout, definition.get(), qualified)).toList();
        }
        return List.of(recipe);
    }

    static Set<Item> exactPaymentItems(AbstractContainerMenu menu, BrowserRecipe recipe) {
        var exact = new HashSet<Item>();
        if (recipe.separatePayment()) {
            recipe.inputs().getFirst().items().stream().map(ItemStack::getItem).forEach(exact::add);
        }
        if (menu instanceof AssemblyMenu assembly) {
            assembly.modifierDefinition(recipe).ifPresent(definition -> exact.addAll(qualifiedPaymentItems(definition)));
        }
        return Set.copyOf(exact);
    }

    private static Stream<Ingredient> paymentIngredients(ClassicModifierRecipe definition) {
        return Stream.concat(definition.ingredients().stream(), definition.materials().stream().map(ClassicModifierRecipe.Material::ingredient));
    }

    private static Set<Item> qualifiedPaymentItems(ClassicModifierRecipe definition) {
        var items = new HashSet<Item>();
        paymentIngredients(definition).filter(ingredient -> !ingredient.isSimple())
                .flatMap(ingredient -> Arrays.stream(ingredient.getItems())).map(ItemStack::getItem).forEach(items::add);
        return items;
    }

    private static BrowserRecipe includeQualifiedStock(AssemblyMenu menu, BrowserRecipe layout, ClassicModifierRecipe definition, Set<Item> qualified) {
        boolean progress = !definition.materials().isEmpty();
        var choices = new ArrayList<>(layout.inputs().stream().map(BrowserRecipe.Ingredient::items).toList());
        var matchingSlots = new ArrayList<Integer>();
        for (int index = layout.separatePayment() ? 1 : 0; index < choices.size(); index++) {
            if (choices.get(index).stream().anyMatch(item -> qualified.contains(item.getItem()))) {
                matchingSlots.add(index);
            }
        }
        if (matchingSlots.isEmpty()) return layout;
        List<Predicate<ItemStack>> requirements = progress ? List.of() : definition.displayedPaymentRequirements(choices);
        if (!progress && requirements.isEmpty()) return layout;

        var otherRules = menu.modifierDefinitions().stream().filter(other -> other != definition)
                .flatMap(WorkshopRecipeTransfer::paymentIngredients)
                .filter(ingredient -> !ingredient.isSimple()).distinct().toList();
        var stock = Stream.concat(menu.recipeSupplySlots().stream(), menu.modifierRecipeSlots(choices.size()).stream())
                .filter(Slot::hasItem).map(Slot::getItem).filter(item -> qualified.contains(item.getItem())).toList();
        boolean changed = false;
        for (int index : matchingSlots) {
            var examples = choices.get(index);
            var expanded = new ArrayList<>(examples);
            int amount = examples.getFirst().getCount();
            for (var item : stock) {
                if (progress ? definition.units(item) <= 0 : !requirements.get(index).test(item)) continue;
                // A viable variant must preserve the route's progress and treatment by other recipes.
                if (examples.stream().noneMatch(example -> item.is(example.getItem())
                        && (!progress || definition.units(item) == definition.units(example))
                        && otherRules.stream().allMatch(rule -> rule.test(item) == rule.test(example)))) continue;
                if (expanded.stream().noneMatch(example -> ItemStack.isSameItemSameComponents(example, item))) {
                    expanded.add(item.copyWithCount(amount));
                }
            }
            if (expanded.size() > examples.size()) {
                choices.set(index, List.copyOf(expanded));
                changed = true;
            }
        }
        return changed ? layout.withPaymentStock(choices) : layout;
    }

    private static List<Slot> meltingSlots(List<Slot> slots,int count) {
        var free = slots.stream().filter(WorkshopRecipeTransfer::available).limit(count).toList();
        return free.size()==count ? free : List.of();
    }

    private static boolean available(Slot slot) {
        return slot.isActive() && !slot.hasItem();
    }

    @SuppressWarnings("unchecked")
    private static void furnace(String path,List<Station> stations,List<Layout<?>> layouts) {
        var id = ResourceLocation.fromNamespaceAndPath("forgebound_metallurgy",path);
        BuiltInRegistries.MENU.getOptional(id).ifPresent(type -> layouts.add(new Layout<>(AbstractFurnaceMenu.class,
                (MenuType<AbstractFurnaceMenu>)type,stations,
                (menu,recipe) -> recipe.inputs().size() == 1 && available(menu.getSlot(0)) ? List.of(menu.getSlot(0)) : List.of(),
                menu -> menu.slots.subList(3,menu.slots.size()))));
    }
}
