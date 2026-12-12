package dev.forgebound.material;

import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

import java.util.*;

/**
 * Completes fixed crafting recipes against the final tags and the stacks actually supplied in this pack.
 */
final class AcquisitionTableRecipes {
    private record Option(ItemStack sample, List<AcquisitionRecipes.Input> inputs, boolean original, boolean spent) {
    }

    private final MinecraftServer server;
    private final AcquisitionStock stock;
    private final Map<Item, ItemStack> defaults = new IdentityHashMap<>();
    private final Map<Ingredient, List<AcquisitionStock.Sample>> choices = new HashMap<>();
    private final Map<Ingredient, Boolean> changes = new HashMap<>();
    private final Map<AcquisitionResource, List<AcquisitionRecipes.Route>> additions = new HashMap<>();
    private final Map<AcquisitionResource, Set<ResourceLocation>> replaced = new HashMap<>();
    private final Set<AcquisitionResource> masters = new HashSet<>();
    private static final Map<Class<?>, Boolean> FIXED = new java.util.concurrent.ConcurrentHashMap<>();

    private AcquisitionTableRecipes(MinecraftServer server) {
        this.server = server;
        stock = new AcquisitionStock(server.getResourceManager(), RegistryOps.create(JsonOps.INSTANCE, server.registryAccess()));
    }

    static boolean fixed(Recipe<?> recipe) {
        var serializer = recipe.getSerializer();
        if (serializer != RecipeSerializer.SHAPED_RECIPE && serializer != RecipeSerializer.SHAPELESS_RECIPE)
            return false;
        return FIXED.computeIfAbsent(recipe.getClass(), type -> {
            try {
                var owner = type.getMethod("assemble", CraftingInput.class, HolderLookup.Provider.class).getDeclaringClass();
                var matcher = type.getMethod("matches", CraftingInput.class, net.minecraft.world.level.Level.class).getDeclaringClass();
                var leftovers = type.getMethod("getRemainingItems", RecipeInput.class).getDeclaringClass();
                return (owner == ShapedRecipe.class || owner == ShapelessRecipe.class) && matcher == owner
                        && (leftovers.isInterface() || leftovers == owner);
            } catch (NoSuchMethodException ignored) {
                return false;
            }
        });
    }

