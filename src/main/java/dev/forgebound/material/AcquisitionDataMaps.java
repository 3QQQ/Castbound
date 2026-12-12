package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.DynamicOps;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.neoforged.neoforge.registries.DataMapLoader;
import net.neoforged.neoforge.registries.RegistryManager;
import net.neoforged.neoforge.registries.datamaps.AdvancedDataMapType;
import net.neoforged.neoforge.registries.datamaps.DataMapFile;
import net.neoforged.neoforge.registries.datamaps.DataMapType;
import net.neoforged.neoforge.registries.datamaps.DataMapValueMerger;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Decodes registered data maps against the tags prepared for the same reload. */
final class AcquisitionDataMaps {
    private final ResourceManager resources;
    private final DynamicOps<JsonElement> ops;

    AcquisitionDataMaps(ResourceManager resources, DynamicOps<JsonElement> ops) {
        this.resources = resources;
        this.ops = ops;
    }

    <R, V> Map<ResourceLocation, V> read(Registry<R> registry, DataMapType<R, V> type,
                                         Map<ResourceLocation, Set<ResourceLocation>> tags) {
        var codec = DataMapFile.codec(type.registryKey(), type);
        DataMapValueMerger<R, V> merger = type instanceof AdvancedDataMapType<R, V, ?> advanced
                ? advanced.merger() : DataMapValueMerger.defaultMerger();
        var entries = new HashMap<ResourceLocation, Entry<R, V>>();
        var folder = DataMapLoader.getFolderLocation(registry.key().location());
        var location = type.id().withPath(path -> "data_maps/" + folder + "/" + path + ".json");
        // NeoForge attaches the maps after reload listeners. Use its codec and hooks on
        // prepared tag members without applying data early to the live registry.
        for (var file : resources.getResourceStack(location)) {
            try (var reader = file.openAsReader()) {
                codec.parse(ops, JsonParser.parseReader(reader)).result()
                        .ifPresent(data -> merge(registry, tags, entries, data, merger));
            } catch (IOException | JsonParseException ignored) {
                // The native loader reports invalid files.
            }
        }
        var result = new HashMap<ResourceLocation, V>();
        entries.forEach((id, entry) -> result.put(id, entry.value()));
        return Map.copyOf(result);
    }

    <R> Map<ResourceLocation, JsonElement> encoded(Registry<R> registry, ResourceLocation id,
                                                     Map<ResourceLocation, Set<ResourceLocation>> tags) {
        var type = RegistryManager.getDataMap(registry.key(), id);
        return type == null ? Map.of() : encode(registry, type, tags);
    }

    private <R, V> Map<ResourceLocation, JsonElement> encode(Registry<R> registry, DataMapType<R, V> type,
                                                             Map<ResourceLocation, Set<ResourceLocation>> tags) {
        var result = new HashMap<ResourceLocation, JsonElement>();
        read(registry, type, tags).forEach((id, value) -> type.codec().encodeStart(ops, value).result()
                .ifPresent(encoded -> result.put(id, encoded)));
        return Map.copyOf(result);
    }

    private static <R, V> void merge(Registry<R> registry, Map<ResourceLocation, Set<ResourceLocation>> tags,
                                     Map<ResourceLocation, Entry<R, V>> entries, DataMapFile<V, R> data,
                                     DataMapValueMerger<R, V> merger) {
        if (data.replace()) entries.clear();
        data.values().forEach((source, value) -> value.ifPresent(conditional -> {
            var entry = conditional.carrier();
            for (var id : members(registry, tags, source)) {
                var previous = entries.get(id);
                var next = previous == null || entry.replace() ? entry.value()
                        : merger.merge(registry, previous.source(), previous.value(), source, entry.value());
                entries.put(id, new Entry<>(next, source));
            }
        }));
        for (var removal : data.removals()) {
            for (var id : members(registry, tags, removal.key())) {
                var previous = entries.get(id);
                if (previous == null) continue;
                var value = removal.remover().flatMap(remover -> remover.remove(previous.value(), registry, previous.source(), registry.get(id)));
                if (value.isPresent()) entries.put(id, new Entry<>(value.orElseThrow(), previous.source()));
                else entries.remove(id);
            }
        }
    }

    private static <R> Set<ResourceLocation> members(Registry<R> registry, Map<ResourceLocation, Set<ResourceLocation>> tags,
                                                      Either<TagKey<R>, ResourceKey<R>> key) {
        return key.map(tag -> tags.getOrDefault(tag.location(), Set.of()),
                entry -> registry.containsKey(entry.location()) ? Set.of(entry.location()) : Set.of());
    }

    private record Entry<R, V>(V value, Either<TagKey<R>, ResourceKey<R>> source) {}
}
