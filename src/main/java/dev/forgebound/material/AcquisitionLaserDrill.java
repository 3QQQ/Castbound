package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.common.conditions.ICondition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Compiles Industrial Foregoing's ore pools and ordered fluid recipes. */
final class AcquisitionLaserDrill {
    static final ResourceLocation ORE = ResourceLocation.fromNamespaceAndPath("industrialforegoing", "laser_drill_ore");
    static final ResourceLocation FLUID = ResourceLocation.fromNamespaceAndPath("industrialforegoing", "laser_drill_fluid");
    static final Codec<List<Rarity>> RARITIES = Rarity.CODEC.listOf();
    private static final int LENS_SLOTS = 6;
    private static final ResourceLocation WITHER_TYPE = ResourceLocation.withDefaultNamespace("wither");
    private static final ResourceLocation WARDEN_TYPE = ResourceLocation.withDefaultNamespace("warden");

    record Deposit(ResourceLocation recipe, AcquisitionResource resource, int amount, Set<ResourceLocation> catalysts,
               List<Rarity> rarities, boolean needsEntity, ResourceLocation plainEntity, int minimumTier, int process) {
        static ResourceLocation plainEntity(JsonObject recipe) {
            if (recipe.get("entity_data") instanceof JsonObject data && data.get("entity") instanceof JsonObject entity
                    && entity.size() == 1 && (!data.has("data") || data.get("data") instanceof JsonObject extra && extra.isEmpty())) {
                return AcquisitionRecipes.location(entity.get("type"));
            }
            return null;
        }
    }

