package dev.forgebound.material;

import dev.forgebound.compat.BuiltInCompatibilityPacks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;

/** A powered native intake supplies ambient air without consuming a physical input. */
final class TfmgAirSupply {
    private static final ResourceLocation INTAKE = ResourceLocation.parse("tfmg:air_intake");
    private static final ResourceLocation AIR = ResourceLocation.parse("tfmg:air");

    private TfmgAirSupply() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        if (!BuiltInCompatibilityPacks.isVersion("tfmg", "1.3.3a-community")
                || !BuiltInRegistries.ITEM.containsKey(INTAKE) || !BuiltInRegistries.FLUID.containsKey(AIR)) return;
        AcquisitionSpecialSupply.add(routes, INTAKE.withPrefix("sources/"), new AcquisitionResource(AcquisitionResource.Kind.FLUID, AIR),
                List.of(AcquisitionRecipes.Input.keep(AcquisitionResource.item(INTAKE), 1)),
                1000, 1000, 1, 2, 0, "powered_native_air_intake/ambient_air_per_bucket");
    }
}
