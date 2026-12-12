package dev.forgebound.equipment;

import dev.forgebound.processing.ProcessRecipeOrder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import org.jetbrains.annotations.Nullable;

/** Resolves furnace stock for equipment using the live server's recipe pack order. */
final class EquipmentSmelting {
    record Result(ResourceLocation recipe,ItemStack stack,float experience) {}

    private EquipmentSmelting() {}

    static @Nullable Result resolve(ServerLevel level,SingleRecipeInput input) {
        for (var candidate : ProcessRecipeOrder.stockCandidates(level,RecipeType.SMELTING,input.item(),EquipmentSmelting::ingredient)) {
            var recipe = candidate.value();
            if (!recipe.matches(input,level)) continue;
            var result = recipe.assemble(input,level.registryAccess());
            return result.isEmpty() || !result.isItemEnabled(level.enabledFeatures()) ? null
                    : new Result(candidate.id(),result,recipe.getExperience());
        }
        return null;
    }

    private static @Nullable Ingredient ingredient(SmeltingRecipe recipe) {
        // A custom cooking recipe may implement its own match beyond the displayed ingredient.
        return recipe.getClass() == SmeltingRecipe.class ? recipe.getIngredients().getFirst() : null;
    }
}
