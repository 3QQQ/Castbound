package dev.forgebound.equipment;

import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/** Narrows the workbench's search without changing the recipe manager's first-match order. */
final class WorkshopCraftingRecipes {
    private static final Map<RecipeManager, WorkshopCraftingRecipes> ACTIVE = new WeakHashMap<>();

    private record Grid(int width, int height, int occupied) {
        static Grid input(CraftingInput input) { return new Grid(input.width(), input.height(), input.ingredientCount()); }

        boolean accepts(Grid grid) {
            return occupied == grid.occupied && (width == 0 || width == grid.width && height == grid.height);
        }
    }

    private record Candidate(RecipeHolder<CraftingRecipe> holder, Grid required) {
        Candidate(RecipeHolder<CraftingRecipe> holder) { this(holder, required(holder.value())); }

        private static Grid required(CraftingRecipe recipe) {
            // A modded subclass may override matches with requirements different from its displayed pattern.
            if (recipe.getClass() == ShapedRecipe.class) {
                var shaped = (ShapedRecipe) recipe;
                int occupied = (int) shaped.getIngredients().stream().filter(ingredient -> !ingredient.isEmpty()).count();
                return new Grid(shaped.getWidth(), shaped.getHeight(), occupied);
            }
            if (recipe.getClass() == ShapelessRecipe.class) return new Grid(0, 0, recipe.getIngredients().size());
            return null;
        }
    }

    private final Collection<RecipeHolder<?>> source;
    private final List<Candidate> all;
    private final Map<Grid, List<RecipeHolder<CraftingRecipe>>> byGrid = new HashMap<>();

    private WorkshopCraftingRecipes(RecipeManager manager, Collection<RecipeHolder<?>> source) {
        this.source = source;
        all = manager.getAllRecipesFor(RecipeType.CRAFTING).stream().map(Candidate::new).toList();
    }

    static WorkshopCraftingRecipes current(RecipeManager manager) {
        var source = manager.getRecipes();
        var cached = ACTIVE.get(manager);
        if (cached == null || cached.source != source) {
            cached = new WorkshopCraftingRecipes(manager, source);
            ACTIVE.put(manager, cached);
        }
        return cached;
    }

    List<RecipeHolder<CraftingRecipe>> candidates(CraftingInput input) {
        if (input.isEmpty()) return List.of();
        return byGrid.computeIfAbsent(Grid.input(input), grid -> all.stream()
                .filter(candidate -> candidate.required() == null || candidate.required().accepts(grid))
                .map(Candidate::holder).toList());
    }

    Optional<RecipeHolder<CraftingRecipe>> find(CraftingInput input, Level level) {
        for (var holder : candidates(input)) {
            if (holder.value().matches(input, level)) return Optional.of(holder);
        }
        return Optional.empty();
    }
}
