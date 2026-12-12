package dev.forgebound.metallurgy;

import dev.forgebound.material.MaterialReload;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.processing.RecipeSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Stream;

/** Shared recipe and result rules for the two classic casting stations and their previews. */
final class CastingProcess {
    private record Snapshot(RecipeSource source, CastingRecipeIndex index, Set<RecipeHolder<CastingRecipe>> authored,
                            List<RecipeHolder<CastingRecipe>> defaults) {}

    private static final Map<ResourceManager, Snapshot> ACTIVE = new WeakHashMap<>();

    private CastingProcess() {}

    static Stream<RecipeHolder<CastingRecipe>> authored(Level level) {
        return MetallurgyContent.authoredCasting(level).stream().filter(holder -> holder.value().hasLiquid());
    }

    private static Snapshot current(ServerLevel level) {
        var resources = level.getServer().getResourceManager();
        var source = RecipeSource.current(level);
        var snapshot = ACTIVE.get(resources);
        if (snapshot == null || snapshot.source() != source) {
            var authored = MetallurgyContent.authoredCasting(level);
            var manager = level.getRecipeManager();
            var defaults = Stream.concat(MaterialReload.equipmentCasts(resources), NuggetRecipes.current(level).casts().stream())
                    .filter(holder -> !holder.value().basin() && manager.byKey(holder.id()).isEmpty()).toList();
            snapshot = new Snapshot(source, new CastingRecipeIndex(authored, defaults), Set.copyOf(authored), defaults);
            ACTIVE.put(resources, snapshot);
        }
        return snapshot;
    }

    static Stream<RecipeHolder<CastingRecipe>> unshadowedDefaults(ServerLevel level) {
        var snapshot = current(level);
        return snapshot.defaults().stream().filter(holder -> {
            var recipe = holder.value();
            return CastingPreviews.samples(recipe).stream().anyMatch(mold -> !shadowed(snapshot, recipe, mold));
        });
    }

    static boolean acceptsMold(Level level, boolean basin, ItemStack stack) {
        if (level == null || stack.isEmpty()) return false;
        if (level instanceof ServerLevel server) return current(server).index().acceptsMold(basin, stack);
        var input = new SingleRecipeInput(stack);
        return authored(level).anyMatch(holder ->
                holder.value().basin() == basin && holder.value().matches(input, level));
    }

    static boolean shadowed(ServerLevel level, CastingRecipe recipe, ItemStack mold) {
        return shadowed(current(level), recipe, mold);
    }

    private static boolean shadowed(Snapshot snapshot, CastingRecipe recipe, ItemStack mold) {
        var winner = snapshot.index().select(CastingRecipeIndex.Liquid.of(recipe), mold);
        return winner != null && snapshot.authored().contains(winner);
    }

    static CastingRecipe select(Level level, boolean basin, ItemStack mold, FluidStack liquid) {
        if (level == null || liquid.isEmpty()) return null;
        if (level instanceof ServerLevel server) {
            var match = current(server).index().select(basin, mold, liquid);
            return match == null ? null : match.value();
        }
        var input = new SingleRecipeInput(mold);
        return authored(level).map(RecipeHolder::value)
                .filter(recipe -> recipe.matches(basin, input, liquid)).findFirst().orElse(null);
    }

    static ItemStack output(Level level, CastingRecipe recipe, ItemStack mold) {
        return EquipmentContent.castingResult(level, mold, recipe.result());
    }

    static ItemStack output(Level level, CastingRecipe recipe, ItemStack mold, FluidStack liquid) {
        return recipe.treatsWorkpiece() ? recipe.treat(mold, liquid) : output(level, recipe, mold);
    }

    static void recordCharge(Level level, CastingRecipe recipe, ItemStack mold, ItemStack output) {
        if (!recipe.treatsWorkpiece() && level instanceof ServerLevel server) {
            EquipmentContent.recordCastCharge(server, mold, output, recipe.fluid());
        }
    }

}
