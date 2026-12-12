package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.forgebound.metallurgy.MetallurgyContent;
import dev.forgebound.processing.ProcessRecipeOrder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** Applies station precedence to the stock states known by the production graph. */
final class AcquisitionStationInputs {
    private static final ResourceLocation HEATING = ResourceLocation.parse("forgebound_metallurgy:heating");
    private static final ResourceLocation PRESSING = ResourceLocation.parse("forgebound_engineering:pressing");

    record Filter(Map<String, Set<AcquisitionResource>> fields) {
        static Filter only(String field, List<AcquisitionResource> allowed) {
            return new Filter(Map.of(field, Set.copyOf(allowed)));
        }

        boolean restrict(String field, List<AcquisitionRecipes.Input> inputs, int start) {
            var supplies = fields.get(field);
            if (supplies == null) return true;
            for (int i = start; i < inputs.size(); i++) {
                var input = inputs.get(i);
                var options = input.resources().stream().filter(supplies::contains).toList();
                if (options.isEmpty()) return false;
                if (options.size() != input.resources().size()) inputs.set(i, new AcquisitionRecipes.Input(options,
                        input.count(), input.retained(), input.expectedCount(), input.distinct()));
            }
            return true;
        }
    }

    private record CastStock(boolean basin, Fluid fluid, DataComponentPatch components, AcquisitionResource mold) {}
    private record PressStock(AcquisitionResource input, AcquisitionResource die) {}

    private AcquisitionStationInputs() {}

    static Map<ResourceLocation, List<Filter>> resolve(RecipeManager recipes, ResourceManager resources,
                                                       RegistryOps<JsonElement> ops, Function<JsonElement, List<AcquisitionResource>> supply) {
        var result = new HashMap<ResourceLocation, List<Filter>>();
        collectFoundry(result, recipes, resources, ingredient -> encodeIngredient(ingredient, ops, supply));
        var ovens = new HashSet<AcquisitionResource>();
        var refineries = new HashSet<AcquisitionResource>();
        for (var holder : ProcessRecipeOrder.order(AcquisitionRecipes.orderedRecipes(recipes, HEATING), resources)) {
            encodeRecipe(holder.value(), ops).ifPresent(recipe -> {
                boolean refining = recipe.has("refining") && recipe.get("refining").getAsBoolean();
                var allowed = new ArrayList<AcquisitionResource>();
                for (var input : supply.apply(recipe.get("ingredient"))) {
                    boolean oven = ovens.add(input);
                    boolean refinery = refining && refineries.add(input);
                    if (oven || refinery) allowed.add(input);
                }
                result.put(holder.id(), allowed.isEmpty() ? List.of() : List.of(Filter.only("ingredient", allowed)));
            });
        }
        var thresholds = new HashMap<PressStock, Integer>();
        for (var holder : ProcessRecipeOrder.order(AcquisitionRecipes.orderedRecipes(recipes, PRESSING), resources)) {
            encodeRecipe(holder.value(), ops).ifPresent(recipe -> result.put(holder.id(), pressChoices(recipe, supply, thresholds)));
        }
        return Map.copyOf(result);
    }

    private static void collectFoundry(Map<ResourceLocation, List<Filter>> result, RecipeManager recipes, ResourceManager resources,
                                      Function<Ingredient, List<AcquisitionResource>> supply) {
        var cached = new HashMap<Ingredient, List<AcquisitionResource>>();
        var melts = new HashSet<AcquisitionResource>();
        for (var holder : MetallurgyContent.authoredMelting(recipes, resources)) {
            var melt = holder.value();
            var inputs = cached.computeIfAbsent(melt.ingredient(), supply);
            // Charged recycling is priced later from the actual part producer's paid volume.
            var allowed = inputs.stream().filter(melts::add).toList();
            if (!melt.matchCastCharge() && !inputs.isEmpty()) result.put(holder.id(), List.of(Filter.only("ingredient", allowed)));
        }

        var casts = new HashSet<CastStock>();
        for (var holder : MetallurgyContent.authoredCasting(recipes, resources)) {
            var cast = holder.value();
            if (cast.mold().isEmpty()) continue;
            var molds = cached.computeIfAbsent(cast.mold().orElseThrow(), supply);
            var liquid = cast.fluid();
            var allowed = molds.stream().filter(mold -> casts.add(new CastStock(cast.basin(), liquid.getFluid(),
                    liquid.getComponentsPatch(), mold))).toList();
            if (!molds.isEmpty()) result.put(holder.id(), List.of(Filter.only("mold", allowed)));
        }
    }

    private static List<Filter> pressChoices(JsonObject recipe, Function<JsonElement, List<AcquisitionResource>> supply,
                                             Map<PressStock, Integer> thresholds) {
        var stock = supply.apply(recipe.get("input"));
        int count = recipe.get("count").getAsInt();
        if (!recipe.has("die")) {
            var allowed = pressStock(stock, null, count, thresholds);
            return allowed.isEmpty() ? List.of() : List.of(Filter.only("input", allowed));
        }

        var groups = new LinkedHashMap<List<AcquisitionResource>, List<AcquisitionResource>>();
        for (var die : supply.apply(recipe.get("die"))) {
            var allowed = pressStock(stock, die, count, thresholds);
            if (!allowed.isEmpty()) groups.computeIfAbsent(allowed, unused -> new ArrayList<>()).add(die);
        }
        return groups.entrySet().stream().map(group -> new Filter(Map.of("input", Set.copyOf(group.getKey()),
                "die", Set.copyOf(group.getValue())))).toList();
    }

    private static List<AcquisitionResource> pressStock(List<AcquisitionResource> stock, AcquisitionResource die, int count,
                                                        Map<PressStock, Integer> thresholds) {
        var allowed = new ArrayList<AcquisitionResource>();
        for (var input : stock) {
            var pair = new PressStock(input, die);
            // A previous recipe only shadows this batch when its stock threshold is reachable here.
            if (count >= thresholds.getOrDefault(pair, Integer.MAX_VALUE)) continue;
            thresholds.put(pair, count);
            allowed.add(input);
        }
        return List.copyOf(allowed);
    }

    private static List<AcquisitionResource> encodeIngredient(Ingredient ingredient, RegistryOps<JsonElement> ops,
                                                               Function<JsonElement, List<AcquisitionResource>> supply) {
        try {
            return Ingredient.CODEC_NONEMPTY.encodeStart(ops, ingredient).result().map(supply).orElse(List.of());
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private static Optional<JsonObject> encodeRecipe(Recipe<?> recipe, RegistryOps<JsonElement> ops) {
        try {
            return Recipe.CODEC.encodeStart(ops, recipe).result().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject);
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }
}
