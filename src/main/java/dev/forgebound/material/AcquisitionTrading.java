package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.crafting.Ingredient;

import java.io.BufferedReader;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** Prices purchases from the current market presets and unrestricted, permanent tablet offers. */
final class AcquisitionTrading {
    static final ResourceLocation MARKET = id("farmingforblockheads:market");
    static final ResourceLocation AMADRON = id("pneumaticcraft:amadron");
    private static final ResourceLocation TABLET = id("pneumaticcraft:amadron_tablet");
    private static final ResourceLocation EMERALD = id("minecraft:emerald");

    private record MarketPresets(Object registry, Method lookup, Method enabled, Method payment, Method ingredient, Method count,
                                 Set<?> allowed, Set<?> disabled) {
        static MarketPresets read(ResourceManager resources) throws ReflectiveOperationException {
            var registryClass = Class.forName("net.blay09.mods.farmingforblockheads.registry.MarketPresetRegistry");
            var presetClass = Class.forName("net.blay09.mods.farmingforblockheads.api.MarketPreset");
            var paymentClass = Class.forName("net.blay09.mods.farmingforblockheads.api.Payment");
            var config = Class.forName("net.blay09.mods.farmingforblockheads.FarmingForBlockheadsConfig").getMethod("getActive").invoke(null);
            var registry = registryClass.getConstructor().newInstance();
            var load = registryClass.getMethod("loadAdditionally", ResourceLocation.class, BufferedReader.class);
            var files = FileToIdConverter.json("market_presets");
            for (var entry : files.listMatchingResources(resources).entrySet()) {
                try (var reader = entry.getValue().openAsReader()) {
                    load.invoke(registry, files.fileToId(entry.getKey()), reader);
                } catch (IOException | ReflectiveOperationException ignored) {
                    // The market itself skips unreadable presets.
                }
            }
            return new MarketPresets(registry, registryClass.getMethod("get", ResourceLocation.class), presetClass.getMethod("enabledByDefault"),
                    presetClass.getMethod("payment"), paymentClass.getMethod("ingredient"), paymentClass.getMethod("count"),
                    (Set<?>) config.getClass().getField("enabledOptionalPresets").get(config),
                    (Set<?>) config.getClass().getField("disabledDefaultPresets").get(config));
        }
    }

    private AcquisitionTrading() {}

    static void market(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs,
                       ResourceManager resources, DynamicOps<JsonElement> ops, Function<JsonElement, List<AcquisitionResource>> items,
                       Function<JsonElement, AcquisitionRecipes.Product> products) {
        if (jobs.isEmpty() || !BuiltInRegistries.ITEM.containsKey(MARKET)) return;
        try {
            var rules = MarketPresets.read(resources);
            for (var job : jobs) {
                if (job.tier() == 0) continue;
                var preset = id(job.recipe().get("preset").getAsString());
                if (rules.disabled().contains(preset)) continue;
                var definition = ((Optional<?>) rules.lookup().invoke(rules.registry(), preset)).orElse(null);
                if (!rules.allowed().contains(preset) && (definition == null || !(boolean) rules.enabled().invoke(definition))) continue;
                var output = products.apply(job.recipe().get("result"));
                if (output == null) continue;
                List<AcquisitionResource> currency;
                int price;
                if (job.recipe().get("payment") instanceof JsonObject payment) {
                    currency = items.apply(payment.get("ingredient"));
                    price = payment.get("count").getAsInt();
                } else if (definition != null) {
                    var payment = rules.payment().invoke(definition);
                    var ingredient = (Ingredient) rules.ingredient().invoke(payment);
                    currency = Ingredient.CODEC_NONEMPTY.encodeStart(ops, ingredient).result().map(items).orElseGet(List::of);
                    price = (int) rules.count().invoke(payment);
                } else {
                    currency = List.of(AcquisitionResource.item(EMERALD));
                    price = 1;
                }
                purchase(routes, job, output, currency, price, MARKET, "market/" + preset);
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Adapters only price offers whose native preset API can be read.
        }
    }

    static void amadron(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs,
                        Function<JsonElement, List<AcquisitionResource>> items, Function<JsonElement, List<AcquisitionResource>> fluids,
                        Function<JsonElement, AcquisitionRecipes.Product> products) {
        if (!BuiltInRegistries.ITEM.containsKey(TABLET)) return;
        var offers = new LinkedHashMap<ResourceLocation, AcquisitionProcessSources.Job>();
        for (var job : jobs) offers.put(id(job.recipe().get("offer_id").getAsString()), job);
        for (var entry : offers.entrySet()) {
            var job = entry.getValue();
            var recipe = job.recipe();
            if (job.tier() == 0 || recipe.has("static") && !recipe.get("static").getAsBoolean()
                    || recipe.has("villager_trade") && recipe.get("villager_trade").getAsBoolean()
                    || recipe.has("whitelist") || recipe.has("blacklist")
                    || recipe.has("maxStock") && recipe.get("maxStock").getAsInt() >= 0) continue;
            var input = tradeStack(recipe, "input");
            var result = tradeStack(recipe, "output");
            if (input == null || result == null) continue;
            var currency = (input.has("amount") ? fluids : items).apply(input);
            int price = input.has("amount") ? input.get("amount").getAsInt() : input.has("count") ? input.get("count").getAsInt() : 1;
            AcquisitionRecipes.Product output;
            if (result.has("amount")) {
                var choices = fluids.apply(result);
                output = choices.size() == 1 ? new AcquisitionRecipes.Product(choices.getFirst(), result.get("amount").getAsInt()) : null;
            } else {
                output = products.apply(result);
            }
            if (output != null) purchase(routes, job, output, currency, price, TABLET, "amadron/" + entry.getKey());
        }
    }

    private static JsonObject tradeStack(JsonObject recipe, String field) {
        return recipe.get(field) instanceof JsonObject entry && entry.get("resource") instanceof JsonObject stack && !stack.has("components") ? stack : null;
    }

    private static void purchase(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionProcessSources.Job job,
                                 AcquisitionRecipes.Product output, List<AcquisitionResource> currency, int price, ResourceLocation machine, String basis) {
        var payment = currency.stream().filter(resource -> !resource.equals(output.resource())).toList();
        if (price < 1 || output.count() < 1 || payment.isEmpty()) return;
        var inputs = List.of(new AcquisitionRecipes.Input(payment, price, false),
                new AcquisitionRecipes.Input(List.of(AcquisitionResource.item(machine)), 1, true));
        AcquisitionProcessSources.emit(routes, job, inputs, Map.of(output.resource(), new AcquisitionProcessSources.Amount(output.count(), output.count())),
                job.tier(), 0, basis);
    }

    private static ResourceLocation id(String value) { return ResourceLocation.parse(value); }
}