    static AcquisitionRecipes append(MinecraftServer server, AcquisitionRecipes base, AcquisitionRecipes.NativeRules machines) {
        var table = new AcquisitionTableRecipes(server);
        var sorted = server.getRecipeManager().getRecipes().stream().filter(h -> fixed(h.value())).sorted(Comparator.comparing(RecipeHolder::id)).toList();
        table.stock.index(sorted, server.registryAccess());
        var configured = machines.bindings().keySet();
        var requested = net.minecraft.world.item.ItemStackLinkedSet.createTypeAndComponentsSet();
        var filters = new HashSet<Ingredient>();
        for (var holder : sorted)
            for (var slot : holder.value().getIngredients())
                if (filters.add(slot) && !slot.isSimple())
                    for (var sample : slot.getItems())
                        if (!sample.isEmpty() && !sample.getComponentsPatch().isEmpty()) requested.add(sample);
        AcquisitionEnchanting.append(server, table.stock, requested, table.additions, machines);
        AcquisitionSpecialSupply.sunCrystals(server, table.stock, requested, table.additions);
        AcquisitionNatureAura.bottles(server, table.stock, table.additions);
        var seen = new HashSet<ResourceLocation>();
        base.routes().values().forEach(rows -> rows.forEach(r -> seen.add(r.id())));
        for (var holder : sorted) {
            var recipe = (CraftingRecipe) holder.value();
            if (configured.contains(BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer()))) continue;
            var result = recipe.getResultItem(server.registryAccess());
            var raw = recipe.getIngredients();
            if (seen.contains(holder.id()) && result.getComponentsPatch().isEmpty() && raw.stream().noneMatch(table::changed))
                continue;
            var product = table.stock.sample(result);
            if (product == null || result.getCount() > result.getMaxStackSize()) continue;
            table.craft(holder.id(), recipe, product.resource(), result);
        }
        AcquisitionFraming.append(server, table.additions, table.stock, table::choices, machines);
        AcquisitionCopySources.append(server, table.masters, table.additions);
        return table.publish(base);
    }

    private boolean changed(Ingredient ingredient) {
        return ingredient != Ingredient.EMPTY && changes.computeIfAbsent(ingredient, value -> Arrays.stream(value.getItems())
                .anyMatch(s -> !s.getComponentsPatch().isEmpty() || !stock.variants(s.getItem()).isEmpty()
                        || s.isDamageableItem() && s.hasCraftingRemainingItem()));
    }

    private List<AcquisitionStock.Sample> choices(Ingredient ingredient) {
        return choices.computeIfAbsent(ingredient, filter -> {
            var accepted = new TreeMap<AcquisitionResource, AcquisitionStock.Sample>();
            var carriers = Collections.newSetFromMap(new IdentityHashMap<Item, Boolean>());
            for (var example : filter.getItems()) {
                if (example.isEmpty()) continue;
                if (carriers.add(example.getItem())) candidates(filter, example.getItem(), accepted);
                if (!example.getComponentsPatch().isEmpty() && filter.test(example)) {
                    var exact = stock.sample(example);
                    if (exact != null) accepted.putIfAbsent(exact.resource(), exact);
                }
            }
            if (accepted.isEmpty() && !filter.isSimple())
                for (var item : BuiltInRegistries.ITEM)
                    if (!carriers.contains(item)) candidates(filter, item, accepted);
            return List.copyOf(accepted.values());
        });
    }

    private void candidates(Ingredient filter, Item item, Map<AcquisitionResource, AcquisitionStock.Sample> accepted) {
        var plain = defaults.computeIfAbsent(item, Item::getDefaultInstance);
        if (!plain.isEmpty() && filter.test(plain)) {
            var key = AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(item));
            accepted.put(key, new AcquisitionStock.Sample(key, plain));
        }
        for (var variant : stock.variants(item))
            if (filter.test(variant.stack())) accepted.put(variant.resource(), variant);
    }

    private void craft(ResourceLocation id, CraftingRecipe recipe, AcquisitionResource output, ItemStack result) {
        var slots = new ArrayList<List<Option>>();
        var match = recipe.getIngredients();
        if (match.isEmpty() || match.size() > 9) return;
        for (var ingredient : match) {
            if (ingredient == Ingredient.EMPTY) {
                slots.add(List.of(new Option(ItemStack.EMPTY, List.of(), false, false)));
                continue;
            }
            var options = options(choices(ingredient), output, result.getCount());
            if (options.isEmpty()) return;
            slots.add(options);
        }
        int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : Math.min(3, slots.size());
        int height = recipe instanceof ShapedRecipe shaped ? shaped.getHeight() : Math.ceilDiv(slots.size(), width);
        // Independent slot payments can be chosen separately. Keep only the original-versus-new-stock
        // distinction in the grid, even if a pack accepts hundreds of different fluid containers.
        var payments = new HashMap<AcquisitionResource, List<AcquisitionRecipes.Route>>();
        for (int slot = 0; slot < slots.size(); slot++) {
            var variants = slots.get(slot);
            var other = variants.stream().filter(option -> !option.original()).toList();
            if (other.size() < 2) continue;
            var token = new AcquisitionResource(AcquisitionResource.Kind.CRAFT_INPUT, id.withSuffix("/slot_" + slot));
            var tokenId = ResourceLocation.fromNamespaceAndPath("forgebound", "crafting_inputs/" + token.id().getNamespace() + "/" + token.id().getPath());
            payments.put(token, other.stream().map(option -> new AcquisitionRecipes.Route(tokenId, option.inputs(), 0, 1, false, Set.of(token), 0, 1)).distinct().toList());
            var reduced = new ArrayList<>(variants.stream().filter(Option::original).toList());
            reduced.add(new Option(other.getFirst().sample(), List.of(AcquisitionRecipes.Input.consume(token, 1)), false, false));
            slots.set(slot, reduced);
        }
        var selected = new Option[slots.size()];
        var rows = new LinkedHashSet<AcquisitionRecipes.Route>();
        batches(id, recipe, output, result, slots, selected, 0, width, height, rows);
        if (!rows.isEmpty()) {
            payments.forEach((key, alternatives) -> additions.computeIfAbsent(key, unused -> new ArrayList<>()).addAll(alternatives));
            replaced.computeIfAbsent(output, unused -> new HashSet<>()).add(id);
            additions.computeIfAbsent(output, unused -> new ArrayList<>()).addAll(rows);
        }
    }

    private List<Option> options(List<AcquisitionStock.Sample> samples, AcquisitionResource output, int products) {
        var options = new ArrayList<Option>();
        var consumed = new ArrayList<AcquisitionStock.Sample>();
        var retained = new ArrayList<AcquisitionStock.Sample>();
        for (var sample : samples) {
            var stack = sample.stack();
            var remainder = stack.copyWithCount(1).getCraftingRemainingItem();
            boolean keep = remainder.getCount() == 1 && ItemStack.isSameItemSameComponents(stack, remainder);
            if (sample.resource().equals(output)) {
                if (products > 1 || keep) options.add(new Option(stack, List.of(), true, !keep));
            } else if (remainder.isEmpty()) {
                consumed.add(sample);
            } else if (keep) {
                retained.add(sample);
            } else {
                int toolUses = AcquisitionToolWear.craftingUses(stack, remainder);
                if (toolUses > 0) {
                    options.add(new Option(stack, List.of(AcquisitionToolWear.wear(List.of(sample.resource()), toolUses)), false, false));
                } else {
                    var filled = fluidOperand(stack, remainder);
                    if (!filled.isEmpty()) options.add(new Option(stack, filled, false, false));
                }
            }
        }
        group(options, consumed, false);
        group(options, retained, true);
        return options;
    }

    private static void group(List<Option> options, List<AcquisitionStock.Sample> samples, boolean retained) {
        if (!samples.isEmpty()) options.add(new Option(samples.getFirst().stack(), List.of(new AcquisitionRecipes.Input(
                samples.stream().map(AcquisitionStock.Sample::resource).toList(), 1, retained)), false, false));
    }

    private List<AcquisitionRecipes.Input> fluidOperand(ItemStack filled, ItemStack remainder) {
        var handler = FluidUtil.getFluidHandler(filled.copyWithCount(1)).orElse(null);
        if (handler == null || handler.getTanks() != 1 || remainder.getCount() != 1) return List.of();
        var fluid = handler.drain(Integer.MAX_VALUE, FluidAction.EXECUTE);
        if (fluid.isEmpty() || !fluid.getComponentsPatch().isEmpty() || !ItemStack.isSameItemSameComponents(handler.getContainer(), remainder))
            return List.of();
        var reverse = FluidUtil.getFluidHandler(remainder.copy()).orElse(null);
        if (reverse == null || reverse.fill(fluid.copy(), FluidAction.EXECUTE) != fluid.getAmount()
                || !ItemStack.isSameItemSameComponents(reverse.getContainer(), filled)) return List.of();
        var container = stock.sample(remainder);
        if (container == null) return List.of();
        return List.of(AcquisitionRecipes.Input.keep(container.resource(), 1), AcquisitionRecipes.Input.consume(new AcquisitionResource(
                AcquisitionResource.Kind.FLUID, BuiltInRegistries.FLUID.getKey(fluid.getFluid())), fluid.getAmount()));
    }

    private void batches(ResourceLocation id, CraftingRecipe recipe, AcquisitionResource output, ItemStack result, List<List<Option>> slots,
                         Option[] selection, int index, int width, int height, Set<AcquisitionRecipes.Route> rows) {
        if (index < slots.size()) {
            for (var option : slots.get(index)) {
                selection[index] = option;
                batches(id, recipe, output, result, slots, selection, index + 1, width, height, rows);
            }
            return;
        }
        var stacks = new ArrayList<ItemStack>(width * height);
        var inputs = new ArrayList<AcquisitionRecipes.Input>();
        int originals = 0, spent = 0;
        for (var option : selection) {
            stacks.add(option.sample().copyWithCount(option.sample().isEmpty() ? 0 : 1));
            inputs.addAll(option.inputs());
            if (option.original()) originals++;
            if (option.spent()) spent++;
        }
        int net = result.getCount() - spent;
        if (net <= 0) return;
        while (stacks.size() < width * height) stacks.add(ItemStack.EMPTY);
        var grid = CraftingInput.of(width, height, stacks);
        if (!recipe.matches(grid, server.overworld()) || !ItemStack.matches(result, recipe.assemble(grid, server.registryAccess())))
            return;
        var expected = stacks.stream().map(stack -> stack.copy().getCraftingRemainingItem()).toList();
        var remainders = recipe.getRemainingItems(grid);
        for (int i = 0; i < stacks.size(); i++)
            if (!ItemStack.matches(remainders.get(i), expected.get(i))) return;
        if (originals > 0) {
            masters.add(output);
            inputs.add(AcquisitionRecipes.Input.keep(output.master(), originals));
        }
        rows.add(new AcquisitionRecipes.Route(id, List.copyOf(inputs), 0, net, false, Set.of(output), 0, 1, net,
                inputs.stream().anyMatch(i -> !i.retained()) ? 0 : 1, originals == 0 ? "" : "copy/originals_" + originals + "/gross_" + result.getCount()));
    }

    private AcquisitionRecipes publish(AcquisitionRecipes base) {
        var graph = new HashMap<>(base.routes());
        replaced.forEach((output, ids) -> graph.computeIfPresent(output, (unused, rows) -> rows.stream()
                .filter(r -> r.machine() || !ids.contains(r.id())).toList()));
        additions.forEach((output, rows) -> {
            var merged = new LinkedHashSet<>(graph.getOrDefault(output, List.of()));
            merged.addAll(rows);
            graph.put(output, List.copyOf(merged));
        });
        for (var output : masters) {
            var master = output.master();
            graph.put(master, graph.getOrDefault(output, List.of()).stream().filter(r -> !r.inputs().stream()
                            .anyMatch(i -> i.resources().contains(master)) && r.outputs().equals(Set.of(output)))
                    .map(r -> new AcquisitionRecipes.Route(r.id(), r.inputs(), r.process(), r.products(), r.machine(), Set.of(master),
                            r.usageTicks(), r.minimumTier(), r.expectedProducts(), r.operationUnits(), r.conditions())).toList());
        }
        return new AcquisitionRecipes(Map.copyOf(graph), base.tags(), base.clocheConfig(), base.castingBinding(), base.inversionKills(), base.deferredPotions());
    }
}
