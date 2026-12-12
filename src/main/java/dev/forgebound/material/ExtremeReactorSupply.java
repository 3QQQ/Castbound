package dev.forgebound.material;

import com.google.common.math.IntMath;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.Kind.FLUID;
import static dev.forgebound.material.AcquisitionResource.item;

/** Quotes the fuel and waste ports using Extreme Reactors' installed reaction and reactant mappings. */
final class ExtremeReactorSupply {
    private static final String MOD = "bigreactors";
    private static final String API = "it.zerono.mods.extremereactors.api.";
    private static final int MILLIBUCKETS = 1000;

    private ExtremeReactorSupply() {}

    private record Carrier(AcquisitionResource resource, int reactantUnits, int amount) {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        if (!ModList.get().isLoaded(MOD) || NativeLink.API.isEmpty()) return;
        var api = NativeLink.API.orElseThrow();
        try {
            var solids = (Map<?, ?>) api.solidMappings().invoke(null);
            var fluids = (Map<?, ?>) api.fluidMappings().invoke(null);
            for (var reaction : (List<?>) api.reactions().invoke(null)) {
                var fuel = api.source().invoke(reaction);
                var waste = api.product().invoke(reaction);
                var name = ResourceLocation.tryParse((String) api.reactantName().invoke(fuel));
                if (name == null || fuel.equals(waste)) continue;
                var fuels = new LinkedHashSet<Carrier>();
                addFuels(fuels, api, fuel, mappings(solids, fuel), false);
                addFuels(fuels, api, fuel, mappings(fluids, fuel), true);
                var wastes = new LinkedHashSet<Carrier>();
                addWastes(wastes, api, mappings(solids, waste), false);
                addWastes(wastes, api, mappings(fluids, waste), true);
                for (var from : fuels) for (var to : wastes) register(routes, name, from, to);
            }
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            LogUtils.getLogger().warn("Could not read the installed Extreme Reactors fuel and waste routes", unavailable);
        }
    }

    private static List<?> mappings(Map<?, ?> map, Object reactant) {
        return map.get(reactant) instanceof List<?> list ? list : List.of();
    }

    @SuppressWarnings("unchecked")
    private static void addFuels(LinkedHashSet<Carrier> fuels, NativeApi api, Object fuel, List<?> mappings, boolean fluid)
            throws ReflectiveOperationException {
        for (var mapping : mappings) {
            var tag = api.product().invoke(mapping);
            if (fluid) {
                var entries = BuiltInRegistries.FLUID.getTag((TagKey<Fluid>) tag);
                if (entries.isEmpty()) continue;
                for (var holder : entries.orElseThrow()) {
                    if (holder.value().defaultFluidState().isSource()) {
                        addFuel(fuels, api, fuel, new FluidStack(holder.value(), MILLIBUCKETS));
                    }
                }
            } else {
                var entries = BuiltInRegistries.ITEM.getTag((TagKey<Item>) tag);
                if (entries.isEmpty()) continue;
                for (var holder : entries.orElseThrow()) addFuel(fuels, api, fuel, holder.value().getDefaultInstance());
            }
        }
    }

    private static void addFuel(LinkedHashSet<Carrier> fuels, NativeApi api, Object fuel, Object stack)
            throws ReflectiveOperationException {
        boolean fluid = stack instanceof FluidStack;
        var mapping = (Optional<?>) (fluid ? api.fromFluid() : api.fromSolid()).invoke(null, stack);
        if (mapping.isEmpty()) return;
        var active = mapping.orElseThrow();
        if (!fuel.equals(api.product().invoke(active))) return;
        var resource = fluid ? fluid(((FluidStack) stack).getFluid()) : item(BuiltInRegistries.ITEM.getKey(((ItemStack) stack).getItem()));
        fuels.add(new Carrier(resource, (int) api.productAmount().invoke(active), (int) api.sourceAmount().invoke(active)));
    }

    private static void addWastes(LinkedHashSet<Carrier> wastes, NativeApi api, List<?> mappings, boolean fluid)
            throws ReflectiveOperationException {
        for (var mapping : mappings) {
            var stack = (fluid ? api.fluidStack() : api.solidStack()).invoke(null, mapping, 1);
            AcquisitionResource resource;
            if (stack instanceof FluidStack liquid && !liquid.isEmpty() && liquid.getFluid().defaultFluidState().isSource()) {
                resource = fluid(liquid.getFluid());
            } else if (stack instanceof ItemStack solid && !solid.isEmpty()) {
                resource = item(BuiltInRegistries.ITEM.getKey(solid.getItem()));
            } else continue;
            wastes.add(new Carrier(resource, (int) api.sourceAmount().invoke(mapping), (int) api.productAmount().invoke(mapping)));
        }
    }

