package dev.forgebound.metallurgy;

import dev.forgebound.processing.ProcessStockIndex;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Groups the ordered casting routes by station and liquid before testing the mold itself. */
final class CastingRecipeIndex {
    record Liquid(boolean basin, Fluid fluid, DataComponentPatch components) {
        static Liquid of(boolean basin, FluidStack fluid) {
            return new Liquid(basin, fluid.getFluid(), fluid.getComponentsPatch());
        }

        static Liquid of(CastingRecipe recipe) { return of(recipe.basin(), recipe.fluid()); }
    }

    private final Map<Liquid, ProcessStockIndex<CastingRecipe>> byLiquid = new HashMap<>();
    private final List<RecipeHolder<CastingRecipe>> recipes;
    private final ProcessStockIndex<CastingRecipe> tagged;
    private ProcessStockIndex<CastingRecipe> molds;

    CastingRecipeIndex(List<RecipeHolder<CastingRecipe>> authored, List<RecipeHolder<CastingRecipe>> generated) {
        var all = new ArrayList<>(authored.stream().filter(holder -> holder.value().hasLiquid()).toList());
        all.addAll(generated);
        recipes = List.copyOf(all);
        var groups = new HashMap<Liquid, List<RecipeHolder<CastingRecipe>>>();
        var taggedRecipes = new ArrayList<RecipeHolder<CastingRecipe>>();
        for (var holder : recipes) {
            if (holder.value().taggedLiquid().isPresent()) taggedRecipes.add(holder);
            else groups.computeIfAbsent(Liquid.of(holder.value()), ignored -> new ArrayList<>()).add(holder);
        }
        groups.forEach((liquid, ordered) -> byLiquid.put(liquid, new ProcessStockIndex<>(ordered, CastingRecipeIndex::mold)));
        tagged = new ProcessStockIndex<>(taggedRecipes, CastingRecipeIndex::mold);
    }

    List<RecipeHolder<CastingRecipe>> recipes() { return recipes; }

    RecipeHolder<CastingRecipe> select(boolean basin, ItemStack mold, FluidStack liquid) {
        var exact = select(Liquid.of(basin, liquid), mold);
        if (basin) return exact;
        var input = new SingleRecipeInput(mold);
        for (var holder : tagged.candidates(mold)) {
            if (holder.value().matches(false, input, liquid)) {
                return exact == null || recipes.indexOf(holder) < recipes.indexOf(exact) ? holder : exact;
            }
        }
        return exact;
    }

    RecipeHolder<CastingRecipe> select(Liquid liquid, ItemStack mold) {
        var input = new SingleRecipeInput(mold);
        for (var holder : candidates(liquid, mold)) {
            if (holder.value().matches(input, null)) return holder;
        }
        return null;
    }

    List<RecipeHolder<CastingRecipe>> candidates(Liquid liquid, ItemStack mold) {
        var index = byLiquid.get(liquid);
        return index == null ? List.of() : index.candidates(mold);
    }

    boolean acceptsMold(boolean basin, ItemStack stack) {
        if (molds == null) molds = new ProcessStockIndex<>(recipes, CastingRecipeIndex::mold);
        var input = new SingleRecipeInput(stack);
        for (var holder : molds.candidates(stack)) {
            var recipe = holder.value();
            if (recipe.basin() == basin && recipe.matches(input, null)) return true;
        }
        return false;
    }

    private static Ingredient mold(CastingRecipe recipe) {
        return recipe.mold().orElse(recipe.treatsWorkpiece() ? null : Ingredient.EMPTY);
    }
}
