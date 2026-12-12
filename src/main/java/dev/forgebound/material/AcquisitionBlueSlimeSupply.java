package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Map;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;

final class AcquisitionBlueSlimeSupply {
    private static final ResourceLocation SLIME = ResourceLocation.parse("forgebound:blue_slime");
    private static final ResourceLocation BALL = ResourceLocation.parse("forgebound:blue_slime_ball");
    private static final ResourceLocation MILLENNIUM = ResourceLocation.parse("excessive_utilities:the_last_millennium");
    private static final ResourceLocation PORTAL = ResourceLocation.parse("excessive_utilities:last_millennium_portal");

    private AcquisitionBlueSlimeSupply() {}

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var mob = BuiltInRegistries.ENTITY_TYPE.getOptional(SLIME).orElse(null);
        if (mob == null || !BuiltInRegistries.ITEM.containsKey(BALL)) return;
        var loot = GlobalLootModifiers.read(server.getResourceManager(), SLIME.withPrefix("entities/"), "loot_table");
        var smallest = new CompoundTag();
        smallest.putInt("Size", 0);
        var payout = LootRolls.playerDefeat(loot, BALL, server.registryAccess(), smallest);
        if (payout == null) return;
        for (var level : server.getAllLevels()) {
            var dimension = level.dimension().location();
            if (!AcquisitionWorldSources.playerWorld(server, dimension)) continue;
            boolean millennium = dimension.equals(MILLENNIUM);
            if (millennium && !BuiltInRegistries.ITEM.containsKey(PORTAL)) continue;
            var source = level.getChunkSource().getGenerator().getBiomeSource();
            if (source.possibleBiomes().stream().flatMap(biome -> biome.value().getMobSettings().getMobs(MobCategory.MONSTER).unwrap().stream())
                    .noneMatch(spawn -> spawn.type == mob)) continue;
            var setup = millennium ? List.of(Input.keep(item(PORTAL), 1), Input.keep(item("minecraft:cobblestone"), 1)) : List.<Input>of();
            var route = BALL.withPath("sources/blue_slime/" + dimension.getNamespace() + "/" + dimension.getPath());
            AcquisitionSpecialSupply.add(routes, route, item(BALL), setup, payout.minimum(), payout.mean(), 1, 2, 0,
                    "spawn_surface_and_darkness/defeat_small_slime/no_looting/" + dimension);
        }
    }
}
