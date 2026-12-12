package dev.forgebound.processing;

import net.minecraft.core.Holder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

/** Narrows station candidates by item. A null ingredient leaves a recipe's input to its own predicate. */
public final class ProcessStockIndex<T extends Recipe<?>> {
    private record Candidate<T extends Recipe<?>>(int order, RecipeHolder<T> holder) {}

    private final Map<Item, List<Candidate<T>>> exact = new HashMap<>();
    private final Map<Item, List<RecipeHolder<T>>> resolved = new HashMap<>();
    private final List<Candidate<T>> general = new ArrayList<>();
    private final List<RecipeHolder<T>> generalOnly;

    public ProcessStockIndex(List<RecipeHolder<T>> ordered, Function<T, Ingredient> stock) {
        for (int i = 0; i < ordered.size(); i++) {
            var holder = ordered.get(i);
            var candidate = new Candidate<>(i, holder);
            var items = matchingItems(stock.apply(holder.value()));
            if (items == null) general.add(candidate);
            else for (var item : items) exact.computeIfAbsent(item, unused -> new ArrayList<>()).add(candidate);
        }
        generalOnly = general.stream().map(Candidate::holder).toList();
    }

    public List<RecipeHolder<T>> candidates(ItemStack stack) {
        var item = stack.getItem();
        var indexed = exact.get(item);
        if (indexed == null) return generalOnly;
        return resolved.computeIfAbsent(item, unused -> {
            if (general.isEmpty()) return indexed.stream().map(Candidate::holder).toList();
            return Stream.concat(indexed.stream(), general.stream()).sorted(Comparator.comparingInt(Candidate::order))
                    .map(Candidate::holder).toList();
        });
    }

    private static List<Item> matchingItems(Ingredient ingredient) {
        if (ingredient == null) return null;
        try {
            if (ingredient.isEmpty()) return List.of(Items.AIR);
            if (ingredient.getCustomIngredient() instanceof DataComponentIngredient components && !components.isStrict()) {
                return components.items().stream().map(Holder::value).distinct().toList();
            }
            if (ingredient.isSimple() || ingredient.getCustomIngredient() instanceof DataComponentIngredient) {
                return Arrays.stream(ingredient.getItems()).map(ItemStack::getItem).distinct().toList();
            }
        } catch (RuntimeException ignored) {
            // Some addon predicates can test a stack without providing an enumerable display list.
        }
        return null;
    }
}
