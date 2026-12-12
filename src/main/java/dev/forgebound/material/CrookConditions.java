package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.util.List;
import java.util.function.Function;

/** Resolves the crook tool predicate from the active global loot modifiers. */
final class CrookConditions {
    private CrookConditions() {}

    static List<AcquisitionResource> tools(ResourceManager resources, Function<JsonElement, List<AcquisitionResource>> choices) {
        List<AcquisitionResource> allowed = List.of();
        boolean found = false;
        for (var id : GlobalLootModifiers.enabled(resources)) {
            var file = resources.getResource(id.withPath(path -> "loot_modifiers/" + path + ".json"));
            if (file.isEmpty()) continue;
            try (var reader = file.orElseThrow().openAsReader()) {
                if (!(JsonParser.parseReader(reader) instanceof JsonObject data) || !data.has("type") || !data.get("type").getAsString().equals("exdeorum:crook")) continue;
                if (found || !(data.get("conditions") instanceof JsonArray conditions) || conditions.size() != 1
                        || !(conditions.get(0) instanceof JsonObject condition) || !condition.has("condition")
                        || !condition.get("condition").getAsString().equals("minecraft:match_tool")
                        || !(condition.get("predicate") instanceof JsonObject predicate) || predicate.size() != 1
                        || !predicate.has("items")) return List.of();
                var ingredient = predicate.get("items");
                if (ingredient instanceof JsonPrimitive value && value.isString() && value.getAsString().startsWith("#")) {
                    var tag = new JsonObject();
                    tag.addProperty("tag", value.getAsString().substring(1));
                    ingredient = tag;
                }
                allowed = choices.apply(ingredient);
                found = true;
            } catch (IOException | RuntimeException ignored) { return List.of(); }
        }
        return allowed;
    }
}
