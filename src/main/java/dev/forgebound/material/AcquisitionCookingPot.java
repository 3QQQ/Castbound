package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

final class AcquisitionCookingPot {
    static final ResourceLocation COOKING = ResourceLocation.parse("farmersdelight:cooking");
    private static final ResourceLocation POT = ResourceLocation.parse("farmersdelight:cooking_pot");

    private AcquisitionCookingPot() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs,
                       Map<ResourceLocation, Recipe<?>> nativeRecipes, Function<JsonElement, List<AcquisitionResource>> items,
                       Function<JsonElement, AcquisitionRecipes.Product> product) {
        if (jobs.isEmpty() || !BuiltInRegistries.ITEM.containsKey(POT)) return;
        try {
            var container = nativeRecipes.get(jobs.getFirst().id()).getClass().getMethod("getOutputContainer");
            var remainders = Class.forName("vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity")
                    .getField("INGREDIENT_REMAINDER_OVERRIDES").get(null);
            for (var job : jobs) {
                var recipe = nativeRecipes.get(job.id());
                var output = product.apply(job.recipe().get("result"));
                if (job.tier() == 0 || output == null || !(job.recipe().get("ingredients") instanceof JsonArray ingredients)) continue;
                var vessel = (ItemStack) container.invoke(recipe);
                if (!vessel.getComponentsPatch().isEmpty()) continue;
                var inputs = new ArrayList<AcquisitionRecipes.Input>();
                var outputs = new LinkedHashMap<AcquisitionResource, AcquisitionProcessSources.Amount>();
                outputs.put(output.resource(), new AcquisitionProcessSources.Amount(output.count(), output.count()));
                for (var ingredient : ingredients) {
                    var choices = items.apply(ingredient).stream().filter(item -> !item.equals(output.resource())).toList();
                    if (choices.isEmpty()) break;
                    inputs.add(new AcquisitionRecipes.Input(choices, 1, false));
                    var returned = identicalRemainder(choices, (Map<?, ?>) remainders);
                    if (!returned.isEmpty()) {
                        var id = AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(returned.getItem()));
                        outputs.merge(id, new AcquisitionProcessSources.Amount(returned.getCount(), returned.getCount()), AcquisitionProcessSources.Amount::add);
                    }
                }
                if (inputs.size() != ingredients.size()) continue;
                if (!vessel.isEmpty()) {
                    var serving = AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(vessel.getItem()));
                    if (serving.equals(output.resource())) continue;
                    inputs.add(new AcquisitionRecipes.Input(List.of(serving), output.count(), false));
                }
                inputs.add(new AcquisitionRecipes.Input(List.of(AcquisitionResource.item(POT)), 1, true));
                outputs.keySet().removeIf(id -> inputs.stream().anyMatch(input -> input.resources().contains(id)));
                AcquisitionProcessSources.emit(routes, job, inputs, outputs, job.tier(), 0, "cooking_pot/heated");
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Recipes from other versions remain available in their own cooking pot.
        }
    }

    private static ItemStack identicalRemainder(List<AcquisitionResource> choices, Map<?, ?> remainders) {
        ItemStack common = ItemStack.EMPTY;
        for (var choice : choices) {
            var item = BuiltInRegistries.ITEM.get(choice.id());
            var stack = item.getDefaultInstance();
            var remainder = stack.hasCraftingRemainingItem() ? stack.getCraftingRemainingItem()
                    : remainders.get(item) instanceof Item fallback ? fallback.getDefaultInstance() : ItemStack.EMPTY;
            if (remainder.isEmpty() || !remainder.getComponentsPatch().isEmpty()) return ItemStack.EMPTY;
            if (common.isEmpty()) common = remainder;
            else if (!ItemStack.matches(common, remainder)) return ItemStack.EMPTY;
        }
        return common;
    }
}
