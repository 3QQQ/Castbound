package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagLoader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

import static dev.forgebound.material.AcquisitionProcessSources.Amount;
import static dev.forgebound.material.AcquisitionProcessSources.Job;
import static dev.forgebound.material.AcquisitionProcessSources.emit;
import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionRecipes.Product;
import static dev.forgebound.material.AcquisitionRecipes.location;
import static dev.forgebound.material.AcquisitionResource.item;

/** Native Energized Power machines with repeated rolls or inputs supplied outside their recipe JSON. */
final class AcquisitionEnergizedPower {
    private static final String EP = "energizedpower";
    private static final int MAX_BATCH = 1_000_000;
    private static final int MAX_ROLLS = 64;
    private static final String BLOCK_ENTITIES = "me.jddev0.ep.block.entity.";
    private static final String GROWER = "PlantGrowthChamberBlockEntity";
    private static final ResourceLocation PULVERIZER = id("pulverizer");
    private static final ResourceLocation CRYSTAL = id("crystal_growth_chamber");
    private static final ResourceLocation PLANT = id("plant_growth_chamber");
    private static final ResourceLocation SOIL = id("plant_growth_chamber_soil");
    private static final ResourceLocation FILTER = id("filtration_plant");
    private static final ResourceLocation MOLD = id("press_mold_maker");
    static final List<ResourceLocation> TYPES = List.of(PULVERIZER, CRYSTAL, PLANT, SOIL, FILTER, MOLD);
    private static final AcquisitionResource WATER = new AcquisitionResource(AcquisitionResource.Kind.FLUID, ResourceLocation.withDefaultNamespace("water"));
    private static final AcquisitionResource DIRTY_WATER = new AcquisitionResource(AcquisitionResource.Kind.FLUID, id("dirty_water"));
    private static final AcquisitionResource CHARCOAL_FILTER = item(id("charcoal_filter"));
    private static final ResourceKey<Registry<Object>> SOIL_TYPES = ResourceKey.createRegistryKey(id("soil_type"));

