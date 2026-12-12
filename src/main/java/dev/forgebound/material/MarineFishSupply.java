package dev.forgebound.material;

import mariculture.domain.config.Settings;
import mariculture.domain.env.BiomeEnvironment;
import mariculture.domain.fish.*;
import mariculture.domain.fishery.Bait;
import mariculture.domain.fishing.FishingRules;
import mariculture.domain.plugin.Plugins;
import mariculture.domain.random.Rng;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.neoforge.common.conditions.ICondition;

import java.io.IOException;
import java.util.*;

import static dev.forgebound.material.AcquisitionMariculture.WATER;
import static dev.forgebound.material.AcquisitionMariculture.id;
import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;
import static dev.forgebound.material.AcquisitionSpecialSupply.add;

/** Stock, unupgraded nets and feeders. Each catch is one outcome of the entire eligible pool. */
final class MarineFishSupply {
    private static final AcquisitionResource NET = item("mariculture:fishing_net");
    private static final AcquisitionResource FEEDER = item("mariculture:fish_feeder");
    private static final AcquisitionResource FOOD = new AcquisitionResource(AcquisitionResource.Kind.FLUID, id("fish_food"));
    private record Site(String dimension, String biome, int y, boolean day, Salinity salinity, int temperature, String dimensionKind) {
        String evidence() { return dimension + "/" + biome + "/y" + y + "/" + (day ? "day" : "night") + "/" + salinity + "/temp_" + temperature; }
    }
    private record WaterClimate(String kind, int minY, int maxY, BiomeEnvironment.Entry climate) {}
    private record Chance(Species species, double caught, double alive) {}
    private record Catch(Site site, double chance) {}
    private record Parent(Species species, Genome genome, AcquisitionResource resource, int lifeCycles, int water, double foodUse) {}
    private MarineFishSupply() {}

