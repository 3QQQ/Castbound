package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import static dev.forgebound.material.AcquisitionProcessSources.Amount;
import static dev.forgebound.material.AcquisitionProcessSources.Job;

/** Environmental recipes use world blocks as prerequisites unless the machine replaces them. */
final class AcquisitionEnvironment {
    static final ResourceLocation ROCK = id("mekenthalpy:rock_generating");
    static final ResourceLocation TREE = id("mekenthalpy:tree_extracting");
    static final ResourceLocation HIVE = id("mekenthalpy:hive_harvesting");
    static final ResourceLocation WORLD_ITEM = id("excessive_utilities:world_interaction_item");
    static final ResourceLocation WORLD_FLUID = id("excessive_utilities:world_interaction_fluid");
    static final ResourceLocation ENTROPY = id("ae2:entropy");
    static final ResourceLocation UNIT = id("ae2:crafting_unit_transform");
    static final List<ResourceLocation> TYPES = List.of(ROCK, TREE, HIVE, WORLD_ITEM, WORLD_FLUID, ENTROPY, UNIT);
    private static final ResourceLocation AIR = id("minecraft:air");
    private static final ResourceLocation LAVA = id("minecraft:lava");

    private record Rock(Job job, ResourceLocation adjacent, ResourceLocation below, int priority) {}
    private record RockSite(ResourceLocation adjacent, ResourceLocation below) {}
    private record Tree(Job job, Set<ResourceLocation> logs, Set<ResourceLocation> leaves, Set<ResourceLocation> soil, int height, int leafCount) {}
    private record Node(Job job, Set<ResourceLocation> on, Set<ResourceLocation> behind, List<Set<ResourceLocation>> adjacent) {}
    private record NodeSite(ResourceLocation on, ResourceLocation behind, List<ResourceLocation> adjacent) {}
    private record EntropyTarget(ResourceLocation mode, ResourceLocation block, ResourceLocation fluid) {}

    private final Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes;
    private final Map<ResourceLocation, Set<ResourceLocation>> blockTags;
    private final Function<JsonElement, AcquisitionRecipes.Product> items;

    AcquisitionEnvironment(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Map<ResourceLocation, Set<ResourceLocation>> blockTags,
                           Function<JsonElement, AcquisitionRecipes.Product> items) {
        this.routes = routes;
        this.blockTags = blockTags;
        this.items = items;
    }

    void append(Map<ResourceLocation, List<Job>> jobs) {
        rocks(jobs.getOrDefault(ROCK, List.of()));
        trees(jobs.getOrDefault(TREE, List.of()));
        hives(jobs.getOrDefault(HIVE, List.of()));
        nodes(jobs.getOrDefault(WORLD_ITEM, List.of()), false);
        nodes(jobs.getOrDefault(WORLD_FLUID, List.of()), true);
        entropy(jobs.getOrDefault(ENTROPY, List.of()));
        upgrades(jobs.getOrDefault(UNIT, List.of()));
    }

    private void rocks(List<Job> jobs) {
        var recipes = new ArrayList<Rock>();
        for (var job : jobs) {
            var adjacent = location(job.recipe().get("adjacent"));
            if (adjacent == null || adjacent.equals(LAVA)) continue;
            recipes.add(new Rock(job, adjacent, location(job.recipe().get("below")), number(job.recipe(), "priority", 0)));
        }
        recipes.sort(Comparator.comparingInt(Rock::priority).thenComparing(rock -> rock.below() != null).reversed());
        var sites = new HashSet<RockSite>();
        for (var rock : recipes) {
            var site = new RockSite(rock.adjacent(), rock.below() == null ? AIR : rock.below());
            if (!sites.add(site)) continue;
            var winner = recipes.stream().filter(candidate -> candidate.adjacent().equals(site.adjacent())
                    && (candidate.below() == null || candidate.below().equals(site.below()))).findFirst().orElseThrow();
            var inputs = new ArrayList<AcquisitionRecipes.Input>();
            if (!environment(inputs, LAVA) || !environment(inputs, site.adjacent()) || !environment(inputs, site.below())) continue;
            emit(winner.job(), inputs, items.apply(winner.job().recipe().get("result")), 1,
                    "rock_generator/" + site.adjacent() + "/" + site.below());
        }
    }

