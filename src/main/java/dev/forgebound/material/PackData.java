package dev.forgebound.material;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.StreamSupport;

/** Reads the winning resource for each ID and carries its pack priority through compilation. */
public final class PackData {
    private static final FileToIdConverter RECIPE_FILES = FileToIdConverter.json("recipe");
    public record Entry<T>(ResourceLocation id, T value, String source, int priority) {
        @Override public String toString() { return id + " [" + source + "]"; }
    }

    private final ResourceManager resources;
    private final Map<String, Integer> priority = new HashMap<>();

    public PackData(ResourceManager resources) {
        this.resources = resources;
        var packs = resources.listPacks().toList();
        for (int i = 0; i < packs.size(); i++) priority.put(packs.get(i).packId(), i);
    }

    public int priority(String source) { return priority.getOrDefault(source, -1); }

    public int recipePriority(ResourceLocation recipe) {
        // Script-generated recipes are present in the recipe manager without a backing resource.
        return resources.getResource(RECIPE_FILES.idToFile(recipe)).map(resource -> priority(resource.sourcePackId()))
                .orElse(Integer.MAX_VALUE);
    }

    public <T> Map<ResourceLocation, Entry<T>> read(String directory, Codec<T> codec) {
        return read(directory, codec, Map.of(), "");
    }

    <T> Map<ResourceLocation, Entry<T>> read(String directory, Codec<T> codec, Map<ResourceLocation, T> overrides, String source) {
        var files = FileToIdConverter.json(directory);
        var results = new TreeMap<ResourceLocation, Entry<T>>();
        files.listMatchingResources(resources).forEach((path, resource) -> {
            var id = files.fileToId(path);
            if (!overrides.containsKey(id)) {
                results.put(id, new Entry<>(id, decode(path, resource, codec), resource.sourcePackId(), priority(resource.sourcePackId())));
            }
        });
        overrides.forEach((id, value) -> results.put(id, new Entry<>(id, value, source, Integer.MAX_VALUE)));
        return Collections.unmodifiableMap(results);
    }

    /** Apply pack order when a rule is keyed by its target, rather than by the JSON file ID. */
    public static <T, K> Map<K, Entry<T>> byTarget(Iterable<Entry<T>> entries, Function<T, K> key) {
        var result = new LinkedHashMap<K, Entry<T>>();
        var ordered = StreamSupport.stream(entries.spliterator(), false)
                .sorted(Comparator.comparingInt(Entry<T>::priority).reversed()).toList();
        for (var entry : ordered) result.merge(key.apply(entry.value()), entry, (before, after) -> {
            if (before.priority() != after.priority()) return before.priority() < after.priority() ? after : before;
            if (before.value().equals(after.value())) return before;
            throw new IllegalArgumentException("Conflicting Forgebound rules at equal priority: " + before + " and " + after);
        });
        return Collections.unmodifiableMap(result);
    }

    static <T> T decode(ResourceLocation path, Resource resource, Codec<T> codec) {
        try (var reader = resource.openAsReader()) {
            return codec.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader)).getOrThrow();
        } catch (IOException | RuntimeException exception) {
            throw new IllegalArgumentException("Invalid Forgebound data " + path + " [" + resource.sourcePackId() + "]", exception);
        }
    }
}
