package dev.forgebound.material;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static dev.forgebound.material.AcquisitionResource.Kind.CHEMICAL;
import static dev.forgebound.material.AcquisitionResource.Kind.FLUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class AcquisitionSearchTest {
    private static final AcquisitionResource WATER = resource(FLUID, "water");
    private static final AcquisitionResource LAVA = resource(FLUID, "lava");
    private static final AcquisitionResource FIRST = AcquisitionResource.item(ResourceLocation.withDefaultNamespace("debug_stick"));
    private static final AcquisitionResource SECOND = AcquisitionResource.item(ResourceLocation.withDefaultNamespace("knowledge_book"));
    private static final ResourceLocation FIRST_STOCK = id("first_stock");
    private static final ResourceLocation SECOND_STOCK = id("second_stock");

    @Test
    void findsTheSameSourcedRouteFromEitherSideOfAConversionLoop() {
        var gas = resource(CHEMICAL, "gas");
        var liquid = resource(FLUID, "liquid");
        var graph = new HashMap<AcquisitionResource, List<AcquisitionRecipes.Route>>();
        graph.put(gas, List.of(route(gas, "a_convert_to_gas", 2, 1, input(liquid, 1)),
                route(gas, "z_water_source", 2, 1_000, input(WATER, 1_000))));
        graph.put(liquid, List.of(route(liquid, "a_condense", 2, 1, input(gas, 1)),
                route(liquid, "z_lava_source", 4, 1_000, input(LAVA, 1_000))));

        outputs(graph, gas, liquid, 1_000);
        var fromGas = prices(graph);
        outputs(graph, liquid, gas, 1_000);
        var fromLiquid = prices(graph);

        assertEquals(2, fromGas.get(FIRST_STOCK).tier());
        assertEquals(2, fromGas.get(SECOND_STOCK).tier());
        assertEquals(2, fromLiquid.get(FIRST_STOCK).tier());
        assertEquals(2, fromLiquid.get(SECOND_STOCK).tier());
    }

    @Test
    void aLongerSearchCannotHideTheSameIngredientsShorterRoute() {
        var shared = resource(FLUID, "shared");
        var intermediate = resource(FLUID, "intermediate");
        var graph = new HashMap<AcquisitionResource, List<AcquisitionRecipes.Route>>();
        graph.put(intermediate, List.of(route(intermediate, "filter_water", 1, 1_000, input(WATER, 1_000))));
        graph.put(shared, List.of(route(shared, "refine_filtered_water", 2, 1_000, input(intermediate, 1_000)),
                route(shared, "costly_alternative", 4, 1_000, input(LAVA, 1_000))));
        var dependency = shared;
        for (int step = 0; step < 7; step++) {
            var node = resource(FLUID, "transfer_" + step);
            graph.put(node, List.of(route(node, "transfer_" + step, 1, 1_000, input(dependency, 1_000))));
            dependency = node;
        }
        outputs(graph, dependency, shared, 1_000);
        var result = prices(graph);

        assertEquals(4, result.get(FIRST_STOCK).tier());
        assertEquals(2, result.get(SECOND_STOCK).tier());
    }

    @Test
    void aLongIndependentChainDoesNotInheritThePreviousFluidPriceAtTheSameDepth() {
        var liquid = resource(FLUID, "direct_conversion");
        var graph = new HashMap<AcquisitionResource, List<AcquisitionRecipes.Route>>();
        graph.put(liquid, List.of(route(liquid, "supply_liquid", 1, 1_000, input(WATER, 1_000))));
        var dependency = WATER;
        for (int step = 0; step < 9; step++) {
            var node = resource(FLUID, "deep_conversion_" + step);
            graph.put(node, List.of(route(node, "convert_" + step, 1, 1_000, input(dependency, 1_000))));
            dependency = node;
        }
        graph.put(FIRST, List.of(route(FIRST, "beyond_depth_limit", 3, 1, input(dependency, 1_000))));
        var sources = Map.of(WATER, new AcquisitionBalance.Source(1, 1_000).price());
        var search = new AcquisitionBalance.Search(graph, sources, Map.of());

        assertEquals(1, search.price(liquid).tier());
        var deep = search.price(FIRST);
        assertEquals(id("beyond_depth_limit"), deep.route().id());
        assertEquals(3, deep.tier());
        assertEquals(1.0, deep.costPerProduct());

        graph.put(FIRST, List.of(route(FIRST, "no_supply", 3, 1, input(resource(FLUID, "unsupplied"), 1_000))));
        var unreachable = new AcquisitionBalance.Search(graph, sources, Map.of());
        assertEquals(1, unreachable.price(liquid).tier());
        assertNull(unreachable.price(FIRST));
    }

    @Test
    void aReusableInstallationCanBeMadeInASeparateBatch() {
        var graph = new HashMap<AcquisitionResource, List<AcquisitionRecipes.Route>>();
        var dependency = WATER;
        for (int step = 0; step < 8; step++) {
            var node = resource(FLUID, "installation_" + step);
            graph.put(node, List.of(route(node, "prepare_" + step, 2, 1_000, input(dependency, 1_000))));
            dependency = node;
        }
        var intermediate = resource(FLUID, "installed_production");
        graph.put(intermediate, List.of(new AcquisitionRecipes.Route(id("using_installation"),
                List.of(new AcquisitionRecipes.Input(List.of(dependency), 1, true), input(WATER, 1_000)),
                0, 1_000, true, Set.of(intermediate), 0, 2)));
        graph.put(FIRST, List.of(route(FIRST, "finish", 2, 1, input(intermediate, 1_000))));
        var search = new AcquisitionBalance.Search(graph, Map.of(WATER, new AcquisitionBalance.Source(1, 1_000).price()), Map.of());
        assertEquals(2, search.price(FIRST).tier());
    }

    @Test
    void severalTiersOfReusableWorkstationsRequireAnIndependentFirstStation() {
        var graph = new HashMap<AcquisitionResource, List<AcquisitionRecipes.Route>>();
        var base = AcquisitionResource.item(id("first_station"));
        var prior = base;
        for (int step = 0; step < 24; step++) {
            var next = AcquisitionResource.item(id("station_" + step));
            graph.put(next, List.of(new AcquisitionRecipes.Route(id("build_" + step), List.of(input(WATER, 1000),
                    new AcquisitionRecipes.Input(List.of(prior), 1, true)), 0, 1, true, Set.of(next), 0, 2)));
            prior = next;
        }
        graph.put(FIRST, List.of(route(FIRST, "final_part", 2, 1, input(prior, 1))));
        graph.put(base, List.of(route(base, "reclaim", 2, 1, input(FIRST, 1))));
        var water = Map.of(WATER, new AcquisitionBalance.Source(1, 1000).price());
        assertNull(new AcquisitionBalance.Search(graph, water, Map.of()).price(FIRST));
        graph.put(base, List.of(route(base, "first_setup", 2, 1, input(WATER, 1000)), graph.get(base).getFirst()));
        assertEquals(2, new AcquisitionBalance.Search(graph, water, Map.of()).price(FIRST).tier());
    }

    @Test
    void cannotUseTheOutputAsItsOwnFeedstockEvenWhenTheLoopWouldIncreaseYield() {
        var gas = resource(CHEMICAL, "gas");
        var liquid = resource(FLUID, "liquid");
        var returnToGas = route(gas, "a_return_to_gas", 2, 2, input(liquid, 1));
        var graph = new HashMap<AcquisitionResource, List<AcquisitionRecipes.Route>>();
        graph.put(gas, List.of(returnToGas, route(gas, "z_independent_gas", 2, 10, input(WATER, 1_000))));
        graph.put(liquid, List.of(route(liquid, "condense_double", 2, 2, input(gas, 1))));
        outputs(graph, gas, liquid, 40);
        var withSource = prices(graph);

        assertEquals(2, withSource.get(FIRST_STOCK).tier());
        assertEquals(4.0, withSource.get(FIRST_STOCK).costPerProduct());
        assertEquals(2, withSource.get(SECOND_STOCK).tier());
        assertEquals(2.0, withSource.get(SECOND_STOCK).costPerProduct());

        graph.put(gas, List.of(returnToGas));
        var withoutSource = prices(graph);
        assertFalse(withoutSource.containsKey(FIRST_STOCK));
        assertFalse(withoutSource.containsKey(SECOND_STOCK));
    }

    @Test
    void reversiblePackingKeepsItsIndependentIngredientAlternatives() {
        var flint = AcquisitionResource.item(ResourceLocation.withDefaultNamespace("flint"));
        var unpack = route(FIRST, "unpack_twice", 1, 2, input(SECOND, 1));
        var pack = route(SECOND, "pack_two", 1, 1, input(FIRST, 2));
        var nativeSources = Map.of(flint, new AcquisitionBalance.Price(1, null, 1));
        var onlyPacking = new AcquisitionBalance.Search(Map.of(FIRST, List.of(unpack), SECOND, List.of(pack)), nativeSources, Map.of());

        assertNull(onlyPacking.price(FIRST));
        assertNull(onlyPacking.price(SECOND));

        var craftFromFlint = route(SECOND, "pack_two", 1, 1, new AcquisitionRecipes.Input(List.of(FIRST, flint), 2, false));
        var withAlternative = new AcquisitionBalance.Search(
                Map.of(FIRST, List.of(unpack), SECOND, List.of(craftFromFlint)), nativeSources, Map.of());

        assertEquals(id("pack_two"), withAlternative.price(SECOND).route().id());
        assertEquals(1, withAlternative.price(FIRST).tier());
    }

    @Test
    void unpackingTransfersAnIndependentBlockSupplyToTheIngot() {
        var flint = AcquisitionResource.item(ResourceLocation.withDefaultNamespace("flint"));
        var unpack = route(FIRST, "unpack_block", 1, 9, input(SECOND, 1));
        var pack = route(SECOND, "pack_block", 1, 1, input(FIRST, 9));
        var fusion = route(SECOND, "fuse_block", 4, 1, input(flint, 1));
        var nativeSources = Map.of(flint, new AcquisitionBalance.Price(1, null, 1));
        var fallback = Map.of(FIRST, 2, SECOND, 2);
        var packingOnly = new AcquisitionBalance.Search(Map.of(FIRST, List.of(unpack), SECOND, List.of(pack)), nativeSources, fallback);

        assertNull(packingOnly.price(FIRST).route());
        assertNull(packingOnly.price(SECOND).route());

        var withFusion = new AcquisitionBalance.Search(
                Map.of(FIRST, List.of(unpack), SECOND, List.of(pack, fusion)), nativeSources, fallback);

        assertEquals(id("fuse_block"), withFusion.price(SECOND).route().id());
        assertEquals(id("unpack_block"), withFusion.price(FIRST).route().id());
        assertEquals(4, withFusion.price(FIRST).tier());
        assertEquals(4, withFusion.price(SECOND).tier());
    }

    @Test
    void expectedYieldDeterminesBatchCostAndBreaksEqualTierTies() {
        var flint = AcquisitionResource.item(ResourceLocation.withDefaultNamespace("flint"));
        var source = Map.of(flint, new AcquisitionBalance.Price(1, null, 1));
        var rare = new AcquisitionRecipes.Route(id("a_rare"), List.of(input(flint, 1)), 0, 0, true, Set.of(FIRST), 0, 2, 0.125, 0, "");
        var better = new AcquisitionRecipes.Route(id("b_better"), List.of(input(flint, 1)), 0, 0, true, Set.of(FIRST), 0, 2, 0.2, 0, "");
        var drill = new AcquisitionRecipes.Route(id("c_drill"), List.of(), 0, 0, true, Set.of(SECOND), 0, 4, 0.5, 1, "");
        var search = new AcquisitionBalance.Search(Map.of(FIRST, List.of(rare, better), SECOND, List.of(drill)), source, Map.of());

        assertEquals(2, search.price(FIRST).tier());
        assertEquals(id("b_better"), search.price(FIRST).route().id());
        assertEquals(5.0, search.price(FIRST).costPerProduct());
        assertEquals(4, search.price(SECOND).tier());
        assertEquals(2.0, search.price(SECOND).costPerProduct());
    }

    @Test
    void repairChargesTheSubstrateOnlyOnSuccess() {
        var substrate = AcquisitionResource.item(ResourceLocation.withDefaultNamespace("flint"));
        var fuel = AcquisitionResource.item(ResourceLocation.withDefaultNamespace("charcoal"));
        var source = Map.of(substrate, new AcquisitionBalance.Price(1, null, 1), fuel, new AcquisitionBalance.Price(1, null, 1));
        var successOnly = new AcquisitionRecipes.Input(List.of(substrate), 1, false, 0.5);
        var repair = new AcquisitionRecipes.Route(id("repair"), List.of(successOnly, input(fuel, 1)), 0, 0, true,
                Set.of(FIRST), 0, 2, 0.5, 0, "");
        var price = new AcquisitionBalance.Search(Map.of(FIRST, List.of(repair)), source, Map.of()).price(FIRST);

        assertEquals(2, price.tier());
        assertEquals(3.0, price.costPerProduct());
    }

    @Test
    void commonFeedstockThatCostsMoreDoesNotRequireNewProgression() {
        var basic = AcquisitionResource.item(id("basic"));
        var prepared = AcquisitionResource.item(id("prepared"));
        var source = Map.of(basic, new AcquisitionBalance.Price(1, null, 1));
        var graph = Map.of(prepared, List.of(route(prepared, "prepare_two", 1, 2, input(basic, 8))),
                FIRST, List.of(route(FIRST, "use_prepared", 1, 1, input(prepared, 3))),
                SECOND, List.of(route(SECOND, "device_gate", 3, 1, input(prepared, 3))));
        var search = new AcquisitionBalance.Search(graph, source, Map.of());

        assertEquals(1, search.price(FIRST).tier());
        assertEquals(12.0, search.price(FIRST).costPerProduct());
        assertEquals(3, search.price(SECOND).tier());
        assertEquals(12.0, search.price(SECOND).costPerProduct());
    }

    @Test
    void theLowerExpectedCostWinsWithinTheSameReachableTier() {
        var material = AcquisitionResource.item(id("material"));
        var source = Map.of(material, new AcquisitionBalance.Price(1, null, 1));
        var graph = Map.of(FIRST, List.of(route(FIRST, "a_direct", 1, 1, input(material, 8)),
                route(FIRST, "z_larger_batch", 1, 3, input(material, 6))));
        var quote = new AcquisitionBalance.Search(graph, source, Map.of()).price(FIRST);

        assertEquals(1, quote.tier());
        assertEquals(id("z_larger_batch"), quote.route().id());
        assertEquals(2.0, quote.costPerProduct());
    }

    @Test
    void packingWithAnInterchangeableIngotCannotEstablishItsOwnSource() {
        var equivalent = AcquisitionResource.item(id("equivalent_ingot"));
        var raw = AcquisitionResource.item(id("raw_ore"));
        var pack = route(SECOND, "pack_block", 1, 1, new AcquisitionRecipes.Input(List.of(FIRST, equivalent), 9, false));
        var unpack = route(FIRST, "unpack_block", 1, 9, input(SECOND, 1));
        var stocks = Map.of(FIRST, FIRST_STOCK, equivalent, FIRST_STOCK);
        var fallback = Map.of(FIRST, 2, equivalent, 2, SECOND, 2);
        var root = Map.of(raw, new AcquisitionBalance.Price(3, null, 1));
        var cycle = new AcquisitionBalance.Search(Map.of(FIRST, List.of(unpack), SECOND, List.of(pack)), root, fallback, stocks);

        assertNull(cycle.price(FIRST).route());
        assertNull(cycle.price(SECOND).route());

        var cast = route(SECOND, "cast_block_from_ore", 3, 1, input(raw, 18));
        var independent = new AcquisitionBalance.Search(
                Map.of(FIRST, List.of(unpack), SECOND, List.of(pack, cast)), root, fallback, stocks);
        var quote = independent.price(FIRST);
        assertEquals(3, quote.tier());
        assertEquals(id("unpack_block"), quote.route().id());
        assertEquals(2.0, quote.costPerProduct());
    }

    @Test
    void distinctConsumablesUseTheExpectedAmountsAtEachTier() {
        var cheap = AcquisitionResource.item(id("cheap"));
        var moderate = AcquisitionResource.item(id("moderate"));
        var expensive = AcquisitionResource.item(id("expensive"));
        var extra = AcquisitionResource.item(id("later"));
        var sources = Map.of(cheap, new AcquisitionBalance.Price(1, null, 1),
                moderate, new AcquisitionBalance.Price(1, null, 2), expensive, new AcquisitionBalance.Price(1, null, 9),
                extra, new AcquisitionBalance.Price(2, null, 0.5));
        var inputs = AcquisitionRecipes.Input.distinctConsumables(List.of(cheap, moderate, expensive, extra), 2, 4);
        var search = new AcquisitionBalance.Search(Map.of(
                FIRST, List.of(route(FIRST, "combine_early", 1, 1, inputs)),
                SECOND, List.of(route(SECOND, "combine_later", 2, 1, inputs))), sources, Map.of());

        assertEquals(12.0, search.price(FIRST).costPerProduct());
        assertEquals(6.0, search.price(SECOND).costPerProduct());
    }

    @Test
    void aHigherAcquisitionTierDoesNotRaiseTheCalibratedEquipmentBand() {
        var curve = AcquisitionBalance.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"positions":[0.08,0.26,0.5,0.74,0.92],"stat_responses":{},
                 "material_defaults":{"forgebound_test:first_stock":1},"ingredient_tiers":{}}
                """)).getOrThrow();
        var gated = new AcquisitionBalance.Cost(4, "actual_device_requirement");

        assertEquals(1, curve.powerTier(FIRST_STOCK, gated, false));
        assertEquals(4, curve.powerTier(FIRST_STOCK, gated, true));
        assertEquals(4, curve.powerTier(SECOND_STOCK, gated, false));
    }

    @Test
    void anAutomaticQuoteCrossingTheOriginalGradeKeepsTheSameCappedBlend() {
        var curve = AcquisitionBalance.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"positions":[0.08,0.26,0.5,0.74,0.92],"stat_responses":{},"ingredient_tiers":{},
                 "material_defaults":{"forgebound_test:first_stock":4},
                 "material_progression":{"forgebound_test:first_stock":{"tier":3}},
                 "power_bands":[{"models":["forgebound_test:head"],"stats":{
                     "mining_speed":{"tiers":[[1,1],[2,2],[3,3],[4,4],[5,5]],"repricing_weight":0.25}}}]}
                """)).getOrThrow();
        var bands = Map.of(id("head"), curve.powerBands().getFirst().stats());
        for (int tier : List.of(3, 4, 5)) {
            var prices = new AcquisitionBalance.Resolved(curve, 1, 1,
                    Map.of(FIRST_STOCK, new AcquisitionBalance.Cost(tier, "automatic")),
                    bands, Map.of(), Set.of(), Set.of(), Optional.empty());
            var price = prices.forStat(FIRST_STOCK, id("head"), "mining_speed");
            assertEquals(3, price.powerTier());
            assertEquals(4, price.priceReference().orElseThrow().tier());
            assertEquals(3.75, price.apply(2, 0, 10), 1e-9);
        }
    }

    private static Map<ResourceLocation, AcquisitionBalance.Price> prices(
            Map<AcquisitionResource, List<AcquisitionRecipes.Route>> graph) {
        var search = new AcquisitionBalance.Search(graph, Map.of(WATER, new AcquisitionBalance.Source(1, 1_000).price(),
                LAVA, new AcquisitionBalance.Source(2, 1_000).price()), Map.of());
        var results = new HashMap<ResourceLocation, AcquisitionBalance.Price>();
        var first = search.price(FIRST);
        var second = search.price(SECOND);
        if (first != null) results.put(FIRST_STOCK, first);
        if (second != null) results.put(SECOND_STOCK, second);
        return results;
    }

    private static void outputs(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> graph,
                                AcquisitionResource first, AcquisitionResource second, int count) {
        graph.put(FIRST, List.of(route(FIRST, "finish_first", 2, 1, input(first, count))));
        graph.put(SECOND, List.of(route(SECOND, "finish_second", 2, 1, input(second, count))));
    }

    private static AcquisitionRecipes.Route route(AcquisitionResource output, String name, int tier, int count,
                                                    AcquisitionRecipes.Input input) {
        return new AcquisitionRecipes.Route(id(name), List.of(input), 0, count, true, Set.of(output), 0, tier);
    }

    private static AcquisitionRecipes.Input input(AcquisitionResource resource, int count) {
        return new AcquisitionRecipes.Input(List.of(resource), count, false);
    }

    private static AcquisitionResource resource(AcquisitionResource.Kind kind, String name) {
        return new AcquisitionResource(kind, id(name));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("forgebound_test", path);
    }
}
