package dev.forgebound.processing;

import dev.forgebound.material.MaterialReload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Identity of the material data and the live recipe collection used by server-side consumers. */
public final class RecipeSource {
    private static final Map<ResourceManager, RecipeSource> ACTIVE = new WeakHashMap<>();
    private final UUID revision;
    private final Collection<RecipeHolder<?>> recipes;

    private RecipeSource(UUID revision, Collection<RecipeHolder<?>> recipes) {
        this.revision = revision;
        this.recipes = recipes;
    }

    public static RecipeSource current(ServerLevel level) {
        var resources = level.getServer().getResourceManager();
        var revision = MaterialReload.revision(resources);
        var recipes = level.getRecipeManager().getRecipes();
        var source = ACTIVE.get(resources);
        if (source == null || !source.revision.equals(revision) || source.recipes != recipes) {
            source = new RecipeSource(revision, recipes);
            ACTIVE.put(resources, source);
        }
        return source;
    }

    public UUID revision() { return revision; }
    public boolean sameRecipes(RecipeSource other) { return recipes == other.recipes; }
}
