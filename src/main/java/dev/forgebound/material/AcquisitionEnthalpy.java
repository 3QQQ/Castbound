package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Normalizes the base machines, including independently rolled harvest, residue and seed returns. */
final class AcquisitionEnthalpy {
    static final ResourceLocation ORGANIC = ResourceLocation.parse("mekenthalpy:organic_infusing");
    static final ResourceLocation RECLAIM = ResourceLocation.parse("mekenthalpy:metal_reclaiming");
    static final ResourceLocation MILL = ResourceLocation.parse("mekenthalpy:dry_milling");
    private static final int UNIT = 10_000;

    private AcquisitionEnthalpy() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> organic,
                       List<AcquisitionProcessSources.Job> reclaim, List<AcquisitionProcessSources.Job> milling,
                       Function<JsonElement, List<AcquisitionResource>> items, Function<JsonElement, List<AcquisitionResource>> fluids,
                       Function<JsonElement, AcquisitionRecipes.Product> product) {
        for (var job : organic) if (job.tier() > 0) grow(routes, job, items, fluids, product);
        for (var job : reclaim) if (job.tier() > 0) reclaim(routes, job, items, product, "induction_reclaimer");
        for (var job : milling) if (job.tier() > 0) reclaim(routes, job, items, product, "dry_milling");
    }

    private static void grow(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionProcessSources.Job job,
                             Function<JsonElement, List<AcquisitionResource>> items, Function<JsonElement, List<AcquisitionResource>> fluids,
                             Function<JsonElement, AcquisitionRecipes.Product> product) {
        var recipe = job.recipe();
        var seed = input(recipe, "seed", "count", items);
        var liquid = input(recipe, "liquid", "amount", fluids);
        var nutrient = input(recipe, "nutrient", "count", items);
        if (seed == null || liquid == null || recipe.has("nutrient") && nutrient == null) return;

        var outputs = new LinkedHashMap<AcquisitionResource, AcquisitionProcessSources.Amount>();
        var harvest = product.apply(recipe.get("harvest"));
        var cultivation = object(recipe, "cultivation");
        weighted(outputs, harvest, number(cultivation, "harvest_per_10000", UNIT));
        for (var field : List.of("seed_return", "byproduct")) {
            var side = object(cultivation, field);
            if (side != null) weighted(outputs, product.apply(side.get("stack")), number(side, "per_10000", UNIT));
        }
        boolean retainSeed = flag(recipe, "retain_seed", false);
        var retainedSeed = new AcquisitionRecipes.Input(seed.resources(), seed.count(), retainSeed);
        var setup = nutrient == null ? List.of(liquid) : List.of(nutrient, liquid);
        AcquisitionProcessSources.seeded(routes, job, retainedSeed, setup, outputs, job.tier(), 0, "organic_infuser/base");
    }

    private static void weighted(Map<AcquisitionResource, AcquisitionProcessSources.Amount> outputs, AcquisitionRecipes.Product product, int weight) {
        if (product == null || weight <= 0) return;
        int capacity = BuiltInRegistries.ITEM.get(product.resource().id()).getDefaultInstance().getMaxStackSize();
        long units = Math.min((long) product.count() * weight, capacity * (long) UNIT);
        add(outputs, product.resource(), (int) (units / UNIT), units / (double) UNIT);
    }

    private static void reclaim(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionProcessSources.Job job,
                                Function<JsonElement, List<AcquisitionResource>> items, Function<JsonElement, AcquisitionRecipes.Product> product,
                                String machine) {
        var recipe = job.recipe();
        var scrap = input(recipe, "scrap", "count", items);
        if (scrap == null) return;
        var inputs = new ArrayList<AcquisitionRecipes.Input>();
        inputs.add(scrap);
        for (var field : List.of("flux", "additive")) if (recipe.has(field)) {
            var ingredient = input(recipe, field, "count", items);
            if (ingredient == null) return;
            inputs.add(ingredient);
        }
        var outputs = new LinkedHashMap<AcquisitionResource, AcquisitionProcessSources.Amount>();
        var mineral = object(recipe, "mineral_yield");
        var primary = product.apply(recipe.get("result"));
        if (primary != null) {
            int base = flag(mineral, "primary_guaranteed", true) ? primary.count() : 0;
            int limit = BuiltInRegistries.ITEM.get(primary.resource().id()).getDefaultInstance().getMaxStackSize();
            int units = Math.min(limit * UNIT, base * UNIT + number(mineral, "primary_bonus_per_10000", 0));
            add(outputs, primary.resource(), units / UNIT, units / (double) UNIT);
        }
        chance(outputs, object(recipe, "byproduct"), product);
        chance(outputs, object(mineral, "tailings"), product);
        chance(outputs, object(mineral, "extra_tailings"), product);
        outputs.keySet().removeIf(out -> inputs.stream().anyMatch(input -> input.resources().contains(out)));
        AcquisitionProcessSources.emit(routes, job, inputs, outputs, job.tier(), 0, machine + "/base");
    }

    private static void chance(Map<AcquisitionResource, AcquisitionProcessSources.Amount> outputs, JsonObject rule,
                               Function<JsonElement, AcquisitionRecipes.Product> product) {
        if (rule == null) return;
        var stack = product.apply(rule.get("stack"));
        int chance = number(rule, "chance_per_10000", 0);
        if (stack != null && chance > 0) add(outputs, stack.resource(), chance == UNIT ? stack.count() : 0, stack.count() * (chance / (double) UNIT));
    }

    private static void add(Map<AcquisitionResource, AcquisitionProcessSources.Amount> results, AcquisitionResource resource, int min, double mean) {
        if (mean > 0) results.merge(resource, new AcquisitionProcessSources.Amount(min, mean), AcquisitionProcessSources.Amount::add);
    }

    private static AcquisitionRecipes.Input input(JsonObject recipe, String field, String count,
                                                  Function<JsonElement, List<AcquisitionResource>> resources) {
        var data = object(recipe, field);
        if (data == null) return null;
        var choices = resources.apply(data.has("ingredient") ? data.get("ingredient") : data);
        int units = number(data, count, count.equals("amount") ? 0 : 1);
        return units > 0 && !choices.isEmpty() ? new AcquisitionRecipes.Input(choices, units, false) : null;
    }

    private static JsonObject object(JsonObject from, String name) {
        return from != null && from.get(name) instanceof JsonObject object ? object : null;
    }

    private static int number(JsonObject from, String name, int fallback) { return from != null && from.has(name) ? from.get(name).getAsInt() : fallback; }

    private static boolean flag(JsonObject from, String name, boolean fallback) { return from != null && from.has(name) ? from.get(name).getAsBoolean() : fallback; }
}