    private void trees(List<Job> jobs) {
        var previous = new ArrayList<Tree>();
        for (var job : jobs.stream().sorted(Comparator.comparing(Job::id)).toList()) {
            var data = job.recipe();
            var logs = blockTags.getOrDefault(location(data.get("logs")), Set.of());
            var leaves = blockTags.getOrDefault(location(data.get("leaves")), Set.of());
            var soil = blockTags.getOrDefault(location(data.get("soil"), id("minecraft:dirt")), Set.of());
            var tree = new Tree(job, logs, leaves, soil, number(data, "minimum_height", 0), number(data, "minimum_leaves", 0));
            if (tree.height() <= 0 || tree.height() > number(data, "scan_height", 16) || tree.leafCount() <= 0) continue;
            boolean shadowed = previous.stream().anyMatch(earlier -> earlier.height() <= tree.height() && earlier.leafCount() <= tree.leafCount()
                    && earlier.logs().containsAll(logs) && earlier.leaves().containsAll(leaves) && earlier.soil().containsAll(soil));
            if (shadowed) continue;
            var trunks = allot(logs.stream().filter(block -> BuiltInRegistries.BLOCK.get(block).defaultBlockState().hasProperty(BlockStateProperties.AXIS)).toList());
            var canopy = allot(leaves.stream().filter(block -> BuiltInRegistries.BLOCK.get(block).defaultBlockState().hasProperty(BlockStateProperties.PERSISTENT)).toList());
            var ground = allot(soil);
            if (trunks.isEmpty() || canopy.isEmpty() || ground.isEmpty()) continue;
            previous.add(tree);
            var inputs = List.of(new AcquisitionRecipes.Input(trunks, tree.height(), true), new AcquisitionRecipes.Input(canopy, tree.leafCount(), true),
                    new AcquisitionRecipes.Input(ground, 1, true));
            emit(job, inputs, fluid(data.get("output")), 1, "tree_extractor/height_" + tree.height() + "/natural_leaves_" + tree.leafCount()
                    + "/ticks_" + number(data, "ticks", 0));
        }
    }

    private void hives(List<Job> jobs) {
        var used = new HashSet<ResourceLocation>();
        for (var job : jobs.stream().sorted(Comparator.comparing(Job::id)).toList()) {
            var type = location(job.recipe().get("hives"));
            var blocks = blockTags.getOrDefault(type, Set.of()).stream().sorted().filter(block ->
                    BuiltInRegistries.BLOCK.get(block).defaultBlockState().hasProperty(BlockStateProperties.LEVEL_HONEY) && used.add(block)).toList();
            var hives = allot(blocks);
            if (hives.isEmpty()) continue;
            var inputs = List.of(new AcquisitionRecipes.Input(hives, 1, true));
            emit(job, inputs, items.apply(job.recipe().get("result")), 1, "hive_harvest/honey_level_5");
            emit(job, inputs, fluid(job.recipe().get("fluid")), 1, "hive_harvest/honey_level_5");
        }
    }

    private void nodes(List<Job> jobs, boolean fluid) {
        var recipes = new ArrayList<Node>();
        for (var job : jobs) {
            var on = blocks(job.recipe().get("on"));
            var behind = blocks(job.recipe().get("behind"));
            var adjacent = new ArrayList<Set<ResourceLocation>>();
            if (job.recipe().get("adjacent") instanceof JsonArray list) for (var value : list) adjacent.add(blocks(value));
            if (on == null || behind == null || adjacent.stream().anyMatch(set -> set == null || set.isEmpty()) || adjacent.size() > 4) continue;
            recipes.add(new Node(job, on, behind, adjacent));
        }
        recipes.sort(Comparator.comparing((Node node) -> !node.on().isEmpty()).thenComparingInt(node -> node.adjacent().size())
                .thenComparing(node -> !node.behind().isEmpty()).reversed());
        var produced = new HashSet<NodeSite>();
        for (var template : recipes) {
            var adjacency = new ArrayList<List<ResourceLocation>>();
            chooseNeighbors(template.adjacent(), new ArrayList<>(), adjacency);
            var on = template.on().isEmpty() ? Set.of(AIR) : template.on();
            var behind = template.behind().isEmpty() ? Set.of(AIR) : template.behind();
            for (var at : on) for (var back : behind) for (var neighbors : adjacency) {
                var site = new NodeSite(at, back, neighbors);
                var winner = recipes.stream().filter(node -> matches(node, site)).findFirst().orElse(null);
                if (!template.equals(winner) || !produced.add(site)) continue;
                var inputs = new ArrayList<AcquisitionRecipes.Input>();
                if (!environment(inputs, at) || !environment(inputs, back)) continue;
                boolean complete = true;
                for (var block : neighbors) complete &= environment(inputs, block);
                if (!complete) continue;
                var raw = winner.job().recipe().get("output");
                emit(winner.job(), inputs, fluid ? fluid(raw) : items.apply(raw), 1, "world_interaction/" + at + "/" + back + "/" + neighbors);
            }
        }
    }

