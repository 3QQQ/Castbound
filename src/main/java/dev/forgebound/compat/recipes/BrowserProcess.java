package dev.forgebound.compat.recipes;

import dev.forgebound.api.v1.ForgeboundApi;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Optional;

/** Supplies a native add-on recipe's display row to both recipe browsers. */
public interface BrowserProcess {
    BrowserRecipe.Category browserCategory();
    List<BrowserRecipe> browserRecipes(ServerLevel level, ResourceLocation id);
    /** Older integrations that only supply display rows have no typed machine cycle. */
    default int processTicks() { return 0; }
    default Optional<ForgeboundApi.HeatRange> processHeat() { return Optional.empty(); }
}