    private AcquisitionEnergizedPower() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Map<ResourceLocation, List<Job>> jobs,
                       Function<JsonElement, List<AcquisitionResource>> items, Function<JsonElement, List<AcquisitionResource>> fluids,
                       Function<JsonElement, Product> products, Map<ResourceLocation, java.util.Set<ResourceLocation>> itemTags,
                       ResourceManager resources, HolderLookup.Provider registries) {
        if (TYPES.stream().noneMatch(jobs::containsKey)) return;
        var pulverizer = jobs.getOrDefault(PULVERIZER, List.of());
        if (!pulverizer.isEmpty()) {
            int water = batch(nativeNumber("AdvancedPulverizerBlockEntity", "WATER_CONSUMPTION_PER_RECIPE"));
            for (var job : pulverizer) pulverize(routes, job, items, products, water);
        }
        for (var job : jobs.getOrDefault(CRYSTAL, List.of())) crystallize(routes, job, items, products);
        var plants = jobs.getOrDefault(PLANT, List.of());
        if (!plants.isEmpty()) {
            double duration = nativeNumber(GROWER, "RECIPE_DURATION_MULTIPLIER");
            double fluid = nativeNumber(GROWER, "FLUID_CONSUMPTION_MULTIPLIER");
            var soils = soilVariants(jobs.getOrDefault(SOIL, List.of()), items, registries);
            var soilTags = new TagLoader<ResourceLocation>(type -> registries.lookup(SOIL_TYPES)
                    .flatMap(lookup -> lookup.get(ResourceKey.create(SOIL_TYPES, type))).map(member -> member.key().location()),
                    Registries.tagsDirPath(SOIL_TYPES)).loadAndBuild(resources);
            if (!soils.isEmpty() && duration > 0 && fluid > 0) for (var job : plants) {
                plant(routes, job, items, fluids, products, soils, soilTags, duration, fluid);
            }
        }
        var filtration = jobs.getOrDefault(FILTER, List.of());
        if (!filtration.isEmpty()) {
            int volume = batch(nativeNumber("FiltrationPlantBlockEntity", "DIRTY_WATER_CONSUMPTION_PER_RECIPE"));
            var filter = BuiltInRegistries.ITEM.getOptional(CHARCOAL_FILTER.id()).map(value -> value.getDefaultInstance()).orElse(null);
            if (volume > 0 && filter != null && filter.isDamageableItem()) {
                for (var job : filtration) filter(routes, job, products, volume, filter.getMaxDamage());
            }
        }
        var molds = jobs.getOrDefault(MOLD, List.of());
        if (!molds.isEmpty()) {
            var toolsByDurability = new TreeMap<Integer, List<AcquisitionResource>>();
            for (var tool : itemTags.getOrDefault(ResourceLocation.withDefaultNamespace("shovels"), java.util.Set.of()).stream().sorted().toList()) {
                var stack = BuiltInRegistries.ITEM.get(tool).getDefaultInstance();
                if (!stack.isEmpty()) toolsByDurability.computeIfAbsent(stack.getMaxDamage(), unused -> new ArrayList<>()).add(item(tool));
            }
            for (var job : molds) mold(routes, job, products, toolsByDurability);
        }
    }

    private static void pulverize(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job,
                                  Function<JsonElement, List<AcquisitionResource>> items, Function<JsonElement, Product> product, int water) {
        if (job.tier() < 1) return;
        var choices = items.apply(job.recipe().get("ingredient"));
        if (choices.isEmpty()) return;
        var ground = new Input(choices, 1, false);
        var outputs = results(job.recipe(), product, "percentages");
        outputs.keySet().removeAll(choices);
        if (!outputs.isEmpty()) emit(routes, job, List.of(ground), outputs, job.tier(), 0, "pulverizer/basic/independent_rolls");
        if (water > 0 && BuiltInRegistries.FLUID.containsKey(DIRTY_WATER.id())) {
            var advanced = results(job.recipe(), product, "percentagesAdvanced");
            advanced.keySet().removeAll(choices);
            advanced.put(DIRTY_WATER, new Amount(water, water));
            emit(routes, job, List.of(ground, Input.consume(WATER, water)), advanced,
                    Math.min(5, job.tier() + 1), 0, "pulverizer/advanced/independent_rolls_and_dirty_water");
        }
    }

    private static void crystallize(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job,
                                    Function<JsonElement, List<AcquisitionResource>> items, Function<JsonElement, Product> product) {
        if (job.tier() < 1) return;
        var choices = items.apply(job.recipe().get("ingredient"));
        int count = job.recipe().has("inputCount") ? batch(number(job.recipe(), "inputCount")) : 1;
        if (choices.isEmpty() || count == 0) return;
        var outputs = results(job.recipe(), product, "percentages");
        AcquisitionProcessSources.seeded(routes, job, new Input(choices, count, false), List.of(), outputs,
                job.tier(), 1, "crystal_growth/no_accelerator");
    }

    private record Soil(ResourceLocation id, List<AcquisitionResource> substrate, double speed, double liquid) {}

    private static List<Soil> soilVariants(List<Job> jobs, Function<JsonElement, List<AcquisitionResource>> items,
                                          HolderLookup.Provider registries) {
        var lookup = registries.lookup(SOIL_TYPES).orElse(null);
        if (lookup == null) return List.of();
        var soils = new ArrayList<Soil>();
        var assigned = new java.util.HashSet<AcquisitionResource>();
        for (var job : jobs) {
            if (job.tier() < 1) continue;
            var soil = job.recipe();
            var type = location(soil.get("soilType"));
            if (type == null || lookup.get(ResourceKey.create(SOIL_TYPES, type)).isEmpty()) continue;
            // The native selector takes the first matching soil recipe for the inserted stack.
            var choices = items.apply(soil.get("ingredient")).stream().filter(assigned::add).toList();
            double speed = number(soil, "speedMultiplier");
            double water = number(soil, "fluidConsumptionMultiplier");
            if (speed > 0 && water >= 0 && !choices.isEmpty()) soils.add(new Soil(type, choices, speed, water));
        }
        return List.copyOf(soils);
    }

    private static void plant(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job,
                              Function<JsonElement, List<AcquisitionResource>> items, Function<JsonElement, List<AcquisitionResource>> fluids,
                              Function<JsonElement, Product> product, List<Soil> soils,
                              Map<ResourceLocation, java.util.Collection<ResourceLocation>> soilTags,
                              double durationMultiplier, double fluidMultiplier) {
        if (job.tier() < 1 || !(job.recipe().get("outputs") instanceof JsonArray declared) || declared.size() > 4) return;
        var seeds = items.apply(job.recipe().get("ingredient"));
        var fluid = fluids.apply(fluidSelector(job.recipe().get("fluid")));
        var outputs = new LinkedHashMap<AcquisitionResource, Amount>();
        for (var entry : declared) addRolls(outputs, entry, product, "percentages");
        if (seeds.isEmpty() || fluid.isEmpty() || outputs.isEmpty()) return;
        double ticks = number(job.recipe(), "ticks") * durationMultiplier;
        double perTick = number(job.recipe(), "fluidConsumption") * fluidMultiplier;
        if (ticks <= 0 || perTick <= 0) return;
        var accepted = soilSelector(job.recipe().get("soilType"), soilTags);
        for (var soil : soils) {
            if (!accepted.contains(soil.id())) continue;
            double volume = Math.ceil(ticks / soil.speed()) * perTick * soil.liquid();
            int tank = batch(Math.ceil(volume));
            if (tank == 0 && volume != 0) continue;
            var setup = new ArrayList<Input>();
            setup.add(new Input(soil.substrate(), 1, true));
            setup.add(new Input(fluid, Math.max(1, tank), volume == 0, volume));
            AcquisitionProcessSources.seeded(routes, job, new Input(seeds, 1, false), setup, outputs, job.tier(), 1,
                    "plant_growth/unfertilized/" + soil.id());
        }
    }

    private static JsonElement fluidSelector(JsonElement value) {
        if (value instanceof JsonPrimitive label && label.isString() && label.getAsString().startsWith("#")) {
            var tag = new JsonObject();
            tag.addProperty("tag", label.getAsString().substring(1));
            return tag;
        }
        if (value instanceof JsonArray list) {
            var choices = new JsonArray();
            for (var child : list) choices.add(fluidSelector(child));
            return choices;
        }
        return value;
    }

    private static java.util.Collection<ResourceLocation> soilSelector(JsonElement selector,
                                                                        Map<ResourceLocation, java.util.Collection<ResourceLocation>> soilTags) {
        if (selector instanceof JsonArray list) {
            var result = new java.util.LinkedHashSet<ResourceLocation>();
            for (var entry : list) {
                var type = location(entry);
                if (type != null) result.add(type);
            }
            return result;
        }
        if (!(selector instanceof JsonPrimitive label) || !label.isString()) return java.util.Set.of();
        var name = label.getAsString();
        var id = ResourceLocation.tryParse(name.startsWith("#") ? name.substring(1) : name);
        if (id == null) return java.util.Set.of();
        if (!name.startsWith("#")) return java.util.Set.of(id);
        return soilTags.getOrDefault(id, java.util.Set.of());
    }

    private static void filter(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job,
                               Function<JsonElement, Product> product, int volume, int durability) {
        if (job.tier() < 1 || !BuiltInRegistries.FLUID.containsKey(DIRTY_WATER.id())) return;
        var outputs = results(job.recipe(), product, "percentages");
        outputs.put(WATER, new Amount(volume, volume));
        var filters = new Input(List.of(CHARCOAL_FILTER), 2, false, 2.0 / durability);
        emit(routes, job, List.of(Input.consume(DIRTY_WATER, volume), filters), outputs, job.tier(), 0,
                "filtration/selected_recipe/two_filters");
    }

    private static void mold(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job,
                             Function<JsonElement, Product> product, Map<Integer, List<AcquisitionResource>> tools) {
        if (job.tier() < 1) return;
        int clay = batch(number(job.recipe(), "clayCount"));
        var output = product.apply(asStack(job.recipe().get("output")));
        if (clay == 0 || output == null) return;
        var material = Input.consume(item("minecraft:clay_ball"), clay);
        tools.forEach((durability, choices) -> emit(routes, job, List.of(material, AcquisitionToolWear.wear(choices, durability)),
                Map.of(output.resource(), new Amount(output.count(), output.count())), job.tier(), 0,
                "press_mold_maker/shovel_wear"));
    }

    private static Map<AcquisitionResource, Amount> results(JsonObject recipe, Function<JsonElement, Product> product, String probabilities) {
        var outputs = new LinkedHashMap<AcquisitionResource, Amount>();
        addRolls(outputs, recipe.get("output"), product, probabilities);
        addRolls(outputs, recipe.get("secondaryOutput"), product, probabilities);
        return outputs;
    }

    private static void addRolls(Map<AcquisitionResource, Amount> outputs, JsonElement raw,
                                  Function<JsonElement, Product> products, String probabilities) {
        if (!(raw instanceof JsonObject entry)) return;
        var stack = asStack(entry.get("output"));
        if (stack == null || stack.has("components")) return;
        var output = products.apply(stack);
        var chance = entry.has(probabilities) ? entry.get(probabilities) : entry.get("percentages");
        if (output == null || !(chance instanceof JsonArray rolls) || rolls.size() > MAX_ROLLS) return;
        int guaranteed = 0;
        double expected = 0;
        for (var roll : rolls) {
            if (!(roll instanceof JsonPrimitive number) || !number.isNumber()) return;
            double probability = number.getAsDouble();
            if (!Double.isFinite(probability) || probability < 0 || probability > 1) return;
            if (probability == 1) guaranteed++;
            expected += probability;
        }
        // The native array specifies stack size directly, independently of the template count.
        if (expected > 0) outputs.merge(output.resource(), new Amount(guaranteed, expected), Amount::add);
    }

    private static JsonObject asStack(JsonElement raw) {
        if (!(raw instanceof JsonObject stack)) return null;
        if (stack.has("id") || !stack.has("item")) return stack;
        var normalized = stack.deepCopy();
        normalized.add("id", normalized.remove("item"));
        return normalized;
    }

    private static double number(JsonObject source, String key) {
        var value = source.get(key);
        return value instanceof JsonPrimitive number && number.isNumber() ? number.getAsDouble() : Double.NaN;
    }

    private static int batch(double count) {
        return count > 0 && count <= MAX_BATCH && count == Math.floor(count) ? (int) count : 0;
    }

    private static double nativeNumber(String type, String field) {
        try {
            return ((Number) Class.forName(BLOCK_ENTITIES + type).getField(field).get(null)).doubleValue();
        } catch (ReflectiveOperationException | LinkageError | ClassCastException unavailable) {
            return Double.NaN;
        }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(EP, path); }
}