    static Set<Integer> append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                               HolderLookup.Provider registries, ICondition.IContext context) {
        var counts = new TreeSet<Integer>();
        var itemTags = AcquisitionRecipes.preparedTags(BuiltInRegistries.ITEM, context);
        var species = species(resources, itemTags);
        var sites = sites(resources, registries, context);
        var best = new TreeMap<String, Catch>();
        var netSetup = List.of(Input.keep(NET, 1), Input.keep(WATER, 1000));
        double maxCod = 0;
        for (var site : sites) maxCod = Math.max(maxCod, catches(species, site, best));
        if (maxCod > 0) add(routes, id("net/raw_cod"), item("minecraft:cod"), netSetup, 0, maxCod, 1, 1, 0, "fishing_net/random_tick");
        addFeed(routes);
        var males = new ArrayList<Parent>();
        var females = new ArrayList<Parent>();
        for (var fish : species) {
            var caught = best.get(fish.id());
            if (caught == null) continue;
            var pure = Breeding.makePure(fish, Rng.of(new Random(0)));
            for (int sex = 0; sex < 2; sex++) {
                var genome = pure.withGene(Genes.GENDER, sex, sex);
                var key = ResourceLocation.parse(fish.id());
                var resource = new AcquisitionResource(AcquisitionResource.Kind.ITEM_STATE,
                        id("net/" + key.getNamespace() + "/" + key.getPath() + (sex == 0 ? "/male" : "/female")));
                add(routes, resource.id(), resource, netSetup, 0, caught.chance() / 2, 1, 1, 0, "net/" + caught.site().evidence());
                int life = genome.expressed(Genes.LIFESPAN, Boosters.NONE);
                int speed = Settings.FEEDER_SPEED.get();
                int longevity = fish.abilities().stream().filter(FishAbility.Longevity.class::isInstance).map(FishAbility.Longevity.class::cast)
                        .mapToInt(FishAbility.Longevity::percent).sum();
                int loss = (int)((long)speed * (100 - Math.min(100, longevity)) / 100);
                if (loss <= 0) continue;
                int saver = fish.abilities().stream().filter(FishAbility.FoodSaver.class::isInstance).map(FishAbility.FoodSaver.class::cast)
                        .mapToInt(FishAbility.FoodSaver::percent).sum();
                double food = Math.max(fish.requiresFood() ? 1 : 0, genome.expressed(Genes.FOOD_USAGE, Boosters.LEGACY_DEFAULTS))
                        * (100 - Math.min(100, saver)) / 100d;
                var parent = new Parent(fish, genome, resource, Math.ceilDiv(life, loss),
                        genome.expressed(Genes.WATER_REQUIRED, Boosters.LEGACY_DEFAULTS), food);
                (sex == 0 ? males : females).add(parent);
            }
        }
        for (var female : females) for (var male : males) {
            breed(routes, counts, male, female, sites, itemTags);
        }
        return counts;
    }

    private static List<Species> species(ResourceManager resources, Map<ResourceLocation, Set<ResourceLocation>> itemTags) {
        var files = FileToIdConverter.json("mariculture/fish_species");
        var definitions = new ArrayList<Species>();
        files.listMatchingResources(resources).forEach((file, resource) -> {
            try (var reader = resource.openAsReader()) {
                definitions.add(Species.parse(files.fileToId(file).toString(), String.join("\n", reader.lines().toList()), file.toString()));
            } catch (IOException | RuntimeException ignored) { }
        });
        var tags = new HashSet<String>();
        itemTags.forEach((tag, members) -> { if (!members.isEmpty()) tags.add(tag.toString()); });
        return FishRegistry.build(definitions, List.of(), tags).allSpecies().stream()
                .filter(fish -> !fish.catchChance().alwaysZero() && FishingRules.stats(fish.rod()).quality() <= FishingRules.NET.quality())
                .sorted(Comparator.comparing(Species::id)).toList();
    }

    private static List<Site> sites(ResourceManager resources, HolderLookup.Provider registries, ICondition.IContext context) {
        var result = new ArrayList<Site>();
        var tags = AcquisitionLaserDrill.biomeTags(registries, context);
        var seen = new HashSet<WaterClimate>();
        var dimensions = AcquisitionLaserDrill.dimensions(resources, registries);
        var ids = dimensions.keySet().stream().sorted(Comparator.comparing((ResourceLocation key) -> !key.equals(ResourceLocation.withDefaultNamespace("overworld"))).thenComparing(Comparator.naturalOrder())).toList();
        for (var dimension : ids) {
            var world = dimensions.get(dimension);
            if (world.ultraWarm() || dimension.getNamespace().equals("excessive_utilities") && dimension.getPath().startsWith("quantum_quarry_")
                    || dimension.equals(ResourceLocation.parse("ae2:spatial_storage"))) continue;
            var kind = dimension.equals(ResourceLocation.withDefaultNamespace("the_end")) ? "end" : "overworld_like";
            var climates = new LinkedHashMap<BiomeEnvironment.Entry, String>();
            for (var biome : world.biomes()) {
                var climate = BiomeEnvironment.of(biome.toString(), name -> tags.getOrDefault(biome, Set.of()).contains(ResourceLocation.tryParse(name)));
                climates.putIfAbsent(climate, biome.toString());
            }
            for (var climate : climates.entrySet()) {
                if (!seen.add(new WaterClimate(kind, world.minY(), world.maxY(), climate.getKey()))) continue;
                for (boolean day : List.of(true, false)) {
                    float sun = BiomeEnvironment.sunBrightness(day ? 0f : 0.5f, 0, 0);
                    for (int y = world.minY() + 1; y < world.maxY(); y++) {
                        int temp = BiomeEnvironment.temperature(climate.getKey().temperature(), sun, y, 0);
                        result.add(new Site(dimension.toString(), climate.getValue(), y, day, climate.getKey().salinity(), temp, kind));
                    }
                }
            }
        }
        return result;
    }

    private static double catches(List<Species> all, Site site, Map<String, Catch> best) {
        var pool = new ArrayList<Chance>();
        var context = new CatchChance.Context(site.y(), site.day(), site.dimensionKind());
        double miss = 1;
        for (var sp : all) {
            if (!FishingRules.dimensionMatches(sp.catchDimension(), site.dimensionKind()) || !FishingRules.placeMatches(sp, FishingRules.Where.WATER)) continue;
            boolean ownFluid = sp.catchFluid() != null;
            if (!ownFluid && !Environment.matches(site.salinity(), site.temperature(), sp, sp.salinityTolerance(), sp.temperatureTolerance())) continue;
            double p = perThousand(sp.catchChance().percent(context) * 10);
            if (p == 0) continue;
            boolean liveSite = ownFluid || site.salinity() == sp.salinityBase() && Math.abs(site.temperature() - sp.temperatureBase()) <= sp.temperatureTolerance();
            double alive = liveSite ? perThousand(sp.aliveChance().percent(context) * 10 * FishingRules.ALIVE_MODIFIER) : 0;
            pool.add(new Chance(sp, p, alive));
            miss *= 1 - p;
        }
        double net = 1d / Settings.NET_SPEED.get();
        double live = 0;
        for (int i = 0; i < pool.size(); i++) {
            var entry = pool.get(i);
            if (entry.alive() == 0) continue;
            double probability = net * entry.caught() * entry.alive() * passedEarlier(pool, i) * (1 - Math.pow(miss, 30)) / (1 - miss);
            live += probability;
            var previous = best.get(entry.species().id());
            if (previous == null || previous.chance() < probability) best.put(entry.species().id(), new Catch(site, probability));
        }
        return Math.max(0, net - live);
    }

    private static double perThousand(double threshold) { return Math.clamp(Math.ceil(threshold), 0, 1000) / 1000; }

    // The native loop shuffles species every pass. Average the miss probability for every possible prefix size.
    private static double passedEarlier(List<Chance> pool, int index) {
        var means = new double[pool.size()];
        means[0] = 1;
        int n = 0;
        for (int j = 0; j < pool.size(); j++) if (j != index) {
            n++;
            for (int k = n; k > 0; k--) means[k] = ((n - k) * means[k] + k * (1 - pool.get(j).caught()) * means[k - 1]) / n;
        }
        return Arrays.stream(means).sum() / means.length;
    }

    private static void addFeed(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var foods = new TreeSet<>(Bait.FISH_FOOD.keySet());
        foods.addAll(Plugins.fishFoodItems());
        for (var name : foods) {
            var food = item(name);
            int volume = Bait.fishFood(name);
            if (volume <= 0 || !BuiltInRegistries.ITEM.containsKey(food.id())) continue;
            add(routes, id("feeder_food/" + food.id().getNamespace() + "/" + food.id().getPath()), FOOD,
                    List.of(Input.consume(food, 1)), volume, volume, 0, 1, 0, "feed_value_mb");
        }
    }

    private static void breed(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Set<Integer> counts,
                              Parent male, Parent female, List<Site> sites, Map<ResourceLocation, Set<ResourceLocation>> tags) {
        var m = male.species();
        var f = female.species();
        if (!m.validFluids().contains("minecraft:water") || !f.validFluids().contains("minecraft:water")) return;
        var conditions = new ArrayList<>(m.breeding());
        if (!m.equals(f)) conditions.addAll(f.breeding());
        int water = Math.max(male.water(), female.water());
        for (var condition : conditions) if (condition instanceof BreedingCondition.Water need) water = Math.max(water, need.min());
        int capacity = (11 + m.areaOfEffect().getOrDefault("east", 0) + m.areaOfEffect().getOrDefault("west", 0))
                * (11 + m.areaOfEffect().getOrDefault("up", 0) + m.areaOfEffect().getOrDefault("down", 0))
                * (11 + m.areaOfEffect().getOrDefault("north", 0) + m.areaOfEffect().getOrDefault("south", 0)) - 1;
        if (water > capacity) return;
        var extraFood = new ArrayList<Input>();
        for (var condition : conditions) if (condition instanceof BreedingCondition.Food need) {
            String ingredient = need.itemOrTag();
            var options = ingredient.startsWith("#") ? tags.getOrDefault(ResourceLocation.parse(ingredient.substring(1)), Set.of()).stream().sorted().map(AcquisitionResource::item).toList()
                    : BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(ingredient)) ? List.of(item(ingredient)) : List.<AcquisitionResource>of();
            if (options.isEmpty()) return;
            extraFood.add(new Input(options, 1, false));
        }
        for (var site : sites) {
            if (!m.activeTime().allows(site.day()) || !f.activeTime().allows(site.day()) || !Environment.canLive(male.genome(), m, site.salinity(), site.temperature(), Boosters.LEGACY_DEFAULTS)
                    || !Environment.canLive(female.genome(), f, site.salinity(), site.temperature(), Boosters.LEGACY_DEFAULTS)) continue;
            // A feeding tray has one item slot. Only offer a breeding food that satisfies all food predicates simultaneously.
            List<AcquisitionResource> tray = extraFood.isEmpty() ? List.of() : extraFood.getFirst().resources().stream()
                    .filter(option -> extraFood.stream().allMatch(row -> row.resources().contains(option))).toList();
            if (!extraFood.isEmpty() && tray.isEmpty()) return;
            var witness = new TankSite(site, water);
            if (!BreedingCondition.all(conditions, witness)) continue;
            long ticks = (long) female.lifeCycles() * Settings.FEEDER_SPEED.get();
            long drains = ticks / 500;
            double food = drains * (male.foodUse() + female.foodUse()) / 2; // Mean over the two alternating feeding phases.
            if (food > Integer.MAX_VALUE || water > Integer.MAX_VALUE / 1000) return;
            var inputs = new ArrayList<>(List.of(Input.keep(FEEDER, 1), Input.keep(WATER, 1000 * water), Input.keep(FOOD, 1),
                    Input.consume(female.resource(), 1), new Input(List.of(male.resource()), Math.ceilDiv(female.lifeCycles(), male.lifeCycles()), false,
                    (double)female.lifeCycles() / male.lifeCycles())));
            if (food > 0) inputs.add(new Input(List.of(FOOD), (int)Math.ceil(food), false, food));
            if (!tray.isEmpty()) inputs.add(new Input(tray, extraFood.size(), false));
            var egg = Breeding.layEgg(male.genome(), female.genome(), Boosters.LEGACY_DEFAULTS);
            int eggs = egg.fertility();
            counts.add(eggs);
            var family = m.id().replace(':', '/') + "/" + f.id().replace(':', '/');
            add(routes, id("fish_feeder/" + family), AcquisitionMariculture.clutch(eggs), inputs, 1, 1, female.lifeCycles(), 2, 0,
                    "feeder/" + site.evidence() + "/water_blocks_" + water + "/active_ticks_" + ticks + "/eggs_left_" + eggs);
            return;
        }
    }

    private record TankSite(Site site, int water) implements BreedingCondition.Context {
        public int height() { return site.y(); }
        public int light() { return 15; }
        public Salinity salinity() { return site.salinity(); }
        public int temperature() { return site.temperature(); }
        public boolean raining() { return false; }
        public String tankFluid() { return "minecraft:water"; }
        public boolean hasFood(String name) { return true; } // Components for every food predicate are added to the route.
    }
}