    private static void register(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceLocation fuel,
                                 Carrier from, Carrier to) {
        if (from.resource().equals(to.resource()) || from.reactantUnits() < 1 || to.reactantUnits() < 1
                || from.amount() < 1 || to.amount() < 1) return;
        long batch = (long) from.reactantUnits() / IntMath.gcd(from.reactantUnits(), to.reactantUnits()) * to.reactantUnits();
        if (batch > 1_000_000) return;
        boolean fluidInput = from.resource().kind() == FLUID;
        boolean fluidOutput = to.resource().kind() == FLUID;
        boolean reinforced = fluidInput || fluidOutput;
        if (reinforced) batch *= Math.ceilDiv(MILLIBUCKETS, batch);
        long used = batch / from.reactantUnits() * from.amount();
        long produced = batch / to.reactantUnits() * to.amount();
        if (used > 1_000_000 || produced > 1_000_000) return;

        String variant = reinforced ? "reinforced_" : "basic_";
        var setup = new ArrayList<Input>();
        for (var part : List.of("controller", "controlrod", "fuelrod", "powertapfe_passive", "casing")) {
            var id = ResourceLocation.fromNamespaceAndPath(MOD, variant + "reactor" + part);
            if (!BuiltInRegistries.ITEM.containsKey(id)) return;
            setup.add(Input.keep(item(id), part.equals("casing") ? 21 : 1));
        }
        var inputPort = port(variant, fluidInput);
        var outputPort = port(variant, fluidOutput);
        if (!BuiltInRegistries.ITEM.containsKey(inputPort) || !BuiltInRegistries.ITEM.containsKey(outputPort)) return;
        setup.add(Input.keep(item(inputPort), 1));
        setup.add(Input.keep(item(outputPort), 1));
        setup.add(Input.consume(from.resource(), (int) used));
        AcquisitionSpecialSupply.add(routes, ResourceLocation.fromNamespaceAndPath(MOD, "sources/reactor/" + fuel.getPath()),
                to.resource(), AcquisitionRecipes.combineInputs(setup), (int) produced, produced, 0,
                reinforced ? 4 : 3, 0, "assembled_reactor/native_fuel_to_waste");
    }

    private static ResourceLocation port(String variant, boolean fluid) {
        return ResourceLocation.fromNamespaceAndPath(MOD, variant + "reactor" + (fluid ? "fluid" : "solid") + "accessport");
    }

    private static AcquisitionResource fluid(Fluid fluid) {
        return new AcquisitionResource(FLUID, BuiltInRegistries.FLUID.getKey(fluid));
    }

    private record NativeApi(Method reactions, Method source, Method product, Method sourceAmount, Method productAmount,
                             Method reactantName, Method solidMappings, Method fluidMappings, Method fromSolid, Method fromFluid,
                             Method solidStack, Method fluidStack) {
        static Optional<NativeApi> link() {
            try {
                var reactions = Class.forName(API + "reactor.ReactionsRegistry");
                var reactant = Class.forName(API + "reactor.Reactant");
                var mappings = Class.forName(API + "reactor.ReactantMappingsRegistry");
                var mapping = Class.forName(API + "IMapping");
                return Optional.of(new NativeApi(reactions.getMethod("getReactions"), mapping.getMethod("getSource"),
                        mapping.getMethod("getProduct"), mapping.getMethod("getSourceAmount"), mapping.getMethod("getProductAmount"),
                        reactant.getMethod("getName"), mappings.getMethod("getToSolidMap"), mappings.getMethod("getToFluidMap"),
                        mappings.getMethod("getFromSolid", ItemStack.class), mappings.getMethod("getFromFluid", FluidStack.class),
                        mappings.getMethod("getSolidStackFrom", mapping, int.class), mappings.getMethod("getFluidStackFrom", mapping, int.class)));
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                LogUtils.getLogger().warn("Could not link the Extreme Reactors reactor API", unavailable);
                return Optional.empty();
            }
        }
    }

    private static final class NativeLink { private static final Optional<NativeApi> API = NativeApi.link(); }
}
