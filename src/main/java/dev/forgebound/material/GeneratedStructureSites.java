package dev.forgebound.material;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;

/** Discovers structures with enabled placements in the server's current biome sources. */
final class GeneratedStructureSites {
    record Site(ResourceLocation id, Structure structure, ResourceKey<Level> dimension) {}

    private GeneratedStructureSites() {}

    static List<Site> collect(MinecraftServer server, Predicate<ResourceKey<Level>> dimensions) {
        if (!server.getWorldData().worldGenOptions().generateStructures()) return List.of();
        var sites = new LinkedHashSet<Site>();
        var placements = new IdentityHashMap<StructurePlacement, Boolean>();
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        for (var level : server.getAllLevels()) {
            if (!dimensions.test(level.dimension())) continue;
            var possible = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
            for (var holder : level.getChunkSource().getGeneratorState().possibleStructureSets()) {
                var set = holder.value();
                if (!placements.computeIfAbsent(set.placement(), placement -> StructurePlacement.CODEC.encodeStart(ops, placement).result()
                        .filter(JsonObject.class::isInstance).map(JsonObject.class::cast)
                        .map(json -> !json.has("frequency") || json.get("frequency").getAsDouble() > 0).orElse(false))) continue;
                for (var selection : set.structures()) {
                    var structure = selection.structure().value();
                    var key = selection.structure().unwrapKey().orElse(null);
                    if (key != null && selection.weight() > 0 && structure.biomes().stream().anyMatch(possible::contains)) {
                        sites.add(new Site(key.location(), structure, level.dimension()));
                    }
                }
            }
        }
        return List.copyOf(sites);
    }
}
