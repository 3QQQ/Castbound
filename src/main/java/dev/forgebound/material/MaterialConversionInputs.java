package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.CoreApi;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Infer equivalent inputs only from a declared conversion in the active recipe graph. */
final class MaterialConversionInputs {
    private record Conversion(ResourceLocation material, ResourceLocation item, ResourceLocation recipe) {
        static final Codec<Conversion> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("material").forGetter(Conversion::material),
                ResourceLocation.CODEC.fieldOf("item").forGetter(Conversion::item),
                ResourceLocation.CODEC.fieldOf("recipe").forGetter(Conversion::recipe)
        ).apply(instance, Conversion::new));
    }

    private record Identity(boolean authored, List<ResourceLocation> materials, Optional<ResourceLocation> model) {}

    private MaterialConversionInputs() {}

    static MaterialInputIndex resolve(ResourceManager resources, AcquisitionRecipes recipes, MaterialInputIndex authored,
                                      Set<ResourceLocation> materials) {
        var declarations = new PackData(resources).read("forgebound/material_conversions", Conversion.CODEC.listOf().fieldOf("aliases").codec());
        if (declarations.isEmpty()) return authored;
        var entries = declarations.values().stream().flatMap(entry -> entry.value().stream().map(rule ->
                new PackData.Entry<>(entry.id(), rule, entry.source(), entry.priority()))).toList();
        var identities = new HashMap<ResourceLocation, Identity>();
        var aliases = new ArrayList<MaterialInput>();
        for (var entry : PackData.byTarget(entries, Conversion::item).values()) {
            var rule = entry.value();
            if (!materials.contains(rule.material()) || !BuiltInRegistries.ITEM.containsKey(rule.item())) continue;
            var target = AcquisitionResource.item(rule.item());
            for (var route : recipes.routes().getOrDefault(target, List.of())) {
                if (!route.id().equals(rule.recipe()) || route.products() != 1 || route.expectedProducts() != 1
                        || !route.outputs().equals(Set.of(target))) continue;
                var input = route.inputs().stream().filter(need -> !need.retained()).toList();
                if (input.size() != 1 || input.getFirst().count() != 1 || input.getFirst().expectedCount() != 1) continue;
                var alternatives = input.getFirst().resources();
                if (alternatives.isEmpty() || alternatives.stream().anyMatch(ingredient -> ingredient.kind() != AcquisitionResource.Kind.ITEM
                        || !identity(ingredient.id(), recipes.tags(), authored, materials, identities).materials().equals(List.of(rule.material())))) continue;
                var existing = identity(rule.item(), recipes.tags(), authored, materials, identities);
                if (existing.authored() || !existing.materials().isEmpty()) break;
                var models = alternatives.stream().flatMap(ingredient ->
                        identity(ingredient.id(), recipes.tags(), authored, materials, identities).model().stream()).distinct().toList();
                var model = models.size() == 1 ? Optional.of(models.getFirst()) : Optional.<ResourceLocation>empty();
                aliases.add(new MaterialInput(rule.material(), List.of(rule.item()), List.of(), false, true, Optional.empty(), model, true));
                break;
            }
        }
        if (aliases.isEmpty()) return authored;
        var combined = new ArrayList<>(authored.rules());
        combined.addAll(aliases);
        return new MaterialInputIndex(combined);
    }

    private static Identity identity(ResourceLocation item, Map<ResourceLocation,Set<ResourceLocation>> tags,
                                     MaterialInputIndex authored, Set<ResourceLocation> materials, Map<ResourceLocation,Identity> cache) {
        return cache.computeIfAbsent(item, key -> {
            var matches = authored.matches(key, tags.entrySet().stream().filter(entry -> entry.getValue().contains(key)).map(Map.Entry::getKey));
            var identities = CoreApi.identifyInput(matches, key, materials, tag -> tags.getOrDefault(tag, Set.of()).contains(key));
            var models = MaterialReload.selectedInputs(matches, key).stream().filter(rule -> identities.contains(rule.material()))
                    .flatMap(rule -> rule.model().stream()).distinct().toList();
            return new Identity(!matches.isEmpty(), identities, models.size() == 1 ? Optional.of(models.getFirst()) : Optional.empty());
        });
    }
}
