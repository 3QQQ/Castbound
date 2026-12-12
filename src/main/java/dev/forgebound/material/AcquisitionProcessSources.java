package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/** Builds rates for native processes that consume substrate and fuel at different points. */
final class AcquisitionProcessSources {
    static final ResourceLocation FIRE = id("enderio:fire_crafting");
    static final ResourceLocation CROOK = id("exdeorum:crook");
    static final ResourceLocation FIXER = id("extendedae:crystal_fixer");
    static final ResourceLocation CLOCHE = id("immersiveengineering:cloche");
    static final ResourceLocation INFUSION = id("apothic_enchanting:infusion");
    static final ResourceLocation KEEP_INFUSION = id("apothic_enchanting:keep_nbt_infusion");
    static final ResourceLocation CHARM_INFUSION = id("apotheosis:potion_charm_infusion");
    static final ResourceLocation CHARM = id("apotheosis:potion_charm_crafting");
    static final ResourceLocation CAVIAR = id("mariculture:caviar");
    static final ResourceLocation JEWELRY = id("mariculture:jewelry");
    static final List<ResourceLocation> TYPES = java.util.stream.Stream.concat(java.util.stream.Stream.of(FIRE, CROOK, FIXER, CLOCHE,
                    AcquisitionSoulJars.SERIALIZER, AcquisitionSoulBinding.SERIALIZER, AcquisitionToolWear.BOARD,
                    AcquisitionUnbound.CRUSH, AcquisitionUnbound.TAG_CRUSH, AcquisitionEnthalpy.ORGANIC, AcquisitionEnthalpy.RECLAIM, AcquisitionEnthalpy.MILL,
                    AcquisitionTrading.MARKET, AcquisitionTrading.AMADRON, AcquisitionCookingPot.COOKING, AcquisitionPartBuilding.SERIALIZER,
                    AcquisitionBatchTransforms.EXPLOSION, AcquisitionBatchTransforms.COMPACTING,
                    INFUSION, KEEP_INFUSION, CHARM_INFUSION, CHARM, CAVIAR, JEWELRY),
            java.util.stream.Stream.concat(AcquisitionEnvironment.TYPES.stream(), AcquisitionEnergizedPower.TYPES.stream())).toList();
    private static final AcquisitionResource WATER = new AcquisitionResource(AcquisitionResource.Kind.FLUID, id("minecraft:water"));

    record Site(String mode, ResourceLocation block, Optional<ResourceLocation> dimension, Map<String, String> state, int fortune, int tier) {
        static final Codec<Site> CODEC = RecordCodecBuilder.<Site>create(fields -> fields.group(
                Codec.STRING.fieldOf("mode").forGetter(Site::mode),
                ResourceLocation.CODEC.fieldOf("block").forGetter(Site::block),
                ResourceLocation.CODEC.optionalFieldOf("dimension").forGetter(Site::dimension),
                Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("state", Map.of()).forGetter(Site::state),
                Codec.intRange(0, 255).optionalFieldOf("fortune", 0).forGetter(Site::fortune),
                Codec.intRange(1, 5).optionalFieldOf("source_tier", 1).forGetter(Site::tier)
        ).apply(fields, Site::new)).validate(site -> site.mode().equals("crook") || site.mode().equals("fire") && site.dimension().isPresent()
                ? com.mojang.serialization.DataResult.success(site)
                : com.mojang.serialization.DataResult.error(() -> "A block site needs mode crook or mode fire with a dimension"));
    }

    record Job(ResourceLocation id, JsonObject recipe, int tier, int process) {}
    private record Pair(AcquisitionResource subject, AcquisitionResource supply) {}
    record Amount(int minimum, double mean) {
        Amount add(Amount other) { return new Amount(minimum + other.minimum, mean + other.mean); }
    }

    private final Map<ResourceLocation, List<Job>> jobs = new LinkedHashMap<>();
    private final Map<ResourceLocation, Recipe<?>> nativeRecipes = new LinkedHashMap<>();
    private final Function<JsonElement, List<AcquisitionResource>> itemChoices;
    private final Function<JsonElement, AcquisitionRecipes.Product> product;
    private final Map<ResourceLocation, Set<ResourceLocation>> blockTags;

