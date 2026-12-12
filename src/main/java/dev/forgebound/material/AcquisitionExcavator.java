package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.neoforge.common.conditions.ICondition;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/** The mineral mix and the veins under the bucket wheel are two separate draws. */
final class AcquisitionExcavator {
    static final ResourceLocation SERIALIZER = ResourceLocation.fromNamespaceAndPath("immersiveengineering", "mineral_mix");
    private record Roll(Map<AcquisitionResource, Double> amounts, double nonempty) {}
    private record Mix(ResourceLocation id, Roll ore, Roll spoils, double failure, int rarity,
                       List<List<ResourceLocation>> biomePredicates, int tier, int process) {}

    record Vein(ResourceLocation mix, double distanceSquaredRatio, int depletion) {
        static final Codec<Vein> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("mix").forGetter(Vein::mix),
                Codec.doubleRange(0, Math.nextDown(1.0)).optionalFieldOf("distance_squared_ratio", 0.0).forGetter(Vein::distanceSquaredRatio),
                Codec.intRange(0, Integer.MAX_VALUE).optionalFieldOf("depletion", 0).forGetter(Vein::depletion)
        ).apply(fields, Vein::new));
    }

    private record Total(double expected, Mix representative, int tier, int process) {
        Total add(Total other) {
            return new Total(expected + other.expected, representative, Math.max(tier, other.tier), Math.max(process, other.process));
        }
    }

    private final Map<ResourceLocation, Mix> mixes = new TreeMap<>();

    void add(ResourceLocation id, JsonObject recipe, int tier, int process, Function<JsonElement, AcquisitionRecipes.Product> output) {
        var predicates = ResourceLocation.CODEC.listOf().listOf().parse(JsonOps.INSTANCE, recipe.get("biome_predicates")).result();
        if (predicates.isEmpty()) return;
        var ore = roll(recipe.get("ores"), output);
        var spoils = roll(recipe.get("spoils"), output);
        double failure = recipe.has("fail_chance") ? recipe.get("fail_chance").getAsFloat() : 0;
        if (!Double.isFinite(failure) || failure < 0 || failure > 1) return;
        mixes.put(id, new Mix(id, ore, spoils, failure, recipe.get("weight").getAsInt(), predicates.orElseThrow(), tier, process));
    }

    void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                HolderLookup.Provider registries, ICondition.IContext context) {
        if (mixes.isEmpty()) return;
        var sites = new PackData(resources).read("forgebound/acquisition_excavator_sites", Vein.CODEC.listOf(1, 64).fieldOf("veins").codec());
        int limit = depletionLimit();
        if (!sites.isEmpty()) {
            for (var site : sites.values()) {
                if (site.value().stream().allMatch(vein -> mixes.containsKey(vein.mix()))) {
                    addSite(routes, site.value(), limit, "excavator_site/" + site.id());
                }
            }
            return;
        }
        var biomes = AcquisitionLaserDrill.availableBiomes(resources, registries);
        var tags = AcquisitionLaserDrill.biomeTags(registries, context);
        for (var mix : mixes.values()) {
            if (mix.rarity() <= 0 || biomes.stream().noneMatch(biome -> matches(mix, tags.getOrDefault(biome, Set.of())))) continue;
            addSite(routes, List.of(new Vein(mix.id(), 0, 0)), limit, "excavator_center/" + mix.id() + "/generation_weight_" + mix.rarity());
        }
    }

    private static boolean matches(Mix mix, Set<ResourceLocation> tags) {
        return mix.biomePredicates().stream().allMatch(group -> group.stream().anyMatch(tags::contains));
    }

    private void addSite(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<Vein> veins, int depletionLimit, String evidence) {
        double proximity = veins.stream().mapToDouble(vein -> 1 - vein.distanceSquaredRatio()).sum();
        int[] weights = veins.stream().mapToInt(vein -> (int) ((1 - vein.distanceSquaredRatio()) / proximity * 1000)).toArray();
        int totalWeight = java.util.Arrays.stream(weights).sum();
        if (totalWeight == 0) return;
        var amounts = new LinkedHashMap<AcquisitionResource, Total>();
        for (int index = 0; index < veins.size(); index++) {
            var vein = veins.get(index);
            if (weights[index] == 0 || depletionLimit > 0 && vein.depletion() >= depletionLimit) continue;
            var mix = mixes.get(vein.mix());
            double x = vein.distanceSquaredRatio();
            double success = (1 - mix.failure()) * (1 - x * x * (3 - 2 * x));
            double selected = (double) weights[index] / totalWeight;
            accumulate(amounts, mix, mix.ore(), selected * success);
            // An empty ore roll stops the bucket before the chance of spoil is evaluated.
            accumulate(amounts, mix, mix.spoils(), selected * mix.ore().nonempty() * (1 - success));
        }
        amounts.forEach((resource, total) -> {
            var route = new AcquisitionRecipes.Route(total.representative().id(), List.of(), total.process(), 0, true,
                    Set.of(resource), 0, total.tier(), total.expected(), 1, evidence);
            routes.computeIfAbsent(resource, unused -> new java.util.ArrayList<>()).add(route);
        });
    }

    private static void accumulate(Map<AcquisitionResource, Total> amounts, Mix mix, Roll pool, double fraction) {
        if (!(fraction > 0)) return;
        pool.amounts().forEach((resource, amount) -> amounts.merge(resource,
                new Total(amount * fraction, mix, mix.tier(), mix.process()), Total::add));
    }

    private static Roll roll(JsonElement entries, Function<JsonElement, AcquisitionRecipes.Product> resolver) {
        var means = new LinkedHashMap<AcquisitionResource, Double>();
        double remaining = 1;
        double nonempty = 0;
        if (entries instanceof JsonArray list) for (var value : list) {
            var row = value instanceof JsonObject object && object.has("output") ? object : null;
            double chance = Math.min(row != null && row.has("chance") ? row.get("chance").getAsFloat() : 1, remaining);
            if (!(chance > 0)) continue;
            remaining -= chance;
            var output = resolver.apply(row == null ? value : row.get("output"));
            if (output != null) {
                nonempty += chance;
                means.merge(output.resource(), chance * output.count(), Double::sum);
            }
        }
        return new Roll(Map.copyOf(means), nonempty);
    }

    private static int depletionLimit() {
        try {
            return Class.forName("blusunrize.immersiveengineering.api.excavator.ExcavatorHandler").getField("mineralVeinYield").getInt(null);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return 0;
        }
    }
}
