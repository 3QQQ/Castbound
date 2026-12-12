package dev.forgebound.material;

import com.google.gson.JsonElement;
import dev.forgebound.api.v1.CoreApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.PartCastingDefaults;
import dev.forgebound.equipment.PartRecipe;
import dev.forgebound.processing.ProcessRecipeOrder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.crafting.Recipe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** Resolves declared builder recipes using the prepared item tags and the live material-input priorities. */
final class AcquisitionPartBuilding {
    static final ResourceLocation SERIALIZER = ResourceLocation.parse("forgebound:part_building");
    private static final AcquisitionResource BUILDER = AcquisitionResource.item(ResourceLocation.parse("forgebound:part_builder"));

    private record Candidate(AcquisitionProcessSources.Job job, PartRecipe recipe, AcquisitionResource result,
                             List<AcquisitionResource> materials, int priority) {}
    private record Payment(AcquisitionResource input, int count) {}

    private AcquisitionPartBuilding() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs,
                       Map<ResourceLocation, Recipe<?>> recipes, ResourceManager resources, AcquisitionStock stock,
                       Map<ResourceLocation, Set<ResourceLocation>> tags, Function<JsonElement, List<AcquisitionResource>> items) {
        if (jobs.isEmpty()) return;
        var profiles = new HashMap<ResourceLocation, PartCastingDefaults.Profile>();
        var packs = new PackData(resources);
        packs.read("forgebound/part_casting", PartCastingDefaults.Profile.CODEC)
                .forEach((id, entry) -> profiles.put(id, entry.value()));
        var registeredParts = EquipmentContent.nativeParts();
        var inputs = MaterialReload.materialInputRules(resources).values().stream().toList();
        var materialIndex = new MaterialInputIndex(inputs);
        var files = FileToIdConverter.json("forgebound/materials");
        var known = new HashSet<ResourceLocation>();
        files.listMatchingResources(resources).keySet().forEach(path -> known.add(files.fileToId(path)));
        inputs.stream().filter(MaterialInput::enabled).filter(rule -> rule.definition().isPresent()).forEach(rule -> known.add(rule.material()));
        var byItem = new HashMap<ResourceLocation, List<ResourceLocation>>();
        var builders = new LinkedHashMap<String, List<Candidate>>();
        for (var job : jobs) {
            if (!(recipes.get(job.id()) instanceof PartRecipe part) || EquipmentContent.partRole(part.result()) != part.outputRole()) continue;
            var result = stock.part(part.result());
            ResourceLocation material;
            if (result == null) {
                var id = BuiltInRegistries.ITEM.getKey(part.result().getItem());
                var definition = registeredParts.get(id);
                if (definition == null || !part.result().getComponentsPatch().isEmpty()) continue;
                result = AcquisitionResource.item(id);
                material = definition.material();
            } else {
                material = stock.definition(result.id()).material();
            }
            var form = new PartCastingDefaults.StockForm(part.patternId(), material);
            if (!PartRecipe.allowsCastStock(resources, job.id()) && PartCastingDefaults.declaredCastingOnly(profiles, form,
                    id -> registeredParts.containsKey(id) ? registeredParts.get(id) : stock.definition(id))) continue;
            var raw = items.apply(job.recipe().get("material"));
            if (part.requiredMaterial().isPresent()) {
                var required = List.of(part.requiredMaterial().orElseThrow());
                raw = raw.stream().filter(input -> byItem.computeIfAbsent(input.id(), id -> CoreApi.identifyInput(
                        materialIndex.matches(id, tags.entrySet().stream().filter(entry -> entry.getValue().contains(id)).map(Map.Entry::getKey)),
                        id, known, tag -> tags.getOrDefault(tag, Set.of()).contains(id))).equals(required)).toList();
            }
            if (!raw.isEmpty()) builders.computeIfAbsent(part.patternId(), unused -> new ArrayList<>())
                    .add(new Candidate(job, part, result, raw, packs.recipePriority(job.id())));
        }
        builders.forEach((pattern, candidates) -> {
            var mold = PartRecipe.patternStack(pattern);
            if (mold.isEmpty()) return;
            var template = AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(mold.getItem()));
            var matches = new HashMap<Payment, Optional<Candidate>>();
            for (var candidate : candidates) {
                if (candidate.job().tier() == 0) continue;
                var material = candidate.materials().stream().filter(input -> !input.equals(candidate.result()) && matches.computeIfAbsent(
                        new Payment(input, candidate.recipe().count()), payment -> ProcessRecipeOrder.uniqueHighest(candidates,
                                choice -> choice.recipe().count() <= payment.count() && choice.materials().contains(payment.input()),
                                Candidate::priority)).orElse(null) == candidate).toList();
                if (material.isEmpty()) continue;
                var recipe = candidate.recipe();
                var cost = List.of(new AcquisitionRecipes.Input(material, recipe.count(), false),
                        new AcquisitionRecipes.Input(List.of(template), 1, true), new AcquisitionRecipes.Input(List.of(BUILDER), 1, true));
                var products = new LinkedHashMap<AcquisitionResource, AcquisitionProcessSources.Amount>();
                products.put(candidate.result(), new AcquisitionProcessSources.Amount(1, 1));
                recipe.byproduct().filter(stack -> !stack.isEmpty() && stack.getComponentsPatch().isEmpty()).ifPresent(stack -> {
                    var byproduct = AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(stack.getItem()));
                    if (!material.contains(byproduct)) products.merge(byproduct,
                            new AcquisitionProcessSources.Amount(stack.getCount(), stack.getCount()), AcquisitionProcessSources.Amount::add);
                });
                AcquisitionProcessSources.emit(routes, candidate.job(), cost, products, candidate.job().tier(), 0, "part_builder/" + pattern);
            }
        });
    }
}
