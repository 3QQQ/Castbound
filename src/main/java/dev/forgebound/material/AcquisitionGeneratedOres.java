package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.compat.BuiltInCompatibilityPacks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.BlockColumnConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.GeodeConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.SimpleBlockConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.RandomizedIntStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleTest;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** Prices selected drops from active terrain, generated deposits and simple plants. */
final class AcquisitionGeneratedOres {
    private static final ResourceLocation IFMUP_CONFIGURABLE_ORE = ResourceLocation.parse("ifmup:configurable_ore");
    private static final ResourceLocation SLCORE_CONFIGURABLE_ORE = ResourceLocation.parse("slcore:config_ore");
    private static final ResourceLocation MYSTICAL_SOULSTONE = ResourceLocation.parse("mysticalagriculture:soulstone");
    private AcquisitionGeneratedOres() {}

    private record Deposit(List<ResourceLocation> drops, List<ResourceLocation> silkTouchDrops, ResourceLocation tool,
                           List<ResourceLocation> fallbackTools, int tier, boolean enabled) {
        private static final Codec<Deposit> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.listOf(1, 12).fieldOf("drops").forGetter(Deposit::drops),
                ResourceLocation.CODEC.listOf(0, 12).optionalFieldOf("silk_touch_drops", List.of()).forGetter(Deposit::silkTouchDrops),
                ResourceLocation.CODEC.fieldOf("tool").forGetter(Deposit::tool),
                ResourceLocation.CODEC.listOf(0, 8).optionalFieldOf("fallback_tools", List.of()).forGetter(Deposit::fallbackTools),
                Codec.intRange(1, 5).fieldOf("tier").forGetter(Deposit::tier),
                Codec.BOOL.optionalFieldOf("enabled", true).forGetter(Deposit::enabled)
        ).apply(fields, Deposit::new));
    }

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                       Set<ConfiguredFeature<?, ?>> features, Set<BlockState> terrain) {
        var ores = new PackData(server.getResourceManager()).read("forgebound/acquisition_generated_ores", Deposit.CODEC);
        var tagged = AcquisitionTaggedHarvest.read(server.getResourceManager());
        if (ores.isEmpty() && tagged.isEmpty()) return;
        Set<BlockState> visited = new HashSet<>();
        boolean soulstoneSource = false;
        for (var feature : features) {
            List<BlockState> states;
            String condition;
            var featureType = BuiltInRegistries.FEATURE.getKey(feature.feature());
            if (feature.config() instanceof OreConfiguration config) {
                if (SLCORE_CONFIGURABLE_ORE.equals(featureType) && !slcoreGeneratesOre()) continue;
                soulstoneSource |= MYSTICAL_SOULSTONE.equals(featureType) && !config.targetStates.isEmpty();
                states = config.targetStates.stream().map(target -> target.state).toList();
                condition = "generated_ore/player_mining";
            } else if (feature.config() instanceof net.minecraft.world.level.levelgen.feature.configurations.ReplaceBlockConfiguration config) {
                states = config.targetStates.stream().map(target -> target.state).toList();
                condition = "generated_ore/player_mining";
            } else if (feature.config() instanceof net.minecraft.world.level.levelgen.feature.configurations.DiskConfiguration disk
                    && disk.stateProvider().rules().isEmpty() && disk.stateProvider().fallback() instanceof SimpleStateProvider provider) {
                states = List.of(provider.getState(RandomSource.create(0), BlockPos.ZERO));
                condition = "generated_disk/player_mining";
            } else if (ResourceLocation.parse("thaumcraft:infused_stone").equals(featureType)) {
                states = infusedStates(server, feature);
                condition = "generated_infused_stone/player_mining";
            } else if (IFMUP_CONFIGURABLE_ORE.equals(featureType)) {
                states = ifmupOreStates(feature);
                condition = "generated_ore/player_mining";
            } else if (feature.config() instanceof GeodeConfiguration geode) {
                states = geodeStates(geode);
                condition = "generated_geode/player_mining";
            } else if (feature.feature() == Feature.GLOWSTONE_BLOB) {
                states = List.of(Blocks.GLOWSTONE.defaultBlockState());
                condition = "generated_glowstone/player_mining";
            } else if (feature.feature() == Feature.END_SPIKE) {
                states = List.of(Blocks.OBSIDIAN.defaultBlockState());
                condition = "generated_end_spike/player_mining";
            } else if (feature.feature() == Feature.CHORUS_PLANT) {
                states = List.of(Blocks.CHORUS_PLANT.defaultBlockState());
                condition = "generated_end_chorus/player_harvest";
            } else if (feature.feature() == Feature.ICE_SPIKE) {
                states = List.of(Blocks.PACKED_ICE.defaultBlockState());
                condition = "generated_ice_spike/player_harvest";
            } else if (feature.config() instanceof BlockColumnConfiguration column) {
                states = new ArrayList<>();
                for (var layer : column.layers()) {
                    if (layer.height().getMaxValue() < 1) continue;
                    var provider = BlockStateProvider.CODEC.encodeStart(JsonOps.INSTANCE, layer.state()).result().orElse(null);
                    if (provider instanceof JsonObject encoded) collectColumnStates(encoded, states);
                }
                condition = "generated_plant/player_harvest";
            } else if (feature.config() instanceof SimpleBlockConfiguration config
                    && (config.toPlace() instanceof SimpleStateProvider || config.toPlace() instanceof RandomizedIntStateProvider)) {
                states = List.of(config.toPlace().getState(RandomSource.create(0), BlockPos.ZERO));
                condition = "generated_plant/player_harvest";
            } else if (feature.config() instanceof net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration tree
                    && tree.trunkProvider instanceof SimpleStateProvider trunk) {
                var woody = trunk.getState(RandomSource.create(0), BlockPos.ZERO);
                states = tree.foliageProvider instanceof SimpleStateProvider foliage
                        ? List.of(woody, foliage.getState(RandomSource.create(0), BlockPos.ZERO)) : List.of(woody);
                condition = "generated_tree/player_harvest";
            } else continue;
            for (var state : states) appendDeposit(server, routes, ores, tagged, visited, state, condition);
        }
        tfmgLayeredOres(server, routes, ores, tagged, visited);
        if (soulstoneSource) soulium(server, routes, ores);
        for (var state : terrain) appendDeposit(server, routes, ores, tagged, visited, state, "generated_terrain/player_mining");
    }

    private static void tfmgLayeredOres(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                        Map<ResourceLocation, PackData.Entry<Deposit>> ores,
                                        Map<ResourceLocation, AcquisitionTaggedHarvest.Active> tagged, Set<BlockState> visited) {
        if (!BuiltInCompatibilityPacks.isVersion("tfmg", "1.3.3a-community")) return;
        var registry = server.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var layeredOre = ResourceLocation.parse("create:layered_ore");
        for (var id : List.of("tfmg:fireclay", "tfmg:nether_fireclay", "tfmg:sulfur")) {
            var placed = registry.get(ResourceLocation.parse(id));
            if (placed == null) continue;
            var feature = placed.feature().value();
            if (!layeredOre.equals(BuiltInRegistries.FEATURE.getKey(feature.feature()))) continue;
            var encoded = ConfiguredFeature.DIRECT_CODEC.encodeStart(ops, feature).result().orElse(null);
            if (!(encoded instanceof JsonObject data) || !(data.get("config") instanceof JsonObject config)
                    || !(config.get("layer_patterns") instanceof JsonArray patterns)) continue;
            for (var level : server.getAllLevels()) {
                if (!AcquisitionWorldSources.playerWorld(server, level.dimension().location())
                        || !(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator noise)
                        || !TfmgPlacement.present(noise, placed) || !activeLayerPlacement(level, placed)) continue;
                var terrain = noise.generatorSettings().value().defaultBlock();
                var random = RandomSource.create(0);
                for (var pattern : patterns) {
                    for (var layer : pattern.getAsJsonArray()) {
                        var layerData = layer.getAsJsonObject();
                        if (layerData.has("weight") && layerData.get("weight").getAsInt() <= 0
                                || layerData.has("max_size") && layerData.get("max_size").getAsInt() < 1) continue;
                        for (var variant : layerData.getAsJsonArray("targets")) {
                            for (var entry : variant.getAsJsonArray()) {
                                var target = entry.getAsJsonObject();
                                var test = RuleTest.CODEC.parse(ops, target.get("target")).result();
                                if (test.filter(rule -> rule.test(terrain, random)).isEmpty()) continue;
                                BlockState.CODEC.parse(ops, target.get("state")).result().ifPresent(state ->
                                        appendDeposit(server, routes, ores, tagged, visited, state, "generated_layered_ore/player_mining"));
                            }
                        }
                    }
                }
            }
        }
    }

    private static boolean activeLayerPlacement(ServerLevel level, PlacedFeature placed) {
        var ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        for (var modifier : placed.placement()) {
            var id = BuiltInRegistries.PLACEMENT_MODIFIER_TYPE.getKey(modifier.type());
            if (id == null) return false;
            switch (id.toString()) {
                case "minecraft:rarity_filter", "minecraft:in_square", "minecraft:biome" -> { }
                case "tfmg:config_boolean" -> {
                    if (!TfmgPlacement.configEnabled(modifier)) return false;
                }
                case "minecraft:height_range" -> {
                    var encoded = PlacementModifier.CODEC.encodeStart(ops, modifier).result().orElse(null);
                    if (!(encoded instanceof JsonObject placement) || !(placement.get("height") instanceof JsonObject range)
                            || !(range.get("min_inclusive") instanceof JsonObject lower)
                            || !(range.get("max_inclusive") instanceof JsonObject upper)
                            || !lower.has("absolute") || !upper.has("absolute")) return false;
                    int minimum = lower.get("absolute").getAsInt();
                    int maximum = upper.get("absolute").getAsInt();
                    if (minimum > maximum || minimum >= level.getMaxBuildHeight() || maximum < level.getMinBuildHeight()) return false;
                }
                default -> { return false; }
            }
        }
        return true;
    }

    private static List<BlockState> infusedStates(MinecraftServer server, ConfiguredFeature<?, ?> feature) {
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var encoded = ConfiguredFeature.DIRECT_CODEC.encodeStart(ops, feature).result().orElse(null);
        if (!(encoded instanceof JsonObject row) || !(row.get("config") instanceof JsonObject config)
                || !(config.get("targets") instanceof JsonArray targets)) return List.of();
        var states = new ArrayList<BlockState>();
        for (var target : targets) {
            if (!(target instanceof JsonObject definition) || !(definition.get("state") instanceof JsonObject palette)) continue;
            for (var state : palette.entrySet()) BlockState.CODEC.parse(ops, state.getValue()).result().ifPresent(states::add);
        }
        return states.stream().distinct().toList();
    }

    private static void soulium(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                Map<ResourceLocation, PackData.Entry<Deposit>> ores) {
        var ore = ResourceLocation.parse("mysticalagriculture:soulium_ore");
        var config = ores.get(ore);
        if (config == null || !config.value().enabled() || !AcquisitionWorldSources.netherAccessible(server)) return;
        var block = BuiltInRegistries.BLOCK.getOptional(ore).orElse(null);
        if (block == null) return;
        double chance;
        try {
            var configs = Class.forName("com.blakebr0.mysticalagriculture.config.ModConfigs");
            var configured = configs.getField("SOULIUM_ORE_CHANCE").get(null);
            chance = ((Number) configured.getClass().getMethod("get").invoke(configured)).doubleValue();
        } catch (ReflectiveOperationException | LinkageError unavailable) { return; }
        if (!(chance > 0 && chance <= 1)) return;
        var state = block.defaultBlockState();
        var rule = config.value();
        var tool = miningTool(state, rule.tool(), rule.fallbackTools());
        if (tool.isEmpty()) return;
        var retained = List.of(AcquisitionRecipes.Input.keep(AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(tool.getItem())), 1));
        var loot = GlobalLootModifiers.read(server.getResourceManager(), block.getLootTable().location(), "loot_table");
        for (var item : rule.drops()) {
            var amount = LootRolls.harvest(loot, item, tool, server.registryAccess(), state);
            if (amount != null) AcquisitionSpecialSupply.add(routes, ore.withPrefix("sources/soulstone/"),
                    AcquisitionResource.item(item), retained, chance == 1 ? amount.minimum() : 0,
                    chance * amount.mean(), 1, rule.tier(), 0, "generated_soulstone/soulium_chance_" + chance + "/without_fortune");
        }
    }

    private static void collectColumnStates(JsonObject provider, List<BlockState> states) {
        var type = AcquisitionRecipes.location(provider.get("type"));
        if (ResourceLocation.withDefaultNamespace("simple_state_provider").equals(type) && provider.has("state")) {
            BlockState.CODEC.parse(JsonOps.INSTANCE, provider.get("state")).result().ifPresent(states::add);
        } else if (ResourceLocation.withDefaultNamespace("weighted_state_provider").equals(type)
                && provider.get("entries") instanceof JsonArray entries) {
            for (var value : entries) {
                if (value instanceof JsonObject item && item.has("weight") && item.get("weight").getAsInt() > 0 && item.has("data")) {
                    BlockState.CODEC.parse(JsonOps.INSTANCE, item.get("data")).result().ifPresent(states::add);
                }
            }
        } else if (ResourceLocation.withDefaultNamespace("randomized_int_state_provider").equals(type)
                && provider.get("source") instanceof JsonObject source) {
            collectColumnStates(source, states);
        }
    }

    private static List<BlockState> geodeStates(GeodeConfiguration geode) {
        var blocks = geode.geodeBlockSettings;
        var layers = new ArrayList<BlockStateProvider>(List.of(blocks.fillingProvider, blocks.middleLayerProvider, blocks.outerLayerProvider));
        if (geode.useAlternateLayer0Chance < 1) layers.add(blocks.innerLayerProvider);
        if (geode.useAlternateLayer0Chance > 0) layers.add(blocks.alternateInnerLayerProvider);
        var states = new ArrayList<BlockState>();
        for (var layer : layers) {
            if (layer instanceof SimpleStateProvider || layer instanceof RandomizedIntStateProvider) {
                states.add(layer.getState(RandomSource.create(0), BlockPos.ZERO));
            }
        }
        if (geode.usePotentialPlacementsChance > 0 && (!geode.placementsRequireLayer0Alternate || geode.useAlternateLayer0Chance > 0)) {
            states.addAll(blocks.innerPlacements);
        }
        return states;
    }

    private static List<BlockState> ifmupOreStates(ConfiguredFeature<?, ?> feature) {
        try {
            var configuration = feature.config();
            var targets = (List<?>) configuration.getClass().getMethod("targetStates").invoke(configuration);
            var states = targets.stream().map(OreConfiguration.TargetBlockState.class::cast).map(target -> target.state).toList();
            if (states.isEmpty()) return List.of();
            // IFMUP selects its configuration using the first target's displayed name.
            String prefix = states.getFirst().getBlock().getName().getString().contains("nether_shadow")
                    ? "NETHER_SHADOW_ORE_" : "UNKNOWN_BLOCK_";
            var config = Class.forName("com.chinaex123.ifmup.config.IFMUPServerConfig");
            return integerSetting(config, prefix + "VEIN_COUNT") > 0 && integerSetting(config, prefix + "VEIN_SIZE") > 0
                    && integerSetting(config, prefix + "MIN_HEIGHT") <= integerSetting(config, prefix + "MAX_HEIGHT")
                    ? states : List.of();
        } catch (ReflectiveOperationException | LinkageError | IllegalStateException unavailable) {
            return List.of();
        }
    }

    private static boolean slcoreGeneratesOre() {
        try {
            var config = Class.forName("com.slteam.slcore.config.SLCoreConfig");
            var enabled = (ModConfigSpec.BooleanValue)config.getField("ENABLE_SUCERITA_ORE").get(null);
            return enabled.get() && integerSetting(config,"SUCERITA_VEIN_SIZE")>0
                    && integerSetting(config,"SUCERITA_MIN_Y")<=integerSetting(config,"SUCERITA_MAX_Y");
        } catch (ReflectiveOperationException | LinkageError | IllegalStateException unavailable) {
            return false;
        }
    }

    private static int integerSetting(Class<?> config, String name) throws ReflectiveOperationException {
        return ((ModConfigSpec.IntValue) config.getField(name).get(null)).get();
    }

    private static void appendDeposit(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                      Map<ResourceLocation, PackData.Entry<Deposit>> ores,
                                      Map<ResourceLocation, AcquisitionTaggedHarvest.Active> tagged, Set<BlockState> visited,
                                      BlockState state, String condition) {
        var block = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        var nativeHarvest = tagged.remove(block);
        if (nativeHarvest != null) nativeHarvest.append(block, routes);
        var entry = ores.get(block);
        if (entry == null || !entry.value().enabled() || !visited.add(state)) return;
        var deposit = entry.value();
        var miningTool = miningTool(state, deposit.tool(), deposit.fallbackTools());
        if (miningTool.isEmpty()) return;
        for (var drop : deposit.drops().stream().distinct().toList()) {
            BuiltInRegistries.ITEM.getOptional(drop).ifPresent(item -> AcquisitionWorldSources.harvest(server, routes,
                    state, item.getDefaultInstance(), miningTool, List.of(), 1, 1,
                    deposit.tier(), condition));
        }
        if (deposit.silkTouchDrops().isEmpty()) return;
        server.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(Enchantments.SILK_TOUCH).ifPresent(silkTouch -> {
            var enchantedTool = miningTool.copy();
            enchantedTool.enchant(silkTouch, 1);
            for (var drop : deposit.silkTouchDrops().stream().distinct().toList()) {
                BuiltInRegistries.ITEM.getOptional(drop).ifPresent(item -> AcquisitionWorldSources.harvest(server, routes,
                        state, item.getDefaultInstance(), enchantedTool, List.of(), 1, 1,
                        Math.max(3, deposit.tier()), condition + "/silk_touch"));
            }
        });
    }

    static ItemStack miningTool(BlockState state, ResourceLocation preferred, List<ResourceLocation> alternatives) {
        return Stream.concat(Stream.of(preferred), alternatives.stream())
                .map(BuiltInRegistries.ITEM::getOptional).flatMap(Optional::stream)
                .map(Item::getDefaultInstance)
                .filter(stack -> !stack.isEmpty() && (!state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state)))
                .findFirst().orElse(ItemStack.EMPTY);
    }
}
