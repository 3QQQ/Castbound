package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.neoforged.neoforge.fluids.FluidType;

import java.util.List;

/** Applies the refinery's output rules for zero, one and two installed modules. */
final class OritechRefineryOutputs {
    private OritechRefineryOutputs() {}

    static List<JsonObject> variants(JsonObject recipe) {
        if (!(recipe.get("fluidOutputs") instanceof JsonArray fluids) || fluids.size() < 2) return List.of(recipe);
        if (fluids.size() > 3 || !(fluids.get(0) instanceof JsonObject first) || !(fluids.get(1) instanceof JsonObject second)) {
            return List.of();
        }

        var noModules = recipe.deepCopy();
        var firstOnly = new JsonArray();
        firstOnly.add(twice(first, "amount", FluidType.BUCKET_VOLUME));
        noModules.add("fluidOutputs", firstOnly);
        if (recipe.get("results") instanceof JsonArray items) {
            var doubled = new JsonArray();
            for (var entry : items) {
                if (!(entry instanceof JsonObject item)) return List.of();
                doubled.add(twice(item, "count", 1));
            }
            noModules.add("results", doubled);
        }

        var oneModule = withModules(recipe, 1);
        var firstTwo = new JsonArray();
        firstTwo.add(first.deepCopy());
        firstTwo.add(twice(second, "amount", FluidType.BUCKET_VOLUME));
        oneModule.add("fluidOutputs", firstTwo);

        return List.of(noModules, oneModule, withModules(recipe, 2));
    }

    private static JsonObject withModules(JsonObject recipe, int count) {
        var variant = recipe.deepCopy();
        var module = new JsonObject();
        module.addProperty("item", "oritech:refinery_module_block");
        module.addProperty("count", count);
        variant.add("_forgebound_refinery_modules", module);
        return variant;
    }

    private static JsonObject twice(JsonObject output, String field, int fallback) {
        var copy = output.deepCopy();
        long count = output.has(field) ? output.get(field).getAsLong() : fallback;
        copy.addProperty(field, Math.multiplyExact(count, 2));
        return copy;
    }
}
