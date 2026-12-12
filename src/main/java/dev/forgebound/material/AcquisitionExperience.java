package dev.forgebound.material;

import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.List;
import java.util.Map;

/** Points of player experience, distinct from any mod's fluid volume or experience levels. */
final class AcquisitionExperience {
    static final AcquisitionResource POINT = AcquisitionResource.item("minecraft:experience_orb").state("point");

    private AcquisitionExperience() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources, HolderLookup.Provider registries) {
        if (routes.containsKey(POINT)) return;
        var biomes = AcquisitionLaserDrill.availableBiomes(resources, registries);
        if (SigilAcquisitionSites.canSpawn(registries, biomes, ResourceLocation.withDefaultNamespace("creeper"))) {
            AcquisitionSpecialSupply.add(routes, ResourceLocation.withDefaultNamespace("sources/creeper_experience"), POINT,
                    List.of(), 5, 5, 1, 2, 0, "normal_creeper/player_kill/mob_loot");
        }
        // A thrown bottle awards 3 + two independent uniform rolls from 0 through 4.
        AcquisitionSpecialSupply.add(routes, ResourceLocation.withDefaultNamespace("sources/bottled_experience"), POINT,
                List.of(AcquisitionRecipes.Input.consume(AcquisitionResource.item("minecraft:experience_bottle"), 1)),
                3, 7, 1, 1, 0, "throw_experience_bottle");
    }
}
