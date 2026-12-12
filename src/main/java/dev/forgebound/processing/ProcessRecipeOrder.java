package dev.forgebound.processing;

import dev.forgebound.material.PackData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/** Orders live recipes by their source pack before a station applies its input rules. */
public final class ProcessRecipeOrder {
    private static final Map<ResourceManager, Snapshot> ACTIVE = new WeakHashMap<>();

    private record Key(RecipeType<?> type, boolean byId) {}
    private record Snapshot(RecipeSource source, Map<Key, List<?>> byType, Map<RecipeType<?>, ProcessStockIndex<?>> byStock) {}

    private ProcessRecipeOrder() {}

    public static <I extends RecipeInput, T extends Recipe<I>> List<RecipeHolder<T>> ordered(Level level, RecipeType<T> type) {
        return ordered(level, type, false);
    }

    public static <I extends RecipeInput, T extends Recipe<I>> List<RecipeHolder<T>> orderedById(Level level, RecipeType<T> type) {
        return ordered(level, type, true);
    }

    @SuppressWarnings("unchecked")
    private static <I extends RecipeInput, T extends Recipe<I>> List<RecipeHolder<T>> ordered(Level level, RecipeType<T> type, boolean byId) {
        if (!(level instanceof ServerLevel server)) return level.getRecipeManager().getAllRecipesFor(type);
        var snapshot = current(server);
        return (List<RecipeHolder<T>>) (List<?>) snapshot.byType().computeIfAbsent(new Key(type, byId),
                ignored -> order(level.getRecipeManager().getAllRecipesFor(type), server.getServer().getResourceManager(), byId));
    }

    /** Returns the priority-ordered candidates for the station's primary input slot. */
    @SuppressWarnings("unchecked")
    public static <I extends RecipeInput, T extends Recipe<I>> List<RecipeHolder<T>> stockCandidates(
            Level level, RecipeType<T> type, ItemStack stack, Function<T, Ingredient> stock) {
        if (stack.isEmpty()) return List.of();
        if (!(level instanceof ServerLevel server)) return level.getRecipeManager().getAllRecipesFor(type);
        var index = (ProcessStockIndex<T>) current(server).byStock().computeIfAbsent(type,
                ignored -> new ProcessStockIndex<>(ordered(level, type), stock));
        return index.candidates(stack);
    }

    private static Snapshot current(ServerLevel server) {
        var resources = server.getServer().getResourceManager();
        var source = RecipeSource.current(server);
        var previous = ACTIVE.get(resources);
        if (previous == null || previous.source() != source) {
            previous = new Snapshot(source, new HashMap<>(), new HashMap<>());
            ACTIVE.put(resources, previous);
        }
        return previous;
    }

    public static <T extends Recipe<?>> List<RecipeHolder<T>> order(List<RecipeHolder<T>> recipes, ResourceManager resources) {
        return order(recipes, resources, false);
    }

    public static <T extends Recipe<?>> List<RecipeHolder<T>> orderById(List<RecipeHolder<T>> recipes, ResourceManager resources) {
        return order(recipes, resources, true);
    }

    private static <T extends Recipe<?>> List<RecipeHolder<T>> order(List<RecipeHolder<T>> recipes,
                                                                   ResourceManager resources, boolean byId) {
        var packs = new PackData(resources);
        var ranks = new HashMap<ResourceLocation, Integer>();
        for (var recipe : recipes) {
            ranks.put(recipe.id(), packs.recipePriority(recipe.id()));
        }
        var priority = Comparator.<RecipeHolder<T>>comparingInt(entry -> ranks.get(entry.id())).reversed();
        return recipes.stream().sorted(byId ? priority.thenComparing(RecipeHolder::id) : priority).toList();
    }

    /** Finds an eligible highest-priority match when the station treats equal priorities as ambiguous. */
    public static <T> Optional<T> uniqueHighest(Iterable<T> candidates, Predicate<T> eligible, ToIntFunction<T> priority) {
        T winner = null;
        int highest = Integer.MIN_VALUE;
        boolean tied = false;
        for (var candidate : candidates) {
            if (!eligible.test(candidate)) continue;
            int rank = priority.applyAsInt(candidate);
            if (winner == null || rank > highest) {
                winner = candidate;
                highest = rank;
                tied = false;
            } else if (rank == highest) tied = true;
        }
        return tied ? Optional.empty() : Optional.ofNullable(winner);
    }

    /** Only crossing a recipe's required count can introduce a new choice for the same stock. */
    public static boolean changesWithMoreStock(ItemStack stock, int minimum, int[] thresholds, Predicate<ItemStack> sameRecipe) {
        int max = stock.getMaxStackSize();
        for (int threshold : thresholds) {
            if (threshold > minimum && threshold <= max && !sameRecipe.test(stock.copyWithCount(threshold))) return true;
        }
        return false;
    }
}
