package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.brewing.BrewingRecipe;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.ArrayList;
import java.util.Locale;
import java.util.TreeMap;
import java.util.TreeSet;

import static dev.forgebound.material.AcquisitionRecipes.location;
import static dev.forgebound.material.AcquisitionResource.Kind;

/** A named potion keeps its carrier and effect identity through machine inputs and outputs. */
final class AcquisitionPotions {
    private static final ResourceLocation IE_FLUID = ResourceLocation.parse("immersiveengineering:potion");
    private static final ResourceLocation ENTHALPY_FLUID = ResourceLocation.parse("mekenthalpy:potion");
    static final ResourceLocation BULK = ResourceLocation.parse("mekenthalpy:bulk_brewing");
    static final ResourceLocation TRANSPOSING = ResourceLocation.parse("mekenthalpy:fluid_transposing");
    private static final ResourceLocation GENERATED = ResourceLocation.parse("immersiveengineering:generated_list");
    private static final Set<ResourceLocation> GENERATORS = Set.of(ResourceLocation.parse("immersiveengineering:mixer_potion_list"),
            ResourceLocation.parse("immersiveengineering:potion_bottling_list"));
    private static final String CONTENTS = "minecraft:potion_contents";
    private static final String BOTTLE = "immersiveengineering:potion_bottle_type";
    private static final Set<String> BOTTLE_TYPES = Set.of("regular", "splash", "lingering");
    private static final ResourceLocation POTION = ResourceLocation.withDefaultNamespace("potion");
    private static final ResourceLocation WATER = ResourceLocation.withDefaultNamespace("water");
    private record Mix(ResourceLocation from, ResourceLocation to) {}

    private AcquisitionPotions() {}

    static AcquisitionResource ingredient(JsonElement ingredient, Kind kind) {
        if (!(ingredient instanceof JsonObject row) || !ResourceLocation.parse("neoforge:components").equals(location(row.get("type")))) return null;
        var carrier = row.get(kind == Kind.FLUID ? "fluids" : "items");
        if (carrier instanceof com.google.gson.JsonArray choices && choices.size() == 1) carrier = choices.get(0);
        return potion(row, location(carrier), kind);
    }

    static AcquisitionRecipes.Product product(JsonObject stack, Kind kind) {
        var resource = potion(stack, location(stack.get("id")), kind);
        if (resource == null) return null;
        int count = AcquisitionRecipes.count(stack, kind == Kind.FLUID ? "amount" : "count", kind == Kind.FLUID ? 0 : 1, 1_000_000);
        return count > 0 ? new AcquisitionRecipes.Product(resource, count) : null;
    }

    private static AcquisitionResource potion(JsonObject stack, ResourceLocation carrier, Kind kind) {
        if (carrier == null || !(stack.get("components") instanceof JsonObject components) || !components.has(CONTENTS)) return null;
        boolean ie = kind == Kind.FLUID && IE_FLUID.equals(carrier);
        if (kind == Kind.ITEM && !Set.of("minecraft:potion", "minecraft:splash_potion", "minecraft:lingering_potion").contains(carrier.toString())
                || kind == Kind.FLUID && !ie && !(carrier.getNamespace().equals("mekenthalpy") && carrier.getPath().contains("potion"))
                || kind != Kind.ITEM && kind != Kind.FLUID) return null;
        if (components.keySet().stream().anyMatch(key -> !key.equals(CONTENTS) && !(ie && key.equals(BOTTLE)))) return null;
        var rendered = components.get(CONTENTS);
        var effect = rendered instanceof JsonObject row && row.size() == 1 ? location(row.get("potion")) : location(rendered);
        if (effect == null || !BuiltInRegistries.POTION.containsKey(effect)) return null;
        var bottle = ie && components.has(BOTTLE) ? components.get(BOTTLE).getAsString().toLowerCase(Locale.ROOT) : "regular";
        if (!BOTTLE_TYPES.contains(bottle)) return null;
        return typed(carrier, effect, ie ? "/" + bottle : "");
    }

    static AcquisitionResource typed(ResourceLocation carrier, ResourceLocation potion, String bottle) {
        return new AcquisitionResource(Kind.ITEM_STATE, carrier.withSuffix("/contents/" + potion.getNamespace() + "/" + potion.getPath() + bottle));
    }

    static void waterBottle(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var water = new AcquisitionResource(Kind.FLUID, WATER);
        var glass = AcquisitionResource.item(ResourceLocation.withDefaultNamespace("glass_bottle"));
        var output = typed(POTION, WATER, "");
        var inputs = List.of(new AcquisitionRecipes.Input(List.of(glass), 1, false), new AcquisitionRecipes.Input(List.of(water), 1000, true));
        AcquisitionSpecialSupply.add(routes, POTION.withPrefix("sources/").withSuffix("/water"), output, inputs, 1, 1, 0, 1, 0, "fill_bottle_from_water_source");
    }

    static boolean isGenerated(ResourceLocation serializer) {
        return GENERATED.equals(serializer);
    }

    static boolean isPotionGenerator(Recipe<?> recipe) {
        try {
            return GENERATORS.contains(recipe.getClass().getMethod("getGeneratorID").invoke(recipe));
        } catch (ReflectiveOperationException | LinkageError ignored) { return false; }
    }

    static List<Recipe<?>> generated(Recipe<?> recipe) {
        if (!isPotionGenerator(recipe)) return List.of();
        try {
            return ((List<?>) recipe.getClass().getMethod("getSubRecipes").invoke(recipe)).stream()
                    .filter(Recipe.class::isInstance).<Recipe<?>>map(element -> (Recipe<?>) element).toList();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return List.of(); }
    }

