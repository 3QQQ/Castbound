package dev.forgebound.material;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.*;

import static dev.forgebound.material.AcquisitionRecipes.Input;

/**
 * Prices the levels and item states the installed enchanters can assemble and actually debit.
 */
final class AcquisitionEnchanting {
    private static final ResourceLocation ENDER = ResourceLocation.parse("enderio:enchanting");
    private static final ResourceLocation MYSTICAL = ResourceLocation.parse("mysticalagriculture:enchanter");
    private static final AcquisitionResource ENDER_TABLE = AcquisitionResource.item("enderio:enchanter");
    private static final AcquisitionResource MYSTICAL_TABLE = AcquisitionResource.item("mysticalagriculture:enchanter");

    private record Demand(ResourceLocation enchantment, int level) {
    }

    private record EnderApi(Constructor<?> input, Method ingredient, Method enchantment, Method lapis, Method xp,
                            Method consumed, Method points) {
        static EnderApi of(Class<?> recipe) throws ReflectiveOperationException {
            var input = Class.forName(recipe.getName() + "$Input");
            return new EnderApi(input.getConstructor(ItemStack.class, ItemStack.class, ItemStack.class), recipe.getMethod("input"),
                    recipe.getMethod("enchantment"), recipe.getMethod("getLapisForLevel", int.class), recipe.getMethod("getXPCost", input),
                    recipe.getMethod("getInputAmountConsumed", input), Class.forName("com.enderio.enderio.foundation.util.ExperienceUtil")
                    .getMethod("getTotalXpFromLevel", int.class));
        }
    }

    private record FarmApi(Method inventory, Constructor<?> slot, Method preview, Method onTake, Method enchantment,
                           Method count) {
        static FarmApi of(Class<?> recipe) throws ReflectiveOperationException {
            var inventory = Class.forName("com.blakebr0.mysticalagriculture.tileentity.EnchanterTileEntity").getMethod("createInventoryHandler");
            var slot = Class.forName("com.blakebr0.cucumber.inventory.slot.BaseItemStackHandlerSlot")
                    .getConstructor(inventory.getReturnType(), int.class, int.class, int.class);
            return new FarmApi(inventory, slot, inventory.getReturnType().getMethod("toShapelessCraftingInput", int.class, int.class),
                    inventory.getReturnType().getMethod("toCraftingInput", int.class, int.class), recipe.getMethod("getEnchantment"), recipe.getMethod("getCount", int.class));
        }
    }

    private final MinecraftServer server;
    private final AcquisitionStock stock;
    private final Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes;
    private final Map<Demand, Set<Item>> requested = new HashMap<>();

    private AcquisitionEnchanting(MinecraftServer server, AcquisitionStock stock, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        this.server = server;
        this.stock = stock;
        this.routes = routes;
    }

