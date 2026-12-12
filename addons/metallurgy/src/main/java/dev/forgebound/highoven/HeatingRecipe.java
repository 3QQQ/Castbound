package dev.forgebound.highoven;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.guide.GuideProcess;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.compat.recipes.BrowserProcess;
import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.processing.ProcessRecipeOrder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.ArrayList;
import java.util.Optional;

final class HeatingRecipe extends AbstractCookingRecipe implements GuideProcess, BrowserProcess {
    private final Ingredient material;
    private final ItemStack product;
    private final int temperature;
    private final Optional<Integer> maximumTemperature;
    private final Optional<Integer> coolingTemperature;
    private final boolean refining;

    HeatingRecipe(Ingredient material, ItemStack product, int temperature, int ticks,
                  Optional<Integer> maximumTemperature, Optional<Integer> coolingTemperature, boolean refining) {
        super(Metallurgy.HEATING.get(), "", CookingBookCategory.MISC, material, product, 0F, ticks);
        this.material = material;
        this.product = product;
        this.temperature = temperature;
        this.maximumTemperature = maximumTemperature;
        this.coolingTemperature = coolingTemperature;
        this.refining = refining;
    }

    static Optional<RecipeHolder<HeatingRecipe>> find(Level level, ItemStack stack, boolean refiningOnly) {
        var input = new SingleRecipeInput(stack);
        return ProcessRecipeOrder.stockCandidates(level, Metallurgy.HEATING.get(), stack, recipe -> recipe.material).stream()
                .filter(holder -> (!refiningOnly || holder.value().refining) && holder.value().matches(input, level)).findFirst();
    }

    int temperature() { return temperature; }
    Optional<Integer> maximumTemperature() { return maximumTemperature; }
    Optional<Integer> coolingTemperature() { return coolingTemperature; }
    boolean acceptsTemperature(int temperature) {
        return temperature >= this.temperature && temperature <= maximumTemperature.orElse(1550);
    }
    @Override public RecipeSerializer<?> getSerializer() { return Metallurgy.HEATING_SERIALIZER.get(); }
    @Override public boolean isSpecial() { return true; }
    @Override public ItemStack getToastSymbol() { return new ItemStack(Metallurgy.OVEN.get()); }
    @Override public Component stationName() {
        return Component.translatable(refining ? "forgebound_metallurgy.refining_stations" : "block.forgebound_metallurgy.high_oven");
    }
    @Override public List<Component> processDetails() {
        var lines = new ArrayList<Component>();
        lines.add(maximumTemperature.<Component>map(max -> Component.translatable("forgebound_metallurgy.recipe_range",
                temperature, max, getCookingTime())).orElseGet(
                () -> Component.translatable("forgebound_metallurgy.recipe_heat", temperature, getCookingTime())));
        coolingTemperature.ifPresent(target -> lines.add(Component.translatable("forgebound_metallurgy.recipe_cool", target)));
        return List.copyOf(lines);
    }

    @Override public BrowserRecipe.Category browserCategory() { return BrowserRecipe.Category.HEATING; }
    @Override public int processTicks() { return getCookingTime(); }
    @Override public Optional<ForgeboundApi.HeatRange> processHeat() {
        return Optional.of(new ForgeboundApi.HeatRange(temperature,maximumTemperature.orElse(1550),coolingTemperature));
    }

    @Override public List<BrowserRecipe> browserRecipes(ServerLevel level, ResourceLocation id) {
        var shared = new ArrayList<ItemStack>();
        var highOnly = new ArrayList<ItemStack>();
        var refiningOnly = new ArrayList<ItemStack>();
        for (var stack : material.getItems()) {
            boolean high = selected(level, id, stack, false);
            boolean refining = this.refining && selected(level, id, stack, true);
            if (high && refining) shared.add(stack);
            else if (high) highOnly.add(stack);
            else if (refining) refiningOnly.add(stack);
        }
        var rows = new ArrayList<BrowserRecipe>(3);
        addRow(rows, id, BrowserRecipe.Station.SHARED_HEATING, shared);
        addRow(rows, id, BrowserRecipe.Station.REFINING_FURNACE, refiningOnly);
        addRow(rows, id, BrowserRecipe.Station.HIGH_OVEN, highOnly);
        return List.copyOf(rows);
    }

    private static boolean selected(ServerLevel level, ResourceLocation id, ItemStack stack, boolean refining) {
        return find(level, stack.copyWithCount(1), refining).filter(holder -> holder.id().equals(id)).isPresent();
    }

    private void addRow(List<BrowserRecipe> rows, ResourceLocation id, BrowserRecipe.Station station, List<ItemStack> inputs) {
        if (inputs.isEmpty()) return;
        var actualId = rows.isEmpty() ? id : BrowserRecipe.syntheticId(id.withSuffix("/" + station.name().toLowerCase(java.util.Locale.ROOT)));
        var notes = new ArrayList<Component>();
        notes.add(station == BrowserRecipe.Station.SHARED_HEATING ? stationName() : station.stack().getHoverName());
        notes.addAll(processDetails());
        BrowserRecipe.itemProcess(actualId, station, inputs, 1, product, List.of(), notes).ifPresent(rows::add);
    }

    static final class Serializer implements RecipeSerializer<HeatingRecipe> {
        private static final MapCodec<HeatingRecipe> CODEC = RecordCodecBuilder.<HeatingRecipe>mapCodec(instance -> instance.group(
                Ingredient.CODEC_NONEMPTY.fieldOf("ingredient").forGetter(recipe -> recipe.material),
                ItemStack.STRICT_CODEC.fieldOf("result").forGetter(recipe -> recipe.product),
                Codec.intRange(21, 1550).fieldOf("temperature").forGetter(HeatingRecipe::temperature),
                Codec.intRange(1, 12000).fieldOf("ticks").forGetter(HeatingRecipe::getCookingTime),
                Codec.intRange(21, 1550).optionalFieldOf("maximum_temperature").forGetter(HeatingRecipe::maximumTemperature),
                Codec.intRange(20, 1549).optionalFieldOf("cooling_temperature").forGetter(HeatingRecipe::coolingTemperature),
                Codec.BOOL.optionalFieldOf("refining", false).forGetter(recipe -> recipe.refining)
        ).apply(instance, HeatingRecipe::new)).validate(recipe -> {
            if (recipe.maximumTemperature().orElse(1550) < recipe.temperature()) {
                return DataResult.error(() -> "Maximum oven temperature is below the minimum");
            }
            if (recipe.coolingTemperature().orElse(20) >= recipe.temperature()) {
                return DataResult.error(() -> "Cooling temperature must be below the heating range");
            }
            return DataResult.success(recipe);
        });

        @Override public MapCodec<HeatingRecipe> codec() { return CODEC; }
        @Override public StreamCodec<RegistryFriendlyByteBuf, HeatingRecipe> streamCodec() {
            return ByteBufCodecs.fromCodecWithRegistries(CODEC.codec());
        }
    }
}
