package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** A filled jar belongs to a specific soul type and cannot stand in for an empty or differently filled jar. */
final class AcquisitionSoulJars {
    static final ResourceLocation SERIALIZER = ResourceLocation.parse("mysticalagriculture:soul_extraction");
    private static final ResourceLocation JAR = ResourceLocation.parse("mysticalagriculture:soul_jar");
    private static final int MAX_OPERATIONS = 1_000_000;

    private record Native(Object registry, Method lookup, Method id, Method required, Method enabled, Method type, Method full) {
        static Native find() {
            try {
                var registryClass = Class.forName("com.blakebr0.mysticalagriculture.registry.MobSoulTypeRegistry");
                var soul = Class.forName("com.blakebr0.mysticalagriculture.api.soul.MobSoulType");
                var utils = Class.forName("com.blakebr0.mysticalagriculture.api.util.MobSoulUtils");
                return new Native(registryClass.getMethod("getInstance").invoke(null), registryClass.getMethod("getMobSoulTypeById", ResourceLocation.class),
                        soul.getMethod("getId"), soul.getMethod("getSoulRequirement"), soul.getMethod("isEnabled"),
                        utils.getMethod("getType", ItemStack.class), utils.getMethod("isJarFull", ItemStack.class));
            } catch (ReflectiveOperationException | LinkageError ignored) { return null; }
        }
    }

    private static final class Access { private static final Native METHODS = Native.find(); }

    private AcquisitionSoulJars() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs,
                       Function<JsonElement, List<AcquisitionResource>> items) {
        var api = Access.METHODS;
        if (api == null || !BuiltInRegistries.ITEM.containsKey(JAR)) return;
        var selected = new HashSet<List<ResourceLocation>>();
        for (var job : jobs) {
            if (!(job.recipe().get("result") instanceof JsonObject result) || !result.has("type") || !result.has("souls")) continue;
            var id = ResourceLocation.tryParse(result.get("type").getAsString());
            if (id == null || result.has("stack") && (!(result.get("stack") instanceof JsonObject stack)
                    || !stack.has("id") || !JAR.toString().equals(stack.get("id").getAsString()))) continue;
            try {
                var definition = api.lookup().invoke(api.registry(), id);
                if (definition == null || !(boolean) api.enabled().invoke(definition)) continue;
                double required = (double) api.required().invoke(definition);
                double perOperation = result.get("souls").getAsDouble();
                int count = fillCount(required, perOperation);
                var sources = items.apply(job.recipe().get("input")).stream().filter(input -> selected.add(List.of(id, input.id()))).toList();
                if (job.tier() == 0 || count == 0 || sources.isEmpty()) continue;
                var inputs = List.of(new AcquisitionRecipes.Input(sources, count, false), new AcquisitionRecipes.Input(List.of(AcquisitionResource.item(JAR)), 1, false));
                AcquisitionProcessSources.emit(routes, job, inputs, Map.of(jar(id), new AcquisitionProcessSources.Amount(1, 1)),
                        job.tier(), 0, "full_soul_jar/" + id + "/required_" + required + "/per_operation_" + perOperation);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // A missing optional soul type cannot produce a valid filled jar.
            }
        }
    }

    static List<AcquisitionResource> ingredient(JsonObject value, RegistryOps<JsonElement> ops) {
        if (ops == null || !value.has("type")) return List.of();
        var kind = value.get("type").getAsString();
        if (!kind.equals("mysticalagriculture:crop_component") && !kind.equals("neoforge:components")) return List.of();
        if (kind.equals("mysticalagriculture:crop_component") && (!value.has("component") || !value.get("component").getAsString().equals("material"))) return List.of();
        var api = Access.METHODS;
        if (api == null) return List.of();
        var recipe = Ingredient.CODEC_NONEMPTY.parse(ops, value).result();
        if (recipe.isEmpty()) return List.of();
        var ingredient = recipe.orElseThrow();
        var samples = ingredient.getItems();
        if (samples.length == 0 || Arrays.stream(samples).anyMatch(sample -> !BuiltInRegistries.ITEM.getKey(sample.getItem()).equals(JAR))) return List.of();
        try {
            var accepted = new java.util.TreeSet<AcquisitionResource>();
            for (var sample : samples) {
                if (!ingredient.test(sample) || !(boolean) api.full().invoke(null, sample)) return List.of();
                var soul = api.type().invoke(null, sample);
                if (soul == null || !(boolean) api.enabled().invoke(soul)) return List.of();
                accepted.add(jar((ResourceLocation) api.id().invoke(soul)));
            }
            return List.copyOf(accepted);
        } catch (ReflectiveOperationException | RuntimeException ignored) { return List.of(); }
    }

    private static AcquisitionResource jar(ResourceLocation soul) { return new AcquisitionResource(AcquisitionResource.Kind.SOUL_JAR, soul); }

    private static int fillCount(double required, double portion) {
        if (!(required > 0) || !(portion > 0) || !Double.isFinite(required) || !Double.isFinite(portion) || required / portion > MAX_OPERATIONS) return 0;
        double held = 0;
        for (int count = 1; count <= MAX_OPERATIONS; count++) {
            double next = Math.min(required, held + portion);
            if (next >= required) return count;
            if (next == held) return 0;
            held = next;
        }
        return 0;
    }
}
