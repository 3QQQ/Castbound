package dev.forgebound.metallurgy;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public record AlloyRecipe(List<FluidStack> inputs, FluidStack result) implements Recipe<SingleRecipeInput> {
    static final MapCodec<AlloyRecipe> CODEC = RecordCodecBuilder.<AlloyRecipe>mapCodec(instance -> instance.group(
            FluidStack.CODEC.listOf(2, 16).fieldOf("inputs").forGetter(AlloyRecipe::inputs),
            FluidStack.CODEC.fieldOf("result").forGetter(AlloyRecipe::result)
    ).apply(instance, AlloyRecipe::new)).validate(recipe -> recipe.valid()
            ? DataResult.success(recipe) : DataResult.error(() -> "Alloy ingredients must be distinct and differ from the output"));

    private boolean valid() {
        for (int i = 0; i < inputs.size(); i++) {
            var input = inputs.get(i);
            if (FluidStack.isSameFluidSameComponents(input, result)) return false;
            for (int j = 0; j < i; j++) {
                if (FluidStack.isSameFluidSameComponents(input, inputs.get(j))) return false;
            }
        }
        return true;
    }

    long inputVolume() {
        return inputs.stream().mapToLong(FluidStack::getAmount).sum();
    }

    private record Portion(Fluid fluid, net.minecraft.core.component.DataComponentPatch components, int amount) {}

    static List<RecipeHolder<AlloyRecipe>> distinctInputs(List<RecipeHolder<AlloyRecipe>> priorityOrder) {
        var matched = new HashSet<Set<Portion>>();
        return priorityOrder.stream().filter(holder -> matched.add(Set.copyOf(holder.value().inputs().stream()
                .map(fluid -> new Portion(fluid.getFluid(), fluid.getComponentsPatch(), fluid.getAmount())).toList()))).toList();
    }

    @Override public boolean matches(SingleRecipeInput input, Level level) { return false; }
    @Override public ItemStack assemble(SingleRecipeInput input, HolderLookup.Provider registries) { return ItemStack.EMPTY; }
    @Override public ItemStack getResultItem(HolderLookup.Provider registries) { return ItemStack.EMPTY; }
    @Override public boolean canCraftInDimensions(int width, int height) { return false; }
    @Override public RecipeSerializer<?> getSerializer() { return MetallurgyContent.ALLOY_SERIALIZER.get(); }
    @Override public RecipeType<?> getType() { return MetallurgyContent.ALLOY.get(); }
    @Override public boolean isSpecial() { return true; }
}
