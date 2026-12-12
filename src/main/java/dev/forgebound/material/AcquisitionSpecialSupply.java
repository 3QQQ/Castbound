package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.conditions.ICondition;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import static dev.forgebound.material.AcquisitionRecipes.location;
import static dev.forgebound.material.AcquisitionResource.item;

final class AcquisitionSpecialSupply {
    static final ResourceLocation SNOW = ResourceLocation.parse("excessive_utilities:snow_globe");
    static final ResourceLocation DOUGH = ResourceLocation.parse("farmersdelight:dough");
    static final AcquisitionResource STASIS = item(ResourceLocation.parse("industrialforegoing:stasis_chamber"));
    static final AcquisitionResource WITHER = new AcquisitionResource(AcquisitionResource.Kind.ITEM_STATE, ResourceLocation.parse("industrialforegoing:drill_subject/wither"));
    static final AcquisitionResource WARDEN = new AcquisitionResource(AcquisitionResource.Kind.ITEM_STATE, ResourceLocation.parse("industrialforegoing:drill_subject/warden"));
    static final AcquisitionResource CREEPER = new AcquisitionResource(AcquisitionResource.Kind.ITEM_STATE, ResourceLocation.withDefaultNamespace("creeper/primed"));
    private static final AcquisitionResource GLOBE = item(ResourceLocation.parse("excessive_utilities:magical_snow_globe"));
    private static final AcquisitionResource COMPLETED = new AcquisitionResource(AcquisitionResource.Kind.ITEM_STATE, GLOBE.id().withSuffix("/complete"));
    private static final AcquisitionResource WATER = new AcquisitionResource(AcquisitionResource.Kind.FLUID, ResourceLocation.withDefaultNamespace("water"));
    static final ResourceLocation WITHER_SKULL = ResourceLocation.withDefaultNamespace("wither_skeleton_skull");
    private static final List<AcquisitionResource> SUMMONING_BASE = List.of(item(ResourceLocation.withDefaultNamespace("soul_sand")),
            item(ResourceLocation.withDefaultNamespace("soul_soil")));

    private AcquisitionSpecialSupply() {}

    static void netherLavaDunks(Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes,AcquisitionDataMaps maps,
                                ResourceManager resources,HolderLookup.Provider registries,
                                Map<ResourceLocation,Set<ResourceLocation>> itemTags,Map<ResourceLocation,Set<ResourceLocation>> fluidTags) {
        var map = ResourceLocation.parse("excessive_utilities:nether_lava_dunk_conversion");
        var conversions = maps.encoded(BuiltInRegistries.ITEM,map,itemTags);
        if (conversions.isEmpty() || fluidTags.getOrDefault(net.minecraft.tags.FluidTags.LAVA.location(),Set.of()).isEmpty()
                || !AcquisitionLaserDrill.availableDimensions(resources,registries).contains(net.minecraft.world.level.Level.NETHER.location())) return;
        for (var entry : conversions.entrySet()) {
            if (!(entry.getValue() instanceof JsonObject result)) continue;
            var target = location(result.get("id"));
            var source = entry.getKey();
            if (target == null || target.equals(source) || !BuiltInRegistries.ITEM.containsKey(target)
                    || result.has("components") || target.equals(ResourceLocation.withDefaultNamespace("air"))) continue;
            // The native conversion copies the input stack count onto the output item.
            var route = map.withSuffix("/" + source.getNamespace() + "/" + source.getPath());
            add(routes,route,item(target),List.of(AcquisitionRecipes.Input.consume(item(source),1)),
                    1,1,0,2,1,"nether/dropped_item/lava");
        }
    }