    record Profile(ResourceLocation dimension, ResourceLocation biome, int depth, List<ResourceLocation> lenses,
                   List<ResourceLocation> entityRecipes, boolean fluid) {
        static final Codec<Profile> CODEC = RecordCodecBuilder.<Profile>create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("dimension").forGetter(Profile::dimension),
                ResourceLocation.CODEC.fieldOf("biome").forGetter(Profile::biome),
                Codec.INT.fieldOf("depth").forGetter(Profile::depth),
                ResourceLocation.CODEC.listOf(0, LENS_SLOTS).optionalFieldOf("lenses", List.of()).forGetter(Profile::lenses),
                ResourceLocation.CODEC.listOf().optionalFieldOf("entity_recipes", List.of()).forGetter(Profile::entityRecipes),
                Codec.BOOL.optionalFieldOf("fluid", false).forGetter(Profile::fluid)
        ).apply(fields, Profile::new)).validate(profile -> !profile.fluid() || profile.lenses().size() == 1
                ? com.mojang.serialization.DataResult.success(profile)
                : com.mojang.serialization.DataResult.error(() -> "A fluid laser profile requires one lens"));
    }

    record Filter(List<ResourceLocation> whitelist, List<ResourceLocation> blacklist) {
        static final Codec<Filter> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.listOf().optionalFieldOf("whitelist", List.of()).forGetter(Filter::whitelist),
                ResourceLocation.CODEC.listOf().optionalFieldOf("blacklist", List.of()).forGetter(Filter::blacklist)
        ).apply(fields, Filter::new));

        boolean matches(Set<ResourceLocation> ids) {
            return whitelist.isEmpty() ? Collections.disjoint(blacklist, ids) : !Collections.disjoint(whitelist, ids);
        }
    }

    record Rarity(Filter biomes, Filter dimensions, int minimum, int maximum, int weight) {
        static final Codec<Rarity> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Filter.CODEC.fieldOf("biome_filter").forGetter(Rarity::biomes),
                Filter.CODEC.fieldOf("dimension_filter").forGetter(Rarity::dimensions),
                Codec.INT.fieldOf("depth_min").forGetter(Rarity::minimum),
                Codec.INT.fieldOf("depth_max").forGetter(Rarity::maximum),
                Codec.INT.fieldOf("weight").forGetter(Rarity::weight)
        ).apply(fields, Rarity::new));
    }

    record Dimension(Set<ResourceLocation> equivalentTypes, Set<ResourceLocation> biomes, ResourceLocation noise,
                     int minY, int maxY, boolean ultraWarm) {}
    private record Pool(Profile profile, List<Integer> weights) {}
    private record Selection(Deposit representative, long weight, long weightedAmount) {}

    private final List<Deposit> ores = new ArrayList<>();
    private final List<Deposit> fluids = new ArrayList<>();
    private Map<ResourceLocation, Set<ResourceLocation>> biomeTags = Map.of();

    void add(Deposit deposit) {
        (deposit.resource().kind() == AcquisitionResource.Kind.FLUID ? fluids : ores).add(deposit);
    }

    void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources, HolderLookup.Provider registries,
                ICondition.IContext context) {
        if (ores.stream().noneMatch(ore -> ore.minimumTier() > 0) && fluids.stream().noneMatch(fluid -> fluid.minimumTier() > 0)) return;
        var dimensions = dimensions(resources, registries);
        biomeTags = biomeTags(registries, context);
        var authored = new PackData(resources).read("forgebound/acquisition_drill_profiles", Profile.CODEC).values().stream().map(PackData.Entry::value).toList();
        appendOre(routes, dimensions, authored.stream().filter(profile -> !profile.fluid()).toList());
        appendFluid(routes, dimensions, authored.stream().filter(Profile::fluid).toList());
    }

    private void appendOre(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Map<ResourceLocation, Dimension> dimensions,
                           List<Profile> authored) {
        if (ores.stream().noneMatch(ore -> ore.minimumTier() > 0)) return;
        var best = new TreeMap<AcquisitionResource, Map<List<ResourceLocation>, AcquisitionRecipes.Route>>();
        int bonus = lensWeight();
        if (authored.isEmpty()) {
            var lenses = new TreeSet<ResourceLocation>();
            for (var ore : ores) lenses.addAll(ore.catalysts());
            for (var pool : pools(dimensions)) {
                price(best, pool, List.of(), bonus);
                if (bonus != 0) for (var lens : lenses) price(best, pool, Collections.nCopies(LENS_SLOTS, lens), bonus);
            }
        } else {
            for (var profile : authored) {
                var dimension = validDimension(profile, dimensions);
                if (dimension == null) continue;
                price(best, new Pool(profile, weights(profile, dimension)), profile.lenses(), bonus);
            }
        }
        best.forEach((output, choices) -> {
            var withoutLenses = choices.get(List.of());
            var target = routes.computeIfAbsent(output, unused -> new ArrayList<>());
            for (var route : choices.values()) {
                if (route.inputs().isEmpty() || withoutLenses == null || withoutLenses.minimumTier() > route.minimumTier()
                        || withoutLenses.process() > route.process() || withoutLenses.expectedProducts() < route.expectedProducts()) target.add(route);
            }
        });
    }

    private void appendFluid(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Map<ResourceLocation, Dimension> dimensions,
                             List<Profile> authored) {
        if (fluids.stream().noneMatch(fluid -> fluid.minimumTier() > 0)) return;
        var selected = new HashSet<List<ResourceLocation>>();
        if (!authored.isEmpty()) {
            for (var profile : authored) {
                var dimension = validDimension(profile, dimensions);
                if (dimension != null) firstFluid(routes, selected, profile, dimension, true);
            }
            return;
        }
        var lenses = new TreeSet<ResourceLocation>();
        for (var fluid : fluids) lenses.addAll(fluid.catalysts());
        var depths = boundaries(fluids);
        var witherRecipes = fluids.stream().filter(fluid -> WITHER_TYPE.equals(fluid.plainEntity())).map(Deposit::recipe).toList();
        var wardenRecipes = fluids.stream().filter(fluid -> WARDEN_TYPE.equals(fluid.plainEntity())).map(Deposit::recipe).toList();
        boolean witherSetup = !witherRecipes.isEmpty() && routes.containsKey(AcquisitionSpecialSupply.WITHER);
        dimensions.forEach((id, dimension) -> {
            for (var biome : dimension.biomes()) for (int depth : depths) for (var lens : lenses) {
                firstFluid(routes, selected, new Profile(id, biome, depth, List.of(lens), List.of(), true), dimension, false);
                if (witherSetup) firstFluid(routes, selected, new Profile(id, biome, depth, List.of(lens), witherRecipes, true), dimension, false);
                if (!wardenRecipes.isEmpty()) firstFluid(routes, selected, new Profile(id, biome, depth, List.of(lens), wardenRecipes, true), dimension, false);
            }
        });
    }

    private void firstFluid(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Set<List<ResourceLocation>> selected,
                            Profile profile, Dimension dimension, boolean authored) {
        var lens = profile.lenses().getFirst();
        for (var fluid : fluids) {
            if (!fluid.catalysts().contains(lens) || rarity(fluid, profile, dimension) == null) continue;
            // The first native recipe wins even when the pack excludes it from Forgebound pricing.
            if (fluid.minimumTier() > 0 && selected.add(List.of(fluid.recipe(), lens))) {
                var prerequisites = new ArrayList<AcquisitionRecipes.Input>();
                prerequisites.add(new AcquisitionRecipes.Input(List.of(AcquisitionResource.item(lens)), 1, true));
                var location = "fluid_drill/" + profile.dimension() + "/" + profile.biome() + "/y" + profile.depth() + "/" + lens;
                if (WITHER_TYPE.equals(fluid.plainEntity())) {
                    prerequisites.add(AcquisitionRecipes.Input.keep(AcquisitionSpecialSupply.WITHER, 1));
                    prerequisites.add(AcquisitionRecipes.Input.keep(AcquisitionSpecialSupply.STASIS, 1));
                    location += "/live_wither_under_base/stasis";
                } else if (!authored && WARDEN_TYPE.equals(fluid.plainEntity())) {
                    prerequisites.add(AcquisitionRecipes.Input.keep(AcquisitionSpecialSupply.WARDEN, 1));
                    location += "/live_warden_under_base";
                } else if (fluid.needsEntity()) location += "/authored_entity_profile";
                var route = new AcquisitionRecipes.Route(fluid.recipe(), List.copyOf(prerequisites), fluid.process(), fluid.amount(), true,
                        Set.of(fluid.resource()), 0, fluid.minimumTier(), fluid.amount(), 1, location);
                routes.computeIfAbsent(fluid.resource(), unused -> new ArrayList<>()).add(route);
            }
            return;
        }
    }

    private static Dimension validDimension(Profile profile, Map<ResourceLocation, Dimension> dimensions) {
        var dimension = dimensions.get(profile.dimension());
        return dimension != null && dimension.biomes().contains(profile.biome())
                && profile.lenses().stream().allMatch(BuiltInRegistries.ITEM::containsKey) ? dimension : null;
    }

    private List<Pool> pools(Map<ResourceLocation, Dimension> dimensions) {
        var depths = boundaries(ores);
        // The weights are constant between adjacent boundaries. Biomes and dimensions with identical pools share the result.
        var distinct = new LinkedHashMap<List<Integer>, Pool>();
        dimensions.forEach((id, dimension) -> {
            for (var biome : dimension.biomes()) for (int depth : depths) {
                var profile = new Profile(id, biome, depth, List.of(), List.of(), false);
                var weights = weights(profile, dimension);
                distinct.putIfAbsent(weights, new Pool(profile, weights));
            }
        });
        return List.copyOf(distinct.values());
    }

    private static Set<Integer> boundaries(List<Deposit> deposits) {
        var depths = new TreeSet<Integer>();
        for (var deposit : deposits) for (var rarity : deposit.rarities()) {
            depths.add(rarity.minimum());
            if (rarity.maximum() < Integer.MAX_VALUE) depths.add(rarity.maximum() + 1);
        }
        return depths;
    }

    private List<Integer> weights(Profile profile, Dimension dimension) {
        var weights = new ArrayList<Integer>(ores.size());
        for (var ore : ores) {
            var matched = rarity(ore, profile, dimension);
            weights.add(matched == null ? -1 : matched.weight());
        }
        return weights;
    }

    private Rarity rarity(Deposit deposit, Profile profile, Dimension dimension) {
        if (deposit.needsEntity() && !profile.entityRecipes().contains(deposit.recipe())) return null;
        var biome = biomeTags.getOrDefault(profile.biome(), Set.of());
        for (var rarity : deposit.rarities()) {
            if (profile.depth() >= rarity.minimum() && profile.depth() <= rarity.maximum()
                    && rarity.biomes().matches(biome) && rarity.dimensions().matches(dimension.equivalentTypes())) return rarity;
        }
        return null;
    }

    private void price(Map<AcquisitionResource, Map<List<ResourceLocation>, AcquisitionRecipes.Route>> best, Pool pool,
                       List<ResourceLocation> lenses, int bonus) {
        long denominator = 0;
        var outputs = new HashMap<AcquisitionResource, Selection>();
        for (int index = 0; index < ores.size(); index++) {
            int baseWeight = pool.weights().get(index);
            if (baseWeight < 0) continue;
            var ore = ores.get(index);
            long weight = baseWeight;
            for (var lens : lenses) if (ore.catalysts().contains(lens)) weight += bonus;
            if (weight <= 0) continue;
            denominator += weight;
            var selected = ore.minimumTier() > 0 ? ore : null;
            outputs.merge(ore.resource(), new Selection(selected, weight, weight * ore.amount()), (prior, next) ->
                    new Selection(prior.representative() == null ? next.representative() : prior.representative(),
                            prior.weight() + next.weight(), prior.weightedAmount() + next.weightedAmount()));
        }
        if (denominator <= 0 || denominator > Integer.MAX_VALUE) return;
        var lensInputs = new ArrayList<AcquisitionRecipes.Input>();
        var grouped = new TreeMap<ResourceLocation, Integer>();
        for (var lens : lenses) grouped.merge(lens, 1, Integer::sum);
        grouped.forEach((lens, count) -> lensInputs.add(new AcquisitionRecipes.Input(List.of(AcquisitionResource.item(lens)), count, true)));
        var site = pool.profile();
        var conditions = "drill/" + site.dimension() + "/" + site.biome() + "/y" + site.depth()
                + (grouped.isEmpty() ? "/no_lens" : "/lenses_" + grouped);
        for (var entry : outputs.entrySet()) {
            var selected = entry.getValue();
            var ore = selected.representative();
            if (ore == null) continue;
            double expected = (double) selected.weightedAmount() / denominator;
            // One powered drill cycle per roll. Lenses are installation requirements and stay in their slots.
            var candidate = new AcquisitionRecipes.Route(ore.recipe(), List.copyOf(lensInputs), ore.process(), 0, true,
                    Set.of(entry.getKey()), 0, ore.minimumTier(), expected, 1,
                    conditions + "/weight_" + selected.weight() + "_of_" + denominator);
            best.computeIfAbsent(entry.getKey(), unused -> new LinkedHashMap<>()).merge(lenses, candidate, (prior, next) ->
                    next.expectedProducts() > prior.expectedProducts() ? next : prior);
        }
    }

    static Set<ResourceLocation> availableBiomes(ResourceManager resources, HolderLookup.Provider registries) {
        return availableBiomes(resources, registries, id -> true);
    }

    static Set<ResourceLocation> availableBiomes(ResourceManager resources, HolderLookup.Provider registries,
                                                 java.util.function.Predicate<ResourceLocation> allowed) {
        var available = new TreeSet<ResourceLocation>();
        dimensions(resources, registries).forEach((id, dimension) -> {
            if (allowed.test(id)) available.addAll(dimension.biomes());
        });
        return available;
    }

    static Set<ResourceLocation> availableDimensions(ResourceManager resources, HolderLookup.Provider registries) {
        return dimensions(resources, registries).keySet();
    }

    static Set<ResourceLocation> surfaceBiomes(ResourceManager resources, HolderLookup.Provider registries, ResourceLocation noise) {
        var result = new TreeSet<ResourceLocation>();
        dimensions(resources, registries).forEach((id, dimension) -> {
            if (noise.equals(dimension.noise()) && (!id.getNamespace().equals("excessive_utilities") || !id.getPath().startsWith("quantum_quarry_"))) {
                result.addAll(dimension.biomes());
            }
        });
        return result;
    }

    static Map<ResourceLocation, Set<ResourceLocation>> biomeTags(HolderLookup.Provider registries, ICondition.IContext context) {
        var result = new HashMap<ResourceLocation, Set<ResourceLocation>>();
        if (context != null && context != ICondition.IContext.EMPTY) {
            context.getAllTags(Registries.BIOME).forEach((tag, members) -> members.forEach(holder -> holder.unwrapKey().ifPresent(key ->
                    result.computeIfAbsent(key.location(), unused -> new HashSet<>()).add(tag))));
        } else {
            registries.lookup(Registries.BIOME).ifPresent(biomes -> biomes.listElements().forEach(holder -> holder.tags().forEach(tag ->
                    result.computeIfAbsent(holder.key().location(), unused -> new HashSet<>()).add(tag.location()))));
        }
        return result;
    }

    static Map<ResourceLocation, Dimension> dimensions(ResourceManager resources, HolderLookup.Provider registries) {
        var stems = new TreeMap<ResourceLocation, LevelStem>();
        registries.lookup(Registries.LEVEL_STEM).ifPresent(registry -> registry.listElements()
                .forEach(stem -> stems.put(stem.key().location(), stem.value())));
        if (stems.isEmpty()) {
            registries.lookup(Registries.WORLD_PRESET).flatMap(presets -> presets.get(WorldPresets.NORMAL)).ifPresent(preset ->
                    preset.value().createWorldDimensions().dimensions().forEach((id, stem) -> stems.put(id.location(), stem)));
            var files = FileToIdConverter.json("dimension");
            var ops = RegistryOps.create(JsonOps.INSTANCE, registries);
            files.listMatchingResources(resources).forEach((path, file) -> {
                try (var reader = file.openAsReader()) {
                    LevelStem.CODEC.parse(ops, com.google.gson.JsonParser.parseReader(reader)).result()
                            .ifPresent(stem -> stems.put(files.fileToId(path), stem));
                } catch (java.io.IOException | RuntimeException ignored) {
                    // A dimension unavailable to the current world contributes no drill site.
                }
            });
        }
        var types = new HashMap<DimensionType, Set<ResourceLocation>>();
        registries.lookup(Registries.DIMENSION_TYPE).ifPresent(registry -> registry.listElements().forEach(type ->
                types.computeIfAbsent(type.value(), unused -> new HashSet<>()).add(type.key().location())));
        var result = new TreeMap<ResourceLocation, Dimension>();
        stems.forEach((id, stem) -> {
            var biomes = new TreeSet<ResourceLocation>();
            for (var biome : stem.generator().getBiomeSource().possibleBiomes()) biome.unwrapKey().ifPresent(key -> biomes.add(key.location()));
            var matchingTypes = types.getOrDefault(stem.type().value(), Set.of());
            var noise = stem.generator() instanceof NoiseBasedChunkGenerator generator
                    ? generator.generatorSettings().unwrapKey().map(ResourceKey::location).orElse(null) : null;
            var type = stem.type().value();
            result.put(id, new Dimension(matchingTypes, biomes, noise, type.minY(), type.minY() + type.height(), type.ultraWarm()));
        });
        return result;
    }

    static Set<ResourceLocation> preferred(Set<ResourceLocation> choices) {
        if (choices.size() <= 1) return choices;
        try {
            var field = Class.forName("com.hrznstudio.titanium._impl.TagConfig").getField("ITEM_PREFERENCE");
            if (field.get(null) instanceof List<?> namespaces) {
                for (var namespace : namespaces) for (var choice : choices) if (choice.getNamespace().equals(namespace)) return Set.of(choice);
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return Set.of();
        }
        return Set.of(choices.iterator().next());
    }

    private static int lensWeight() {
        try {
            return Class.forName("com.buuz135.industrial.config.machine.resourceproduction.OreLaserBaseConfig")
                    .getField("catalystModifier").getInt(null);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return 0;
        }
    }
}
