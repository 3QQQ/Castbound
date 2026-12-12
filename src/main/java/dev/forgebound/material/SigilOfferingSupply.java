package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.configurations.DiskConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static dev.forgebound.material.AcquisitionRecipes.location;
import static dev.forgebound.material.AcquisitionResource.item;

/** Adds a quote only for generated blocks with a confirmed base mining drop. */
final class SigilOfferingSupply {
    private SigilOfferingSupply() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                       HolderLookup.Provider registries, Set<ResourceLocation> biomes, Set<ResourceLocation> wanted) {
        var blocks = new TreeMap<ResourceLocation, BlockState>();
        registries.lookup(Registries.BIOME).stream().flatMap(registry -> registry.listElements())
                .filter(biome -> biomes.contains(biome.key().location()))
                .flatMap(biome -> biome.value().getGenerationSettings().features().stream())
                .flatMap(group -> group.stream()).distinct()
                .flatMap(feature -> feature.value().getFeatures()).distinct().forEach(feature -> {
                    if (feature.config() instanceof OreConfiguration ore) {
                        for (var target : ore.targetStates) add(blocks, target.state, wanted);
                    } else if (feature.config() instanceof DiskConfiguration disk
                            && disk.stateProvider().rules().isEmpty() && disk.stateProvider().fallback() instanceof SimpleStateProvider fixed) {
                        add(blocks, fixed.getState(RandomSource.create(0), BlockPos.ZERO), wanted);
                    }
                });
        blocks.forEach((id, block) -> {
            var tableId = BuiltInRegistries.BLOCK.getKey(block.getBlock()).withPrefix("blocks/");
            var table = GlobalLootModifiers.read(resources, tableId, "loot_table");
            try {
                if (table == null) return;
                int tier = miningTier(table, id);
                if (tier == 0) return;
                SigilAcquisitionSites.put(routes, AcquisitionSigils.id("division_sigil/offerings/" + id.getNamespace() + "/" + id.getPath()),
                        item(id), List.of(), 1, 1, 1, tier, tier == 2 ? "generated_block/silk_touch" : "generated_block/mining");
            } catch (RuntimeException ignored) {
                // Alternative drops need an explicit acquisition rule if the effective table cannot be evaluated.
            }
        });
    }

    private static void add(Map<ResourceLocation, BlockState> blocks, BlockState state, Set<ResourceLocation> wanted) {
        var item = state.getBlock().asItem();
        var id = BuiltInRegistries.ITEM.getKey(item);
        if (item != Items.AIR && wanted.contains(id)) blocks.putIfAbsent(id, state);
    }

    static void surface(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                        ResourceLocation block, String source) {
        surface(routes, resources, block, source, 1);
    }

    static void surface(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                        ResourceLocation block, String source, int accessTier) {
        var table = GlobalLootModifiers.read(resources, block.withPrefix("blocks/"), "loot_table");
        int tier = table == null ? 0 : miningTier(table, block);
        if (tier != 0 && BuiltInRegistries.ITEM.containsKey(block)) {
            AcquisitionSpecialSupply.add(routes, block.withPrefix("sources/surface/"), item(block), List.of(), 1, 1, 1,
                    Math.max(tier, accessTier), 0, source + (tier == 2 ? "/silk_touch" : ""));
        }
    }

    private static int miningTier(JsonObject table, ResourceLocation id) {
        if (!LootRolls.unmodified(table) || !(table.get("pools") instanceof JsonArray pools) || pools.size() != 1
                || !(pools.get(0) instanceof JsonObject pool) || !LootRolls.withoutLuck(pool) || pool.has("functions")
                || LootRolls.expectedCount(pool.get("rolls")) != 1
                || !(pool.get("entries") instanceof JsonArray entries) || entries.size() != 1
                || !(entries.get(0) instanceof JsonObject entry)) return 0;
        if (normalMining(entry) && drops(entry, id)) return normalMining(pool) ? 1 : silkTouch(pool) ? 2 : 0;
        if (!normalMining(pool)) return 0;
        if (!ResourceLocation.withDefaultNamespace("alternatives").equals(location(entry.get("type"))) || !LootRolls.unmodified(entry)
                || !(entry.get("children") instanceof JsonArray children) || children.isEmpty()
                || !(children.get(0) instanceof JsonObject first) || !drops(first, id)) return 0;
        return silkTouch(first) ? 2 : 0;
    }

    private static boolean silkTouch(JsonObject rule) {
        return rule.get("conditions") instanceof JsonArray conditions && conditions.size() == 1
                && conditions.get(0) instanceof JsonObject condition
                && ResourceLocation.withDefaultNamespace("match_tool").equals(location(condition.get("condition")))
                && condition.get("predicate") instanceof JsonObject predicate && predicate.size() == 1
                && predicate.get("predicates") instanceof JsonObject predicates && predicates.size() == 1
                && predicates.get("minecraft:enchantments") instanceof JsonArray tests && tests.size() == 1
                && tests.get(0) instanceof JsonObject test && ResourceLocation.withDefaultNamespace("silk_touch").equals(location(test.get("enchantments")))
                && test.get("levels") instanceof JsonObject levels && levels.size() == 1 && levels.has("min") && levels.get("min").getAsInt() == 1;
    }

    private static boolean normalMining(JsonObject pool) {
        return !pool.has("conditions") || pool.get("conditions") instanceof JsonArray conditions
                && conditions.asList().stream().allMatch(value -> value instanceof JsonObject condition && condition.size() == 1
                && ResourceLocation.withDefaultNamespace("survives_explosion").equals(location(condition.get("condition"))));
    }

    private static boolean drops(JsonObject entry, ResourceLocation id) {
        return ResourceLocation.withDefaultNamespace("item").equals(location(entry.get("type"))) && id.equals(location(entry.get("name")))
                && !entry.has("functions") && !entry.has("quality");
    }
}