    private static boolean matches(Node node, NodeSite site) {
        if (!node.on().isEmpty() && !node.on().contains(site.on()) || !node.behind().isEmpty() && !node.behind().contains(site.behind())) return false;
        var remaining = new ArrayList<>(site.adjacent());
        for (var choices : node.adjacent()) {
            int index = 0;
            while (index < remaining.size() && !choices.contains(remaining.get(index))) index++;
            if (index == remaining.size()) return false;
            remaining.remove(index);
        }
        return true;
    }

    private static void chooseNeighbors(List<Set<ResourceLocation>> sets, List<ResourceLocation> prefix, List<List<ResourceLocation>> output) {
        if (output.size() >= 128) return;
        if (prefix.size() == sets.size()) {
            output.add(List.copyOf(prefix));
            return;
        }
        for (var block : sets.get(prefix.size())) {
            prefix.add(block);
            chooseNeighbors(sets, prefix, output);
            prefix.removeLast();
            if (output.size() >= 128) break;
        }
    }

    private void entropy(List<Job> jobs) {
        var tool = blockOrItem(id("ae2:entropy_manipulator"));
        if (tool == null) return;
        var seen = new HashSet<EntropyTarget>();
        for (var job : jobs) {
            if (!(job.recipe().get("input") instanceof JsonObject input) || !(job.recipe().get("output") instanceof JsonObject output)) continue;
            var block = stateId(input.get("block"));
            var liquid = stateId(input.get("fluid"));
            if (input.has("block") && block == null || input.has("fluid") && liquid == null || (block == null) == (liquid == null)) continue;
            var mode = location(job.recipe().get("mode"));
            if (mode == null || !seen.add(new EntropyTarget(mode, block, liquid))) continue;
            var inputs = new ArrayList<AcquisitionRecipes.Input>();
            if (block != null) {
                var consumed = blockItem(block);
                if (consumed == null) continue;
                inputs.add(new AcquisitionRecipes.Input(List.of(consumed), 1, false));
            } else {
                var feed = entropyFluid(liquid);
                if (feed == null) continue;
                inputs.add(feed);
            }
            inputs.add(new AcquisitionRecipes.Input(List.of(tool), 1, true));
            var result = new LinkedHashMap<AcquisitionResource, Amount>();
            var outBlock = stateId(output.get("block"));
            var outFluid = stateId(output.get("fluid"));
            if (output.has("block") && outBlock == null || output.has("fluid") && outFluid == null) continue;
            if (outBlock != null) add(result, blockItem(outBlock), 1);
            else if (outFluid != null && isSource(outFluid)) add(result, new AcquisitionResource(AcquisitionResource.Kind.FLUID, outFluid), 1000);
            if (output.get("drops") instanceof JsonArray drops) for (var drop : drops) {
                var product = items.apply(drop);
                if (product != null) add(result, product.resource(), product.count());
            }
            if (job.tier() > 0) AcquisitionProcessSources.emit(routes, job, inputs, result, job.tier(), 1, "entropy/" + mode.getPath());
        }
    }

    private void upgrades(List<Job> jobs) {
        var base = blockItem(id("ae2:crafting_unit"));
        if (base == null) return;
        var seen = new HashSet<ResourceLocation>();
        for (var job : jobs) {
            var component = location(job.recipe().get("upgrade_item"));
            var item = blockOrItem(component);
            var upgrade = blockItem(location(job.recipe().get("upgraded_block")));
            if (item == null || upgrade == null || !seen.add(component)) continue;
            emit(job, List.of(new AcquisitionRecipes.Input(List.of(base), 1, false), new AcquisitionRecipes.Input(List.of(item), 1, false)),
                    new AcquisitionRecipes.Product(upgrade, 1), 0, "crafting_unit_upgrade");
        }
    }

