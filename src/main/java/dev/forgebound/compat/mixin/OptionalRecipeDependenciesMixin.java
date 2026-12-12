package dev.forgebound.compat.mixin;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.forgebound.compat.BuiltInCompatibilityPacks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

@Mixin(SimpleJsonResourceReloadListener.class)
abstract class OptionalRecipeDependenciesMixin {
    @Inject(method = "scanDirectory", at = @At("RETURN"))
    private static void forgebound$filterUnavailableOptionalRecipes(ResourceManager manager, String directory, Gson gson,
            Map<ResourceLocation, JsonElement> entries, CallbackInfo callback) {
        if (!directory.equals("recipe")) return;
        if (BuiltInCompatibilityPacks.isVersion("alltheores", "3.2.0")
                && BuiltInCompatibilityPacks.isVersion("immersiveengineering", "12.4.2-194")) {
            forgebound$repairArcPlateAdditives(manager, entries);
        }
        if (BuiltInCompatibilityPacks.isVersion("chemica", "0.7.1")
                && BuiltInCompatibilityPacks.isVersion("create", "6.0.10")) {
            forgebound$repairChemicaRecipes(manager, entries);
        }
        if (BuiltInCompatibilityPacks.isVersion("malum", "1.8.2")) forgebound$skipAbsentKnives(manager, entries);
        if (BuiltInCompatibilityPacks.isVersion("actuallyadditions", "1.3.26")
                && BuiltInCompatibilityPacks.missingRecipeType("mekanism:crushing")) {
            var key = ResourceLocation.fromNamespaceAndPath("actuallyadditions", "compat/mekanism/smooth_black_quartz_block_from_crushing");
            if (entries.get(key) instanceof JsonObject recipe && new JsonPrimitive("mekanism:crushing").equals(recipe.get("type"))
                    && forgebound$isBuiltIn(manager, key)) entries.remove(key);
        }
    }

    @Unique
    private static void forgebound$repairChemicaRecipes(ResourceManager manager, Map<ResourceLocation, JsonElement> entries) {
        var crushing = new JsonPrimitive("create:crushing");
        entries.forEach((id, raw) -> {
            if (!id.getNamespace().equals("create") || !id.getPath().startsWith("crushing/")
                    || !(raw instanceof JsonObject recipe) || !crushing.equals(recipe.get("type"))
                    || !(recipe.get("results") instanceof JsonArray results)
                    || !forgebound$isBuiltIn(manager, id, "chemica")) return;
            for (int index = results.size() - 1; index >= 0; index--) {
                var output = results.get(index);
                if (output instanceof JsonObject stack && !stack.has("id")
                        && stack.get("item") instanceof JsonPrimitive item && item.isString()) {
                    if (item.getAsString().equals("chemica:sulfur_dust")
                            && !BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(item.getAsString()))) {
                        var sulfur = forgebound$registeredSulfurDust();
                        if (sulfur == null) {
                            results.remove(index);
                            continue;
                        }
                        stack.addProperty("id", sulfur.toString());
                        stack.remove("item");
                    } else stack.add("id", stack.remove("item"));
                }
            }
            if (!recipe.has("processing_time") && recipe.get("processingTime") instanceof JsonPrimitive duration
                    && duration.isNumber()) recipe.add("processing_time", recipe.remove("processingTime"));
            if (id.getPath().equals("crushing/lead_ore")) forgebound$repairChemicaLeadCondition(recipe);
        });

