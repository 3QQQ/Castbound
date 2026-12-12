package dev.forgebound.material;

import com.google.gson.JsonElement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;

/** Accounts for the native furnace's separate power and damping inputs. */
final class AcquisitionProdigyTech {
    private static final ResourceLocation EXPLODING = id("exploding");
    private static final ResourceLocation EXPLOSIVE = id("explosives");
    private static final ResourceLocation DAMPENER = id("dampener");
    private static final ResourceLocation GRINDING = id("grinding");
    private static final ResourceLocation SOLDERING = id("soldering");
    private static final ResourceLocation RESHAPING = id("atomic_reshaping");
    private static final AcquisitionResource FURNACE = item(id("explosion_furnace"));
    private static final AcquisitionResource SOLDERER = item(id("solderer"));
    private static final AcquisitionResource RESHAPER = item(id("atomic_reshaper"));
    private static final AcquisitionResource GOLD = SOLDERER.state("gold_units");
    private static final AcquisitionResource PRIMORDIUM = item(id("primordium"));

    private record Charge(List<AcquisitionResource> items, double power, int slots) {}
    private record Heater(String block, String config, String fuel) {}
    private static final List<Heater> HEATERS = List.of(
            new Heater("solid_fuel_aeroheater", "SOLID_FUEL_AEROHEATER_OUTPUT", "minecraft:coal"),
            new Heater("energion_aeroheater", "ENERGION_AEROHEATER_OUTPUT", "prodigy_tech:energion_dust"));

