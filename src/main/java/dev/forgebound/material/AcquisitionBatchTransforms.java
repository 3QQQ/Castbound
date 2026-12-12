package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Default single-stack game batches and lossless storage conversions. */
final class AcquisitionBatchTransforms {
    static final ResourceLocation EXPLOSION = ResourceLocation.parse("pneumaticcraft:explosion_crafting");
    static final ResourceLocation COMPACTING = ResourceLocation.parse("functionalstorage:custom_compacting");
    static final String COMPACTING_BASIS = "compacting_drawer";
    private static final AcquisitionResource TNT = AcquisitionResource.item(ResourceLocation.parse("minecraft:tnt"));

    private AcquisitionBatchTransforms() {}

    static void explosion(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs,
                          Function<JsonElement, List<AcquisitionResource>> items, Function<JsonElement, AcquisitionRecipes.Product> product) {
        if (!BuiltInRegistries.ITEM.containsKey(TNT.id())) return;
        var selected = new HashSet<AcquisitionResource>();
        for (var job : jobs) {
            var recipe = job.recipe();
            if (!(recipe.get("input") instanceof JsonObject input) || !(recipe.get("results") instanceof JsonArray output)) continue;
            int dose = input.has("count") ? input.get("count").getAsInt() : 1;
            int loss = recipe.has("loss_rate") ? recipe.get("loss_rate").getAsInt() : 0;
            if (dose < 1 || loss < 0 || loss > 100) continue;
            var products = output.asList().stream().map(product).filter(java.util.Objects::nonNull).toList();
            for (var supply : items.apply(input.has("ingredient") ? input.get("ingredient") : input)) {
                int size = BuiltInRegistries.ITEM.get(supply.id()).getDefaultInstance().getMaxStackSize();
                if (size < dose || !selected.add(supply) || job.tier() == 0) continue;
                int batches = Math.round((float) size / dose);
                var quantities = new LinkedHashMap<AcquisitionResource, AcquisitionProcessSources.Amount>();
                for (var result : products) {
                    if (supply.equals(result.resource()) || TNT.equals(result.resource())) continue;
                    var outcome = explosionYield(result.count(), batches, loss);
                    if (outcome.mean() > 0) quantities.merge(result.resource(), outcome, AcquisitionProcessSources.Amount::add);
                }
                var inputs = List.of(new AcquisitionRecipes.Input(List.of(supply), size, false), new AcquisitionRecipes.Input(List.of(TNT), 1, false));
                AcquisitionProcessSources.emit(routes, job, inputs, quantities, job.tier(), 0,
                        "explosion_crafting/one_stack_" + size + "/loss_" + loss);
            }
        }
    }

    private static AcquisitionProcessSources.Amount explosionYield(int output, int batches, int loss) {
        if (batches < 3) return new AcquisitionProcessSources.Amount(loss == 0 ? output : 0, output * (1 - loss / 100.0));
        double fraction = loss * 0.01;
        double base = Math.max(0.9, 1 - fraction) - fraction;
        double variation = Math.min(loss * 0.02, 0.2);
        double scale = batches * (double) output;
        double start = scale * base;
        double upper = scale * (base + variation);
        if (upper <= 0) return new AcquisitionProcessSources.Amount(0, 0);
        int minimum = Math.max(0, (int) start);
        if (variation == 0) return new AcquisitionProcessSources.Amount(minimum, minimum);
        // The expectation of an integer count is the sum of its probabilities of reaching each unit.
        double mean = minimum;
        for (int threshold = minimum + 1; threshold <= upper; threshold++) mean += (upper - threshold) / (upper - start);
        return new AcquisitionProcessSources.Amount(minimum, mean);
    }

    static void compacting(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs,
                           Function<JsonElement, AcquisitionRecipes.Product> product) {
        var drawers = List.of("compacting_drawer", "simple_compacting_drawer", "framed_compacting_drawer", "framed_simple_compacting_drawer").stream()
                .map(name -> ResourceLocation.fromNamespaceAndPath("functionalstorage", name)).filter(BuiltInRegistries.ITEM::containsKey)
                .map(AcquisitionResource::item).sorted().toList();
        if (drawers.isEmpty()) return;
        var device = new AcquisitionRecipes.Input(drawers, 1, true);
        for (var job : jobs) {
            if (job.tier() == 0) continue;
            var low = product.apply(job.recipe().get("lower_input"));
            var high = product.apply(job.recipe().get("higher_input"));
            if (low == null || high == null || low.resource().equals(high.resource()) || low.count() <= high.count()) continue;
            compact(routes, job, low, high, device);
            compact(routes, job, high, low, device);
        }
    }

    private static void compact(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionProcessSources.Job job,
                                AcquisitionRecipes.Product from, AcquisitionRecipes.Product to, AcquisitionRecipes.Input device) {
        var inputs = List.of(new AcquisitionRecipes.Input(List.of(from.resource()), from.count(), false), device);
        AcquisitionProcessSources.emit(routes, job, inputs, Map.of(to.resource(), new AcquisitionProcessSources.Amount(to.count(), to.count())),
                job.tier(), 0, COMPACTING_BASIS);
    }
}
