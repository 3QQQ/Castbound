package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Adapts the live part-production rules to the recipe, guide and creative views. */
public final class WorkshopSources {
    public record Forming(ResourceLocation id, String pattern, List<ItemStack> inputs, int count,
                          ItemStack result, ItemStack byproduct, boolean generated, boolean singleBatchTransfer) {}

    private static final Map<String, ToolPattern> PATTERNS = Arrays.stream(ToolPattern.values())
            .collect(java.util.stream.Collectors.toUnmodifiableMap(ToolPattern::getSerializedName, pattern -> pattern));
    private final ServerLevel level;
    private final PartProduction production;
    private final Map<ResourceLocation, List<ItemStack>> byMaterial = new HashMap<>();
    private final Map<ResourceLocation, List<ItemStack>> variantsByMaterial = new HashMap<>();
    private final Map<PartRecipe, RecipeHolder<PartRecipe>> authored = new IdentityHashMap<>();
    private List<Forming> forming;

    public WorkshopSources(ServerLevel level) {
        this.level = level;
        production = PartProduction.current(level);
        BuiltInRegistries.ITEM.stream().map(item -> item.getDefaultInstance()).forEach(input -> index(input, false));
        MaterialReload.variantInputSamples(level.getServer().getResourceManager()).forEach(input -> index(input, true));
        for (var holder : level.getRecipeManager().getAllRecipesFor(PartStationContent.PART_RECIPE.get())) {
            authored.put(holder.value(), holder);
        }
    }

    private void index(ItemStack input, boolean variant) {
        var materials = ForgeboundApi.identify(level, input);
        if (materials.size() != 1) return;
        var material = materials.getFirst();
        var stocks = byMaterial.computeIfAbsent(material, ignored -> new ArrayList<>());
        if (!variant || stocks.stream().noneMatch(stock -> ItemStack.isSameItemSameComponents(stock, input))) stocks.add(input);
        if (variant) variantsByMaterial.computeIfAbsent(material,ignored -> new ArrayList<>()).add(input);
    }

    public List<ItemStack> options(WorkshopDefaults.Plan plan) {
        return byMaterial.getOrDefault(plan.definition().material(), List.of()).stream()
                .filter(input -> produces(PATTERNS.get(plan.pattern()), input, plan.count(), plan.part(), true))
                .toList();
    }

    public List<ItemStack> options(PartRecipe recipe) {
        var holder = authored.get(recipe);
        if (holder == null) return List.of();
        return Arrays.stream(recipe.material().getItems())
                .filter(input -> produces(recipe.pattern(), input, recipe.count(), holder.id(), false))
                .toList();
    }

    private boolean produces(ToolPattern pattern, ItemStack input, int count, ResourceLocation id, boolean generated) {
        var chosen = production.resolve(level, pattern, input.copyWithCount(count)).work();
        return chosen != null && chosen.generated() == generated && chosen.id().equals(id);
    }

    public List<Forming> forming() {
        if (forming != null) return forming;
        var rows = new ArrayList<Forming>();
        authored.values().stream().sorted(Comparator.comparing(RecipeHolder::id)).forEach(holder -> {
            var inputs = options(holder.value());
            if (!inputs.isEmpty()) rows.add(route(holder.value().patternId(), PartProduction.authored(holder), inputs));
        });
        var plans = MaterialReload.workshop(level.getServer().getResourceManager());
        plans.values().stream().sorted(Comparator.comparing(WorkshopDefaults.Plan::part)).forEach(plan -> {
            var inputs = options(plan);
            if (!inputs.isEmpty()) rows.add(route(plan.pattern(), PartProduction.generated(plan), inputs));
        });
        return forming = List.copyOf(rows);
    }

    private Forming route(String pattern, PartProduction.Work work, List<ItemStack> inputs) {
        var template = PATTERNS.get(pattern);
        boolean singleBatch = inputs.stream().anyMatch(input -> production.changesWithMoreStock(level, template, input, work));
        return new Forming(work.id(), pattern, inputs, work.count(), work.result(), work.byproduct(), work.generated(), singleBatch);
    }

    public Map<ResourceLocation, List<ResourceLocation>> registeredItemsByMaterial() {
        var ids = new HashMap<ResourceLocation, List<ResourceLocation>>();
        byMaterial.forEach((material, inputs) -> ids.put(material, inputs.stream()
                .map(input -> BuiltInRegistries.ITEM.getKey(input.getItem())).distinct().sorted().toList()));
        return Map.copyOf(ids);
    }

    Map<ResourceLocation,List<ItemStack>> variantsByMaterial() {
        var variants = new HashMap<ResourceLocation,List<ItemStack>>();
        variantsByMaterial.forEach((material, inputs) -> variants.put(material, List.copyOf(inputs)));
        return Map.copyOf(variants);
    }
}
