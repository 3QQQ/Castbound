package dev.forgebound.equipment;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.common.collect.BiMap;
import dev.forgebound.Forgebound;
import net.minecraft.SharedConstants;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceList;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceType;
import net.minecraft.client.renderer.texture.atlas.SpriteSources;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.client.event.RegisterSpriteSourceTypesEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EquipmentTextureAtlasTest {
    @Test
    void bundledEquipmentModelsResolveThroughTheMinecraftBlockAtlas() throws Exception {
        // NeoForge reads mod feature flags while bootstrapping the item registry.
        if (LoadingModList.get() == null) LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registerLinkedSpriteSource();
        var marker = Forgebound.class.getResource("/data/forgebound/forgebound/elements.json");
        var assets = Path.of(marker.toURI()).getParent().getParent().getParent().getParent();
        var location = new PackLocationInfo("forgebound", Component.literal("Forgebound"), PackSource.DEFAULT, Optional.empty());
        try (var resources = new MultiPackResourceManager(PackType.CLIENT_RESOURCES, List.of(new PathPackResources(location, assets)))) {
            Set<ResourceLocation> stitched = new HashSet<>();
            // Skip the built-in missing texture. Capture requested sprite IDs before native decoding.
            SpriteSourceList.load(resources, ResourceLocation.withDefaultNamespace("blocks"))
                    .list(resources).stream().skip(1).forEach(sprite -> sprite.apply((id, resource, constructor) -> {
                        stitched.add(id);
                        return null;
                    }));

            Set<ResourceLocation> itemTextures = new HashSet<>();
            for (var model : resources.listResources("models/item", id -> id.getNamespace().equals(Forgebound.MOD_ID)
                    && id.getPath().endsWith(".json")).values()) {
                try (var reader = model.openAsReader()) {
                    collect(JsonParser.parseReader(reader), "forgebound:generated_equipment/item/", itemTextures);
                }
            }
            assertFalse(itemTextures.isEmpty(), "The normal build must ship generated item textures");
            itemTextures.forEach(id -> assertTrue(stitched.contains(id), () -> "Sprite not registered in the block atlas: " + id));

            Set<ResourceLocation> armorTextures = new HashSet<>();
            var armorId = ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "forgebound/armor_sprites.json");
            var armor = resources.getResourceOrThrow(armorId);
            try (var reader = armor.openAsReader()) {
                collect(JsonParser.parseReader(reader), "forgebound:textures/generated_equipment/", armorTextures);
            }
            assertFalse(armorTextures.isEmpty(), "The normal build must ship generated wearable textures");
            armorTextures.forEach(id -> assertTrue(resources.getResource(id).isPresent(), () -> "Wearable texture is missing: " + id));
        }
    }

    @SuppressWarnings("unchecked")
    private static void registerLinkedSpriteSource() throws ReflectiveOperationException {
        // Plain JVM tests don't dispatch the client mod event that registers the atlas source.
        var field = SpriteSources.class.getDeclaredField("TYPES");
        field.setAccessible(true);
        var types = (BiMap<ResourceLocation, SpriteSourceType>) field.get(null);
        var type = ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "linked_equipment");
        if (!types.containsKey(type)) LinkedEquipmentSprites.register(new RegisterSpriteSourceTypesEvent(types));
    }

    private static void collect(JsonElement json, String prefix, Set<ResourceLocation> textures) {
        if (json.isJsonArray()) {
            json.getAsJsonArray().forEach(value -> collect(value, prefix, textures));
        } else if (json.isJsonObject()) {
            json.getAsJsonObject().asMap().values().forEach(value -> collect(value, prefix, textures));
        } else if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString() && json.getAsString().startsWith(prefix)) {
            textures.add(ResourceLocation.parse(json.getAsString()));
        }
    }
}
