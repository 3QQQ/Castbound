package dev.forgebound.engineering;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.guide.GuideProcess;
import dev.forgebound.compat.recipes.BrowserProcess;
import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.processing.ProcessReadout;
import dev.forgebound.processing.ProcessRecipeOrder;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

record PressRecipe(Ingredient input, int count, ItemStack product, int ticks, Optional<Ingredient> die)
        implements Recipe<SingleRecipeInput>, GuideProcess, BrowserProcess {
    static final MapCodec<PressRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Ingredient.CODEC_NONEMPTY.fieldOf("input").forGetter(PressRecipe::input),
            Codec.intRange(1, 64).fieldOf("count").forGetter(PressRecipe::count),
            ItemStack.STRICT_CODEC.fieldOf("result").forGetter(PressRecipe::product),
            Codec.intRange(4, 12000).fieldOf("ticks").forGetter(PressRecipe::ticks),
            Ingredient.CODEC_NONEMPTY.optionalFieldOf("die").forGetter(PressRecipe::die)
    ).apply(instance, PressRecipe::new));

    @Override public boolean matches(SingleRecipeInput items, Level level) { return input.test(items.item()) && items.item().getCount() >= count; }
    boolean matchesDie(ItemStack stack) { return die.map(ingredient -> ingredient.test(stack)).orElseGet(stack::isEmpty); }

    record Selection(RecipeHolder<PressRecipe> match, ProcessReadout.Phase issue, int required) {}

    static Selection select(Level level,ItemStack stock,ItemStack mold) {
        if (stock.isEmpty()) return new Selection(null, ProcessReadout.Phase.WAITING_INPUT, 0);
        var input = new SingleRecipeInput(stock);
        boolean acceptsStock = false;
        int needed = Integer.MAX_VALUE;
        for (var entry : ProcessRecipeOrder.stockCandidates(level, Engineering.PRESSING.get(), stock, PressRecipe::input)) {
            var recipe = entry.value();
            if (!recipe.input().test(stock)) continue;
            acceptsStock = true;
            if (!recipe.matchesDie(mold)) continue;
            if (recipe.matches(input, level)) return new Selection(entry, ProcessReadout.Phase.PROCESSING, 0);
            needed = Math.min(needed, recipe.count());
        }
        if (needed != Integer.MAX_VALUE) return new Selection(null, ProcessReadout.Phase.NEEDS_STOCK, needed);
        if (!acceptsStock) return new Selection(null, ProcessReadout.Phase.NO_RECIPE, 0);
        return new Selection(null, mold.isEmpty() ? ProcessReadout.Phase.NEEDS_DIE : ProcessReadout.Phase.WRONG_DIE, 0);
    }

    static boolean acceptsStock(Level level, ItemStack stock) {
        return ProcessRecipeOrder.stockCandidates(level, Engineering.PRESSING.get(), stock, PressRecipe::input).stream()
                .anyMatch(holder -> holder.value().input().test(stock));
    }
    @Override public ItemStack assemble(SingleRecipeInput items, HolderLookup.Provider registries) { return product.copy(); }
    @Override public boolean canCraftInDimensions(int width, int height) { return width > 0 && height > 0; }
    @Override public ItemStack getResultItem(HolderLookup.Provider registries) { return product.copy(); }
    @Override public RecipeSerializer<?> getSerializer() { return Engineering.PRESS_SERIALIZER.get(); }
    @Override public RecipeType<?> getType() { return Engineering.PRESSING.get(); }
    @Override public boolean isSpecial() { return true; }
    @Override public Component stationName() { return Component.translatable("block.forgebound_engineering.mechanical_press"); }
    @Override public List<Component> processDetails() {
        return List.of(Component.translatable("guide.forgebound.processing_ticks", ticks));
    }

    @Override public BrowserRecipe.Category browserCategory() { return BrowserRecipe.Category.PRESSING; }
    @Override public int processTicks() { return ticks; }

    @Override public List<BrowserRecipe> browserRecipes(ServerLevel level, ResourceLocation id) {
        var details = new ArrayList<>(processDetails());
        details.add(Component.translatable("recipe.forgebound.press_load"));
        var stock = Arrays.stream(input.getItems()).map(stack -> stack.copyWithCount(count)).toList();
        int[] thresholds = ProcessRecipeOrder.ordered(level, Engineering.PRESSING.get()).stream()
                .mapToInt(holder -> holder.value().count()).distinct().toArray();
        if (die.isEmpty()) {
            var valid = stock.stream().filter(stack -> isSelected(level, id, stack, ItemStack.EMPTY)).toList();
            return row(level,id,id,valid,List.of(),details,thresholds).stream().toList();
        }
        var groups = new LinkedHashMap<List<ItemStack>, List<ItemStack>>();
        for (var mold : die.orElseThrow().getItems()) {
            var valid = stock.stream().filter(stack -> isSelected(level, id, stack, mold)).toList();
            if (!valid.isEmpty()) groups.computeIfAbsent(valid, ignored -> new ArrayList<>()).add(mold);
        }
        var rows = new ArrayList<BrowserRecipe>();
        groups.forEach((valid, molds) -> {
            var row = rows.isEmpty() ? id : BrowserRecipe.syntheticId(id.withSuffix("/die_" + rows.size()));
            row(level,id,row,valid,molds,details,thresholds).ifPresent(rows::add);
        });
        return List.copyOf(rows);
    }

    private Optional<BrowserRecipe> row(ServerLevel level, ResourceLocation id, ResourceLocation viewerId, List<ItemStack> stock,
                                        List<ItemStack> molds, List<Component> details, int[] thresholds) {
        var pairs = molds.isEmpty() ? List.of(ItemStack.EMPTY) : molds;
        boolean singleBatch = stock.stream().anyMatch(input -> pairs.stream().anyMatch(mold ->
                ProcessRecipeOrder.changesWithMoreStock(input, count, thresholds, stacked -> isSelected(level, id, stacked, mold))));
        return BrowserRecipe.itemProcess(viewerId, BrowserRecipe.Station.PRESS, stock, count, product, molds, details)
                .map(row -> row.withSingleBatchTransfer(singleBatch));
    }

    private static boolean isSelected(ServerLevel level,ResourceLocation id,ItemStack stock,ItemStack mold) {
        var selected = select(level, stock, mold).match();
        return selected != null && selected.id().equals(id);
    }

    static final class Serializer implements RecipeSerializer<PressRecipe> {
        @Override public MapCodec<PressRecipe> codec() { return CODEC; }
        @Override public StreamCodec<RegistryFriendlyByteBuf, PressRecipe> streamCodec() {
            return ByteBufCodecs.fromCodecWithRegistries(CODEC.codec());
        }
    }
}
