package dev.forgebound.material;

import com.google.gson.JsonElement;
import dev.forgebound.equipment.CastCharge;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.PartCastingDefaults;
import dev.forgebound.equipment.PartRecipe;
import dev.forgebound.metallurgy.CastingRecipe;
import dev.forgebound.metallurgy.MeltingRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Projects only existing production routes which can supply the requested recyclable part state. */
final class AcquisitionPartRecycling {
    private static final ResourceLocation PRESS = ResourceLocation.parse("forgebound_engineering:pressing");
    private final Map<ResourceLocation, PartCastingDefaults.Profile> profiles = new HashMap<>();
    private final Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes;
    private final RecipeManager manager;
    private final HolderLookup.Provider registries;
    private final AcquisitionStock stock;
    private final Map<ChargeLimit, Integer> limits = new HashMap<>();

    private record ChargeLimit(ResourceLocation part, ResourceLocation fluid, int paid) {}

    AcquisitionPartRecycling(ResourceManager resources, RecipeManager manager, HolderLookup.Provider registries,
                              AcquisitionStock stock, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        this.routes = routes;
        this.manager = manager;
        this.registries = registries;
        this.stock = stock;
        new PackData(resources).read("forgebound/part_casting", PartCastingDefaults.Profile.CODEC)
                .forEach((id, entry) -> profiles.put(id, entry.value()));
    }

    List<AcquisitionResource> sources(MeltingRecipe melt, JsonElement rawIngredient) {
        if (!(rawIngredient instanceof com.google.gson.JsonObject predicate) || !melt.fluid().getComponentsPatch().isEmpty()) return List.of();
        var inputs = new ArrayList<AcquisitionResource>();
        var fluid = BuiltInRegistries.FLUID.getKey(melt.fluid().getFluid());
        for (var part : stock.ingredient(predicate)) {
            if (part.kind() != AcquisitionResource.Kind.PART) continue;
            var id = part.id();
            var key = ResourceLocation.fromNamespaceAndPath("forgebound", "recovery/" + id.getNamespace() + "/" + id.getPath().length()
                    + "/" + id.getPath() + "/" + fluid.getNamespace() + "/" + fluid.getPath() + "/" + melt.fluid().getAmount());
            var qualified = new AcquisitionResource(AcquisitionResource.Kind.RECYCLABLE_PART, key);
            var producers = routes.get(qualified);
            if (producers == null) {
                producers = routes.getOrDefault(part, List.of()).stream().filter(route -> supplies(melt, part, route))
                        .map(route -> new AcquisitionRecipes.Route(route.id(), route.inputs(), route.process(), route.products(), route.machine(),
                                Set.of(qualified), route.usageTicks(), route.minimumTier(), route.expectedProducts(), route.operationUnits(), route.conditions()))
                        .toList();
                routes.put(qualified, producers);
            }
            if (!producers.isEmpty()) inputs.add(qualified);
        }
        return List.copyOf(inputs);
    }

    private boolean supplies(MeltingRecipe melt, AcquisitionResource part, AcquisitionRecipes.Route route) {
        var producer = manager.byKey(route.id()).orElse(null);
        if (producer == null) return false;
        var recipe = producer.value();
        var stack = recipe.getResultItem(registries);
        if (!part.equals(stock.part(stack)) || !melt.ingredient().test(stack) || route.expectedProducts() != stack.getCount()) return false;
        if (recipe instanceof CastingRecipe cast) {
            if (!FluidStack.isSameFluidSameComponents(cast.fluid(), melt.fluid())) return false;
            var fluid = BuiltInRegistries.FLUID.getKey(cast.fluid().getFluid());
            var resource = new AcquisitionResource(AcquisitionResource.Kind.FLUID, fluid);
            if (route.inputs().stream().noneMatch(input -> !input.retained() && input.count() >= cast.fluid().getAmount()
                    && input.expectedCount() >= cast.fluid().getAmount() && input.resources().equals(List.of(resource)))) return false;
            int paid = CastCharge.amountPerItem(cast.fluid().getAmount(), stack.getCount());
            var limit = new ChargeLimit(part.id(), fluid, paid);
            int amount = limits.computeIfAbsent(limit, candidate -> PartCastingDefaults.declaredChargeLimit(profiles,
                    candidate.part(), candidate.fluid(), candidate.paid()));
            return amount > 0 && melt.acceptsCharge(new CastCharge(fluid, amount));
        }
        return (recipe instanceof PartRecipe || PRESS.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer())))
                && EquipmentContent.castCharge(stack) == null && melt.acceptsCharge(null);
    }
}
