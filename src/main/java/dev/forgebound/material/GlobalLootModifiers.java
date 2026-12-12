package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.forgebound.material.AcquisitionRecipes.location;

final class GlobalLootModifiers {
    private GlobalLootModifiers() {}

    static List<ResourceLocation> enabled(ResourceManager resources) {
        var enabled = new LinkedHashSet<ResourceLocation>();
        var list = ResourceLocation.parse("neoforge:loot_modifiers/global_loot_modifiers.json");
        for (var layer : resources.getResourceStack(list)) {
            try (var reader = layer.openAsReader()) {
                if (!(JsonParser.parseReader(reader) instanceof JsonObject data)) continue;
                if (data.has("replace") && data.get("replace").getAsBoolean()) enabled.clear();
                if (data.get("entries") instanceof JsonArray entries) for (var entry : entries) {
                    var id = ResourceLocation.tryParse(entry.getAsString());
                    if (id != null) enabled.add(id);
                }
            } catch (IOException | RuntimeException ignored) { return List.of(); }
        }
        return List.copyOf(enabled);
    }

    static JsonObject read(ResourceManager resources, ResourceLocation id, String directory) {
        var file = resources.getResource(id.withPath(path -> directory + "/" + path + ".json"));
        if (file.isEmpty()) return null;
        try (var reader = file.orElseThrow().openAsReader()) {
            return JsonParser.parseReader(reader) instanceof JsonObject object ? object : null;
        } catch (IOException | RuntimeException ignored) { return null; }
    }

    static Map<ResourceLocation, List<JsonObject>> chestAdditions(ResourceManager resources, Set<ResourceLocation> reachable) {
        if (reachable.isEmpty()) return Map.of();
        var additions = new java.util.HashMap<ResourceLocation, List<JsonObject>>();
        for (var id : enabled(resources)) {
            var modifier = read(resources, id, "loot_modifiers");
            if (modifier == null || !ResourceLocation.parse("neoforge:add_table").equals(location(modifier.get("type")))
                    || !(modifier.get("conditions") instanceof JsonArray conditions) || conditions.size() != 1
                    || !(conditions.get(0) instanceof JsonObject gate)) continue;
            var targets = chestTargets(gate);
            if (targets.stream().noneMatch(reachable::contains)) continue;
            var tableId = location(modifier.get("table"));
            var table = tableId == null ? null : read(resources, tableId, "loot_table");
            if (table == null) continue;
            for (var target : targets) if (reachable.contains(target) && !target.equals(tableId)) {
                additions.computeIfAbsent(target, ignored -> new java.util.ArrayList<>()).add(table);
            }
        }
        return additions;
    }

    private static Set<ResourceLocation> chestTargets(JsonObject gate) {
        var type = location(gate.get("condition"));
        if (ResourceLocation.parse("neoforge:loot_table_id").equals(type)) {
            var target = location(gate.get("loot_table_id"));
            return target != null && target.getPath().startsWith("chests/") ? Set.of(target) : Set.of();
        }
        if (!ResourceLocation.withDefaultNamespace("any_of").equals(type)
                || !(gate.get("terms") instanceof JsonArray terms)) return Set.of();
        var targets = new LinkedHashSet<ResourceLocation>();
        for (var term : terms) if (term instanceof JsonObject nested) targets.addAll(chestTargets(nested));
        return targets;
    }
}
