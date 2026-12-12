package dev.forgebound.guide;

import com.google.gson.JsonElement;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Information from loaded external melting recipes, without registering new recipes for them. */
record ExternalMelting(String station, List<Ingredient> inputs, List<FluidStack> outputs,
                       int minTemperature, int maxTemperature, String heatRequirement, int heatLevel, int ticks) {
    static Optional<ExternalMelting> read(Recipe<?> recipe, RegistryOps<JsonElement> ops) {
        var serializer = BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer());
        if (serializer == null) return Optional.empty();
        String station = switch (serializer.toString()) {
            case "productivemetalworks:item_melting" -> "station.productive_melting";
            case "createmetallurgy:melting" -> "station.create_melting";
            case "createmetallurgy:bulk_melting" -> "station.create_bulk_melting";
            default -> null;
        };
        if (station == null) return Optional.empty();

        try {
            var encoded = Recipe.CODEC.encodeStart(ops, recipe).result();
            if (encoded.isEmpty() || !encoded.orElseThrow().isJsonObject()) return Optional.empty();
            var json = encoded.orElseThrow().getAsJsonObject();
            boolean productive = serializer.getNamespace().equals("productivemetalworks");
            var inputs = new ArrayList<Ingredient>();
            if (productive) {
                var ingredient = Ingredient.CODEC_NONEMPTY.parse(ops, json.get("ingredient")).result();
                ingredient.ifPresent(inputs::add);
            } else {
                for (var entry : json.getAsJsonArray("ingredients")) {
                    var ingredient = Ingredient.CODEC_NONEMPTY.parse(ops, entry).result();
                    if (ingredient.isEmpty()) return Optional.empty();
                    inputs.add(ingredient.orElseThrow());
                }
            }
            if (inputs.isEmpty() || inputs.stream().anyMatch(ingredient -> ingredient.getItems().length == 0)) return Optional.empty();
            var outputs = new ArrayList<FluidStack>();
            for (var entry : json.getAsJsonArray(productive ? "result" : "results")) {
                FluidStack.CODEC.parse(ops, entry).result().filter(fluid -> !fluid.isEmpty()).ifPresent(outputs::add);
            }
            if (outputs.isEmpty()) return Optional.empty();
            return Optional.of(new ExternalMelting(station, List.copyOf(inputs), List.copyOf(outputs),
                    number(json.get("minimum_temperature")), number(json.get("maximum_temperature")),
                    json.has("heat_requirement") ? json.get("heat_requirement").getAsString() : "",
                    number(json.get("minHeatRequirement")), number(json.get("processing_time"))));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static int number(JsonElement value) {
        return value == null ? 0 : value.getAsInt();
    }
}
