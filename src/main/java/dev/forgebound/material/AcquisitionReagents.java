package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.RegistryManager;
import net.neoforged.neoforge.registries.datamaps.DataMapType;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Reads reagent modifiers for the current resource reload. */
final class AcquisitionReagents {
    private final AcquisitionDataMaps dataMaps;
    private final Map<ResourceLocation, Set<ResourceLocation>> tags;
    private final Map<ResourceLocation, Optional<Map<ResourceLocation, Map<TagKey<Item>, Double>>>> maps = new HashMap<>();

    AcquisitionReagents(AcquisitionDataMaps dataMaps, Map<ResourceLocation, Set<ResourceLocation>> tags) {
        this.dataMaps = dataMaps;
        this.tags = tags;
    }

    boolean available(ResourceLocation map) {
        return maps.computeIfAbsent(map, this::read).isPresent();
    }

    double modifier(ResourceLocation map, ResourceLocation item, ResourceLocation tag) {
        var entry = maps.get(map).orElseThrow().get(item);
        return entry == null ? 1 : entry.getOrDefault(TagKey.create(Registries.ITEM, tag), 1.0);
    }

    @SuppressWarnings("unchecked")
    private Optional<Map<ResourceLocation, Map<TagKey<Item>, Double>>> read(ResourceLocation id) {
        var registered = RegistryManager.getDataMap(Registries.ITEM, id);
        if (registered == null) return Optional.empty();
        var type = (DataMapType<Item, Map<TagKey<Item>, Double>>) registered;
        return Optional.of(dataMaps.read(BuiltInRegistries.ITEM, type, tags));
    }
}
