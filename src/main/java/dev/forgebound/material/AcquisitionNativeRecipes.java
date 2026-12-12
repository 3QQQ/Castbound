package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Reads recipes from the installed manager and resolves their simple item ingredients against live tags. */
final class AcquisitionNativeRecipes {
    record Entry(ResourceLocation id, ResourceLocation serializer, Recipe<?> recipe, JsonObject data) {}

    private final MinecraftServer server;
    private final RegistryOps<JsonElement> ops;

    AcquisitionNativeRecipes(MinecraftServer server) {
        this.server = server;
        this.ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
    }

    List<Entry> read(Set<ResourceLocation> serializers) {
        var entries = new ArrayList<Entry>();
        for (var holder : server.getRecipeManager().getRecipes()) {
            var recipe = holder.value();
            var serializer = BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer());
            if (serializer == null || !serializers.contains(serializer)) continue;
            Recipe.CODEC.encodeStart(ops, recipe).result().filter(JsonObject.class::isInstance).map(JsonObject.class::cast)
                    .ifPresent(data -> entries.add(new Entry(holder.id(), serializer, recipe, data)));
        }
        return entries;
    }

    List<AcquisitionResource> items(JsonElement definition) {
        return definition == null ? List.of() : Ingredient.CODEC_NONEMPTY.parse(ops, definition).result()
                .map(AcquisitionNativeRecipes::items).orElse(List.of());
    }

    static List<AcquisitionResource> items(Ingredient ingredient) {
        if (!ingredient.isSimple()) return List.of();
        return Arrays.stream(ingredient.getItems()).filter(stack -> !stack.isEmpty())
                .map(stack -> AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(stack.getItem()))).distinct().sorted().toList();
    }

    AcquisitionRecipes.Input input(JsonElement definition, boolean retained) {
        var alternatives = items(definition);
        int count = definition instanceof JsonObject object ? AcquisitionRecipes.count(object, "count", 1, 1_000_000) : 1;
        return alternatives.isEmpty() || count < 1 ? null : new AcquisitionRecipes.Input(alternatives, count, retained);
    }

    AcquisitionRecipes.Product result(JsonElement value) {
        if (!(value instanceof JsonObject row) || row.has("components")) return null;
        var id = AcquisitionRecipes.location(row.get("id"));
        int count = AcquisitionRecipes.count(row, "count", 1, 1_000_000);
        return id == null || count < 1 || !BuiltInRegistries.ITEM.containsKey(id) ? null
                : new AcquisitionRecipes.Product(AcquisitionResource.item(id), count);
    }
}
