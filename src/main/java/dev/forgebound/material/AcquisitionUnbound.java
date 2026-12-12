package dev.forgebound.material;

import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Mirrors the crusher's exact-before-tag selection with the tags being loaded. */
final class AcquisitionUnbound {
    static final ResourceLocation CRUSH = ResourceLocation.parse("unbound:crushing");
    static final ResourceLocation TAG_CRUSH = ResourceLocation.parse("unbound:crushing_by_tag");

    private AcquisitionUnbound() {}

    static void crushing(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> exact,
                         List<AcquisitionProcessSources.Job> tagRules, Function<JsonElement, List<AcquisitionResource>> items,
                         Function<JsonElement, AcquisitionRecipes.Product> product, Map<ResourceLocation, Set<ResourceLocation>> tags) {
        var selected = new HashSet<AcquisitionResource>();
        var byId = java.util.Comparator.comparing((AcquisitionProcessSources.Job job) -> job.id().toString());
        for (var job : exact.stream().sorted(byId).toList()) {
            var result = product.apply(job.recipe().get("result"));
            for (var raw : items.apply(job.recipe().get("ingredient"))) {
                if (selected.add(raw) && result != null) emit(routes, job, raw, result.resource(), result.count(), "crusher/exact");
            }
        }
        for (var job : tagRules.stream().sorted(byId).toList()) {
            var from = ResourceLocation.parse(job.recipe().get("from").getAsString());
            var to = ResourceLocation.parse(job.recipe().get("to").getAsString());
            int count = job.recipe().has("count") ? job.recipe().get("count").getAsInt() : 1;
            var family = from.getPath() + "/";
            for (var tag : tags.keySet().stream().filter(id -> id.getNamespace().equals(from.getNamespace()) && id.getPath().startsWith(family))
                    .sorted(java.util.Comparator.comparing(ResourceLocation::toString)).toList()) {
                var target = to.withPath(to.getPath() + "/" + tag.getPath().substring(family.length()));
                var outputs = tags.getOrDefault(target, Set.of());
                if (outputs.isEmpty()) continue;
                for (var item : tags.get(tag)) {
                    var raw = AcquisitionResource.item(item);
                    if (!selected.add(raw)) continue;
                    var output = preferred(outputs, item.getNamespace());
                    emit(routes, job, raw, AcquisitionResource.item(output), count, "crusher/tag/" + tag);
                }
            }
        }
    }

    private static ResourceLocation preferred(Set<ResourceLocation> outputs, String namespace) {
        for (var preferred : List.of(namespace, "minecraft", "unbound")) {
            for (var id : outputs) if (id.getNamespace().equals(preferred)) return id;
        }
        return outputs.iterator().next();
    }

    private static void emit(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionProcessSources.Job job,
                             AcquisitionResource input, AcquisitionResource output, int count, String evidence) {
        if (job.tier() == 0 || input.equals(output)) return;
        var inputs = List.of(new AcquisitionRecipes.Input(List.of(input), 1, false));
        AcquisitionProcessSources.emit(routes, job, inputs, Map.of(output, new AcquisitionProcessSources.Amount(count, count)),
                job.tier(), 0, evidence);
    }
}
