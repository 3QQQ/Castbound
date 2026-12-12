package dev.forgebound.metallurgy;

import dev.forgebound.processing.ProcessRecipeOrder;
import dev.forgebound.processing.RecipeSource;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/** Resolves the nugget corresponding to an actual ingot cast in the loaded pack. */
public record NuggetRecipes(List<RecipeHolder<CastingRecipe>> casts, Map<Item, RecipeHolder<MeltingRecipe>> melts) {
    private static final Map<RecipeSource, NuggetRecipes> ACTIVE = new WeakHashMap<>();

    // Ingredient.test can cache tag contents. During reload preparation those tags
    // still belong to the previous pack, or are empty on a cold start.
    static NuggetRecipes current(ServerLevel level) {
        return ACTIVE.computeIfAbsent(RecipeSource.current(level), ignored -> collect(level));
    }

    private static NuggetRecipes collect(ServerLevel level) {
        var items = level.registryAccess().lookupOrThrow(Registries.ITEM);
        var exclusions = items.get(TagKey.create(Registries.ITEM, ResourceLocation.parse("forgebound:casting_nugget_exclusions")));
        var candidates = new HashMap<Item, List<Item>>();
        for (var nuggets : items.listTags().filter(set -> set.key().location().getNamespace().equals("c")
                && set.key().location().getPath().startsWith("nuggets/")).toList()) {
            var name = nuggets.key().location().getPath().substring("nuggets/".length());
            var ingots = items.get(TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "ingots/" + name)));
            var stock = nuggets.stream().filter(item -> exclusions.isEmpty() || !exclusions.get().contains(item)).map(Holder::value).toList();
            if (!stock.isEmpty()) ingots.ifPresent(group -> group.forEach(ingot -> candidates.merge(ingot.value(), stock,
                    (first, second) -> first.equals(second) ? first : List.of())));
        }
        var casts = new ArrayList<RecipeHolder<CastingRecipe>>();
        var melts = new HashMap<Item, RecipeHolder<MeltingRecipe>>();
        var conflicts = new HashSet<Item>();
        var handled = new HashSet<ResourceLocation>();
        var mold = new ItemStack(MetallurgyContent.INGOT_CAST.get());
        var nuggetMold = Ingredient.of(MetallurgyContent.NUGGET_CAST.get());
        var meltRecipes = ProcessRecipeOrder.ordered(level, MetallurgyContent.MELTING.get());
        for (var holder : MetallurgyContent.authoredCasting(level)) {
            var cast = holder.value();
            if (cast.basin() || cast.mold().filter(ingredient -> ingredient.test(mold)).isEmpty()) continue;
            if (!cast.fluid().getComponentsPatch().isEmpty()) continue;
            var fluidId = BuiltInRegistries.FLUID.getKey(cast.fluid().getFluid());
            if (!handled.add(fluidId) || cast.consumeMold() || cast.result().getCount() != 1
                    || !cast.result().getComponentsPatch().isEmpty() || cast.fluid().getAmount() % 9 != 0) continue;
            var ingot = cast.result();
            var stock = candidates.get(ingot.getItem());
            if (stock == null || stock.isEmpty()) continue;
            var owner = BuiltInRegistries.ITEM.getKey(ingot.getItem()).getNamespace();
            var primary = stock.stream().map(BuiltInRegistries.ITEM::getKey)
                    .min(Comparator.<ResourceLocation, Boolean>comparing(id -> !id.getNamespace().equals(owner))
                            .thenComparing(Comparator.naturalOrder())).orElseThrow();
            casts.add(new RecipeHolder<>(id("casting", fluidId), new CastingRecipe(Optional.of(nuggetMold),
                    cast.fluid().copyWithAmount(cast.fluid().getAmount() / 9), new ItemStack(BuiltInRegistries.ITEM.get(primary)), false, false, 40)));

            var melt = meltRecipes.stream().map(RecipeHolder::value).filter(recipe -> recipe.ingredient().test(ingot))
                    .findFirst().orElse(null);
            if (melt == null || !FluidStack.isSameFluidSameComponents(melt.fluid(), cast.fluid())) continue;
            int amount = melt.fluid().getAmount();
            if (amount % 9 != 0 || amount > cast.fluid().getAmount()) continue;
            for (var nugget : stock) {
                var recipe = new MeltingRecipe(Ingredient.of(nugget), melt.fluid().copyWithAmount(amount / 9),
                        Math.max(21, melt.temperature() - 50));
                if (melts.putIfAbsent(nugget, new RecipeHolder<>(id("melting", BuiltInRegistries.ITEM.getKey(nugget)), recipe)) != null)
                    conflicts.add(nugget);
            }
        }
        conflicts.forEach(melts::remove);
        return new NuggetRecipes(List.copyOf(casts), Map.copyOf(melts));
    }

    private static ResourceLocation id(String operation, ResourceLocation source) {
        return ResourceLocation.fromNamespaceAndPath("forgebound", operation + "/nugget/" + source.getNamespace() + "/" + source.getPath());
    }
}
