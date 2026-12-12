package dev.forgebound.metallurgy;

import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolves actual starting gear and the result of each accessible casting route. */
final class CastingPreviews {
    private record StackKey(ItemStack value) {
        @Override public int hashCode() { return 31*ItemStack.hashItemAndComponents(value)+value.getCount(); }
        @Override public boolean equals(Object other) { return other instanceof StackKey key && ItemStack.matches(value,key.value()); }
    }

    private record ResultKey(StackKey output,boolean replating) {}

    private CastingPreviews() {}

    static Map<ResourceLocation,List<MetallurgyContent.CastingPreview>> collect(ServerLevel level,
            List<RecipeHolder<CastingRecipe>> authored,List<RecipeHolder<CastingRecipe>> generated) {
        var index = new CastingRecipeIndex(authored, generated);

        var resolved = new LinkedHashMap<ResourceLocation,Map<ResultKey,Map<StackKey,ItemStack>>>();
        var shieldGroups = new java.util.LinkedHashSet<CastingRecipeIndex.Liquid>();
        var shields = new ArrayDeque<ItemStack>();
        var knownShields = new HashSet<StackKey>();
        for (var holder : index.recipes()) {
            var recipe = holder.value();
            if (recipe.treatsWorkpiece()) continue;
            var liquid = CastingRecipeIndex.Liquid.of(recipe);
            if (shield(recipe.result()) && recipe.mold().isPresent()) shieldGroups.add(liquid);
            for (var mold : samples(recipe)) {
                if (shield(mold) && shield(recipe.result()) && EquipmentContent.gearPartIds(mold).size()!=2) continue;
                var selected = index.select(liquid, mold);
                if (selected == null || !selected.id().equals(holder.id())) continue;
                rememberShield(resolve(level,selected,mold,resolved),knownShields,shields);
            }
        }
        while (!shields.isEmpty()) {
            var mold = shields.removeFirst();
            for (var liquid : shieldGroups) {
                var selected = index.select(liquid, mold);
                if (selected == null || !shield(selected.value().result())) continue;
                rememberShield(resolve(level,selected,mold,resolved),knownShields,shields);
            }
        }

        var results = new LinkedHashMap<ResourceLocation,List<MetallurgyContent.CastingPreview>>();
        resolved.forEach((id,variants) -> results.put(id,variants.entrySet().stream().map(entry ->
                new MetallurgyContent.CastingPreview(List.copyOf(entry.getValue().values()),entry.getKey().output().value(),
                        entry.getKey().replating(), net.neoforged.neoforge.fluids.FluidStack.EMPTY)).toList()));
        return results;
    }

    static Map<RecipeHolder<CastingRecipe>, List<MetallurgyContent.CastingPreview>> treatments(
            ServerLevel level, List<ItemStack> workpieces) {
        var previews = new LinkedHashMap<RecipeHolder<CastingRecipe>, List<MetallurgyContent.CastingPreview>>();
        CastingProcess.authored(level).filter(holder -> holder.value().treatsWorkpiece()).forEach(holder -> {
            var recipe = holder.value();
            for (var liquid : recipe.exampleLiquids()) {
                var shown = EnumSet.noneOf(ToolKind.class);
                for (var sample : workpieces) {
                    var kind = EquipmentContent.gearKind(sample);
                    if (shown.contains(kind)) continue;
                    var input = sample.copyWithCount(1);
                    if (recipe.treatment() == CastingRecipe.Treatment.POTION_RINSE) {
                        input.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.POISON));
                    }
                    if (CastingProcess.select(level, false, input, liquid) != recipe) continue;
                    var result = CastingProcess.output(level, recipe, input, liquid);
                    if (!result.isEmpty()) {
                        shown.add(kind);
                        previews.computeIfAbsent(holder, ignored -> new ArrayList<>())
                                .add(new MetallurgyContent.CastingPreview(List.of(input), result, false, liquid));
                    }
                }
            }
        });
        return previews;
    }

    static List<ItemStack> samples(CastingRecipe recipe) {
        return recipe.mold().map(mold -> Arrays.asList(mold.getItems())).orElse(List.of(ItemStack.EMPTY));
    }

    static ItemStack result(ServerLevel level,CastingRecipe recipe,ItemStack mold) {
        var output = CastingProcess.output(level,recipe,mold);
        if (!output.isEmpty()) CastingProcess.recordCharge(level,recipe,mold,output);
        return output;
    }

    private static ItemStack resolve(ServerLevel level,RecipeHolder<CastingRecipe> holder,ItemStack mold,
                                     Map<ResourceLocation,Map<ResultKey,Map<StackKey,ItemStack>>> resolved) {
        var output = result(level,holder.value(),mold);
        if (output.isEmpty()) return output;
        var key = new ResultKey(new StackKey(output),shield(mold) && shield(output));
        var inputs = resolved.computeIfAbsent(holder.id(),ignored -> new LinkedHashMap<>())
                .computeIfAbsent(key,ignored -> new LinkedHashMap<>());
        if (!mold.isEmpty()) inputs.putIfAbsent(new StackKey(mold),mold);
        return output;
    }

    private static void rememberShield(ItemStack output,HashSet<StackKey> known,ArrayDeque<ItemStack> pending) {
        if (shield(output) && EquipmentContent.gearPartIds(output).size()==2 && known.add(new StackKey(output))) pending.addLast(output);
    }

    private static boolean shield(ItemStack item) { return EquipmentContent.gearKind(item)==ToolKind.PLATE_SHIELD; }
}
