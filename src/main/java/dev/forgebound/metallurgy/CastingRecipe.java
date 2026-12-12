package dev.forgebound.metallurgy;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

public record CastingRecipe(Optional<Ingredient> mold, FluidStack fluid, ItemStack result, boolean basin,
                            boolean consumeMold, int coolingTicks, Optional<TaggedLiquid> taggedLiquid,
                            Treatment treatment) implements Recipe<SingleRecipeInput> {
    public record TaggedLiquid(ResourceLocation tag, int amount) {
        private static final Codec<TaggedLiquid> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("tag").forGetter(TaggedLiquid::tag),
                ExtraCodecs.POSITIVE_INT.fieldOf("amount").forGetter(TaggedLiquid::amount)
        ).apply(instance, TaggedLiquid::new));
    }

    public enum Treatment implements StringRepresentable {
        NONE, POTION_TIP, POTION_RINSE;

        @Override
        public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    static final MapCodec<CastingRecipe> CODEC = RecordCodecBuilder.<CastingRecipe>mapCodec(instance -> instance.group(
            Ingredient.CODEC_NONEMPTY.optionalFieldOf("mold").forGetter(CastingRecipe::mold),
            Codec.either(FluidStack.CODEC, TaggedLiquid.CODEC).fieldOf("fluid").forGetter(CastingRecipe::encodedLiquid),
            ItemStack.OPTIONAL_CODEC.optionalFieldOf("result", ItemStack.EMPTY).forGetter(CastingRecipe::result),
            Codec.BOOL.optionalFieldOf("basin", false).forGetter(CastingRecipe::basin),
            Codec.BOOL.optionalFieldOf("consume_mold", false).forGetter(CastingRecipe::consumeMold),
            Codec.intRange(1, 12000).fieldOf("cooling_ticks").forGetter(CastingRecipe::coolingTicks),
            StringRepresentable.fromEnum(Treatment::values).optionalFieldOf("treatment", Treatment.NONE).forGetter(CastingRecipe::treatment)
    ).apply(instance, CastingRecipe::new)).validate(CastingRecipe::validate);

    public CastingRecipe(Optional<Ingredient> mold, FluidStack fluid, ItemStack result, boolean basin,
                         boolean consumeMold, int coolingTicks) {
        this(mold, fluid, result, basin, consumeMold, coolingTicks, Optional.empty(), Treatment.NONE);
    }

    private CastingRecipe(Optional<Ingredient> mold, Either<FluidStack, TaggedLiquid> input, ItemStack result, boolean basin,
                          boolean consumeMold, int coolingTicks, Treatment treatment) {
        this(mold, input.left().orElse(FluidStack.EMPTY), result, basin, consumeMold, coolingTicks, input.right(), treatment);
    }

    private Either<FluidStack, TaggedLiquid> encodedLiquid() {
        return taggedLiquid.<Either<FluidStack, TaggedLiquid>>map(Either::right).orElseGet(() -> Either.left(fluid));
    }

    private DataResult<CastingRecipe> validate() {
        if (!treatsWorkpiece()) {
            return !result.isEmpty() && taggedLiquid.isEmpty() ? DataResult.success(this)
                    : DataResult.error(() -> "A fixed casting requires an output and exact liquid");
        }
        if (basin || !consumeMold || !result.isEmpty()) {
            return DataResult.error(() -> "Workpiece treatment requires a casting table and a consumed workpiece");
        }
        if ((treatment == Treatment.POTION_TIP) != taggedLiquid.isPresent()) {
            return DataResult.error(() -> "Potion coating requires a fluid tag and rinsing requires an exact fluid");
        }
        return DataResult.success(this);
    }

    public boolean treatsWorkpiece() { return treatment != Treatment.NONE; }

    public int amount() { return taggedLiquid.map(TaggedLiquid::amount).orElseGet(fluid::getAmount); }

    boolean hasLiquid() {
        return taggedLiquid.isEmpty() || BuiltInRegistries.FLUID.getTag(TagKey.create(Registries.FLUID, taggedLiquid.get().tag()))
                .filter(tag -> tag.size() > 0).isPresent();
    }

    List<FluidStack> exampleLiquids() {
        if (taggedLiquid.isEmpty()) return List.of(fluid.copy());
        var liquid = taggedLiquid.get();
        return BuiltInRegistries.FLUID.getTag(TagKey.create(Registries.FLUID, liquid.tag())).stream()
                .flatMap(tag -> tag.stream()).filter(holder -> holder.value().isSource(holder.value().defaultFluidState()))
                .map(holder -> {
                    var sample = new FluidStack(holder.value(), liquid.amount());
                    sample.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.POISON));
                    return sample;
                }).toList();
    }

    @Override
    public boolean matches(SingleRecipeInput input, Level level) {
        if (!treatsWorkpiece()) return mold.map(ingredient -> ingredient.test(input.item())).orElseGet(input::isEmpty);
        if (input.isEmpty() || mold.filter(ingredient -> !ingredient.test(input.item())).isPresent()) return false;
        var workpiece = input.item();
        var kind = EquipmentContent.gearKind(workpiece);
        return kind != null && kind.usesPotionCoating() && !EquipmentContent.gearPartIds(workpiece).isEmpty()
                && (treatment == Treatment.POTION_RINSE ? workpiece.has(DataComponents.POTION_CONTENTS)
                        : EquipmentContent.isWorkingGear(workpiece) && workpiece.getDamageValue() < workpiece.getMaxDamage());
    }

    public boolean matches(boolean stationBasin, SingleRecipeInput input, FluidStack liquid) {
        if (basin != stationBasin || !matches(input, null)) return false;
        if (taggedLiquid.isEmpty()) return FluidStack.isSameFluidSameComponents(fluid, liquid);
        var contents = liquid.get(DataComponents.POTION_CONTENTS);
        return liquid.is(TagKey.create(Registries.FLUID, taggedLiquid.get().tag())) && contents != null && contents.hasEffects()
                && !Objects.equals(contents, input.item().get(DataComponents.POTION_CONTENTS));
    }

    ItemStack treat(ItemStack workpiece, FluidStack liquid) {
        if (!matches(false, new SingleRecipeInput(workpiece), liquid)) return ItemStack.EMPTY;
        var next = workpiece.copyWithCount(1);
        if (treatment == Treatment.POTION_TIP) next.set(DataComponents.POTION_CONTENTS, liquid.get(DataComponents.POTION_CONTENTS));
        else next.remove(DataComponents.POTION_CONTENTS);
        return next;
    }

    @Override public ItemStack assemble(SingleRecipeInput input, HolderLookup.Provider registries) { return result.copy(); }
    @Override public ItemStack getResultItem(HolderLookup.Provider registries) { return result.copy(); }
    @Override public boolean canCraftInDimensions(int width, int height) { return width > 0 && height > 0; }
    @Override public RecipeSerializer<?> getSerializer() { return MetallurgyContent.CASTING_SERIALIZER.get(); }
    @Override public RecipeType<?> getType() { return MetallurgyContent.CASTING.get(); }
    @Override public boolean isSpecial() { return true; }
}
