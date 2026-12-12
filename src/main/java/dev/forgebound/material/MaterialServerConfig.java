package dev.forgebound.material;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialData.Adjustment;
import dev.forgebound.material.MaterialData.MaterialAdjustment;
import dev.forgebound.material.MaterialData.Part;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

record MaterialServerConfig(ResourceLocation preset, Map<ResourceLocation, Part> partModels,
                            Map<ResourceLocation, MaterialAdjustment> globalOverrides,
                            Map<ResourceLocation, Adjustment> overrides) {
    static final String FILE_NAME = "forgebound-materials.json";
    private static final Set<String> SECTIONS = Set.of("preset", "part_models", "global_overrides", "overrides");
    static final MaterialServerConfig EMPTY = new MaterialServerConfig(MaterialPreset.DEFAULT_ID, Map.of(), Map.of(), Map.of());

    private static final Codec<MaterialServerConfig> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.optionalFieldOf("preset", MaterialPreset.DEFAULT_ID).forGetter(MaterialServerConfig::preset),
            Codec.unboundedMap(ResourceLocation.CODEC, Part.CODEC)
                    .optionalFieldOf("part_models", Map.of()).forGetter(MaterialServerConfig::partModels),
            Codec.unboundedMap(ResourceLocation.CODEC, MaterialAdjustment.CODEC)
                    .optionalFieldOf("global_overrides", Map.of()).forGetter(MaterialServerConfig::globalOverrides),
            Codec.unboundedMap(ResourceLocation.CODEC, Adjustment.CODEC)
                    .optionalFieldOf("overrides", Map.of()).forGetter(MaterialServerConfig::overrides)
    ).apply(instance, MaterialServerConfig::new));

    static MaterialServerConfig read(Path file) {
        try (var reader = Files.newBufferedReader(file)) {
            var document = JsonParser.parseReader(reader);
            if (!document.isJsonObject()) {
                throw new IllegalArgumentException("Expected a JSON object");
            }
            for (String section : document.getAsJsonObject().keySet()) {
                if (!SECTIONS.contains(section)) {
                    throw new IllegalArgumentException("Unknown section " + section);
                }
                if (section.equals("preset")) {
                    var id = document.getAsJsonObject().get(section);
                    if (!id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString()) {
                        throw new IllegalArgumentException("Section preset must be a resource id string");
                    }
                    continue;
                }
                if (!document.getAsJsonObject().get(section).isJsonObject()) {
                    throw new IllegalArgumentException("Section " + section + " must be a JSON object");
                }
            }
            return CODEC.parse(JsonOps.INSTANCE, document).getOrThrow();
        } catch (NoSuchFileException absent) {
            return EMPTY;
        } catch (IOException | RuntimeException exception) {
            throw new IllegalArgumentException("Invalid Forgebound server config " + file + ": " + exception.getMessage(),
                    exception);
        }
    }
}