    AcquisitionProcessSources(Function<JsonElement, List<AcquisitionResource>> itemChoices, Function<JsonElement, AcquisitionRecipes.Product> product,
                              Map<ResourceLocation, Set<ResourceLocation>> blockTags) {
        this.itemChoices = itemChoices;
        this.product = product;
        this.blockTags = blockTags;
    }

    void add(ResourceLocation type, Job job, Recipe<?> recipe) {
        jobs.computeIfAbsent(type, unused -> new ArrayList<>()).add(job);
        if (type.equals(AcquisitionSoulBinding.SERIALIZER) || type.equals(AcquisitionCookingPot.COOKING)
                || type.equals(AcquisitionPartBuilding.SERIALIZER) || type.equals(CHARM)) nativeRecipes.put(job.id(), recipe);
    }

    void appendWorkstations(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                            HolderLookup.Provider registries, net.neoforged.neoforge.common.conditions.ICondition.IContext context,
                            net.minecraft.world.item.crafting.RecipeManager manager, AcquisitionSalvaging salvage) {
        if (jobs.containsKey(INFUSION) || jobs.containsKey(KEEP_INFUSION) || jobs.containsKey(CHARM_INFUSION) || jobs.containsKey(CHARM)) {
            AcquisitionInfusion.append(routes, jobs, nativeRecipes, resources, registries, context, manager, salvage);
        }
        if (jobs.containsKey(CAVIAR) || jobs.containsKey(JEWELRY)) {
            AcquisitionMariculture.append(routes, jobs.getOrDefault(CAVIAR, List.of()), jobs.getOrDefault(JEWELRY, List.of()),
                    resources, registries, context);
        }
    }

