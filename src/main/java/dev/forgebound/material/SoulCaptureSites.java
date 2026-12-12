package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.structure.structures.EndCityStructure;
import net.minecraft.world.level.levelgen.structure.structures.IglooStructure;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import java.util.List;
import java.util.Set;

final class SoulCaptureSites {
    private SoulCaptureSites() {}

    static String source(MinecraftServer server, Set<ResourceLocation> biomes, EntityType<?> type, ResourceLocation id) {
        if (type.getCategory() == MobCategory.MONSTER && server.overworld().getDifficulty() == Difficulty.PEACEFUL) return null;
        if (server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING) && SigilAcquisitionSites.canSpawn(server.registryAccess(), biomes, id))
            return "natural_spawn";
        if ((type != EntityType.VILLAGER && type != EntityType.SHULKER) || !server.getWorldData().worldGenOptions().generateStructures()) return null;
        for (var level : server.getAllLevels()) {
            var generator = level.getChunkSource().getGenerator();
            var possible = generator.getBiomeSource().possibleBiomes();
            for (var set : level.getChunkSource().getGeneratorState().possibleStructureSets()) for (var entry : set.value().structures()) {
                var structure = entry.structure();
                if (entry.weight() <= 0 || structure.value().biomes().stream().noneMatch(possible::contains)) continue;
                if (type == EntityType.SHULKER && structure.value() instanceof EndCityStructure) {
                    var tag = template(server, ResourceLocation.withDefaultNamespace("end_city/base_floor"));
                    if (tag.getList("blocks", Tag.TAG_COMPOUND).stream().map(t -> ((CompoundTag)t).getCompound("nbt"))
                            .anyMatch(nbt -> nbt.getString("metadata").startsWith("Sentry"))) return "end_city/sentry";
                }
                if (type == EntityType.VILLAGER && structure.value() instanceof IglooStructure &&
                        hasVillager(template(server, ResourceLocation.withDefaultNamespace("igloo/bottom")))) return "igloo_basement";
                var key = structure.unwrapKey().orElse(null);
                if (type == EntityType.VILLAGER && key != null && key.location().getPath().startsWith("village_")
                        && structure.value() instanceof JigsawStructure && village(server, key.location())) return "village/" + key.location();
            }
        }
        return null;
    }

    private static boolean village(MinecraftServer server, ResourceLocation structure) {
        var definition = GlobalLootModifiers.read(server.getResourceManager(), structure, "worldgen/structure");
        var start = definition == null ? null : AcquisitionRecipes.location(definition.get("start_pool"));
        if (start == null || !definition.has("size") || definition.get("size").getAsInt() < 1) return false;
        for (var center : templates(server, start)) for (var raw : template(server, center).getList("blocks", Tag.TAG_COMPOUND)) {
            var connector = ((CompoundTag)raw).getCompound("nbt");
            var pool = ResourceLocation.tryParse(connector.getString("pool"));
            if (pool == null || !pool.getPath().endsWith("/villagers")) continue;
            for (var house : templates(server, pool)) {
                var template = template(server, house);
                if (hasVillager(template) && template.getList("blocks", Tag.TAG_COMPOUND).stream()
                        .map(t -> ((CompoundTag)t).getCompound("nbt"))
                        .anyMatch(nbt -> connector.getString("target").equals(nbt.getString("name")))) return true;
            }
        }
        return false;
    }

    private static List<ResourceLocation> templates(MinecraftServer server, ResourceLocation pool) {
        var data = GlobalLootModifiers.read(server.getResourceManager(), pool, "worldgen/template_pool");
        var ids = new java.util.ArrayList<ResourceLocation>();
        if (data != null && data.get("elements") instanceof JsonArray elements) for (var raw : elements) {
            if (raw instanceof JsonObject row && row.has("weight") && row.get("weight").getAsInt() > 0
                    && row.get("element") instanceof JsonObject element) {
                var id = AcquisitionRecipes.location(element.get("location"));
                if (id != null) ids.add(id);
            }
        }
        return ids;
    }

    private static CompoundTag template(MinecraftServer server, ResourceLocation id) {
        return server.getStructureManager().get(id).map(t -> t.save(new CompoundTag())).orElseGet(CompoundTag::new);
    }

    private static boolean hasVillager(CompoundTag template) {
        return template.getList("entities", Tag.TAG_COMPOUND).stream().map(t -> ((CompoundTag)t).getCompound("nbt"))
                .anyMatch(nbt -> nbt.getString("id").equals("minecraft:villager"));
    }
}