    private AcquisitionProdigyTech() {}

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var reader = new AcquisitionNativeRecipes(server);
        var recipes = reader.read(Set.of(EXPLODING, EXPLOSIVE, DAMPENER, GRINDING, SOLDERING, RESHAPING));
        if (recipes.isEmpty()) return;
        explosions(reader, routes, recipes);
        try {
            Class<?> config = Class.forName("net.zsemper.prodigytech.configuration.ConfigConfiguration");
            machines(server, reader, routes, recipes, config);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            dev.forgebound.Forgebound.LOGGER.debug("Prodigy Tech heat and resource configuration is unavailable", unavailable);
        }
    }

    private static void explosions(AcquisitionNativeRecipes reader, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                   List<AcquisitionNativeRecipes.Entry> recipes) {
        if (!BuiltInRegistries.ITEM.containsKey(FURNACE.id())) return;
        var fuels = charges(reader, recipes, EXPLOSIVE, "explosive");
        var buffers = charges(reader, recipes, DAMPENER, "dampened");
        for (var recipe : recipes) {
            if (!recipe.serializer().equals(EXPLODING)) continue;
            var row = recipe.data();
            var product = reader.result(row.get("output"));
            var feed = reader.input(row.get("ingredient"), false);
            var catalyst = row.has("catalyst") ? reader.input(row.get("catalyst"), false) : null;
            double required = positive(row.get("explosion_power"));
            if (product == null || feed == null || row.has("catalyst") && catalyst == null || required <= 0) continue;
            for (int f = 0; f < fuels.size(); f++) {
                var fuel = fuels.get(f);
                for (int d = 0; d < buffers.size(); d++) {
                    var buffer = buffers.get(d);
                    for (int count = 1; count <= fuel.slots(); count++) {
                        double emitted = count * fuel.power();
                        if (emitted < required) continue;
                        int dampeners = (int) Math.ceil(emitted / buffer.power());
                        if (dampeners > buffer.slots() || 2 * emitted - dampeners * buffer.power() < required) continue;
                        var inputs = new ArrayList<>(List.of(feed, Input.keep(FURNACE, 1),
                                new Input(fuel.items(), count, false), new Input(buffer.items(), dampeners, false)));
                        if (catalyst != null) inputs.add(catalyst);
                        var path = recipe.id().withSuffix("/charge/" + f + "/" + d);
                        AcquisitionSpecialSupply.add(routes, path, product.resource(), inputs, product.count(), product.count(),
                                0, 2, 0, "explosion_furnace/full_yield/required_" + required + "/power_" + emitted
                                        + "/damping_" + dampeners * buffer.power());
                        break;
                    }
                }
            }
        }
    }

    private static void machines(MinecraftServer server, AcquisitionNativeRecipes reader, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                 List<AcquisitionNativeRecipes.Entry> recipes, Class<?> config) throws ReflectiveOperationException {
        var grinderHeat = heat(routes, config, "ROTARY_GRINDER_HEAT");
        var soldererHeat = heat(routes, config, "SOLDERER_HEAT");
        var reactorHeat = heat(routes, config, "PRIMORDIALIS_REACTOR_HEAT");
        var reshaperHeat = heat(routes, config, "ATOMIC_RESHAPER_HEAT");
        var primordiumStorage = RESHAPER.state("primordium_units");
        double unit = setting(config, "PRIMORDIUM_UNITS");
        double capacity = setting(config, "ATOMIC_RESHAPER_PRIMORDIUM");
        if (unit > 0 && unit <= capacity && unit <= 1_000_000) {
            AcquisitionSpecialSupply.add(routes, id("sources/primordium_units"), primordiumStorage, List.of(Input.consume(PRIMORDIUM, 1)),
                    (int) Math.floor(unit), unit, 0, 1, 0, "atom_reshaper_config/units_per_item");
        }
        var circuitGold = Map.of("c:tiny_dusts/gold", 1, "c:dusts/gold", 9);
        for (var source : circuitGold.entrySet()) {
            var feed = tagged(source.getKey());
            if (feed.isEmpty()) continue;
            AcquisitionSpecialSupply.add(routes, id("sources/circuit_gold/" + source.getValue()), GOLD,
                    List.of(new Input(feed, 1, false)), source.getValue(), source.getValue(), 0, 1, 0, "solderer_gold_reservoir");
        }
        for (var recipe : recipes) {
            var type = recipe.serializer();
            if (!Set.of(GRINDING, SOLDERING, RESHAPING).contains(type)) continue;
            var row = recipe.data();
            var product = reader.result(row.get("output"));
            var ingredient = reader.input(row.get("ingredient"), false);
            if (product == null || ingredient == null && (!type.equals(SOLDERING) || row.has("ingredient"))) continue;
            var inputs = new ArrayList<Input>();
            if (ingredient != null) inputs.add(ingredient);
            AcquisitionResource heat;
            if (type.equals(GRINDING)) {
                inputs.add(Input.keep(item(id("rotary_grinder")), 1));
                heat = grinderHeat;
            } else if (type.equals(SOLDERING)) {
                var pattern = reader.input(row.get("pattern"), true);
                var board = reader.input(row.get("circuit"), false);
                double gold = positive(row.get("gold"));
                if (pattern == null || board == null || gold > 1_000_000) continue;
                inputs.addAll(List.of(pattern, board, Input.keep(SOLDERER, 1)));
                if (gold > 0) inputs.add(new Input(List.of(GOLD), (int) Math.ceil(gold), false, gold));
                heat = soldererHeat;
            } else {
                double need = positive(row.get("primordium"));
                if (need > capacity || need > 1_000_000) continue;
                inputs.add(Input.keep(RESHAPER, 1));
                if (need > 0) inputs.add(new Input(List.of(primordiumStorage), (int) Math.ceil(need), false, need));
                heat = reshaperHeat;
            }
            inputs.add(Input.keep(heat, 1));
            AcquisitionSpecialSupply.add(routes, recipe.id(), product.resource(), inputs, product.count(), product.count(),
                    0, 3, 0, "native_hot_air/" + heat.id().getPath());
        }
        var reactorInput = tagged("prodigy_tech:primordialis_reactor_input");
        double target = setting(config, "PRIMORDIALIS_REACTOR_REQUIRED_INPUT");
        if (target > 0 && target <= 1_000_000) {
            for (int kinds = 1; kinds <= Math.min(9, reactorInput.size()); kinds++) {
                int cycles = (int) Math.ceil(target / (kinds * kinds));
                var ingredients = Input.distinctConsumables(reactorInput, kinds, cycles);
                var input = List.of(ingredients, Input.keep(item(id("primordialis_reactor")), 1), Input.keep(reactorHeat, 1));
                AcquisitionSpecialSupply.add(routes, id("sources/primordium/" + kinds), PRIMORDIUM, input, 1, 1, 0,
                        4, 0, "distinct_inputs_" + kinds + "/reactor_cycles_" + cycles);
            }
        }
        zorraLeaves(server, routes);
    }

    private static AcquisitionResource heat(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                            Class<?> config, String setting) throws ReflectiveOperationException {
        double minimum = setting(config, setting);
        var need = item(id("hot_air")).state("for/" + setting.toLowerCase(java.util.Locale.ROOT));
        for (var source : HEATERS) {
            double output = setting(config, source.config());
            if (!(output >= minimum) || !BuiltInRegistries.ITEM.containsKey(id(source.block()))
                    || !BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(source.fuel()))) continue;
            AcquisitionSpecialSupply.add(routes, need.id().withPrefix("sources/").withSuffix("/" + source.block()), need,
                    List.of(Input.keep(item(id(source.block())), 1), Input.consume(item(source.fuel()), 1)),
                    1, 1, 0, 2, 0, "aeroheater_installation_and_fuel/heat_" + output + "/requires_" + minimum);
        }
        return need;
    }

    private static double setting(Class<?> config, String key) throws ReflectiveOperationException {
        var field = config.getField(key).get(null);
        return ((Number) field.getClass().getMethod("get").invoke(field)).doubleValue();
    }

    private static List<AcquisitionResource> tagged(String key) {
        return BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, ResourceLocation.parse(key))).stream()
                .flatMap(tag -> tag.stream()).map(holder -> item(BuiltInRegistries.ITEM.getKey(holder.value()))).distinct().sorted().toList();
    }

    private static void zorraLeaves(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var level = server.overworld();
        if (!level.dimensionType().hasSkyLight() || !server.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)
                || server.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) <= 0) return;
        var leaves = BuiltInRegistries.BLOCK.getOptional(id("zorra_leaves")).orElse(null);
        if (leaves == null || !BuiltInRegistries.ITEM.containsKey(id("zorra_sapling"))) return;
        var leaf = item(id("zorra_leaves"));
        var table = GlobalLootModifiers.read(server.getResourceManager(), leaves.getLootTable().location(), "loot_table");
        var harvest = LootRolls.harvest(table, leaf.id(), Items.SHEARS.getDefaultInstance(), server.registryAccess(), leaves.defaultBlockState());
        if (harvest == null) return;
        int minimum = Integer.MAX_VALUE;
        int total = 0;
        for (int i = 1; i <= 3; i++) {
            var tree = level.getStructureManager().get(id("zorra_tree_" + i));
            if (tree.isEmpty()) return;
            var templates = tree.orElseThrow().filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), leaves);
            if (templates.isEmpty()) return;
            minimum = Math.min(minimum, templates.size());
            total += templates.size();
        }
        AcquisitionSpecialSupply.add(routes, id("sources/cultivated_zorra"), leaf,
                List.of(Input.consume(item(id("zorra_sapling")), 1), Input.keep(item("minecraft:dirt"), 1),
                        Input.keep(item("minecraft:shears"), 1)),
                minimum * harvest.minimum(), total / 3d * harvest.mean(), 1, 2, 0, "native_zorra_templates/three_growth_variants/sheared");
    }

    private static List<Charge> charges(AcquisitionNativeRecipes reader, List<AcquisitionNativeRecipes.Entry> recipes,
                                        ResourceLocation serializer, String output) {
        var claimed = new HashSet<AcquisitionResource>();
        var result = new ArrayList<Charge>();
        for (var recipe : recipes) {
            if (!recipe.serializer().equals(serializer)) continue;
            double power = positive(recipe.data().get(output));
            if (power <= 0) continue;
            var capacity = new TreeMap<Integer, List<AcquisitionResource>>();
            for (var resource : reader.items(recipe.data().get("ingredient"))) {
                if (!claimed.add(resource)) continue;
                var item = BuiltInRegistries.ITEM.get(resource.id()).getDefaultInstance();
                int max = Math.min(64, item.getMaxStackSize());
                if (max > 0) capacity.computeIfAbsent(max, unused -> new ArrayList<>()).add(resource);
            }
            capacity.forEach((slots, items) -> result.add(new Charge(List.copyOf(items), power, slots)));
        }
        return result;
    }

    private static double positive(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return 0;
        double number = value.getAsDouble();
        return Double.isFinite(number) && number > 0 ? number : 0;
    }

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("prodigy_tech", path); }
}
