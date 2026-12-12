package dev.forgebound.material;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;

import java.util.List;
import java.util.Map;

/** The guardian and crystal payout are native block-entity behavior and use the live server config. */
final class DraconicChaosSupply {
    private static final ResourceLocation ISLAND = id("chaos_island");
    private DraconicChaosSupply() {}

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var end = server.getLevel(Level.END);
        if (end == null || end.getDifficulty() == Difficulty.PEACEFUL || !end.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) return;
        var generator = end.getChunkSource().getGenerator();
        boolean preparesIsland = generator.getBiomeSource().possibleBiomes().stream().anyMatch(biome ->
                generator.getBiomeGenerationSettings(biome).features().stream().flatMap(step -> step.stream())
                        .flatMap(placed -> placed.value().getFeatures())
                        .anyMatch(feature -> ISLAND.equals(BuiltInRegistries.FEATURE.getKey(feature.feature()))));
        if (!preparesIsland) return;
        try {
            var config = Class.forName("com.brandon3055.draconicevolution.DEConfig");
            if (!config.getField("chaosIslandEnabled").getBoolean(null)) return;
            int separation = config.getField("chaosIslandSeparation").getInt(null);
            int crystals = config.getField("chaosDropCount").getInt(null);
            int y = config.getField("chaosIslandYPosition").getInt(null);
            if (separation <= 0 || crystals <= 0 || end.isOutsideBuildHeight(y)
                    || !withinWorldBorder(end.getWorldBorder(), separation, y)) return;
            var shard = AcquisitionResource.item(id("chaos_shard"));
            AcquisitionSpecialSupply.add(routes, id("sources/end_chaos_crystal"), shard, List.of(), crystals, crystals,
                    1, 5, 0, "generated_chaos_island/defeat_guardian/mine_crystal/grid_" + separation);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            dev.forgebound.Forgebound.LOGGER.debug("Draconic Chaos Island acquisition is not available", unavailable);
        }
    }

    private static boolean withinWorldBorder(WorldBorder border, int separation, int y) {
        int aligned = Math.floorDiv(separation, 16) * 16;
        return border.isWithinBounds(new BlockPos(aligned + 8, y, 8)) || border.isWithinBounds(new BlockPos(-aligned + 8, y, 8))
                || border.isWithinBounds(new BlockPos(8, y, aligned + 8)) || border.isWithinBounds(new BlockPos(8, y, -aligned + 8));
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("draconicevolution", path); }
}