        var causticSoda = ResourceLocation.fromNamespaceAndPath("chemica", "mixing/caustic_soda");
        if (!(entries.get(causticSoda) instanceof JsonObject recipe)
                || !new JsonPrimitive("create:mixing").equals(recipe.get("type"))
                || !(recipe.get("ingredients") instanceof JsonArray inputs)
                || !forgebound$isBuiltIn(manager, causticSoda, "chemica")) return;
        for (var input : inputs) {
            if (input instanceof JsonObject fluid && new JsonPrimitive("neoforge:fluid").equals(fluid.get("type"))
                    && new JsonPrimitive("chemica:caustic_soda").equals(fluid.get("fluid"))) {
                fluid.addProperty("type", "neoforge:single");
            }
        }
    }

    @Unique
    private static ResourceLocation forgebound$registeredSulfurDust() {
        for (var item : List.of("tfmg:sulfur_dust", "alltheores:sulfur")) {
            var id = ResourceLocation.parse(item);
            if (BuiltInRegistries.ITEM.containsKey(id)) return id;
        }
        return null;
    }

    @Unique
    private static void forgebound$repairChemicaLeadCondition(JsonObject recipe) {
        var legacyTag = new JsonPrimitive("forge:ores/lead");
        if (recipe.has("neoforge:conditions") || !(recipe.get("conditions") instanceof JsonArray conditions)
                || conditions.size() != 1 || !(conditions.get(0) instanceof JsonObject condition)
                || !new JsonPrimitive("forge:not").equals(condition.get("type"))
                || !(condition.get("value") instanceof JsonObject emptyTag)
                || !new JsonPrimitive("forge:tag_empty").equals(emptyTag.get("type"))
                || !legacyTag.equals(emptyTag.get("tag"))
                || !(recipe.get("ingredients") instanceof JsonArray ingredients)
                || ingredients.size() != 1 || !(ingredients.get(0) instanceof JsonObject input)
                || !legacyTag.equals(input.get("tag"))) return;
        input.addProperty("tag", "c:ores/lead");
        condition.addProperty("type", "neoforge:not");
        emptyTag.addProperty("type", "neoforge:tag_empty");
        emptyTag.addProperty("tag", "c:ores/lead");
        recipe.add("neoforge:conditions", recipe.remove("conditions"));
    }

    @Unique
    private static void forgebound$repairArcPlateAdditives(ResourceManager manager, Map<ResourceLocation, JsonElement> entries) {
        var serializer = new JsonPrimitive("immersiveengineering:arc_furnace");
        entries.forEach((id, raw) -> {
            if (!id.getNamespace().equals("alltheores") || !id.getPath().matches("arcfurnace/[^/]+/from_plate")
                    || !(raw instanceof JsonObject recipe) || !serializer.equals(recipe.get("type"))
                    || !(recipe.get("additives") instanceof JsonArray additives) || additives.size() != 1
                    || !(additives.get(0) instanceof JsonArray empty) || !empty.isEmpty()
                    || !forgebound$isBuiltIn(manager, id)) return;
            // A nested empty ingredient cannot match a nonempty additive slot in this furnace version.
            recipe.add("additives", new JsonArray());
        });
    }

    @Unique
    private static void forgebound$skipAbsentKnives(ResourceManager manager, Map<ResourceLocation, JsonElement> entries) {
        for (String material : List.of("flint", "iron", "gold", "diamond", "netherite")) {
            var recipe = ResourceLocation.fromNamespaceAndPath("malum", "spirit_repair/" + material + "_restoration");
            if (!(entries.get(recipe) instanceof JsonObject data) || !(data.get("validItems") instanceof JsonArray items)
                    || !forgebound$isBuiltIn(manager, recipe)) continue;
            for (int i = items.size() - 1; i >= 0; i--) {
                var item = items.get(i);
                if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) continue;
                var id = ResourceLocation.tryParse(item.getAsString());
                if (id != null && id.getNamespace().equals("farmersdelight") && !BuiltInRegistries.ITEM.containsKey(id)) items.remove(i);
            }
        }
    }

    @Unique
    private static boolean forgebound$isBuiltIn(ResourceManager manager, ResourceLocation recipe) {
        return forgebound$isBuiltIn(manager, recipe, recipe.getNamespace());
    }

    @Unique
    private static boolean forgebound$isBuiltIn(ResourceManager manager, ResourceLocation recipe, String provider) {
        return manager.getResource(recipe.withPath(path -> "recipe/" + path + ".json"))
                .filter(resource -> resource.sourcePackId().equals("mod/" + provider)).isPresent();
    }
}
