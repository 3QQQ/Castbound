package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.Kind.CHEMICAL;
import static dev.forgebound.material.AcquisitionResource.Kind.FLUID;

/** Connects the native fission byproduct to the ordinary live chemical recipe graph. */
final class MekanismFissionSupply {
    private MekanismFissionSupply() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        if (!ModList.get().isLoaded("mekanismgenerators")) return;
        try {
            var config = Class.forName("mekanism.generators.common.config.MekanismGeneratorsConfig").getField("generators").get(null);
            var rate = config.getClass().getField("burnPerAssembly").get(config);
            if (((Number) rate.getClass().getMethod("get").invoke(rate)).longValue() <= 0) return;
            var inputs = new ArrayList<Input>();
            var setup = Map.of("fission_reactor_casing", 30, "fission_reactor_port", 4,
                    "fission_fuel_assembly", 1, "control_rod_assembly", 1);
            for (var part : setup.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                var id = ResourceLocation.fromNamespaceAndPath("mekanismgenerators", part.getKey());
                if (!BuiltInRegistries.ITEM.containsKey(id)) return;
                inputs.add(Input.keep(AcquisitionResource.item(id), part.getValue()));
            }
            inputs.add(Input.keep(new AcquisitionResource(FLUID, ResourceLocation.withDefaultNamespace("water")), 1000));
            inputs.add(Input.consume(new AcquisitionResource(CHEMICAL, id("fissile_fuel")), 1));
            AcquisitionSpecialSupply.add(routes, id("sources/fission/nuclear_waste"), new AcquisitionResource(CHEMICAL, id("nuclear_waste")),
                    inputs, 1, 1, 0, 4, 0, "formed_water_cooled_fission_reactor_3x4x3/one_waste_per_fuel");
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            dev.forgebound.Forgebound.LOGGER.debug("Mekanism fission acquisition is not available", unavailable);
        }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("mekanism", path); }
}
