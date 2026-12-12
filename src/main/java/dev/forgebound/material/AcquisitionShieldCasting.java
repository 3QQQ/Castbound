package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.metallurgy.CastingRecipe;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Stream;

/** Prices only shield states actually produced by the current cast and accepted by the native replating rule. */
final class AcquisitionShieldCasting {
    private record Liquid(Fluid fluid, DataComponentPatch components, boolean basin) {
        static Liquid of(CastingRecipe recipe) {
            return new Liquid(recipe.fluid().getFluid(), recipe.fluid().getComponentsPatch(), recipe.basin());
        }
    }
    private record Cast(RecipeHolder<CastingRecipe> holder, boolean generated) {
        boolean shield() { return isShield(holder.value().result()); }
    }
    private record Feed(AcquisitionResource resource, ItemStack sample) {}
    private record Operation(ResourceLocation recipe, AcquisitionResource feed) {}
    // Produced stacks are snapshots. Replating copies them before changing any components.
    private record ShieldState(ItemStack stack) {
        @Override public int hashCode() { return ItemStack.hashItemAndComponents(stack); }
        @Override public boolean equals(Object other) {
            return other instanceof ShieldState state && ItemStack.isSameItemSameComponents(stack, state.stack());
        }
    }

    static final class States {
        private final Map<ShieldState, AcquisitionResource> keys = new LinkedHashMap<>();

        AcquisitionResource key(ItemStack stack) {
            return keys.computeIfAbsent(new ShieldState(stack), ignored -> new AcquisitionResource(AcquisitionResource.Kind.SHIELD,
                    ResourceLocation.fromNamespaceAndPath("forgebound", "shield/" + keys.size())));
        }

        List<ItemStack> samples() { return keys.keySet().stream().map(ShieldState::stack).toList(); }
    }

    private final AcquisitionRecipes base;
    private final RegistryOps<JsonElement> ops;
    private final BiFunction<ItemStack, ItemStack, ItemStack> castShield;
    private final Map<Liquid, List<Cast>> casts = new LinkedHashMap<>();
    private final Map<ResourceLocation, Optional<AcquisitionRecipes.CastingCost>> costs = new HashMap<>();
    private final Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes = new LinkedHashMap<>();
    private final Set<Operation> processed = new HashSet<>();
    private final States states;
    private final Set<AcquisitionResource> discovered = new HashSet<>();
    private final ArrayDeque<Feed> shields = new ArrayDeque<>();

    private AcquisitionShieldCasting(AcquisitionRecipes base, HolderLookup.Provider registries,
                                     BiFunction<ItemStack, ItemStack, ItemStack> castShield, States states) {
        this.base = base;
        this.ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        this.castShield = castShield;
        this.states = states;
    }

    static AcquisitionRecipes append(AcquisitionRecipes base, RecipeManager manager, ResourceManager resources, HolderLookup.Provider registries,
                                     Stream<RecipeHolder<CastingRecipe>> defaults, BiFunction<ItemStack, ItemStack, ItemStack> castShield,
                                     States states) {
        if (base.castingBinding().isEmpty()) return base;
        var pricing = new AcquisitionShieldCasting(base, registries, castShield, states);
        MetallurgyContent.authoredCasting(manager, resources).forEach(holder -> pricing.add(holder, false));
        defaults.filter(holder -> manager.byKey(holder.id()).isEmpty()).forEach(holder -> pricing.add(holder, true));
        pricing.compile();
        if (pricing.routes.isEmpty()) return base;
        var graph = new HashMap<>(base.routes());
        pricing.routes.forEach((resource, paths) -> graph.put(resource, List.copyOf(paths)));
        return new AcquisitionRecipes(Map.copyOf(graph), base.tags(), base.clocheConfig(), base.castingBinding(),
                base.inversionKills(), base.deferredPotions());
    }

    private void add(RecipeHolder<CastingRecipe> holder, boolean generated) {
        casts.computeIfAbsent(Liquid.of(holder.value()), ignored -> new ArrayList<>()).add(new Cast(holder, generated));
    }

    private void compile() {
        var replates = new ArrayList<List<Cast>>();
        for (var group : casts.values()) {
            boolean acceptsShields = false;
            for (var cast : group) {
                if (!cast.shield() || cast.holder().value().mold().isEmpty()) continue;
                for (var sample : cast.holder().value().mold().orElseThrow().getItems()) {
                    if (isShield(sample)) {
                        acceptsShields = true;
                        continue;
                    }
                    var part = EquipmentContent.castPartId(sample);
                    if (part == null) continue;
                    var input = EquipmentContent.partId(sample) == null ? AcquisitionResource.item(part)
                            : new AcquisitionResource(AcquisitionResource.Kind.PART, part);
                    addRoute(group, new Feed(input, sample));
                }
            }
            if (acceptsShields) replates.add(group);
        }
        while (!shields.isEmpty()) {
            var feed = shields.removeFirst();
            for (var group : replates) addRoute(group, feed);
        }
    }

    private void addRoute(List<Cast> group, Feed feed) {
        var station = group.getFirst().holder().value();
        var input = new SingleRecipeInput(feed.sample());
        for (var candidate : group) {
            var holder = candidate.holder();
            var recipe = holder.value();
            if (!recipe.matches(station.basin(), input, station.fluid())) continue;
            if (!candidate.shield() || !recipe.fluid().getComponentsPatch().isEmpty()) return;
            if (candidate.generated() && feed.resource().kind() == AcquisitionResource.Kind.PART && !base.routes().containsKey(feed.resource())) return;
            var cost = costs.computeIfAbsent(holder.id(), ignored -> base.shieldCost(recipe, ops));
            if (cost.isEmpty() || !processed.add(new Operation(holder.id(), feed.resource()))) return;
            var result = castShield.apply(feed.sample(), recipe.result());
            if (!isShield(result) || EquipmentContent.gearPartIds(result).size() != 2) return;
            EquipmentContent.recordShieldCastCharge(result, recipe.fluid());
            var key = shieldKey(result);
            if (key.equals(feed.resource())) return;
            var metal = new AcquisitionResource(AcquisitionResource.Kind.FLUID, BuiltInRegistries.FLUID.getKey(recipe.fluid().getFluid()));
            var charged = List.of(new AcquisitionRecipes.Input(List.of(metal), recipe.fluid().getAmount(), false),
                    new AcquisitionRecipes.Input(List.of(feed.resource()), 1, !recipe.consumeMold()));
            var ids = EquipmentContent.gearPartIds(result);
            var operation = isShield(feed.sample()) ? "shield_replate" : "shield_cast";
            var basis = operation + "/" + EquipmentContent.gearDefinition(result) + "/" + ids.getFirst() + "/" + ids.getLast();
            var route = new AcquisitionRecipes.Route(holder.id(), charged, cost.orElseThrow().process(), result.getCount(), true,
                    Set.of(key), 0, cost.orElseThrow().tier(), result.getCount(), 0, basis);
            routes.computeIfAbsent(key, ignored -> new ArrayList<>()).add(route);
            return;
        }
    }

    private AcquisitionResource shieldKey(ItemStack shield) {
        var key = states.key(shield);
        if (discovered.add(key)) shields.addLast(new Feed(key, shield));
        return key;
    }

    private static boolean isShield(ItemStack item) {
        return !item.isEmpty() && EquipmentContent.gearKind(item) == ToolKind.PLATE_SHIELD;
    }
}
