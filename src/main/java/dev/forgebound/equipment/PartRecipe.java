package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;

import java.util.Optional;

public record PartRecipe(ToolPattern pattern, Ingredient material, int inputUnits, ItemStack result,
                  Optional<ItemStack> byproduct, Optional<ResourceLocation> requiredMaterial) implements Recipe<SingleRecipeInput> {
    private static final FileToIdConverter RECIPE_FILES = FileToIdConverter.json("recipe");
    static final MapCodec<PartRecipe> CODEC = RecordCodecBuilder.<PartRecipe>mapCodec(instance -> instance.group(
            StringRepresentable.fromEnum(ToolPattern::values).fieldOf("pattern").forGetter(PartRecipe::pattern),
            Ingredient.CODEC_NONEMPTY.fieldOf("material").forGetter(PartRecipe::material),
            Codec.intRange(1, 16).fieldOf("input_units").forGetter(PartRecipe::inputUnits),
            ItemStack.STRICT_SINGLE_ITEM_CODEC.fieldOf("result").forGetter(PartRecipe::result),
            ItemStack.STRICT_CODEC.optionalFieldOf("byproduct").forGetter(PartRecipe::byproduct),
            ResourceLocation.CODEC.optionalFieldOf("required_material").forGetter(PartRecipe::requiredMaterial)
    ).apply(instance, PartRecipe::new)).validate(recipe -> recipe.remainderUnits() == 0 && recipe.byproduct().isPresent()
            ? DataResult.error(() -> "A part recipe cannot return material when there is no remainder") : DataResult.success(recipe));

    public int count() { return Math.ceilDiv(pattern.units, inputUnits); }
    public String patternId() { return pattern.getSerializedName(); }
    public ToolPartDefinition.Role outputRole() { return pattern.role; }
    private int remainderUnits() { return count() * inputUnits - pattern.units; }

    @Override public boolean matches(SingleRecipeInput input, Level level) {
        return input.item().getCount() >= count() && acceptsInput(input.item(), level);
    }

    public boolean acceptsInput(ItemStack input, Level level) {
        if (!material.test(input)) return false;
        if (requiredMaterial.isEmpty() || !(level instanceof ServerLevel server)) return true;
        return dev.forgebound.api.v1.ForgeboundApi.identify(server, input).equals(java.util.List.of(requiredMaterial.orElseThrow()));
    }

    public boolean hasValidOutput(net.minecraft.server.packs.resources.ResourceManager resources) {
        var part = ToolPart.fromInput(resources, result);
        return part != null && part.role() == pattern.role;
    }

    boolean allowedAtBuilder(ResourceManager resources, ResourceLocation recipeId) {
        var part = ToolPart.fromInput(resources, result);
        if (part == null || !MaterialReload.requiresPartCasting(resources, patternId(), part.material())) return true;
        return allowsCastStock(resources, recipeId);
    }

    public static boolean allowsCastStock(ResourceManager resources, ResourceLocation recipeId) {
        // An explicit pack recipe can deliberately give a cast part another forming route.
        return !recipeId.getNamespace().equals(Forgebound.MOD_ID) || resources.getResource(RECIPE_FILES.idToFile(recipeId)).stream()
                .noneMatch(resource -> resource.sourcePackId().equals("mod/" + Forgebound.MOD_ID));
    }

    public static ItemStack patternStack(String patternId) {
        return java.util.Arrays.stream(ToolPattern.values())
                .filter(pattern -> pattern.getSerializedName().equals(patternId))
                .findFirst().map(pattern -> new ItemStack(PartStationContent.pattern(pattern))).orElse(ItemStack.EMPTY);
    }

    public static ItemStack blankPattern() { return new ItemStack(PartStationContent.BLANK.get()); }

    public static java.util.List<ItemStack> stencilPatterns() {
        return java.util.Arrays.stream(ToolPattern.values()).filter(ToolPattern::cutAtStencilTable)
                .map(pattern -> new ItemStack(PartStationContent.pattern(pattern))).toList();
    }
    @Override public ItemStack assemble(SingleRecipeInput input, HolderLookup.Provider registry) { return result.copy(); }
    @Override public ItemStack getResultItem(HolderLookup.Provider registry) { return result.copy(); }
    @Override public boolean canCraftInDimensions(int width, int height) { return false; }
    @Override public RecipeSerializer<?> getSerializer() { return PartStationContent.PART_SERIALIZER.get(); }
    @Override public RecipeType<?> getType() { return PartStationContent.PART_RECIPE.get(); }
    @Override public boolean isSpecial() { return true; }
}
