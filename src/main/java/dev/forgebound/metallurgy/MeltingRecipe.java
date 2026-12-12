package dev.forgebound.metallurgy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.CastCharge;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;

public record MeltingRecipe(Ingredient ingredient, FluidStack fluid, int temperature, boolean matchCastCharge) implements Recipe<SingleRecipeInput> {
    static final MapCodec<MeltingRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Ingredient.CODEC_NONEMPTY.fieldOf("ingredient").forGetter(MeltingRecipe::ingredient),
            FluidStack.CODEC.fieldOf("fluid").forGetter(MeltingRecipe::fluid),
            Codec.intRange(21, 10000).fieldOf("temperature").forGetter(MeltingRecipe::temperature),
            Codec.BOOL.optionalFieldOf("match_cast_charge", false).forGetter(MeltingRecipe::matchCastCharge)
    ).apply(instance, MeltingRecipe::new));

    public MeltingRecipe(Ingredient ingredient, FluidStack fluid, int temperature) {
        this(ingredient, fluid, temperature, false);
    }

    @Override
    public boolean matches(SingleRecipeInput input, Level level) {
        return ingredient.test(input.item()) && (!matchCastCharge || acceptsCharge(EquipmentContent.castCharge(input.item())));
    }

    public boolean acceptsCharge(CastCharge charge) {
        return !matchCastCharge || charge == null || (charge.amount() >= fluid.getAmount()
                && charge.fluid().equals(BuiltInRegistries.FLUID.getKey(fluid.getFluid())));
    }
    @Override public ItemStack assemble(SingleRecipeInput input, HolderLookup.Provider registries) { return ItemStack.EMPTY; }
    @Override public ItemStack getResultItem(HolderLookup.Provider registries) { return ItemStack.EMPTY; }
    @Override public boolean canCraftInDimensions(int width, int height) { return width > 0 && height > 0; }
    @Override public RecipeSerializer<?> getSerializer() { return MetallurgyContent.MELTING_SERIALIZER.get(); }
    @Override public RecipeType<?> getType() { return MetallurgyContent.MELTING.get(); }
    @Override public boolean isSpecial() { return true; }
}