    static void bulk(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs, MinecraftServer server) {
        if (jobs.isEmpty() || server == null || !BuiltInRegistries.FLUID.containsKey(ENTHALPY_FLUID)) return;
        var mixtures = new java.util.LinkedHashMap<Mix, Set<AcquisitionResource>>();
        var brewing = server.potionBrewing();
        try {
            var mixes = brewing.getClass().getDeclaredField("potionMixes");
            mixes.setAccessible(true);
            for (var entry : (List<?>) mixes.get(brewing)) {
                var from = entry.getClass().getDeclaredMethod("from");
                var ingredient = entry.getClass().getDeclaredMethod("ingredient");
                from.setAccessible(true);
                ingredient.setAccessible(true);
                @SuppressWarnings("unchecked")
                var source = (Holder<net.minecraft.world.item.alchemy.Potion>) from.invoke(entry);
                addMixtures(mixtures, brewing, PotionContents.createItemStack(net.minecraft.world.item.Items.POTION, source),
                        (Ingredient) ingredient.invoke(entry));
            }
        } catch (ReflectiveOperationException | LinkageError ignored) { }
        for (var entry : brewing.getRecipes()) if (entry instanceof BrewingRecipe recipe) {
            for (var source : recipe.getInput().getItems()) addMixtures(mixtures, brewing, source, recipe.getIngredient());
        }
        var deviceId = ResourceLocation.parse("mekenthalpy:potion_brewer");
        if (!BuiltInRegistries.ITEM.containsKey(deviceId)) return;
        var device = new AcquisitionRecipes.Input(List.of(AcquisitionResource.item(deviceId)), 1, true);
        for (var job : jobs) {
            int volume = AcquisitionRecipes.count(job.recipe(), "batch_volume", 0, 1_000_000);
            if (job.tier() <= 0 || volume == 0) continue;
            for (var entry : mixtures.entrySet()) {
                var mix = entry.getKey();
                var input = mix.from().equals(WATER) ? new AcquisitionResource(Kind.FLUID, WATER) : typed(ENTHALPY_FLUID, mix.from(), "");
                var output = typed(ENTHALPY_FLUID, mix.to(), "");
                if (input.equals(output)) continue;
                var operands = List.of(device, new AcquisitionRecipes.Input(List.of(input), volume, false),
                        new AcquisitionRecipes.Input(List.copyOf(entry.getValue()), 1, false));
                AcquisitionSpecialSupply.add(routes, job.id(), output, operands, volume, volume, 1, job.tier(), job.process(), "bulk_brewing/" + mix.from() + "/" + mix.to());
            }
        }
    }

    static void bottling(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs,
                         java.util.function.Function<JsonElement, List<AcquisitionResource>> ingredients) {
        if (jobs.isEmpty()) return;
        for (var job : jobs) {
            if (job.tier() == 0 || !(job.recipe().get("fluid_input") instanceof JsonObject fluid) || !ENTHALPY_FLUID.equals(location(fluid.get("fluid")))
                    || !(job.recipe().get("result") instanceof JsonObject result) || !POTION.equals(location(result.get("id")))
                    || result.has("components") || !(job.recipe().get("input") instanceof JsonObject item)) continue;
            var bottles = ingredients.apply(item);
            int inputCount = AcquisitionRecipes.count(item, "count", 1, 256);
            int volume = AcquisitionRecipes.count(fluid, "amount", 0, 1_000_000);
            int outputCount = AcquisitionRecipes.count(result, "count", 1, 256);
            if (bottles.isEmpty() || inputCount == 0 || volume == 0 || outputCount == 0) continue;
            for (var supply : routes.keySet().stream().filter(key -> key.kind() == Kind.ITEM_STATE
                    && key.id().getNamespace().equals(ENTHALPY_FLUID.getNamespace())
                    && key.id().getPath().startsWith("potion/contents/")).toList()) {
                var output = new AcquisitionResource(Kind.ITEM_STATE, ResourceLocation.withDefaultNamespace(supply.id().getPath()));
                var inputs = List.of(new AcquisitionRecipes.Input(bottles, inputCount, false), new AcquisitionRecipes.Input(List.of(supply), volume, false));
                AcquisitionSpecialSupply.add(routes, job.id(), output, inputs, outputCount, outputCount, 0, job.tier(), job.process(), "bottle_named_potion");
            }
        }
    }

    private static void addMixtures(Map<Mix, Set<AcquisitionResource>> mixtures, net.minecraft.world.item.alchemy.PotionBrewing brewing,
                                    net.minecraft.world.item.ItemStack input, Ingredient ingredient) {
        var from = namedPotion(input);
        if (from == null) return;
        for (var reagent : ingredient.getItems()) {
            if (!brewing.hasMix(input, reagent)) continue;
            var to = namedPotion(brewing.mix(reagent, input));
            if (to == null || from.equals(to)) continue;
            mixtures.computeIfAbsent(new Mix(from, to), unused -> new TreeSet<>()).add(AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(reagent.getItem())));
        }
    }

    private static ResourceLocation namedPotion(net.minecraft.world.item.ItemStack input) {
        if (!input.is(net.minecraft.world.item.Items.POTION)) return null;
        var contents = input.get(DataComponents.POTION_CONTENTS);
        return contents == null || !contents.customEffects().isEmpty() || contents.customColor().isPresent() ? null
                : contents.potion().flatMap(Holder::unwrapKey).map(key -> key.location()).orElse(null);
    }
}