    @SuppressWarnings("unchecked")
    static void sunCrystals(net.minecraft.server.MinecraftServer server,AcquisitionStock stock,java.util.Collection<net.minecraft.world.item.ItemStack> requested,
                            Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes) {
        var crystal=item("excessive_utilities:sun_crystal");
        var carrier=BuiltInRegistries.ITEM.getOptional(crystal.id()).orElse(null);
        if(carrier==null) return;
        var charge=(net.minecraft.core.component.DataComponentType<Integer>)BuiltInRegistries.DATA_COMPONENT_TYPE
                .get(ResourceLocation.parse("excessive_utilities:charge"));
        if(charge==null) return;
        var level=server.overworld();
        if(!level.dimensionType().hasSkyLight() || level.dimensionType().hasCeiling() || !level.isDay() &&
                (level.dimensionType().hasFixedTime() || !level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT))) return;
        try {
            int capacity=carrier.getClass().getField("MAX_CHARGE").getInt(null);
            var initial=carrier.getDefaultInstance();
            int start=initial.getOrDefault(charge,0);
            for(var sample:requested) {
                if(!sample.is(carrier)) continue;
                int target=sample.getOrDefault(charge,0);
                if(target<=start || target>capacity) continue;
                var filled=initial.copy();filled.set(charge,target);
                if(!net.minecraft.world.item.ItemStack.isSameItemSameComponents(filled,sample)) continue;
                var state=stock.record(filled,crystal.state("sun_charge/"+target));
                add(routes,crystal.id().withPrefix("sources/").withSuffix("/"+target),state.resource(),List.of(AcquisitionRecipes.Input.consume(crystal,1)),
                        1,1,0,1,0,"dropped_item/direct_sky/daylight_ticks_"+(target-start));
            }
        } catch(ReflectiveOperationException | LinkageError unavailable) {
            dev.forgebound.Forgebound.LOGGER.warn("Could not read the installed sun crystal capacity",unavailable);
        }
    }

    static void devices(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources, HolderLookup.Provider registries) {
        boolean ae = BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("ae2:condenser"));
        boolean wither = BuiltInRegistries.ITEM.containsKey(STASIS.id());
        boolean globe = BuiltInRegistries.ITEM.containsKey(GLOBE.id());
        if (!ae && !wither && !globe) return;
        var biomes = AcquisitionLaserDrill.availableBiomes(resources, registries);
        if (wither) summonWither(routes, resources, registries, biomes);
        if (ae) {
            condenser(routes);
            var creeper = ResourceLocation.withDefaultNamespace("creeper");
            if (SigilAcquisitionSites.canSpawn(registries, biomes, creeper)) {
                add(routes, CREEPER.id(), CREEPER, List.of(), 1, 1, 1, 2, 0, "creeper_explosion");
            }
            SigilAcquisitionSites.mobLoot(routes, resources, registries, biomes, "creeper", "gunpowder");
        }
        if (globe) {
            var overworld = AcquisitionLaserDrill.surfaceBiomes(resources, registries, ResourceLocation.withDefaultNamespace("overworld"));
            if (overworld.contains(ResourceLocation.withDefaultNamespace("plains")) || overworld.contains(ResourceLocation.withDefaultNamespace("forest"))) {
                SigilOfferingSupply.surface(routes, resources, ResourceLocation.withDefaultNamespace("grass_block"), "grass_surface_mining");
            }
            var end = AcquisitionLaserDrill.surfaceBiomes(resources, registries, ResourceLocation.withDefaultNamespace("end"));
            if (end.contains(ResourceLocation.withDefaultNamespace("end_highlands")) || end.contains(ResourceLocation.withDefaultNamespace("the_end"))) {
                SigilOfferingSupply.surface(routes, resources, ResourceLocation.withDefaultNamespace("end_stone"), "end_surface_mining");
            }
        }
    }

    static void summonWither(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                             HolderLookup.Provider registries, Set<ResourceLocation> biomes) {
        var grounds = new TreeSet<ResourceLocation>();
        SUMMONING_BASE.forEach(block -> grounds.add(block.id()));
        SigilOfferingSupply.append(routes, resources, registries, biomes, grounds);
        add(routes, WITHER.id(), WITHER, List.of(input(item(WITHER_SKULL), 3, false), new AcquisitionRecipes.Input(SUMMONING_BASE, 4, false)),
                1, 1, 1, 4, 0, "summon_wither");
    }

    static void dough(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionProcessSources.Job job,
                      Map<ResourceLocation, Set<ResourceLocation>> tags) {
        var waterBucket = ResourceLocation.withDefaultNamespace("water_bucket");
        var buckets = tags.getOrDefault(net.neoforged.neoforge.common.Tags.Items.BUCKETS_WATER.location(), Set.of());
        if (job.tier() == 0 || !buckets.contains(waterBucket)) return;
        var wheat = item(ResourceLocation.withDefaultNamespace("wheat"));
        var bucket = item(ResourceLocation.withDefaultNamespace("bucket"));
        var dough = item(ResourceLocation.parse("farmersdelight:wheat_dough"));
        var inputs = List.of(input(wheat, 1, false), input(bucket, 1, true), input(WATER, 1000, true));
        add(routes, job.id(), dough, inputs, 1, 1, 0, job.tier(), job.process(), "water_bucket_returned_full");
    }

    private static void condenser(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var machine = item(ResourceLocation.parse("ae2:condenser"));
        if (!BuiltInRegistries.ITEM.containsKey(machine.id())) return;
        try {
            var modes = Class.forName("appeng.api.config.CondenserOutput");
            var capacity = Class.forName("appeng.api.implementations.items.IStorageComponent");
            var bytes = capacity.getMethod("getBytes", ItemStack.class);
            for (var mode : Map.of("MATTER_BALLS", "matter_ball", "SINGULARITY", "singularity").entrySet()) {
                int units = modes.getField("requiredPower").getInt(modes.getField(mode.getKey()).get(null));
                if (units <= 0 || units > Integer.MAX_VALUE / 1000) continue;
                var cells = new ArrayList<AcquisitionResource>();
                for (int size : List.of(1, 4, 16, 64, 256)) {
                    var id = ResourceLocation.parse("ae2:cell_component_" + size + "k");
                    var component = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
                    if (capacity.isInstance(component) && (int) bytes.invoke(component, component.getDefaultInstance()) * 8L >= units) cells.add(item(id));
                }
                var output = item(ResourceLocation.parse("ae2:" + mode.getValue()));
                if (!cells.isEmpty() && BuiltInRegistries.ITEM.containsKey(output.id())) {
                    var ingredients = List.of(input(machine, 1, true), new AcquisitionRecipes.Input(List.copyOf(cells), 1, true), input(WATER, units * 1000, false));
                    add(routes, output.id().withPrefix("condenser/"), output, ingredients, 1, 1, 1, 3, 0, "matter_condenser/" + units + "_buckets");
                }
            }
        } catch (ReflectiveOperationException | LinkageError ignored) { }
    }

    static void snow(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> crafts,
                     ResourceManager resources, HolderLookup.Provider registries, ICondition.IContext context,
                     Function<JsonElement, List<AcquisitionResource>> choices, Function<JsonElement, AcquisitionRecipes.Product> product) {
        if (crafts.isEmpty()) return;
        int visits = requiredVisits(resources, registries, context);
        if (visits < 0) return;
        var source = List.of(input(GLOBE, 1, false));
        add(routes, COMPLETED.id(), COMPLETED, source, 1, 1, visits, 3, 0, "snow_globe_biome_visits/" + visits);
        for (var craft : crafts) {
            var data = craft.recipe();
            var result = product.apply(data.get("result"));
            if (craft.tier() == 0 || result == null || !(data.get("pattern") instanceof JsonObject pattern)) continue;
            var inputs = new ArrayList<AcquisitionRecipes.Input>();
            if (!AcquisitionRecipes.collectPattern(pattern.get("key"), pattern.get("pattern"), raw -> {
                var options = choices.apply(raw).stream().map(option -> option.equals(GLOBE) ? COMPLETED : option)
                        .filter(option -> !option.equals(result.resource())).sorted().toList();
                return !options.isEmpty() && inputs.add(new AcquisitionRecipes.Input(options, 1, false));
            }) || inputs.isEmpty()) continue;
            add(routes, craft.id(), result.resource(), AcquisitionRecipes.combineInputs(inputs), result.count(), result.count(), 0, craft.tier(), craft.process(), "snow_globe_completion_checked");
        }
    }

    @SuppressWarnings("unchecked")
    private static int requiredVisits(ResourceManager resources, HolderLookup.Provider registries, ICondition.IContext context) {
        var type = (DataComponentType<Object>) BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.parse("excessive_utilities:magical_snow_globe_progress"));
        if (type == null) return -1;
        var value = BuiltInRegistries.ITEM.get(GLOBE.id()).getDefaultInstance().get(type);
        if (value == null) return -1;
        try {
            var progress = (Map<TagKey<?>, Boolean>) value.getClass().getMethod("getBiomes").invoke(value);
            int target = (int) value.getClass().getMethod("getAmountRequired").invoke(value);
            var tags = progress.keySet().stream().sorted(java.util.Comparator.comparing(TagKey::location)).toList();
            if (tags.size() > 16 || target > tags.size()) return -1;
            int initial = 0;
            for (int bit = 0; bit < tags.size(); bit++) if (Boolean.TRUE.equals(progress.get(tags.get(bit)))) initial |= 1 << bit;
            var tagIndex = AcquisitionLaserDrill.biomeTags(registries, context);
            var visits = new TreeSet<Integer>();
            // Quarry-only dimensions are generated for the quarry itself and cannot unlock its globe.
            for (var biome : AcquisitionLaserDrill.availableBiomes(resources, registries, id ->
                    !id.getNamespace().equals("excessive_utilities") || !id.getPath().startsWith("quantum_quarry_"))) {
                int covered = 0;
                for (int bit = 0; bit < tags.size(); bit++) if (tagIndex.getOrDefault(biome, Set.of()).contains(tags.get(bit).location())) covered |= 1 << bit;
                if (covered != 0) visits.add(covered);
            }
            var distance = new int[1 << tags.size()];
            Arrays.fill(distance, -1);
            distance[initial] = 0;
            var todo = new ArrayDeque<Integer>();
            todo.add(initial);
            while (!todo.isEmpty()) {
                int current = todo.remove();
                if (Integer.bitCount(current) >= target) return distance[current];
                for (int covered : visits) {
                    int next = current | covered;
                    if (distance[next] != -1) continue;
                    distance[next] = distance[current] + 1;
                    todo.add(next);
                }
            }
        } catch (ReflectiveOperationException | LinkageError ignored) { }
        return -1;
    }

    static void add(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceLocation recipe, AcquisitionResource output,
                    List<AcquisitionRecipes.Input> inputs, int guaranteed, double expected, int operations, int tier, int process, String evidence) {
        if (!(expected > 0 && Double.isFinite(expected))) return;
        var route = new AcquisitionRecipes.Route(recipe, List.copyOf(inputs), process, guaranteed, true, Set.of(output), 0, tier, expected, operations, evidence);
        routes.computeIfAbsent(output, unused -> new ArrayList<>()).add(route);
    }

    private static AcquisitionRecipes.Input input(AcquisitionResource resource, int count, boolean retained) {
        return new AcquisitionRecipes.Input(List.of(resource), count, retained);
    }
}
