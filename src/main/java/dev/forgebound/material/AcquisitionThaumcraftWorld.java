package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;
import static dev.forgebound.material.AcquisitionThaumcraft.id;

final class AcquisitionThaumcraftWorld {
    private static final List<String> PRIMALS = List.of("aer", "aqua", "ignis", "ordo", "perditio", "terra");
    private static final ResourceLocation OUTER_LANDS = id("outer_lands");
    private static final AcquisitionResource PORTAL = item(id("eldritch_portal")).state("opened");
    private static final AcquisitionResource TABLET = item(id("runed_tablet"));

    private AcquisitionThaumcraftWorld() {}

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                       Set<ConfiguredFeature<?, ?>> features, AcquisitionThaumcraft.Research research) throws ReflectiveOperationException {
        var level = server.overworld();
        if (server.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) {
            if (features.stream().anyMatch(feature -> id("vegetation").equals(BuiltInRegistries.FEATURE.getKey(feature.feature())))) {
                timber(server, routes, "greatwood_log", "native_overworld_greatwood");
            }
            if (features.stream().anyMatch(feature -> id("magical_forest_vegetation").equals(BuiltInRegistries.FEATURE.getKey(feature.feature())))) {
                timber(server, routes, "silverwood_log", "native_magical_forest_silverwood");
            }
        }
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT) || level.getDifficulty() == Difficulty.PEACEFUL) return;
        var worlds = GeneratedStructureSites.collect(server, dimension -> dimension.equals(Level.OVERWORLD));
        if (worlds.stream().noneMatch(site -> site.id().equals(id("eldritch_ring")))) return;
        var resources = server.getResourceManager();
        var eye = id("eldritch_object");
        var guardian = GlobalLootModifiers.read(resources, id("entities/eldritch_guardian"), "loot_table");
        var expected = LootRolls.playerDefeat(guardian, eye, server.registryAccess());
        if (expected != null) {
            AcquisitionSpecialSupply.add(routes, id("sources/eldritch_guardian"), item(eye), List.of(),
                    expected.minimum(), expected.mean(), 1, 4, 0, "generated_eldritch_altar/guardian/player_defeat");
        }
        if (!research.available("OCULUS") || server.getLevel(ResourceKey.create(Registries.DIMENSION, OUTER_LANDS)) == null) return;
        var entryInputs = new ArrayList<Input>(List.of(Input.keep(AcquisitionThaumcraft.SILVERWOOD_WAND, 1), Input.consume(item(eye), 4)));
        for (var primal : PRIMALS) entryInputs.add(Input.consume(AcquisitionThaumcraft.vis(primal), 100));
        AcquisitionSpecialSupply.add(routes, id("sources/open_outer_lands"), PORTAL, entryInputs, 1, 1, 1,
                5, 0, "eldritch_ring/four_eyes/100_of_each_primal/research_oculus");
        var profile = GlobalLootModifiers.read(resources, id("default"), "thaumcraft/outer_lands_profiles");
        if (profile == null || !(profile.get("rooms") instanceof JsonObject rooms)) return;
        var template = rooms.entrySet().stream().map(Map.Entry::getValue).filter(JsonObject.class::isInstance)
                .map(JsonObject.class::cast).filter(room -> new com.google.gson.JsonPrimitive("key").equals(room.get("role")))
                .map(room -> AcquisitionRecipes.location(room.get("template"))).filter(java.util.Objects::nonNull).findFirst().orElse(null);
        if (template == null) return;
        var keyRoom = GlobalLootModifiers.read(resources, template, "thaumcraft/outer_lands_templates");
        if (keyRoom == null || !(keyRoom.get("decorators") instanceof JsonArray decorators)
                || decorators.asList().stream().noneMatch(value -> id("key_guardians").equals(AcquisitionRecipes.location(value)))) return;
        AcquisitionSpecialSupply.add(routes, id("sources/outer_lands_tablet"), TABLET, List.of(Input.keep(PORTAL, 1)),
                1, 1, 1, 5, 0, "outer_lands/key_guardians");
        var poolId = AcquisitionRecipes.location(profile.get("encounter_pool"));
        if (poolId == null) return;
        var pool = GlobalLootModifiers.read(resources, poolId, "thaumcraft/outer_encounters/pools");
        if (pool == null || !(pool.get("candidates") instanceof JsonArray candidates)) return;
        var key = AcquisitionRecipes.location(pool.get("key"));
        if (key == null || !key.equals(TABLET.id())) return;
        int count = AcquisitionRecipes.count(pool, "key_count", 1, 64);
        if (count < 1) return;
        var token = new Input(List.of(TABLET), count, !AcquisitionRecipes.flag(pool, "consume_key"));
        var pearl = id("primordial_pearl");
        for (var raw : candidates) {
            if (!(raw instanceof JsonObject row)) continue;
            var encounter = AcquisitionRecipes.location(row.get("encounter"));
            if (encounter == null) continue;
            var definition = GlobalLootModifiers.read(resources, encounter, "thaumcraft/outer_encounters/encounters");
            var action = definition == null ? null : AcquisitionRecipes.location(definition.get("arena_action"));
            var boss = boss(action);
            if (boss == null) continue;
            var table = GlobalLootModifiers.read(resources, boss.withPrefix("entities/"), "loot_table");
            var payout = LootRolls.playerDefeat(table, pearl, server.registryAccess());
            if (payout != null) AcquisitionSpecialSupply.add(routes, encounter.withPrefix("sources/outer_encounter/"), item(pearl),
                    List.of(Input.keep(PORTAL, 1), token), payout.minimum(), payout.mean(), 1, 5, 0,
                    "active_outer_lands_boss_encounter/" + encounter);
        }
    }

    private static ResourceLocation boss(ResourceLocation action) {
        if (action == null || !action.getNamespace().equals("thaumcraft")) return null;
        return switch (action.getPath()) {
            case "eldritch_golem", "eldritch_warden" -> action;
            case "crimson_portal" -> id("cultist_portal");
            case "taintacles" -> id("giant_taintacle");
            default -> null;
        };
    }

    private static void timber(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                               String name, String reason) {
        var block = BuiltInRegistries.BLOCK.getOptional(id(name)).orElse(null);
        if (block == null || block.asItem().getDefaultInstance().isEmpty()) return;
        AcquisitionWorldSources.harvest(server, routes, block, block.asItem().getDefaultInstance(), ItemStack.EMPTY,
                List.of(), 1, 1, 2, reason);
    }
}
