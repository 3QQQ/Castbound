package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.PackData;
import dev.forgebound.processing.ProcessRecipeOrder;
import dev.forgebound.processing.RecipeSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** The part builder's pattern and stock lookup, shared by the station and recipe views. */
final class PartProduction {
    private static final Map<MinecraftServer, PartProduction> SERVERS = new WeakHashMap<>();
    private static final int[] NO_THRESHOLDS = {};

    record Work(ResourceLocation id, ItemStack result, ItemStack byproduct, int count, boolean generated) {}
    private record Candidate(RecipeHolder<PartRecipe> holder, int priority, boolean usable) {}
    record Selection(Work work, boolean needsCasting) {
        static final Selection NONE = new Selection(null, false);
        private static final Selection CAST = new Selection(null, true);
    }

    private final RecipeSource source;
    private final ResourceManager resources;
    private final Map<ToolPattern, List<Candidate>> byPattern = new EnumMap<>(ToolPattern.class);
    private final Map<ToolPattern, int[]> thresholds = new EnumMap<>(ToolPattern.class);
    private final Map<ResourceLocation, WorkshopDefaults.Plan> plans;

    private PartProduction(ServerLevel level, ResourceManager resources, RecipeSource source) {
        this.source = source;
        this.resources = resources;
        plans = MaterialReload.workshop(resources);
        var packs = new PackData(resources);
        for (var holder : level.getRecipeManager().getAllRecipesFor(PartStationContent.PART_RECIPE.get())) {
            var recipe = holder.value();
            if (recipe.allowedAtBuilder(resources, holder.id())) {
                byPattern.computeIfAbsent(recipe.pattern(), ignored -> new ArrayList<>())
                        .add(new Candidate(holder, packs.recipePriority(holder.id()), recipe.hasValidOutput(resources)));
            }
        }
        byPattern.forEach((pattern, candidates) -> thresholds.put(pattern, candidates.stream().filter(Candidate::usable)
                .mapToInt(candidate -> candidate.holder().value().count()).distinct().toArray()));
    }

    boolean changesWithMoreStock(ServerLevel level, ToolPattern pattern, ItemStack stock, Work work) {
        return ProcessRecipeOrder.changesWithMoreStock(stock, work.count(), thresholds.getOrDefault(pattern, NO_THRESHOLDS), stacked -> {
            var other = resolve(level, pattern, stacked).work();
            return other != null && other.generated() == work.generated() && other.id().equals(work.id());
        });
    }

    static PartProduction current(ServerLevel level) {
        var server = level.getServer();
        var source = RecipeSource.current(level);
        var existing = SERVERS.get(server);
        if (existing != null && existing.source == source) return existing;
        var current = new PartProduction(level, server.getResourceManager(), source);
        SERVERS.put(server, current);
        return current;
    }

    Selection resolve(ServerLevel level, ToolPattern pattern, ItemStack input) {
        if (pattern == null || input.isEmpty()) return Selection.NONE;
        var matched = byPattern.getOrDefault(pattern, List.of()).stream()
                .filter(candidate -> candidate.holder().value().acceptsInput(input, level)).toList();
        if (!matched.isEmpty()) {
            return ProcessRecipeOrder.uniqueHighest(matched,
                    candidate -> candidate.usable() && input.getCount() >= candidate.holder().value().count(), Candidate::priority)
                    .map(candidate -> new Selection(authored(candidate.holder()), false)).orElse(Selection.NONE);
        }

        var materials = ForgeboundApi.identify(level, input);
        if (materials.size() != 1) return Selection.NONE;
        var material = materials.getFirst();
        String shape = pattern.getSerializedName();
        if (MaterialReload.requiresPartCasting(resources, shape, material)) return Selection.CAST;
        var plan = plans.get(WorkshopDefaults.partId(shape, material));
        return plan == null || input.getCount() < plan.count() ? Selection.NONE : new Selection(generated(plan), false);
    }

    static Work authored(RecipeHolder<PartRecipe> holder) {
        var recipe = holder.value();
        return new Work(holder.id(), recipe.result(), recipe.byproduct().orElse(ItemStack.EMPTY), recipe.count(), false);
    }

    static Work generated(WorkshopDefaults.Plan plan) {
        return new Work(plan.part(), new ToolPart(plan.part(), plan.definition(), true).asItem(), ItemStack.EMPTY, plan.count(), true);
    }
}
