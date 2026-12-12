package dev.forgebound.material;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.feature.trunkplacers.StraightTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacer;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;

/** Renewable timber from plantable trees. One-time starter items can establish a tree bed. */
final class AcquisitionPlantedTrees {
    private static final Pattern STARTER_GIVE = Pattern.compile("^give\\s+@s(?:\\[tag=![A-Za-z0-9_:.+-]+])?\\s+([a-z0-9_.-]+:[a-z0-9_./-]+)(?:\\s+[1-9][0-9]*)?$");

    private AcquisitionPlantedTrees() {}

    record Rule(ResourceLocation sapling, ResourceLocation soil, ResourceLocation tree, ResourceLocation dimension,
                Optional<ResourceLocation> suppliesFrom, int tier, boolean enabled) {
        static final Codec<Rule> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("sapling").forGetter(Rule::sapling),
                ResourceLocation.CODEC.fieldOf("soil").forGetter(Rule::soil),
                ResourceLocation.CODEC.fieldOf("tree").forGetter(Rule::tree),
                ResourceLocation.CODEC.optionalFieldOf("dimension", Level.OVERWORLD.location()).forGetter(Rule::dimension),
                ResourceLocation.CODEC.optionalFieldOf("supplies_from_advancement").forGetter(Rule::suppliesFrom),
                Codec.intRange(1, 5).fieldOf("tier").forGetter(Rule::tier),
                Codec.BOOL.optionalFieldOf("enabled", true).forGetter(Rule::enabled)
        ).apply(fields, Rule::new));
    }

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        if (!server.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)
                || server.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) <= 0) return;
        var trees = server.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE);
        var rules = new PackData(server.getResourceManager()).read("forgebound/acquisition_planted_trees", Rule.CODEC);
        for (var entry : rules.entrySet()) {
            var rule = entry.getValue().value();
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, rule.dimension()));
            if (!rule.enabled() || level == null || !level.dimensionType().hasSkyLight()
                    || !BuiltInRegistries.ITEM.containsKey(rule.sapling()) || !BuiltInRegistries.ITEM.containsKey(rule.soil())) continue;
            var feature = trees.get(rule.tree());
            if (feature == null || !(feature.config() instanceof TreeConfiguration tree)
                    || !(tree.trunkProvider instanceof SimpleStateProvider trunk) || !(tree.trunkPlacer instanceof StraightTrunkPlacer)) continue;
            var source = entry.getKey().withPrefix("sources/tree/");
            var bed = item(entry.getKey()).state("established_tree_bed");
            var starter = rule.suppliesFrom().map(advancement -> starterGrants(server, advancement));
            if (starter.isPresent() && !starter.orElseThrow().containsAll(Set.of(rule.sapling(), rule.soil()))) continue;
            var setup = starter.isPresent() ? List.<Input>of()
                    : List.of(Input.consume(item(rule.sapling()), 1), Input.keep(item(rule.soil()), 1));
            var evidence = rule.suppliesFrom().map(id -> "starter_advancement/" + id).orElse("plant_obtainable_sapling");
            AcquisitionSpecialSupply.add(routes, source.withSuffix("/plant"), bed, setup, 1, 1, 1, rule.tier(), 0, evidence);
            var retained = List.of(Input.keep(bed, 1));
            var log = trunk.getState(RandomSource.create(0), BlockPos.ZERO);
            var logItem = log.getBlock().asItem().getDefaultInstance();
            var heights = TrunkPlacer.CODEC.encodeStart(JsonOps.INSTANCE, tree.trunkPlacer).result().orElse(null);
            if (!logItem.isEmpty() && heights instanceof JsonObject row) {
                int base = row.get("base_height").getAsInt();
                double expected = base + (row.get("height_rand_a").getAsInt() + row.get("height_rand_b").getAsInt()) / 2.0;
                var table = GlobalLootModifiers.read(server.getResourceManager(), log.getBlock().getLootTable().location(), "loot_table");
                var logId = BuiltInRegistries.ITEM.getKey(logItem.getItem());
                var yield = LootRolls.harvest(table, logId, ItemStack.EMPTY, server.registryAccess(), log);
                if (yield != null) AcquisitionSpecialSupply.add(routes, source.withSuffix("/timber"), item(logId), retained,
                        base * yield.minimum(), expected * yield.mean(), 1, rule.tier(), 0, "renewable_straight_trunk/keep_seed_and_soil");
            }
            if (tree.foliageProvider instanceof SimpleStateProvider foliage) {
                var leaves = foliage.getState(RandomSource.create(0), BlockPos.ZERO);
                var leafItem = leaves.getBlock().asItem().getDefaultInstance();
                AcquisitionWorldSources.harvest(server, routes, leaves, leafItem, Items.SHEARS.getDefaultInstance(),
                        retained, 1, 1, rule.tier(), "cultivated_tree/player_shears");
            }
        }
    }

    private static Set<ResourceLocation> starterGrants(MinecraftServer server, ResourceLocation advancement) {
        if (server.getAdvancements().get(advancement) == null) return Set.of();
        var resources = server.getResourceManager();
        var data = GlobalLootModifiers.read(resources, advancement, "advancement");
        if (data == null || !(data.get("rewards") instanceof JsonObject reward)) return Set.of();
        var function = AcquisitionRecipes.location(reward.get("function"));
        if (function == null || server.getFunctions().get(function).isEmpty()) return Set.of();
        var source = resources.getResource(function.withPath(path -> "function/" + path + ".mcfunction"));
        if (source.isEmpty()) return Set.of();
        try (var reader = source.get().openAsReader()) {
            var grants = new HashSet<ResourceLocation>();
            for (var lines = reader.lines().iterator(); lines.hasNext();) {
                var match = STARTER_GIVE.matcher(lines.next().strip());
                if (match.matches()) grants.add(ResourceLocation.parse(match.group(1)));
            }
            return Set.copyOf(grants);
        } catch (IOException | java.io.UncheckedIOException unavailable) {
            return Set.of();
        }
    }
}
