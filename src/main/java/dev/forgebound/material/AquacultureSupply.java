package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.List;
import java.util.Map;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionRecipes.location;
import static dev.forgebound.material.AcquisitionResource.item;

/** Reads the installed open-water fishing pool, including Aquaculture's runtime loot injection. */
final class AquacultureSupply {
    private static final ResourceLocation FISHING = ResourceLocation.withDefaultNamespace("gameplay/fishing");
    private static final ResourceLocation NEPTUNE_FISHING = id("gameplay/fishing/neptunium");
    private static final ResourceLocation LOOT_BOX = id("box/neptunes_bounty");
    private static final ResourceLocation BOUNTY = id("neptunes_bounty");
    private static final ResourceLocation INGOT = id("neptunium_ingot");
    private static final ResourceLocation NUGGET = id("neptunium_nugget");

    private AquacultureSupply() {}

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var fishing = encode(server, FISHING);
        if (fishing == null) return;
        double entrance = expectedEntry(fishing, NEPTUNE_FISHING, true);
        if (!(entrance > 0)) return;
        var neptune = encode(server, NEPTUNE_FISHING);
        if (neptune == null) return;
        var rod = Input.keep(item("minecraft:fishing_rod"), 1);
        var water = Input.keep(new AcquisitionResource(AcquisitionResource.Kind.FLUID, ResourceLocation.withDefaultNamespace("water")), 1000);
        var tackle = List.of(rod, water);
        AcquisitionSpecialSupply.add(routes, id("sources/fishing/neptunium_nugget"), item(NUGGET), tackle, 0,
                entrance * expectedEntry(neptune, NUGGET, false), 1, 4, 0, "open_water/zero_luck");
        if (!packedBounty(neptune)) return;
        var filled = item(BOUNTY).state("fishing_loot");
        AcquisitionSpecialSupply.add(routes, id("sources/fishing/neptunes_bounty"), filled, tackle, 0,
                entrance * expectedEntry(neptune, BOUNTY, false), 1, 4, 0, "open_water/zero_luck");
        var contents = encode(server, LOOT_BOX);
        var metal = LootRolls.harvest(contents, INGOT, Items.AIR.getDefaultInstance(), server.registryAccess());
        if (metal != null) AcquisitionSpecialSupply.add(routes, id("sources/neptunes_bounty/ingots"), item(INGOT),
                List.of(Input.consume(filled, 1)), metal.minimum(), metal.mean(), 1, 4, 0, "open_fished_bounty");
    }

    private static JsonObject encode(MinecraftServer server, ResourceLocation key) {
        var loot = server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, key));
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        return LootTable.DIRECT_CODEC.encodeStart(ops, loot).result()
                .filter(JsonObject.class::isInstance).map(JsonObject.class::cast).orElse(null);
    }

    private static double expectedEntry(JsonObject table, ResourceLocation wanted, boolean nested) {
        if (!LootRolls.unmodified(table) || !(table.get("pools") instanceof JsonArray pools)) return 0;
        double mean = 0;
        for (var value : pools) {
            if (!(value instanceof JsonObject pool) || !(pool.get("entries") instanceof JsonArray entries)) return 0;
            var picked = entries.asList().stream().filter(JsonObject.class::isInstance).map(JsonObject.class::cast)
                    .filter(entry -> wanted.equals(location(entry.get(nested ? "value" : "name")))).toList();
            if (picked.isEmpty()) continue;
            if (!LootRolls.unmodified(pool)) return 0;
            double rolls = LootRolls.expectedCount(pool.get("rolls"));
            if (!Double.isFinite(rolls)) return 0;
            long total = 0;
            long selected = 0;
            for (var candidate : entries) {
                if (!(candidate instanceof JsonObject entry)) return 0;
                int water = openWaterConditions(entry.get("conditions"));
                if (water < 0) return 0;
                if (water == 0) continue;
                var type = location(entry.get("type"));
                if (!ResourceLocation.withDefaultNamespace("loot_table").equals(type) && !ResourceLocation.withDefaultNamespace("item").equals(type)
                        && !ResourceLocation.withDefaultNamespace("empty").equals(type)) return 0;
                int weight = entry.has("weight") ? entry.get("weight").getAsInt() : 1;
                if (weight <= 0) continue;
                total += weight;
                if (picked.contains(entry)) {
                    if (!nested && !BOUNTY.equals(wanted) && entry.get("functions") instanceof JsonArray functions && !functions.isEmpty()) return 0;
                    selected += weight;
                }
            }
            if (total > 0) mean += rolls * selected / total;
        }
        return mean;
    }

    private static boolean packedBounty(JsonObject table) {
        if (!(table.get("pools") instanceof JsonArray pools)) return false;
        var entries = pools.asList().stream().filter(JsonObject.class::isInstance).map(JsonObject.class::cast)
                .filter(pool -> pool.get("entries") instanceof JsonArray).flatMap(pool -> pool.getAsJsonArray("entries").asList().stream())
                .filter(JsonObject.class::isInstance).map(JsonObject.class::cast)
                .filter(entry -> BOUNTY.equals(location(entry.get("name")))).toList();
        return !entries.isEmpty() && entries.stream().allMatch(AquacultureSupply::packsBounty);
    }

    private static boolean packsBounty(JsonObject entry) {
        if (!(entry.get("functions") instanceof JsonArray functions) || functions.size() != 1 || !(functions.get(0) instanceof JsonObject fill)
                || !ResourceLocation.withDefaultNamespace("set_contents").equals(location(fill.get("function")))
                || !ResourceLocation.withDefaultNamespace("container").equals(location(fill.get("component")))
                || fill.has("conditions") || !(fill.get("entries") instanceof JsonArray stores) || stores.size() != 1
                || !(stores.get(0) instanceof JsonObject ref)) return false;
        return LootRolls.unmodified(ref) && LOOT_BOX.equals(location(ref.get("value")));
    }

    private static int openWaterConditions(JsonElement value) {
        if (value == null) return 1;
        if (!(value instanceof JsonArray conditions)) return -1;
        for (var raw : conditions) {
            if (!(raw instanceof JsonObject condition) || !ResourceLocation.withDefaultNamespace("entity_properties").equals(location(condition.get("condition")))
                    || !new com.google.gson.JsonPrimitive("this").equals(condition.get("entity"))
                    || !(condition.get("predicate") instanceof JsonObject predicate) || predicate.size() != 1
                    || !(predicate.get("type_specific") instanceof JsonObject fishingHook) || fishingHook.size() != 2
                    || !ResourceLocation.withDefaultNamespace("fishing_hook").equals(location(fishingHook.get("type")))
                    || !(fishingHook.get("in_open_water") instanceof com.google.gson.JsonPrimitive open) || !open.isBoolean()) return -1;
            if (!open.getAsBoolean()) return 0;
        }
        return 1;
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("aquaculture", path); }
}
