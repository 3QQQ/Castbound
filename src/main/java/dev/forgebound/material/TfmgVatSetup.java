package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.forgebound.Forgebound;
import dev.forgebound.compat.BuiltInCompatibilityPacks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** Adds reusable hardware requirements to recipes decoded by the native vat serializer. */
final class TfmgVatSetup {
    static final ResourceLocation SERIALIZER = ResourceLocation.parse("tfmg:vat");
    private static final JsonPrimitive ELECTRODE = new JsonPrimitive("tfmg:electrode");
    private static final ResourceLocation FIREBOX = ResourceLocation.parse("tfmg:firebox");
    private static final int FIREBOX_INTERVAL = 60;
    private static final int FIREBOX_HEAT = 2;
    private static final int MAX_WIDTH = 3;
    private static final int MAX_HEIGHT = 10;

    private TfmgVatSetup() {}

    static JsonObject withHardware(JsonObject recipe) {
        if (!BuiltInCompatibilityPacks.isVersion("tfmg", "1.3.3a-community")) return recipe;

        var bodies = new JsonArray();
        var allowed = recipe.getAsJsonArray("allowed_vat_types");
        for (var body : Native.BODIES) {
            if (allowed == null || allowed.isEmpty() || allowed.contains(new JsonPrimitive(body.type().toString()))) {
                bodies.add(body.item().toString());
            }
        }
        var result = recipe.deepCopy();
        int requiredSize = recipe.has("min_size") ? recipe.get("min_size").getAsInt() : 0;
        result.add("forgebound_vat_body", setup(bodies, minimumBodyCount(requiredSize)));
        int heat = recipe.has("heat_level") ? recipe.get("heat_level").getAsInt() : 0;
        if (heat != 0) result.add("forgebound_vat_heat", heatInputs(recipe, heat));

        var machines = recipe.getAsJsonArray("machines");
        if (machines != null && machines.contains(ELECTRODE)) {
            var electrodes = new JsonArray();
            // Copper and zinc both register the standard electrode operation in this release.
            for (var id : Native.ELECTRODES) electrodes.add(id.toString());
            int count = (int) machines.asList().stream().filter(ELECTRODE::equals).count();
            result.add("forgebound_vat_electrodes", setup(electrodes, count));
        }
        return result;
    }

    private static JsonElement heatInputs(JsonObject recipe, int heat) {
        // A null entry rejects an unsupported heating requirement. An absent entry needs no heat.
        if (heat < 1 || heat > FIREBOX_HEAT || !BuiltInRegistries.ITEM.containsKey(FIREBOX)) return JsonNull.INSTANCE;
        int duration = recipe.has("processing_time") ? recipe.get("processing_time").getAsInt() : 0;
        int perInterval = fireboxConsumption();
        long fuelCharge = Math.ceilDiv(Math.max(duration, 0) + 1L, FIREBOX_INTERVAL) * perInterval;
        if (fuelCharge <= 0 || fuelCharge > 1_000_000) return JsonNull.INSTANCE;

        var heater = new JsonObject();
        heater.addProperty("item", FIREBOX.toString());
        heater.addProperty("consumed", false);
        var fuel = new JsonObject();
        fuel.addProperty("type", "neoforge:tag");
        fuel.addProperty("tag", "tfmg:firebox_fuel");
        fuel.addProperty("amount", fuelCharge);
        var inputs = new JsonArray();
        inputs.add(heater);
        inputs.add(fuel);
        return inputs;
    }

    private static int fireboxConsumption() {
        try {
            var configs = Class.forName("com.drmangotea.tfmg.config.TFMGConfigs");
            var common = configs.getMethod("common").invoke(null);
            var machines = common.getClass().getField("machines").get(common);
            var option = machines.getClass().getField("fireboxFuelConsumption").get(machines);
            return (int) option.getClass().getMethod("get").invoke(option);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            Forgebound.LOGGER.debug("Native TFMG firebox fuel usage is unavailable", unavailable);
            return 0;
        }
    }

    private static JsonObject setup(JsonArray choices, int count) {
        var setup = new JsonObject();
        setup.add("choices", choices);
        setup.addProperty("count", count);
        return setup;
    }

    private static int minimumBodyCount(int minimum) {
        int smallest = Integer.MAX_VALUE;
        for (int width = 1; width <= MAX_WIDTH; width++) {
            int area = width * width;
            int height = Math.ceilDiv(Math.max(1, minimum), area);
            if (height <= MAX_HEIGHT) smallest = Math.min(smallest, area * height);
        }
        return smallest == Integer.MAX_VALUE ? 0 : smallest;
    }

    private record Body(ResourceLocation type, ResourceLocation item) {}

    private static final class Native {
        private static final List<Body> BODIES = findBodies();
        private static final List<ResourceLocation> ELECTRODES = List.of(
                ResourceLocation.parse("tfmg:copper_electrode"), ResourceLocation.parse("tfmg:zinc_electrode"))
                .stream().filter(BuiltInRegistries.ITEM::containsKey).toList();

        private static List<Body> findBodies() {
            try {
                var type = Class.forName("com.drmangotea.tfmg.content.machinery.vat.base.VatBlock");
                var vatType = type.getMethod("getVatType");
                var typeId = vatType.getReturnType().getMethod("type");
                var bodies = new ArrayList<Body>();
                for (var block : BuiltInRegistries.BLOCK) {
                    if (!type.isInstance(block) || block.asItem() == Items.AIR) continue;
                    var id = (ResourceLocation) typeId.invoke(vatType.invoke(block));
                    bodies.add(new Body(id, BuiltInRegistries.ITEM.getKey(block.asItem())));
                }
                return List.copyOf(bodies);
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                Forgebound.LOGGER.debug("Native TFMG vat hardware is unavailable", unavailable);
                return List.of();
            }
        }
    }
}
