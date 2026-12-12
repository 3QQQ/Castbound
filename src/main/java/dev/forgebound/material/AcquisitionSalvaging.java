package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Prices one actual input stack and aggregates all salvage recipes that match it. */
final class AcquisitionSalvaging {
    static final ResourceLocation SERIALIZER = ResourceLocation.fromNamespaceAndPath("apotheosis", "salvaging");
    record Profile(Dynamic<?> stack, int tier) {
        static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.PASSTHROUGH.fieldOf("stack").forGetter(Profile::stack),
                Codec.intRange(1, 5).fieldOf("source_tier").forGetter(Profile::tier)
        ).apply(fields, Profile::new));
    }

    private record Salvage(ResourceLocation id, Ingredient predicate, Set<ResourceLocation> plain, List<?> outputs, int tier, int process, ResourceLocation rarity) {
        boolean matches(ItemStack input, ResourceLocation item) {
            return plain.isEmpty() ? predicate.test(input) : plain.contains(item);
        }
    }

    record Total(ResourceLocation recipe, int minimum, double expected, int tier, int process) {
        Total add(Total other) {
            return new Total(recipe, minimum + other.minimum, expected + other.expected,
                    Math.max(tier, other.tier), Math.max(process, other.process));
        }
    }

    private record Native(Method input, Method outputs, Method counts, Method stack) {
        static Native find(Class<?> recipe) throws ReflectiveOperationException {
            var output = Class.forName("dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingRecipe$OutputData");
            var menu = Class.forName("dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingMenu");
            return new Native(recipe.getMethod("getInput"), recipe.getMethod("getOutputs"),
                    menu.getMethod("getSalvageCounts", output, ItemStack.class), output.getMethod("stack"));
        }
    }

    private final List<Salvage> recipes = new ArrayList<>();
    private Native nativeMethods;

    void add(ResourceLocation id, Recipe<?> recipe, Set<ResourceLocation> plain, int tier, int process, ResourceLocation rarity) {
        try {
            if (nativeMethods == null) nativeMethods = Native.find(recipe.getClass());
            var ingredient = (Ingredient) nativeMethods.input().invoke(recipe);
            var outputs = (List<?>) nativeMethods.outputs().invoke(recipe);
            recipes.add(new Salvage(id, ingredient, plain, outputs, tier, process, rarity));
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Optional versions with different salvage handling remain available in their own machine.
        }
    }

    void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                RegistryOps<JsonElement> ops) {
        if (recipes.isEmpty()) return;
        var candidates = new TreeSet<ResourceLocation>();
        for (var recipe : recipes) candidates.addAll(recipe.plain());
        for (var profile : new PackData(resources).read("forgebound/acquisition_salvage_profiles", Profile.CODEC).values()) {
            var definition = profile.value();
            var input = ItemStack.STRICT_CODEC.parse(ops, definition.stack().convert(JsonOps.INSTANCE).getValue()).result();
            input.filter(stack -> !stack.isEmpty() && stack.getCount() == 1).ifPresent(stack -> {
                if (price(routes, stack, definition.tier(), "salvage_profile/" + profile.id())
                        && ItemStack.isSameItemSameComponents(stack, stack.getItem().getDefaultInstance())) {
                    candidates.remove(BuiltInRegistries.ITEM.getKey(stack.getItem()));
                }
            });
        }
        for (var item : candidates) {
            var stack = BuiltInRegistries.ITEM.get(item).getDefaultInstance();
            if (!stack.isEmpty()) price(routes, stack, 0, "");
        }
    }

    private boolean price(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ItemStack stack, int sourceTier, String evidence) {
        var substrate = AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        var totals = yields(stack, null);
        var inputs = sourceTier == 0 ? List.of(new AcquisitionRecipes.Input(List.of(substrate), 1, false)) : List.<AcquisitionRecipes.Input>of();
        totals.forEach((resource, total) -> {
            var route = new AcquisitionRecipes.Route(total.recipe(), inputs, total.process(), total.minimum(), true,
                    Set.of(resource), 0, Math.max(sourceTier, total.tier()), total.expected(), sourceTier == 0 ? 0 : 1, evidence);
            routes.computeIfAbsent(resource, unused -> new ArrayList<>()).add(route);
        });
        return !totals.isEmpty();
    }

    Map<AcquisitionResource, Total> yields(ItemStack stack, ResourceLocation requiredRarity) {
        var item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        var substrate = AcquisitionResource.item(item);
        var totals = new LinkedHashMap<AcquisitionResource, Total>();
        for (var recipe : recipes) {
            if (requiredRarity != null && !requiredRarity.equals(recipe.rarity())) continue;
            if (!recipe.matches(stack, item)) continue;
            for (var output : recipe.outputs()) {
                try {
                    var product = (ItemStack) nativeMethods.stack().invoke(output);
                    if (product.isEmpty() || !product.getComponentsPatch().isEmpty()) continue;
                    var resource = AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(product.getItem()));
                    if (resource.equals(substrate)) continue;
                    var counts = (int[]) nativeMethods.counts().invoke(null, output, stack);
                    if (counts[0] < 0 || counts[1] < counts[0] || counts[1] == 0) continue;
                    double expected = (counts[0] + (double) counts[1]) / 2;
                    totals.merge(resource, new Total(recipe.id(), counts[0], expected, recipe.tier(), recipe.process()), Total::add);
                } catch (ReflectiveOperationException | LinkageError ignored) {
                    // No normalized supply is created from an unreadable output.
                }
            }
        }
        return totals;
    }
}
