package dev.forgebound.material;

import mariculture.domain.config.Settings;
import mariculture.domain.env.BiomeEnvironment;
import mariculture.domain.fish.LiveFish;
import mariculture.domain.machine.Inventory;
import mariculture.domain.machine.MachineWorld;
import mariculture.domain.machine.Stack;
import mariculture.domain.metal.*;
import mariculture.domain.random.Rng;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.neoforge.common.conditions.ICondition;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.Predicate;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;
import static dev.forgebound.material.AcquisitionSpecialSupply.add;

/** The vats, crucible feed and caster used to produce jewelry bindings, workshop bricks and the pearl filter. */
final class MarineWorkshopSupply {
    private static final Set<String> VAT_ITEMS = Set.of("mariculture:burnt_brick", "mariculture:golden_silk", "mariculture:polished_stick");
    private static final Set<String> CRUCIBLE_FLUIDS = Set.of("mariculture:quicklime", "mariculture:molten_gold", "mariculture:fish_oil", "mariculture:molten_rutile");
    private static final String MG = "mariculture:molten_magnesium";
    private MarineWorkshopSupply() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources, HolderLookup.Provider registries,
                       ICondition.IContext context) {
        var tags = AcquisitionRecipes.preparedTags(BuiltInRegistries.ITEM, context);
        for (var recipe : VatRecipes.all()) {
            boolean liquid = recipe.outFluid() != null && Set.of(MG, "mariculture:molten_titanium").contains(recipe.outFluid().fluid());
            if (!liquid && (recipe.outItem() == null || !VAT_ITEMS.contains(recipe.outItem().item()) || !recipe.outItem().data().isEmpty())) continue;
            if (recipe.fluid1().amount() > Vat.CAPACITY || recipe.fluid2() != null && recipe.fluid2().amount() > Vat.CAPACITY) continue;
            if (recipe.fluid1().fluid().startsWith("*:") || recipe.fluid2() != null && recipe.fluid2().fluid().startsWith("*:")) continue;
            var inputs = new ArrayList<>(List.of(Input.keep(item("mariculture:vat"), 1), Input.consume(fluid(recipe.fluid1().fluid()), recipe.fluid1().amount())));
            if (recipe.fluid2() != null) inputs.add(Input.consume(fluid(recipe.fluid2().fluid()), recipe.fluid2().amount()));
            var source = recipe.item();
            var candidates = source == null ? List.of("minecraft:air") : source.startsWith("#")
                    ? tags.getOrDefault(ResourceLocation.parse(source.substring(1)), Set.of()).stream().map(Object::toString).sorted().toList() : List.of(source);
            var usable = new ArrayList<AcquisitionResource>();
            boolean matched = false;
            for (var candidate : candidates) {
                var id = ResourceLocation.parse(candidate);
                if (!BuiltInRegistries.ITEM.containsKey(id)) continue;
                var second = recipe.fluid2();
                var chosen = VatRecipes.find(recipe.fluid1().fluid(), recipe.fluid1().amount(), second == null ? null : second.fluid(),
                        second == null ? 0 : second.amount(), source == null ? Stack.EMPTY : Stack.of(candidate, recipe.itemCount()),
                        tag -> tags.getOrDefault(ResourceLocation.parse(tag), Set.of()).contains(id));
                if (!recipe.equals(chosen)) continue;
                matched = true;
                if (source != null) usable.add(item(id));
            }
            if (!matched) continue;
            if (source != null) inputs.add(new Input(usable.stream().sorted().toList(), recipe.itemCount(), false));
            var out = liquid ? fluid(recipe.outFluid().fluid()) : item(recipe.outItem().item());
            int yield = liquid ? recipe.outFluid().amount() : recipe.outItem().count();
            add(routes, AcquisitionMariculture.id("vat/" + recipe.id().replace(':','/')), out, inputs, yield, yield, 1, 2, 0, "vat/" + recipe.time() + "_steps");
        }
        for (var metal : List.of("magnesium","rutile","titanium")) for (var kind : Casting.Kind.values()) {
            String liquid = "mariculture:molten_" + metal;
            String form = kind.name().toLowerCase(Locale.ROOT);
            var caster = item("mariculture:" + form + "_caster");
            if (!BuiltInRegistries.ITEM.containsKey(caster.id()) || !BuiltInRegistries.FLUID.containsKey(fluid(liquid).id())) continue;
            var cast = Casting.result(kind, liquid, 20000, tag -> tags.getOrDefault(ResourceLocation.parse(tag), Set.of())
                    .stream().findFirst().map(Object::toString).orElse(null));
            if (cast != null && BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(cast.item()))) {
                add(routes, AcquisitionMariculture.id("casting/" + metal + "_" + form), item(cast.item()),
                        List.of(Input.keep(caster,1), Input.consume(fluid(liquid),cast.amount())), 1, 1, 1, 2, 0, "native_" + form + "_cast");
            }
        }

        var biomes = AcquisitionLaserDrill.availableBiomes(resources, registries, key -> key.equals(ResourceLocation.withDefaultNamespace("overworld")));
        var climateTags = AcquisitionLaserDrill.biomeTags(registries, context);
        if (biomes.isEmpty()) return;
        var biome = biomes.iterator().next();
        int ambient = BiomeEnvironment.of(biome.toString(), tag -> climateTags.getOrDefault(biome, Set.of()).contains(ResourceLocation.tryParse(tag))).temperature();
        var stocks = new TreeSet<String>(List.of("minecraft:gold_ingot", "minecraft:cod", "mariculture:limestone", "mariculture:smooth_limestone", "mariculture:chalk"));
        tags.getOrDefault(ResourceLocation.parse("c:ores/rutile"),Set.of()).forEach(id -> stocks.add(id.toString()));
        tags.getOrDefault(ResourceLocation.parse("c:raw_materials/rutile"),Set.of()).forEach(id -> stocks.add(id.toString()));
        for (var recipe : Melting.table()) if (recipe.fluid() != null && CRUCIBLE_FLUIDS.contains(recipe.fluid()) && recipe.input().equals("#mariculture:limestone")) {
            tags.getOrDefault(ResourceLocation.parse(recipe.input().substring(1)), Set.of()).stream().map(Object::toString).forEach(stocks::add);
        }
        for (var stock : stocks) {
            var id = ResourceLocation.parse(stock);
            if (!BuiltInRegistries.ITEM.containsKey(id)) continue;
            Predicate<String> hasTag = tag -> tags.getOrDefault(ResourceLocation.parse(tag), Set.of()).contains(id);
            var candidate = Melting.find(stock, 2000, hasTag, LiveFish.registry());
            if (candidate == null || candidate.fluid() == null || !CRUCIBLE_FLUIDS.contains(candidate.fluid()) || !candidate.randomFluids().isEmpty()) continue;
            crucible(routes, stock, candidate, ambient, tags);
        }
    }

    private static AcquisitionResource fluid(String id) { return new AcquisitionResource(AcquisitionResource.Kind.FLUID, ResourceLocation.parse(id)); }

    static void oceanChest(net.minecraft.server.MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var tableId = ResourceLocation.parse("mariculture:chests/ocean_chest");
        var table = GlobalLootModifiers.read(server.getResourceManager(), tableId, "loot_table");
        var settings = mariculture.domain.worldgen.OceanDecor.Settings.LEGACY;
        if (!settings.forests() || table == null || !(table.get("pools") instanceof com.google.gson.JsonArray pools)) return;
        var items = new TreeSet<ResourceLocation>();
        for (var raw : pools) if (raw instanceof com.google.gson.JsonObject pool && pool.get("entries") instanceof com.google.gson.JsonArray entries)
            for (var value : entries) if (value instanceof com.google.gson.JsonObject entry) {
                var id = AcquisitionRecipes.location(entry.get("name"));
                if (id != null && BuiltInRegistries.ITEM.containsKey(id)) items.add(id);
            }
        for (var id : items) {
            var yield = LootRolls.harvest(table, id, net.minecraft.world.item.ItemStack.EMPTY, server.registryAccess());
            if (yield == null) continue;
            int oneIn = Math.max(1, settings.chestOneIn());
            add(routes, tableId, item(id), List.of(), oneIn == 1 ? yield.minimum() : 0, yield.mean() / oneIn, 1, 2, 0,
                    "saline_kelp_forest/sand/two_water_blocks/eligible_site/chest_1_in_" + oneIn + "/per_chest_" + yield.mean());
        }
    }

    private static void crucible(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, String stock, Melting.Recipe recipe, int ambient,
                                 Map<ResourceLocation, Set<ResourceLocation>> tags) {
        var coal = item("minecraft:coal");
        var fuel = CrucibleFuels.item(coal.id().toString(), tag -> tags.getOrDefault(ResourceLocation.parse(tag),Set.of()).contains(coal.id()));
        if (fuel == null || fuel.explosive() || fuel.maxTemp() < recipe.temp()) return;
        var machine = new Crucible();
        var inventory = new BatchInventory(machine.slotCount());
        machine.attach(inventory);
        inventory.set(5, Stack.of(stock));
        // The native machine owns a single persistent tank and immutable stacks.
        // Keep these references local to a single simulation so a reload still reads
        // the new tags, fuel, ambient temperature and Mariculture settings.
        var result = machine.tanks().getFirst();
        var coalStack = Stack.of("minecraft:coal",64);
        var ids = new HashMap<String,ResourceLocation>();
        var lookup = new HashMap<String,Set<ResourceLocation>>();
        java.util.function.Function<String,Set<ResourceLocation>> members = key ->
                lookup.computeIfAbsent(key,tag -> tags.getOrDefault(ResourceLocation.parse(tag),Set.of()));
        var rng = Rng.of(new Random(0));
        int[] tick = {0};
        var bench = (MachineWorld)Proxy.newProxyInstance(MachineWorld.class.getClassLoader(), new Class<?>[]{MachineWorld.class}, (proxy, method, args) -> switch(method.getName()) {
            case "gameTime" -> (long)tick[0];
            case "random" -> rng;
            case "biomeTemperature", "temperature" -> ambient;
            case "itemHasTag" -> members.apply((String)args[1]).contains(ids.computeIfAbsent((String)args[0],ResourceLocation::parse));
            case "tagHasItems" -> !members.apply((String)args[0]).isEmpty();
            case "firstItemInTag" -> {
                var values = members.apply((String)args[0]);
                yield values.isEmpty() ? null : values.iterator().next().toString();
            }
            case "ejectToNeighbours" -> args[0];
            case "drainFrom", "processContainer", "drop" -> null;
            case "poweredByRedstone", "ejectFluidExact", "playerNearby" -> false;
            default -> throw new UnsupportedOperationException(method.getName());
        });
        int cooling = Math.max(1,(60 - ambient) / 5);
        if (cooling >= 20) return;
        // A full thermal charge is 25,000 internal units. The remaining term allows a complete unupgraded work cycle.
        int limit = 40 + Math.ceilDiv(25_000 * 20, 20 - cooling) + Math.ceilDiv(Settings.CRUCIBLE_SPEED.get(),100);
        int burned = 0;
        for (tick[0] = 1; tick[0] <= limit; tick[0]++) {
            inventory.set(7, coalStack);
            machine.tick(bench);
            burned += 64 - inventory.get(7).count();
            if (result.isEmpty()) continue;
            if (result.fluid().equals(recipe.fluid()) && burned > 0) {
                add(routes, AcquisitionMariculture.id("crucible/" + stock.replace(':','/')), fluid(result.fluid()),
                        List.of(Input.keep(item("mariculture:crucible"),1), Input.consume(item(stock),1), Input.consume(coal,burned)),
                        result.amount(), result.amount(), 1, 2, 0, "cold_start/" + recipe.temp() + "_degrees/" + tick[0] + "_ticks/" + burned + "_coal");
            }
            return;
        }
    }

    private static final class BatchInventory implements Inventory {
        private final Stack[] slots;
        BatchInventory(int size) { slots = new Stack[size]; Arrays.fill(slots, Stack.EMPTY); }
        public int size() { return slots.length; }
        public Stack get(int slot) { return slots[slot]; }
        public void set(int slot, Stack stack) { slots[slot] = stack; }
        public int maxStackSize(Stack stack) { return 64; }
    }
}