    Optional<ClocheConfig> append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                                  HolderLookup.Provider registries, Set<ResourceLocation> experience) {
        new AcquisitionEnvironment(routes, blockTags, product).append(jobs);
        var fire = jobs.getOrDefault(FIRE, List.of());
        var crook = jobs.getOrDefault(CROOK, List.of());
        if (!fire.isEmpty() || !crook.isEmpty()) {
            var sites = new PackData(resources).read("forgebound/acquisition_block_sites", Site.CODEC);
            if (!fire.isEmpty()) appendFire(routes, fire, sites, AcquisitionLaserDrill.availableDimensions(resources, registries));
            if (!crook.isEmpty()) appendCrook(routes, crook, sites, crookTools(resources));
        }
        appendFixer(routes, jobs.getOrDefault(FIXER, List.of()));
        AcquisitionSoulJars.append(routes, jobs.getOrDefault(AcquisitionSoulJars.SERIALIZER, List.of()), itemChoices);
        AcquisitionSoulBinding.append(routes, jobs.getOrDefault(AcquisitionSoulBinding.SERIALIZER, List.of()), nativeRecipes,
                resources, registries, experience);
        var cloche = jobs.getOrDefault(CLOCHE, List.of());
        if (cloche.isEmpty()) return Optional.empty();
        var config = ClocheConfig.read();
        if (config != null) appendCloche(routes, cloche, config);
        return Optional.ofNullable(config);
    }

    void appendProduction(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Map<ResourceLocation, Set<ResourceLocation>> itemTags,
                          ResourceManager resources, DynamicOps<JsonElement> ops, AcquisitionStock stock,
                          Function<JsonElement, List<AcquisitionResource>> fluids, HolderLookup.Provider registries) {
        AcquisitionToolWear.cuttingBoard(routes, jobs.getOrDefault(AcquisitionToolWear.BOARD, List.of()), itemChoices, product);
        AcquisitionUnbound.crushing(routes, jobs.getOrDefault(AcquisitionUnbound.CRUSH, List.of()),
                jobs.getOrDefault(AcquisitionUnbound.TAG_CRUSH, List.of()), itemChoices, product, itemTags);
        AcquisitionEnthalpy.append(routes, jobs.getOrDefault(AcquisitionEnthalpy.ORGANIC, List.of()),
                jobs.getOrDefault(AcquisitionEnthalpy.RECLAIM, List.of()), jobs.getOrDefault(AcquisitionEnthalpy.MILL, List.of()),
                itemChoices, fluids, product);
        AcquisitionEnergizedPower.append(routes, jobs, itemChoices, fluids, product, itemTags, resources, registries);
        AcquisitionTrading.market(routes, jobs.getOrDefault(AcquisitionTrading.MARKET, List.of()), resources, ops, itemChoices, product);
        AcquisitionTrading.amadron(routes, jobs.getOrDefault(AcquisitionTrading.AMADRON, List.of()), itemChoices, fluids, product);
        AcquisitionCookingPot.append(routes, jobs.getOrDefault(AcquisitionCookingPot.COOKING, List.of()), nativeRecipes, itemChoices, product);
        AcquisitionBatchTransforms.explosion(routes, jobs.getOrDefault(AcquisitionBatchTransforms.EXPLOSION, List.of()), itemChoices, product);
        AcquisitionBatchTransforms.compacting(routes, jobs.getOrDefault(AcquisitionBatchTransforms.COMPACTING, List.of()), product);
        AcquisitionPartBuilding.append(routes, jobs.getOrDefault(AcquisitionPartBuilding.SERIALIZER, List.of()), nativeRecipes,
                resources, stock, itemTags, itemChoices);
    }

    private void appendFire(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<Job> recipes,
                            Map<ResourceLocation, PackData.Entry<Site>> configured, Set<ResourceLocation> dimensions) {
        var sites = configured.values().stream().filter(entry -> entry.value().mode().equals("fire")).toList();
        if (!sites.isEmpty()) {
            for (var entry : sites) {
                var site = entry.value();
                if (dimensions.contains(site.dimension().orElseThrow())) burn(routes, recipes, site, "fire_site/" + entry.id(), true);
            }
            return;
        }
        var substrates = new TreeSet<ResourceLocation>();
        for (var recipe : recipes) {
            substrates.addAll(ids(recipe.recipe().get("base_blocks")));
            for (var tag : ids(recipe.recipe().get("base_tags"))) substrates.addAll(blockTags.getOrDefault(tag, Set.of()));
        }
        for (var base : substrates) for (var dimension : dimensions) {
            burn(routes, recipes, new Site("fire", base, Optional.of(dimension), Map.of(), 0, 1), "fire/" + dimension + "/" + base, false);
        }
    }

    private void burn(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<Job> recipes, Site site, String evidence, boolean authored) {
        if (!BuiltInRegistries.BLOCK.containsKey(site.block())) return;
        var dimension = site.dimension().orElseThrow();
        for (var job : recipes) {
            var recipe = job.recipe();
            if (!ids(recipe.get("dimensions")).contains(dimension)) continue;
            boolean base = ids(recipe.get("base_blocks")).contains(site.block()) || ids(recipe.get("base_tags")).stream()
                    .anyMatch(tag -> blockTags.getOrDefault(tag, Set.of()).contains(site.block()));
            if (!base) continue;
            if (job.tier() == 0) return;
            var outputs = new LinkedHashMap<AcquisitionResource, Amount>();
            double noDrop = 1;
            if (recipe.get("results") instanceof JsonArray list) for (var element : list) {
                if (!(element instanceof JsonObject result)) continue;
                int min = number(result, "min_count", 1);
                int max = number(result, "max_count", 1);
                double chance = probability(result, "chance", 1);
                if (min < 0 || max < min || max > 4096 || !(chance > 0) || max == 0) continue;
                var stack = product.apply(result.get("result"));
                if (stack != null) record(outputs, stack.resource(), chance == 1 ? min : 0, (min + (double) max) / 2 * chance);
                noDrop *= 1 - chance * (min == 0 ? (double) max / (max + 1) : 1);
            }
            var after = location(recipe.get("block_after_burning"));
            boolean replaced = after != null && !after.equals(site.block());
            var substrate = blockItem(site.block());
            if (substrate == null && (!authored || replaced)) return;
            double replacement = 1 - noDrop;
            var inputs = authored && !replaced ? List.<AcquisitionRecipes.Input>of()
                    : List.of(new AcquisitionRecipes.Input(List.of(substrate), 1, !replaced, replaced ? replacement : 1));
            if (!authored && !replaced && site.block().equals(ResourceLocation.withDefaultNamespace("bedrock"))) {
                inputs = List.of(new AcquisitionRecipes.Input(List.of(substrate, AcquisitionWorldSources.bedrockSite(dimension)),1,true),
                        AcquisitionRecipes.Input.keep(AcquisitionResource.item("minecraft:flint_and_steel"),1));
            }
            var residue = replaced ? blockItem(after) : null;
            if (residue != null) record(outputs, residue, replacement == 1 ? 1 : 0, replacement);
            emit(routes, job, inputs, outputs, Math.max(job.tier(), site.tier()), 1, evidence);
            return;
        }
    }

    private void appendCrook(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<Job> recipes,
                             Map<ResourceLocation, PackData.Entry<Site>> configured, List<AcquisitionResource> tools) {
        if (tools.isEmpty()) return;
        var sites = configured.values().stream().filter(entry -> entry.value().mode().equals("crook")).toList();
        if (!sites.isEmpty()) {
            for (var entry : sites) crook(routes, recipes, entry.value(), tools, "crook_site/" + entry.id(), true);
            return;
        }
        var blocks = new TreeSet<ResourceLocation>();
        for (var job : recipes) if (job.recipe().get("block_predicate") instanceof JsonObject predicate && !predicate.has("state")) {
            var block = location(predicate.get("block"));
            var tag = location(predicate.get("block_tag"));
            if (block != null) blocks.add(block);
            else if (tag != null) blocks.addAll(blockTags.getOrDefault(tag, Set.of()));
        }
        for (var block : blocks) crook(routes, recipes, new Site("crook", block, Optional.empty(), Map.of(), 0, 1), tools, "crook/" + block, false);
    }

    private void crook(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<Job> recipes, Site site,
                       List<AcquisitionResource> tools, String evidence, boolean authored) {
        var state = blockState(site);
        if (state == null) return;
        var substrate = blockItem(site.block());
        if (!authored && substrate == null) return;
        var requiresTool = new AcquisitionRecipes.Input(tools, 1, true);
        var inputs = authored ? List.of(requiresTool) : List.of(new AcquisitionRecipes.Input(List.of(substrate), 1, false), requiresTool);
        var totals = new LinkedHashMap<AcquisitionResource, Amount>();
        var representatives = new LinkedHashMap<AcquisitionResource, Job>();
        int rolls = Math.max(1, Math.ceilDiv(site.fortune(), 3));
        for (var job : recipes) {
            if (job.tier() == 0 || !(job.recipe().get("block_predicate") instanceof JsonObject predicate)
                    || !matches(site, state, predicate, authored)) continue;
            var stack = product.apply(job.recipe().get("result"));
            double chance = probability(job.recipe(), "chance", 1);
            if (stack == null || !(chance > 0)) continue;
            record(totals, stack.resource(), chance == 1 ? rolls * stack.count() : 0, rolls * chance * stack.count());
            representatives.merge(stack.resource(), job, (before, after) -> new Job(before.id(), before.recipe(),
                    Math.max(before.tier(), after.tier()), Math.max(before.process(), after.process())));
        }
        totals.forEach((resource, amount) -> {
            var job = representatives.get(resource);
            emit(routes, job, inputs, Map.of(resource, amount), Math.max(job.tier(), site.tier()), authored ? 1 : 0, evidence);
        });
    }

    private boolean matches(Site site, BlockState state, JsonObject predicate, boolean authored) {
        var block = location(predicate.get("block"));
        var tag = location(predicate.get("block_tag"));
        if (block != null ? !block.equals(site.block()) : tag == null || !blockTags.getOrDefault(tag, Set.of()).contains(site.block())) return false;
        if (!predicate.has("state")) return true;
        if (!authored || !(predicate.get("state") instanceof JsonObject properties)) return false;
        for (var entry : properties.entrySet()) {
            var key = state.getBlock().getStateDefinition().getProperty(entry.getKey());
            if (key == null || !entry.getValue().isJsonPrimitive() || !property(state, key).equals(entry.getValue().getAsString())) return false;
        }
        return true;
    }

    private void appendFixer(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<Job> recipes) {
        var selected = new HashSet<Pair>();
        for (var job : recipes) {
            var recipe = job.recipe();
            var from = product.apply(recipe.get("input"));
            var to = product.apply(recipe.get("output"));
            if (from == null || to == null || !(recipe.get("fuel") instanceof JsonObject fuel)) continue;
            var choices = itemChoices.apply(fuel.get("ingredient")).stream().filter(item -> selected.add(new Pair(from.resource(), item))).toList();
            double chance = probability(recipe, "chance", 10000);
            int fuelCost = number(fuel, "amount", 1);
            if (job.tier() == 0 || choices.isEmpty() || !(chance > 0) || fuelCost < 1) continue;
            var inputs = List.of(new AcquisitionRecipes.Input(List.of(from.resource()), 1, false, chance),
                    new AcquisitionRecipes.Input(choices, fuelCost, false));
            emit(routes, job, inputs, Map.of(to.resource(), new Amount(chance == 1 ? 1 : 0, chance)), job.tier(), 0, "crystal_fixer");
        }
    }

    private void appendCloche(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<Job> recipes, ClocheConfig config) {
        var selected = new HashSet<Pair>();
        for (var job : recipes) {
            var recipe = job.recipe();
            int workTicks = config.workTicks(number(recipe, "time", 0));
            if (workTicks == 0) continue;
            var seeds = itemChoices.apply(recipe.get("input"));
            var soils = itemChoices.apply(recipe.get("soil"));
            var outputs = new LinkedHashMap<AcquisitionResource, Amount>();
            if (recipe.get("results") instanceof JsonArray results) for (var result : results) {
                var row = result instanceof JsonObject object && object.has("output") ? object : null;
                var stack = product.apply(row == null ? result : row.get("output"));
                double chance = row == null ? 1 : probability(row, "chance", 1);
                if (stack != null && chance > 0) record(outputs, stack.resource(), chance == 1 ? stack.count() : 0, chance * stack.count());
            }
            for (var seed : seeds) {
                var available = soils.stream().filter(soil -> selected.add(new Pair(seed, soil))).toList();
                if (available.isEmpty() || job.tier() == 0) continue;
                var inputs = new ArrayList<AcquisitionRecipes.Input>();
                inputs.add(new AcquisitionRecipes.Input(List.of(seed), 1, true));
                inputs.add(new AcquisitionRecipes.Input(available, 1, true));
                if (config.water() > 0) inputs.add(new AcquisitionRecipes.Input(List.of(WATER), config.water(), false,
                        (double) config.water() * workTicks / config.chargeTicks()));
                emit(routes, job, inputs, outputs, job.tier(), config.water() == 0 ? 1 : 0, "cloche/work_ticks_" + workTicks);
            }
        }
    }

    record ClocheConfig(int water, int chargeTicks, double growth) {
        static ClocheConfig read() {
            try {
                var machines = Class.forName("blusunrize.immersiveengineering.common.config.IEServerConfig").getField("MACHINES").get(null);
                int water = value(machines, "cloche_fluid").intValue();
                int ticks = value(machines, "cloche_fertilizer").intValue();
                double growth = value(machines, "cloche_growth_mod").doubleValue();
                return water >= 0 && ticks > 0 && Double.isFinite(growth) && growth > 0 ? new ClocheConfig(water, ticks, growth) : null;
            } catch (ReflectiveOperationException | LinkageError ignored) {
                return null;
            }
        }

        private static Number value(Object config, String field) throws ReflectiveOperationException {
            var configured = config.getClass().getField(field).get(config);
            try {
                return (Number) configured.getClass().getMethod("get").invoke(configured);
            } catch (java.lang.reflect.InvocationTargetException error) {
                if (!(error.getCause() instanceof IllegalStateException)) throw error;
                return (Number) configured.getClass().getMethod("getDefault").invoke(configured);
            }
        }

        int workTicks(int target) {
            if (target <= 0) return 0;
            float grown = 0;
            for (int tick = 1; tick <= 1_000_000; tick++) {
                if (grown >= target) return tick;
                float next = (float) (grown + growth);
                if (next == grown) return 0;
                grown = next;
            }
            return 0;
        }
    }

    private List<AcquisitionResource> crookTools(ResourceManager resources) {
        return CrookConditions.tools(resources, itemChoices);
    }

    static void emit(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job, List<AcquisitionRecipes.Input> inputs,
                             Map<AcquisitionResource, Amount> outputs, int tier, int operation, String evidence) {
        outputs.forEach((output, amount) -> {
            var route = new AcquisitionRecipes.Route(job.id(), List.copyOf(inputs), job.process(), amount.minimum(), true,
                    Set.of(output), 0, tier, amount.mean(), operation, evidence);
            routes.computeIfAbsent(output, unused -> new ArrayList<>()).add(route);
        });
    }

    static void seeded(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job, AcquisitionRecipes.Input seed,
                       List<AcquisitionRecipes.Input> setup, Map<AcquisitionResource, Amount> harvests, int tier,
                       int operation, String evidence) {
        for (var harvest : harvests.entrySet()) {
            var credits = new LinkedHashMap<Integer, List<AcquisitionResource>>();
            for (var source : seed.resources()) {
                var returned = harvests.get(source);
                int credit = seed.retained() ? seed.count() : returned == null ? 0 : Math.min(seed.count(), returned.minimum());
                if (!seed.retained() && source.equals(harvest.getKey())) {
                    double net = harvest.getValue().mean() - seed.count();
                    if (net > 0) emitSeeded(routes, job, List.of(source), seed.count(), seed.count(), setup, harvest.getKey(),
                            new Amount(Math.max(0, harvest.getValue().minimum() - seed.count()), net), tier, operation, evidence);
                } else {
                    credits.computeIfAbsent(credit, unused -> new ArrayList<>()).add(source);
                }
            }
            credits.forEach((credit, choices) -> emitSeeded(routes, job, choices, seed.count(), credit, setup, harvest.getKey(),
                    harvest.getValue(), tier, operation, evidence));
        }
    }

    private static void emitSeeded(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job,
                                   List<AcquisitionResource> choices, int seeds, int credit, List<AcquisitionRecipes.Input> setup,
                                   AcquisitionResource output, Amount harvest, int tier, int operation, String evidence) {
        var inputs = new ArrayList<AcquisitionRecipes.Input>();
        inputs.add(new AcquisitionRecipes.Input(List.copyOf(choices), seeds, credit == seeds, seeds - credit));
        inputs.addAll(setup);
        emit(routes, job, inputs, Map.of(output, harvest), tier, operation,
                evidence + (credit > 0 ? "/retains_" + credit + "_seed" : ""));
    }

    private static void record(Map<AcquisitionResource, Amount> outputs, AcquisitionResource id, int min, double mean) {
        if (mean > 0 && Double.isFinite(mean)) outputs.merge(id, new Amount(min, mean), Amount::add);
    }

    private static BlockState blockState(Site site) {
        if (!BuiltInRegistries.BLOCK.containsKey(site.block())) return null;
        var state = BuiltInRegistries.BLOCK.get(site.block()).defaultBlockState();
        for (var entry : site.state().entrySet()) {
            var key = state.getBlock().getStateDefinition().getProperty(entry.getKey());
            state = key == null ? null : setProperty(state, key, entry.getValue());
            if (state == null) return null;
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState setProperty(BlockState state, Property<T> key, String value) {
        return key.getValue(value).map(parsed -> state.setValue(key, parsed)).orElse(null);
    }

    private static <T extends Comparable<T>> String property(BlockState state, Property<T> key) { return key.getName(state.getValue(key)); }

    private static AcquisitionResource blockItem(ResourceLocation block) {
        if (!BuiltInRegistries.BLOCK.containsKey(block)) return null;
        var item = BuiltInRegistries.BLOCK.get(block).asItem();
        return item == Items.AIR ? null : AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(item));
    }

    private static List<ResourceLocation> ids(JsonElement element) {
        if (!(element instanceof JsonArray list)) return List.of();
        var ids = new ArrayList<ResourceLocation>();
        for (var entry : list) {
            var id = location(entry);
            if (id != null) ids.add(id);
        }
        return ids;
    }

    private static int number(JsonObject data, String field, int fallback) {
        return data.get(field) instanceof JsonPrimitive value && value.isNumber() ? value.getAsInt() : fallback;
    }

    private static double probability(JsonObject data, String field, int scale) {
        double probability = data.get(field) instanceof JsonPrimitive value && value.isNumber() ? value.getAsDouble() / scale : 1;
        return probability >= 0 && probability <= 1 ? probability : 0;
    }

    private static ResourceLocation location(JsonElement value) {
        return value instanceof JsonPrimitive str && str.isString() ? ResourceLocation.tryParse(str.getAsString()) : null;
    }

    private static ResourceLocation id(String value) { return ResourceLocation.parse(value); }
}
