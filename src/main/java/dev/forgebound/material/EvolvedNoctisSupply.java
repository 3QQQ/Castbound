package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;

/** The natural ore takes its live vein settings and only yields Noctis while uncovered. */
final class EvolvedNoctisSupply {
    private static final ResourceLocation ORE = id("ore");
    private static final ResourceLocation GEM = id("noctis_rozuli");
    private static final ResourceLocation DEPTHS = ResourceLocation.parse("excessive_utilities:the_depths");
    private static final ResourceLocation DEPTHS_PORTAL = ResourceLocation.parse("excessive_utilities:depths_portal");

    private EvolvedNoctisSupply() {}

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        if (!server.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)
                || !BuiltInRegistries.ITEM.containsKey(GEM)) return;
        for (var level : server.getAllLevels()) {
            var dimension = level.dimension().location();
            List<Input> entry;
            if (level.dimension().equals(Level.OVERWORLD)) entry = List.of();
            else if (dimension.equals(DEPTHS) && BuiltInRegistries.ITEM.containsKey(DEPTHS_PORTAL)) {
                entry = List.of(Input.keep(item(DEPTHS_PORTAL), 1));
            }
            else continue;
            var time = level.dimensionType().fixedTime();
            boolean canWait = time.isEmpty() && level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
            long clock = Math.floorMod(time.orElse(level.getDayTime()), 24000);
            if (!canWait && !level.isNight() && (clock < 13000 || clock >= 23000)) continue;
            for (var state : deposits(level)) {
                if (!(state.getBlock().getStateDefinition().getProperty("uncovered") instanceof BooleanProperty uncovered)) continue;
                var visible = state.setValue(uncovered, true);
                var output = BuiltInRegistries.ITEM.get(GEM).getDefaultInstance();
                var tool = AcquisitionGeneratedOres.miningTool(visible, ResourceLocation.withDefaultNamespace("iron_pickaxe"),
                        List.of(ResourceLocation.withDefaultNamespace("diamond_pickaxe")));
                if (!tool.isEmpty()) AcquisitionWorldSources.harvest(server, routes, visible, output, tool, entry, 1, 1, 3,
                        "uncovered_natural_vein/night/" + dimension);
            }
        }
    }

    private static Set<BlockState> deposits(ServerLevel level) {
        var generator = level.getChunkSource().getGenerator();
        var featureSet = new LinkedHashSet<ConfiguredFeature<?, ?>>();
        generator.getBiomeSource().possibleBiomes().forEach(biome -> generator.getBiomeGenerationSettings(biome).features()
                .forEach(step -> step.forEach(placed -> placed.value().getFeatures()
                        .filter(feature -> ORE.equals(BuiltInRegistries.FEATURE.getKey(feature.feature()))).forEach(featureSet::add))));
        var states = new LinkedHashSet<BlockState>();
        for (var feature : featureSet) {
            try {
                var cfg = feature.config();
                var world = Class.forName("fr.iglee42.evolvedmekanism.config.EMConfig").getField("world").get(null);
                var vein = cfg.getClass().getMethod("oreVeinType").invoke(cfg);
                var definition = world.getClass().getMethod("getVeinConfig", vein.getClass()).invoke(world, vein);
                var enabled = (BooleanSupplier) definition.getClass().getMethod("shouldGenerate").invoke(definition);
                if (!enabled.getAsBoolean()) continue;
                for (var target : (List<?>) cfg.getClass().getMethod("targetStates").invoke(cfg)) {
                    if (target instanceof OreConfiguration.TargetBlockState ore) states.add(ore.state);
                }
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                dev.forgebound.Forgebound.LOGGER.debug("Evolved Mekanism Noctis ore generation is not available", unavailable);
            }
        }
        return states;
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("evolvedmekanism", path); }
}
