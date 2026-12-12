package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Stream;

final class MaterialInputIndex {
    private record Entry(int position, MaterialInput rule) {}

    private final Map<ResourceLocation, List<Entry>> byItem;
    private final Map<ResourceLocation, List<Entry>> byTag;
    private final List<MaterialInput> rules;

    MaterialInputIndex(List<MaterialInput> rules) {
        this.rules = List.copyOf(rules);
        var items = new HashMap<ResourceLocation, List<Entry>>();
        var tags = new HashMap<ResourceLocation, List<Entry>>();
        for (int position = 0; position < rules.size(); position++) {
            var rule = rules.get(position);
            var entry = new Entry(position, rule);
            for (var id : rule.items()) items.computeIfAbsent(id, unused -> new ArrayList<>()).add(entry);
            for (var id : rule.tags()) tags.computeIfAbsent(id, unused -> new ArrayList<>()).add(entry);
        }
        items.replaceAll((id, entries) -> List.copyOf(entries));
        tags.replaceAll((id, entries) -> List.copyOf(entries));
        byItem = Map.copyOf(items);
        byTag = Map.copyOf(tags);
    }

    List<MaterialInput> rules() { return rules; }

    /** Use the incoming reload's tags, including removals, before they are bound to live item stacks. */
    Set<ResourceLocation> activeMaterials(Set<ResourceLocation> catalog, Map<ResourceLocation, Set<ResourceLocation>> tags) {
        var candidates = new HashMap<ResourceLocation, List<ResourceLocation>>();
        byItem.keySet().forEach(item -> candidates.put(item, new ArrayList<>()));
        var relevantTags = new HashSet<>(byTag.keySet());
        relevantTags.addAll(dev.forgebound.api.v1.CoreApi.materialAliasTags());
        relevantTags.forEach(tag -> {
            for (var member : tags.getOrDefault(tag, Set.of())) {
                candidates.computeIfAbsent(member, ignored -> new ArrayList<>()).add(tag);
            }
        });
        var live = new HashSet<ResourceLocation>();
        candidates.forEach((item, memberships) -> {
            if (!BuiltInRegistries.ITEM.containsKey(item) || item.equals(ResourceLocation.withDefaultNamespace("air"))) return;
            var matches = matches(item,memberships.stream());
            var materials = dev.forgebound.api.v1.CoreApi.identifyInput(matches,item,catalog,memberships::contains);
            if (materials.size() == 1) live.add(materials.getFirst());
        });
        for (var sample : variantSamples(tag -> tags.getOrDefault(tag, Set.of()).stream())) {
            var item = BuiltInRegistries.ITEM.getKey(sample.getItem());
            var memberships = candidates.getOrDefault(item, List.of());
            var matches = matches(item,memberships.stream(),rule -> rule.acceptsState(sample));
            var materials = dev.forgebound.api.v1.CoreApi.identifyInput(matches,item,catalog,memberships::contains);
            if (materials.size() == 1) live.add(materials.getFirst());
        }
        return Set.copyOf(live);
    }

    List<ItemStack> variantSamples() {
        return variantSamples(tag -> BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, tag)).stream()
                .flatMap(values -> values.stream()).map(value -> BuiltInRegistries.ITEM.getKey(value.value())));
    }

    private List<ItemStack> variantSamples(Function<ResourceLocation,Stream<ResourceLocation>> tagItems) {
        var result = ItemStackLinkedSet.createTypeAndComponentsSet();
        for (var rule : rules) {
            if (!rule.enabled() || rule.componentValues().isEmpty()) continue;
            Stream.concat(rule.items().stream(), rule.tags().stream().flatMap(tagItems)).distinct()
                    .forEach(item -> result.addAll(MaterialComponentInputs.examples(rule,item)));
        }
        return List.copyOf(result);
    }

    List<MaterialInput> matches(ItemStack stack) {
        return matches(stack,stack.getTags().map(tag -> tag.location()));
    }

    List<MaterialInput> matches(ItemStack stack, Stream<ResourceLocation> tags) {
        return stack.isEmpty() ? List.of() : matches(BuiltInRegistries.ITEM.getKey(stack.getItem()),tags,rule -> rule.acceptsState(stack));
    }

    List<MaterialInput> matches(ResourceLocation item,java.util.stream.Stream<ResourceLocation> tags) {
        return matches(item,tags,rule -> rule.acceptsDefaultState(item));
    }

    private List<MaterialInput> matches(ResourceLocation item, java.util.stream.Stream<ResourceLocation> tags,
                                       java.util.function.Predicate<MaterialInput> state) {
        var matches = new TreeMap<Integer, MaterialInput>();
        for (var entry : byItem.getOrDefault(item,List.of()))
            if (state.test(entry.rule())) matches.put(entry.position(),entry.rule());
        if (!byTag.isEmpty()) {
            tags.forEach(tag -> {
                for (var entry : byTag.getOrDefault(tag,List.of()))
                    if (state.test(entry.rule())) matches.put(entry.position(),entry.rule());
            });
        }
        return List.copyOf(matches.values());
    }
}
