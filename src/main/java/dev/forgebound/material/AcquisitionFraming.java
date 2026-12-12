package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Uses the installed server saw's material values, batch calculations and matching rules.
 */
final class AcquisitionFraming {
    static final ResourceLocation FRAME = ResourceLocation.parse("framedblocks:frame");
    private static final AcquisitionResource SAW = AcquisitionResource.item("framedblocks:framing_saw");

    private record Feed(int value, int capacity) {
    }

    private record Slots(ItemStack[] slots) implements RecipeInput {
        @Override
        public ItemStack getItem(int i) {
            return slots[i];
        }

        @Override
        public int size() {
            return slots.length;
        }
    }

    private record Native(Method calculate, Method additives, Method material, Method inputCount, Method outputCount,
                          Method additiveCount, Method ingredient) {
        static Native bind(Class<?> recipe) throws ReflectiveOperationException {
            var calculation = recipe.getMethod("makeCraftingCalculation", RecipeInput.class, boolean.class);
            var batch = calculation.getReturnType();
            var additive = Class.forName(recipe.getPackageName() + ".FramingSawRecipeAdditive");
            return new Native(calculation, recipe.getMethod("getAdditives"), recipe.getMethod("getMaterialAmount"),
                    batch.getMethod("getInputCount"), batch.getMethod("getOutputCount"), batch.getMethod("getAdditiveCount", int.class),
                    additive.getMethod("ingredient"));
        }
    }

    private AcquisitionFraming() {
    }

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> graph,
                       AcquisitionStock stock, Function<Ingredient, List<AcquisitionStock.Sample>> ingredients,
                       AcquisitionRecipes.NativeRules machines) {
        if (!BuiltInRegistries.ITEM.containsKey(SAW.id())) return;
        var jobs = machines.jobs(FRAME);
        if (jobs.isEmpty()) return;
        var active = new HashMap<ResourceLocation, AcquisitionProcessSources.Job>();
        jobs.forEach(job -> active.put(job.id(), job));
        try {
            var type = Class.forName("xfacthd.framedblocks.common.crafting.FramingSawRecipeCache");
            var cache = type.getMethod("get", boolean.class).invoke(null, false);
            var value = type.getMethod("getMaterialValue", Item.class);
            var groups = new LinkedHashMap<Feed, List<AcquisitionStock.Sample>>();
            @SuppressWarnings("unchecked") var known = (Set<Item>) type.getMethod("getKnownItems").invoke(cache);
            for (var item : known.stream().sorted(Comparator.comparing(BuiltInRegistries.ITEM::getKey)).toList()) {
                var stack = item.getDefaultInstance();
                int units = (int) value.invoke(cache, item);
                if (units > 0 && !stack.isEmpty())
                    groups.computeIfAbsent(new Feed(units, stack.getMaxStackSize()), unused -> new ArrayList<>())
                            .add(new AcquisitionStock.Sample(AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(item)), stack));
            }
            @SuppressWarnings("unchecked") var enabled = (List<RecipeHolder<?>>) type.getMethod("getRecipes").invoke(cache);
            if (enabled.isEmpty()) return;
            var api = Native.bind(enabled.getFirst().value().getClass());
            for (var holder : enabled) {
                var job = active.get(holder.id());
                if (job == null || job.tier() == 0 || (int) api.material().invoke(holder.value()) <= 0) continue;
                var result = stock.sample(holder.value().getResultItem(server.registryAccess()));
                if (result == null) continue;
                var additives = new ArrayList<List<AcquisitionStock.Sample>>();
                for (var extra : (List<?>) api.additives().invoke(holder.value()))
                    additives.add(ingredients.apply((Ingredient) api.ingredient().invoke(extra)));
                if (additives.stream().anyMatch(List::isEmpty)) continue;
                for (var group : groups.values()) batch(server, graph, holder, job, result, additives, group, api);
            }
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            dev.forgebound.Forgebound.LOGGER.warn("Could not read the installed FramedBlocks saw calculation", unavailable);
        }
    }

    @SuppressWarnings("unchecked")
    private static void batch(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> graph, RecipeHolder<?> holder,
                              AcquisitionProcessSources.Job job, AcquisitionStock.Sample output, List<List<AcquisitionStock.Sample>> additives,
                              List<AcquisitionStock.Sample> group, Native api) throws ReflectiveOperationException {
        var slots = new Slots(new ItemStack[]{group.getFirst().stack(), ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY});
        var calc = api.calculate().invoke(holder.value(), slots, false);
        int required = (int) api.inputCount().invoke(calc);
        int products = (int) api.outputCount().invoke(calc);
        if (required < 1 || required > slots.getItem(0).getMaxStackSize() || products < 1 || products > output.stack().getMaxStackSize())
            return;
        var inputs = new ArrayList<AcquisitionRecipes.Input>();
        for (int i = 0; i < additives.size(); i++) {
            int count = (int) api.additiveCount().invoke(calc, i);
            var allowed = additives.get(i).stream().filter(s -> count > 0 && count <= s.stack().getMaxStackSize()).toList();
            if (allowed.isEmpty()) return;
            slots.slots()[i + 1] = allowed.getFirst().stack().copyWithCount(count);
            inputs.add(new AcquisitionRecipes.Input(allowed.stream().map(AcquisitionStock.Sample::resource).distinct().sorted().toList(), count, false));
        }
        var recipe = (Recipe<RecipeInput>) holder.value();
        var feeds = new ArrayList<AcquisitionResource>();
        for (var sample : group) {
            if (sample.resource().equals(output.resource())) continue;
            slots.slots()[0] = sample.stack().copyWithCount(required);
            if (recipe.matches(slots, server.overworld())) feeds.add(sample.resource());
        }
        if (feeds.isEmpty()) return;
        inputs.addFirst(new AcquisitionRecipes.Input(List.copyOf(feeds), required, false));
        inputs.add(AcquisitionRecipes.Input.keep(SAW, 1));
        AcquisitionProcessSources.emit(graph, job, inputs, Map.of(output.resource(), new AcquisitionProcessSources.Amount(products, products)),
                job.tier(), 0, "framing_saw/clean_frames");
    }
}
