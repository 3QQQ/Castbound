package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;

/** Quotes native lightning activation and the harvest of the resulting crystal growth. */
final class AcquisitionBuddingCrystals {
    private AcquisitionBuddingCrystals() {}

    record Rule(ResourceLocation sourceBlock, Optional<ResourceLocation> sourceStructure, ResourceLocation buddingBlock,
                ResourceLocation harvestBlock, ResourceLocation result, ResourceLocation lightningRod, ResourceLocation tool,
                ResourceLocation dimension, int strikes, int growthChecks, int tier, boolean enabled) {
        static final Codec<Rule> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("source_block").forGetter(Rule::sourceBlock),
                ResourceLocation.CODEC.optionalFieldOf("source_structure").forGetter(Rule::sourceStructure),
                ResourceLocation.CODEC.fieldOf("budding_block").forGetter(Rule::buddingBlock),
                ResourceLocation.CODEC.fieldOf("harvest_block").forGetter(Rule::harvestBlock),
                ResourceLocation.CODEC.fieldOf("result").forGetter(Rule::result),
                ResourceLocation.CODEC.fieldOf("lightning_rod").forGetter(Rule::lightningRod),
                ResourceLocation.CODEC.fieldOf("tool").forGetter(Rule::tool),
                ResourceLocation.CODEC.optionalFieldOf("dimension", Level.OVERWORLD.location()).forGetter(Rule::dimension),
                Codec.intRange(1, 64).fieldOf("strikes_per_conversion").forGetter(Rule::strikes),
                Codec.intRange(0, 1024).fieldOf("growth_checks").forGetter(Rule::growthChecks),
                Codec.intRange(1, 5).fieldOf("tier").forGetter(Rule::tier),
                Codec.BOOL.optionalFieldOf("enabled", true).forGetter(Rule::enabled)
        ).apply(fields, Rule::new));
    }

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var rules = new PackData(server.getResourceManager()).read("forgebound/acquisition_budding_crystals", Rule.CODEC);
        if (rules.isEmpty()) return;
        var structureSites = GeneratedStructureSites.collect(server, dimension -> rules.values().stream()
                .anyMatch(entry -> entry.value().sourceStructure().isPresent() && entry.value().dimension().equals(dimension.location())));
        var resources = server.getResourceManager();
        rules.forEach((id, entry) -> {
            var rule = entry.value();
            if (!rule.enabled() || !BuiltInRegistries.BLOCK.containsKey(rule.sourceBlock())
                    || !BuiltInRegistries.BLOCK.containsKey(rule.buddingBlock())
                    || !BuiltInRegistries.ITEM.containsKey(rule.result())
                    || !BuiltInRegistries.ITEM.containsKey(rule.lightningRod())
                    || rule.growthChecks() > 0 && server.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) == 0) return;
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, rule.dimension()));
            if (level == null || !level.dimensionType().hasSkyLight() || level.dimensionType().hasCeiling()
                    || !server.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE) && !level.isThundering()) return;
            var rainBiomes = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().stream()
                    .filter(biome -> rainy(level, biome.value())).toList();
            if (rainBiomes.isEmpty()) return;
            var block = BuiltInRegistries.BLOCK.getOptional(rule.harvestBlock()).orElse(null);
            if (block == null) return;
            var state = block.defaultBlockState();
            var tool = AcquisitionGeneratedOres.miningTool(state, rule.tool(), List.of());
            if (tool.isEmpty()) return;
            var yield = LootRolls.harvest(GlobalLootModifiers.read(resources, block.getLootTable().location(), "loot_table"),
                    rule.result(), tool, server.registryAccess(), state);
            if (yield == null) return;

            var original = item(rule.sourceBlock()).state("placed_budding_crystal");
            var activated = item(rule.buddingBlock()).state("placed_budding_crystal");
            var source = id.withPrefix("sources/budding_crystal/");
            if (rule.sourceStructure().isPresent() && structureSites.stream().anyMatch(site -> site.id().equals(rule.sourceStructure().orElseThrow())
                    && site.dimension().equals(level.dimension()) && rainBiomes.stream().anyMatch(site.structure().biomes()::contains))) {
                AcquisitionSpecialSupply.add(routes, source.withSuffix("/generated_seed"), original, List.of(), 1, 1, 1,
                        2, 0, "exposed_budding_seed_from_active_structure/" + rule.dimension() + "/" + rule.sourceStructure().orElseThrow());
            }
            if (BuiltInRegistries.ITEM.containsKey(rule.sourceBlock())) {
                AcquisitionSpecialSupply.add(routes, source.withSuffix("/place_seed"), original,
                        List.of(Input.consume(item(rule.sourceBlock()), 1)), 1, 1, 0, 1, 0, "place_obtainable_budding_block");
            }
            AcquisitionSpecialSupply.add(routes, source.withSuffix("/lightning"), activated,
                    List.of(Input.consume(original, 1), Input.keep(item(rule.lightningRod()), 1)),
                    1, 1, rule.strikes(), rule.tier(), 0, "sky_exposed_lightning_rod/strikes_per_conversion_" + rule.strikes());
            var input = rule.growthChecks() == 0 ? Input.consume(activated, 1) : Input.keep(activated, 1);
            AcquisitionSpecialSupply.add(routes, source.withSuffix("/harvest"), item(rule.result()),
                    List.of(input, Input.keep(item(BuiltInRegistries.ITEM.getKey(tool.getItem())), 1)),
                    yield.minimum(), yield.mean(), Math.max(1, rule.growthChecks()), rule.tier(), 0,
                    rule.growthChecks() == 0 ? "harvest_activated_block/no_fortune"
                            : "open_face/random_growth_checks_" + rule.growthChecks() + "/harvest/no_fortune");
        });
    }

    private static boolean rainy(ServerLevel level, Biome biome) {
        return biome.getPrecipitationAt(new BlockPos(0, level.getSeaLevel(), 0)) == Biome.Precipitation.RAIN;
    }
}