    private static AcquisitionRecipes.Input entropyFluid(ResourceLocation id) {
        if (isSource(id)) return new AcquisitionRecipes.Input(List.of(new AcquisitionResource(AcquisitionResource.Kind.FLUID, id)), 1000, false);
        var source = switch (id.toString()) {
            case "minecraft:flowing_water" -> id("minecraft:water");
            case "minecraft:flowing_lava" -> LAVA;
            default -> null;
        };
        return source == null ? null : new AcquisitionRecipes.Input(List.of(new AcquisitionResource(AcquisitionResource.Kind.FLUID, source)), 1000, true);
    }

    private boolean environment(List<AcquisitionRecipes.Input> inputs, ResourceLocation block) {
        if (block.equals(AIR)) return true;
        var item = blockItem(block);
        if (item != null) return inputs.add(new AcquisitionRecipes.Input(List.of(item), 1, true));
        if (!isSource(block)) return false;
        return inputs.add(new AcquisitionRecipes.Input(List.of(new AcquisitionResource(AcquisitionResource.Kind.FLUID, block)), 1000, true));
    }

    private void emit(Job job, List<AcquisitionRecipes.Input> inputs, AcquisitionRecipes.Product output, int operations, String conditions) {
        if (job.tier() > 0 && output != null) AcquisitionProcessSources.emit(routes, job, inputs,
                Map.of(output.resource(), new Amount(output.count(), output.count())), job.tier(), operations, conditions);
    }

    private Set<ResourceLocation> blocks(JsonElement value) {
        if (value == null) return Set.of();
        var name = location(value);
        if (name == null) return null;
        if (BuiltInRegistries.BLOCK.containsKey(name)) return Set.of(name);
        var tag = blockTags.get(name);
        return tag == null || tag.isEmpty() ? null : new TreeSet<>(tag);
    }

    private static List<AcquisitionResource> allot(Iterable<ResourceLocation> blocks) {
        var resources = new TreeSet<AcquisitionResource>();
        for (var block : blocks) {
            var item = blockItem(block);
            if (item != null) resources.add(item);
        }
        return List.copyOf(resources);
    }

    private static AcquisitionResource blockOrItem(ResourceLocation item) {
        return item != null && BuiltInRegistries.ITEM.containsKey(item) && !item.equals(AIR) ? AcquisitionResource.item(item) : null;
    }

    private static AcquisitionResource blockItem(ResourceLocation block) {
        if (block == null || !BuiltInRegistries.BLOCK.containsKey(block)) return null;
        var item = BuiltInRegistries.BLOCK.get(block).asItem();
        return item == Items.AIR ? null : AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(item));
    }

    private static AcquisitionRecipes.Product fluid(JsonElement value) {
        if (!(value instanceof JsonObject stack) || stack.has("components")) return null;
        var fluid = location(stack.has("id") ? stack.get("id") : stack.get("fluid"));
        int count = number(stack, "amount", 0);
        return count > 0 && fluid != null && BuiltInRegistries.FLUID.containsKey(fluid)
                ? new AcquisitionRecipes.Product(new AcquisitionResource(AcquisitionResource.Kind.FLUID, fluid), count) : null;
    }

    private static boolean isSource(ResourceLocation fluid) {
        if (!BuiltInRegistries.FLUID.containsKey(fluid)) return false;
        var substance = BuiltInRegistries.FLUID.get(fluid);
        return substance.isSource(substance.defaultFluidState());
    }

    private static void add(Map<AcquisitionResource, Amount> outputs, AcquisitionResource resource, int count) {
        if (resource != null) outputs.merge(resource, new Amount(count, count), Amount::add);
    }

    private static ResourceLocation stateId(JsonElement value) {
        // These presets cover recipes with bare world states. Properties require their own concrete operating conditions.
        return value instanceof JsonObject state && state.size() == 1 ? location(state.get("id")) : null;
    }

    private static int number(JsonObject data, String field, int fallback) {
        return data.get(field) instanceof JsonPrimitive value && value.isNumber() ? value.getAsInt() : fallback;
    }

    private static ResourceLocation location(JsonElement value, ResourceLocation fallback) {
        var resolved = location(value);
        return resolved == null ? fallback : resolved;
    }

    private static ResourceLocation location(JsonElement value) {
        if (!(value instanceof JsonPrimitive text) || !text.isString()) return null;
        var name = text.getAsString();
        return ResourceLocation.tryParse(name.startsWith("#") ? name.substring(1) : name);
    }

    private static ResourceLocation id(String value) { return ResourceLocation.parse(value); }
}