    static void append(MinecraftServer server, AcquisitionStock stock, Collection<ItemStack> requested,
                       Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionRecipes.NativeRules rules) {
        if (!BuiltInRegistries.ITEM.containsKey(ENDER_TABLE.id()) && !BuiltInRegistries.ITEM.containsKey(MYSTICAL_TABLE.id()))
            return;
        var machines = new AcquisitionEnchanting(server, stock, routes);
        for (var sample : requested) {
            if (sample.is(Items.ENCHANTED_BOOK) || AcquisitionStock.enchantment(sample) == null) continue;
            var entry = EnchantmentHelper.getEnchantmentsForCrafting(sample).entrySet().iterator().next();
            var key = new Demand(entry.getKey().unwrapKey().orElseThrow().location(), entry.getIntValue());
            machines.requested.computeIfAbsent(key, unused -> new LinkedHashSet<>()).add(sample.getItem());
        }
        for (var type : List.of(ENDER, MYSTICAL)) {
            if (!BuiltInRegistries.RECIPE_SERIALIZER.containsKey(type)) continue;
            var jobs = rules.jobs(type);
            if (jobs.isEmpty()) continue;
            try {
                var first = server.getRecipeManager().byKey(jobs.getFirst().id()).orElseThrow().value().getClass();
                if (type.equals(ENDER)) {
                    var api = EnderApi.of(first);
                    AcquisitionExperience.append(routes, server.getResourceManager(), server.registryAccess());
                    for (var job : jobs) if (job.tier() > 0) machines.ender(job, api);
                } else {
                    var api = FarmApi.of(first);
                    for (var job : jobs) if (job.tier() > 0) machines.mystical(job, api);
                }
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                dev.forgebound.Forgebound.LOGGER.warn("Could not read {} enchanter rules", type, unavailable);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Recipe<RecipeInput> recipe(AcquisitionProcessSources.Job job) {
        return (Recipe<RecipeInput>) server.getRecipeManager().byKey(job.id()).orElseThrow().value();
    }

    @SuppressWarnings("unchecked")
    private boolean selected(Recipe<RecipeInput> recipe, RecipeInput input, ResourceLocation id) {
        var type = (RecipeType<Recipe<RecipeInput>>) recipe.getType();
        return server.getRecipeManager().getRecipeFor(type, input, server.overworld()).map(r -> r.id().equals(id)).orElse(false);
    }

    private List<AcquisitionStock.Sample> ingredients(Ingredient predicate, int count, int capacity) {
        if (count < 1 || count > capacity) return List.of();
        var choices = new TreeMap<AcquisitionResource, AcquisitionStock.Sample>();
        for (var example : predicate.getItems()) {
            var stack = example.getItem().getDefaultInstance();
            if (!stack.isEmpty() && predicate.test(stack.copyWithCount(count))) {
                var key = AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(stack.getItem()));
                choices.put(key, new AcquisitionStock.Sample(key, stack));
            }
            for (var state : stock.variants(example.getItem()))
                if (predicate.test(state.stack().copyWithCount(count))) choices.put(state.resource(), state);
        }
        return List.copyOf(choices.values());
    }

    @SuppressWarnings("unchecked")
    private void ender(AcquisitionProcessSources.Job job, EnderApi api) throws ReflectiveOperationException {
        var recipe = recipe(job);
        var catalyst = (SizedIngredient) api.ingredient().invoke(recipe);
        var enchant = (Holder<Enchantment>) api.enchantment().invoke(recipe);
        var book = Items.WRITABLE_BOOK.getDefaultInstance();
        for (int level = 1; level <= enchant.value().getMaxLevel(); level++) {
            long needed = (long) catalyst.count() * level;
            if (needed <= 0 || needed > Item.ABSOLUTE_MAX_STACK_SIZE) break;
            int count = (int) needed, lapis = (int) api.lapis().invoke(recipe, level);
            var blues = BuiltInRegistries.ITEM.getTag(Tags.Items.GEMS_LAPIS).stream().flatMap(tag -> tag.stream())
                    .map(h -> h.value().getDefaultInstance()).filter(s -> lapis > 0 && lapis <= s.getMaxStackSize()).toList();
            if (blues.isEmpty()) continue;
            for (var sample : ingredients(catalyst.ingredient(), count, Item.ABSOLUTE_MAX_STACK_SIZE)) {
                if (count > sample.stack().getMaxStackSize()) continue;
                var input = (RecipeInput) api.input().newInstance(book, sample.stack().copyWithCount(count), blues.getFirst().copyWithCount(lapis));
                if (!selected(recipe, input, job.id())) continue;
                int levels = (int) api.xp().invoke(recipe, input), spent = (int) api.consumed().invoke(recipe, input);
                long points = (long) api.points().invoke(null, levels);
                if (spent < 1 || points < 0 || points > Integer.MAX_VALUE) continue;
                var inputs = new ArrayList<>(List.of(Input.keep(ENDER_TABLE, 1), Input.consume(AcquisitionResource.item("minecraft:writable_book"), 1),
                        new Input(List.of(sample.resource()), count, false, spent), new Input(blues.stream().map(s -> AcquisitionResource.item(
                                BuiltInRegistries.ITEM.getKey(s.getItem()))).distinct().sorted().toList(), lapis, false)));
                if (points > 0) inputs.add(Input.consume(AcquisitionExperience.POINT, (int) points));
                record(job, input, recipe, inputs, "ender_enchanter/level_" + level + "/player_levels_" + levels + "/minimum_xp_points_" + points);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void mystical(AcquisitionProcessSources.Job job, FarmApi api) throws ReflectiveOperationException {
        var recipe = recipe(job);
        var enchant = (Holder<Enchantment>) api.enchantment().invoke(recipe);
        var operands = recipe.getIngredients();
        if (operands.size() != 2) return;
        var handler = (IItemHandlerModifiable) api.inventory().invoke(null);
        var slots = new ArrayList<net.minecraft.world.inventory.Slot>();
        for (int i = 0; i < 3; i++)
            slots.add((net.minecraft.world.inventory.Slot) api.slot().newInstance(handler, i, 0, 0));
        var enchantId = enchant.unwrapKey().orElseThrow().location();
        for (int level = 1; level <= enchant.value().getMaxLevel(); level++) {
            long n = (long) (int) api.count().invoke(recipe, 0) * level, m = (long) (int) api.count().invoke(recipe, 1) * level;
            if (n < 1 || m < 1 || Math.max(n, m) > Math.max(handler.getSlotLimit(0), handler.getSlotLimit(1))) break;
            var first = ingredients(operands.get(0), (int) n, handler.getSlotLimit(0));
            var second = ingredients(operands.get(1), (int) m, handler.getSlotLimit(1));
            var items = new LinkedHashSet<>(requested.getOrDefault(new Demand(enchantId, level), Set.of()));
            items.add(Items.BOOK);
            for (var target : items)
                for (var a : first)
                    for (var b : second)
                        for (boolean swap : List.of(false, true)) {
                            var stacks = swap ? List.of(b.stack().copyWithCount((int) m), a.stack().copyWithCount((int) n), target.getDefaultInstance())
                                    : List.of(a.stack().copyWithCount((int) n), b.stack().copyWithCount((int) m), target.getDefaultInstance());
                            if (!load(slots, stacks)) continue;
                            var preview = (CraftingInput) api.preview().invoke(handler, 0, 3);
                            var debit = (CraftingInput) api.onTake().invoke(handler, 2, 1);
                            if (!selected(recipe, preview, job.id()) || !selected(recipe, debit, job.id())) continue;
                            var output = recipe.assemble(preview, server.registryAccess());
                            if (output.isEmpty() || EnchantmentHelper.getEnchantmentsForCrafting(output).getLevel(enchant) != level)
                                continue;
                            var rest = recipe.getRemainingItems(debit);
                            if (rest.size() != 3 || !rest.get(2).isEmpty()) continue;
                            int spentA = spent(stacks.get(0), rest.get(0)), spentB = spent(stacks.get(1), rest.get(1));
                            if (spentA < 0 || spentB < 0) continue;
                            var inputs = List.of(Input.keep(MYSTICAL_TABLE, 1), Input.consume(AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(target)), 1),
                                    new Input(List.of(swap ? b.resource() : a.resource()), stacks.get(0).getCount(), spentA == 0, spentA),
                                    new Input(List.of(swap ? a.resource() : b.resource()), stacks.get(1).getCount(), spentB == 0, spentB));
                            record(job, preview, recipe, inputs, "mystical_enchanter/level_" + level + (swap ? "/reversed_slots" : "/recipe_slots"));
                        }
        }
    }

    private static boolean load(List<net.minecraft.world.inventory.Slot> slots, List<ItemStack> stacks) {
        for (int i = 0; i < stacks.size(); i++) {
            var slot = slots.get(i);
            slot.set(ItemStack.EMPTY);
            var stack = stacks.get(i);
            if (!slot.mayPlace(stack) || stack.getCount() > slot.getMaxStackSize(stack)) return false;
            for (int left = stack.getCount(); left > 0; ) {
                int count = Math.min(left, stack.getMaxStackSize());
                if (!slot.safeInsert(stack.copyWithCount(count)).isEmpty()) return false;
                left -= count;
            }
        }
        return true;
    }

    private static int spent(ItemStack before, ItemStack after) {
        return after.isEmpty() ? before.getCount() : ItemStack.isSameItemSameComponents(before, after) ? before.getCount() - after.getCount() : -1;
    }

    private void record(AcquisitionProcessSources.Job job, RecipeInput input, Recipe<RecipeInput> recipe, List<Input> costs, String evidence) {
        var result = recipe.assemble(input, server.registryAccess());
        var state = stock.recordEnchantment(result);
        if (state != null) AcquisitionProcessSources.emit(routes, job, costs, Map.of(state.resource(),
                new AcquisitionProcessSources.Amount(result.getCount(), result.getCount())), job.tier(), 0, evidence);
    }
}
