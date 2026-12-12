package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.Kind.FLUID;
import static dev.forgebound.material.AcquisitionResource.item;

/** World actions with registered results that are not represented by a recipe serializer. */
final class AcquisitionWorldConversions {
    private AcquisitionWorldConversions() {}

    record Harvest(ResourceLocation block, ResourceLocation tool, List<ResourceLocation> fallbackTools) {
        static final Codec<Harvest> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("block").forGetter(Harvest::block),
                ResourceLocation.CODEC.fieldOf("tool").forGetter(Harvest::tool),
                ResourceLocation.CODEC.listOf(0, 8).optionalFieldOf("fallback_tools", List.of()).forGetter(Harvest::fallbackTools)
        ).apply(fields, Harvest::new));
    }

    record Conversion(Map<ResourceLocation, Integer> consumed, Map<ResourceLocation, Integer> retained, Map<ResourceLocation, Integer> retainedFluids,
                      Optional<ResourceLocation> dimension, Optional<ResourceLocation> livingSource, List<ResourceLocation> livingSources,
                      List<ResourceLocation> requiredTags, List<ResourceLocation> excludedTags, Optional<ResourceLocation> result,
                      Optional<Harvest> harvest, int minimum, double expected, int tier, String condition, boolean enabled) {
        static final Codec<Conversion> CODEC = RecordCodecBuilder.<Conversion>create(fields -> fields.group(
                Codec.unboundedMap(ResourceLocation.CODEC, Codec.intRange(1, 64)).optionalFieldOf("consumed", Map.of()).forGetter(Conversion::consumed),
                Codec.unboundedMap(ResourceLocation.CODEC, Codec.intRange(1, 64)).optionalFieldOf("retained", Map.of()).forGetter(Conversion::retained),
                Codec.unboundedMap(ResourceLocation.CODEC, Codec.intRange(1, 1_000_000))
                        .optionalFieldOf("retained_fluids", Map.of()).forGetter(Conversion::retainedFluids),
                ResourceLocation.CODEC.optionalFieldOf("dimension").forGetter(Conversion::dimension),
                ResourceLocation.CODEC.optionalFieldOf("living_source").forGetter(Conversion::livingSource),
                ResourceLocation.CODEC.listOf(0, 24).optionalFieldOf("living_sources", List.of()).forGetter(Conversion::livingSources),
                ResourceLocation.CODEC.listOf(0, 16).optionalFieldOf("required_living_tags", List.of()).forGetter(Conversion::requiredTags),
                ResourceLocation.CODEC.listOf(0, 16).optionalFieldOf("excluded_living_tags", List.of()).forGetter(Conversion::excludedTags),
                ResourceLocation.CODEC.optionalFieldOf("result").forGetter(Conversion::result),
                Harvest.CODEC.optionalFieldOf("harvest").forGetter(Conversion::harvest),
                Codec.intRange(0, 64).optionalFieldOf("minimum", 1).forGetter(Conversion::minimum),
                Codec.doubleRange(Double.MIN_VALUE, 64).optionalFieldOf("expected", 1.0).forGetter(Conversion::expected),
                Codec.intRange(1, 5).fieldOf("tier").forGetter(Conversion::tier),
                Codec.STRING.fieldOf("condition").forGetter(Conversion::condition),
                Codec.BOOL.optionalFieldOf("enabled", true).forGetter(Conversion::enabled)
        ).apply(fields, Conversion::new)).validate(rule -> rule.minimum() <= rule.expected() && !rule.condition().isBlank()
                ? DataResult.success(rule) : DataResult.error(() -> "World conversion yield or condition is invalid"));
    }

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Set<ResourceLocation> biomes) {
        var dimensionBiomes = new HashMap<ServerLevel, Set<ResourceLocation>>();
        for (var entry : new PackData(server.getResourceManager()).read("forgebound/acquisition_world_conversions", Conversion.CODEC).entrySet()) {
            var id = entry.getKey();
            var rule = entry.getValue().value();
            var result = rule.result().orElse(id);
            if (!rule.enabled() || !BuiltInRegistries.ITEM.containsKey(result)
                    || rule.consumed().keySet().stream().anyMatch(key -> !BuiltInRegistries.ITEM.containsKey(key))
                    || rule.retained().keySet().stream().anyMatch(key -> !BuiltInRegistries.ITEM.containsKey(key))
                    || rule.retainedFluids().keySet().stream().anyMatch(key -> !BuiltInRegistries.FLUID.containsKey(key))) continue;
            var level = rule.dimension().map(dimension -> server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension)));
            if (rule.dimension().isPresent() && level.isEmpty()) continue;
            if (rule.livingSource().isPresent() || !rule.livingSources().isEmpty()) {
                if (!server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) continue;
                var habitat = level.map(dimension -> dimensionBiomes.computeIfAbsent(dimension, AcquisitionWorldConversions::biomesIn)).orElse(biomes);
                var difficulty = level.orElseGet(server::overworld).getDifficulty();
                boolean present = Stream.concat(rule.livingSource().stream(), rule.livingSources().stream())
                        .anyMatch(entity -> eligible(entity, rule, difficulty)
                                && SigilAcquisitionSites.canSpawn(server.registryAccess(), habitat, entity));
                if (!present) continue;
            }
            var inputs = new ArrayList<Input>();
            rule.consumed().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(input -> inputs.add(Input.consume(item(input.getKey()), input.getValue())));
            rule.retained().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(input -> inputs.add(Input.keep(item(input.getKey()), input.getValue())));
            rule.retainedFluids().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(input -> inputs.add(Input.keep(new AcquisitionResource(FLUID, input.getKey()), input.getValue())));
            int minimum = rule.minimum();
            double expected = rule.expected();
            if (rule.harvest().isPresent()) {
                if (!server.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) continue;
                var harvest = rule.harvest().orElseThrow();
                var block = BuiltInRegistries.BLOCK.getOptional(harvest.block()).orElse(null);
                if (block == null) continue;
                var state = block.defaultBlockState();
                var tool = AcquisitionGeneratedOres.miningTool(state, harvest.tool(), harvest.fallbackTools());
                if (tool.isEmpty()) continue;
                var table = GlobalLootModifiers.read(server.getResourceManager(), block.getLootTable().location(), "loot_table");
                var yields = LootRolls.harvest(table, result, tool, server.registryAccess(), state);
                if (yields == null) continue;
                minimum = yields.minimum();
                expected = yields.mean();
                var toolId = BuiltInRegistries.ITEM.getKey(tool.getItem());
                if (!rule.retained().containsKey(toolId)) inputs.add(Input.keep(item(toolId), 1));
            }
            AcquisitionSpecialSupply.add(routes, id.withPrefix("sources/world_conversion/"), item(result), inputs,
                    minimum, expected, 1, rule.tier(), 0, rule.condition());
        }
    }

    private static Set<ResourceLocation> biomesIn(ServerLevel level) {
        var biomes = new HashSet<ResourceLocation>();
        level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes()
                .forEach(biome -> biome.unwrapKey().ifPresent(key -> biomes.add(key.location())));
        return biomes;
    }

    private static boolean eligible(ResourceLocation id, Conversion rule, Difficulty difficulty) {
        return BuiltInRegistries.ENTITY_TYPE.getHolder(id)
                .filter(entity -> difficulty != Difficulty.PEACEFUL || entity.value().getCategory().isFriendly())
                .filter(entity -> rule.requiredTags().stream().allMatch(tag -> entity.is(TagKey.create(Registries.ENTITY_TYPE, tag))))
                .filter(entity -> rule.excludedTags().stream().noneMatch(tag -> entity.is(TagKey.create(Registries.ENTITY_TYPE, tag))))
                .isPresent();
    }
}
