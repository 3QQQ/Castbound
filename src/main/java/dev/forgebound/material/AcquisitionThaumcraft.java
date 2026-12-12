package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.datamaps.DataMapType;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;

/** Normalizes the installed Thaumcraft worktable, crucible and infusion recipes. */
final class AcquisitionThaumcraft {
    private static final ResourceLocation ARCANE = id("arcane_shaped");
    private static final ResourceLocation SHAPELESS = id("arcane_shapeless");
    private static final ResourceLocation CRUCIBLE = id("crucible");
    private static final ResourceLocation INFUSION = id("infusion");
    private static final ResourceLocation ASSEMBLY = id("wand_assembly");
    private static final Set<ResourceLocation> TYPES = Set.of(ARCANE, SHAPELESS, CRUCIBLE, INFUSION, ASSEMBLY);
    static final AcquisitionResource WAND = item(id("wand"));
    static final AcquisitionResource GREATWOOD_WAND = WAND.state("gold_capped_greatwood");
    static final AcquisitionResource SILVERWOOD_WAND = WAND.state("gold_capped_silverwood");
    static final AcquisitionResource WORKTABLE = item(id("arcane_worktable")).state("installed");
    static final AcquisitionResource CAULDRON = item(id("crucible"));
    private static final AcquisitionResource VIS_SOURCE = item(id("aura_node")).state("accessible");
    private static final AcquisitionResource FURNACE = item(id("alchemical_furnace"));
    private static final AcquisitionResource ALEMBIC = item(id("arcane_alembic"));
    private static final AcquisitionResource JAR = item(id("warded_jar"));
    private static final String API = "dev.tc4port.thaumcraft.api.";

    private AcquisitionThaumcraft() {}

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                       Set<net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?, ?>> features) {
        try {
            var source = new AcquisitionNativeRecipes(server);
            var recipes = source.read(TYPES);
            if (recipes.isEmpty()) return;
            var research = new Research();
            var wood = wand(WAND, "minecraft:stick", "iron_wand_cap");
            var greatwood = wand(GREATWOOD_WAND, "greatwood_wand_rod", "gold_wand_cap");
            if (wood == null) return;
            installation(server, routes, features);
            if (greatwood != null && recipes.stream().anyMatch(recipe -> recipe.serializer().equals(ASSEMBLY)
                    && !AcquisitionRecipes.flag(recipe.data(), "sceptre"))) {
                AcquisitionSpecialSupply.add(routes, id("sources/greatwood_wand"), GREATWOOD_WAND,
                        List.of(Input.keep(WORKTABLE, 1), Input.consume(item(id("greatwood_wand_rod")), 1), Input.consume(item(id("gold_wand_cap")), 2)),
                        1, 1, 0, 3, 0, "active_wand_assembly/gold_caps_and_greatwood");
                var silverwood = wand(SILVERWOOD_WAND, "silverwood_wand_rod", "gold_wand_cap");
                if (silverwood != null && silverwood.capacity() >= Math.ceil(100 * silverwood.cost())) {
                    AcquisitionSpecialSupply.add(routes, id("sources/silverwood_wand"), SILVERWOOD_WAND,
                            List.of(Input.keep(WORKTABLE, 1), Input.consume(item(id("silverwood_wand_rod")), 1), Input.consume(item(id("gold_wand_cap")), 2)),
                            1, 1, 0, 3, 0, "active_wand_assembly/gold_caps_and_silverwood/portal_capacity");
                }
            }
            Set<String> requiredAspects = new TreeSet<>();
            for (var entry : recipes) {
                if (entry.serializer().equals(ASSEMBLY)) continue;
                var row = entry.data();
                var product = source.result(row.get("result"));
                if (product == null || row.has("input_patch") || row.has("central_transform") || row.has("component_transform")) continue;
                var key = row.has("research") ? row.get("research").getAsString() : "";
                if (!research.available(key)) continue;
                if (entry.serializer().equals(ARCANE) || entry.serializer().equals(SHAPELESS)) {
                    arcane(source, routes, entry, product, key, wood, greatwood);
                    continue;
                }
                if (!(row.get("aspects") instanceof JsonObject aspects)) continue;
                var infusion = entry.serializer().equals(INFUSION);
                var inputs = new ArrayList<Input>();
                if (infusion) {
                    if (!(row.get("components") instanceof JsonArray pedestals) || !appendItem(source, inputs, row, "central")) continue;
                    boolean valid = true;
                    for (var part : pedestals) {
                        var input = source.input(part, false);
                        if (input == null) { valid = false; break; }
                        inputs.add(input);
                    }
                    if (!valid) continue;
                    inputs.addAll(List.of(Input.keep(item(id("runic_matrix")), 1), Input.keep(item(id("arcane_pedestal")), pedestals.size() + 1),
                            Input.keep(item(id("arcane_stone")), 8), Input.keep(FURNACE, 1), Input.keep(ALEMBIC, 1), Input.keep(JAR, 1)));
                } else {
                    if (!appendItem(source, inputs, row, "catalyst")) continue;
                    inputs.addAll(crucibleSetup());
                }
                for (var aspect : aspects.entrySet()) {
                    int amount = aspect.getValue().getAsInt();
                    if (amount <= 0) continue;
                    var name = normalize(aspect.getKey());
                    requiredAspects.add(name);
                    inputs.add(Input.consume(aspect(name), amount));
                }
                var reason = (infusion ? "native_infusion/instability_" + row.get("instability") : "native_crucible")
                        + researchCondition(key);
                AcquisitionSpecialSupply.add(routes, entry.id(), product.resource(), inputs, product.count(), product.count(),
                        0, infusion ? 4 : 2, 0, reason);
            }
            objectAspects(routes, requiredAspects);
            AcquisitionThaumcraftWorld.append(server, routes, features, research);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            dev.forgebound.Forgebound.LOGGER.debug("Thaumcraft acquisition API is unavailable", unavailable);
        }
    }

    private static void installation(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                     Set<net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?, ?>> features) throws ReflectiveOperationException {
        if (BuiltInRegistries.BLOCK.containsKey(id("arcane_worktable"))) {
            AcquisitionSpecialSupply.add(routes, id("sources/arcane_worktable"), WORKTABLE,
                    List.of(Input.consume(item(id("table")), 1), Input.keep(WAND, 1)), 1, 1, 0, 1, 0, "wand_on_table");
        }
        if (BuiltInRegistries.BLOCK.containsKey(id("crucible"))) {
            AcquisitionSpecialSupply.add(routes, id("sources/crucible"), CAULDRON,
                    List.of(Input.consume(item("minecraft:cauldron"), 1), Input.keep(WAND, 1)), 1, 1, 0, 1, 0, "wand_on_cauldron");
        }
        if (features.stream().noneMatch(feature -> id("aura_node").equals(BuiltInRegistries.FEATURE.getKey(feature.feature())))) return;
        Class<?> registry = Class.forName("dev.tc4port.thaumcraft.aspect.AspectRegistryManager");
        var current = registry.getMethod("current");
        var weights = (Map<?, ?>) current.getReturnType().getMethod("naturalPrimalWeights").invoke(current.invoke(null));
        var aspectId = Class.forName(API + "aspect.AspectId").getMethod("serialized");
        AcquisitionSpecialSupply.add(routes, id("sources/wild_aura_node"), VIS_SOURCE, List.of(), 1, 1, 1, 2, 0,
                "native_wild_aura_node/regen");
        for (var row : weights.entrySet()) {
            if (!(row.getValue() instanceof Number weight) || weight.doubleValue() <= 0) continue;
            var name = normalize(aspectId.invoke(row.getKey()).toString());
            AcquisitionSpecialSupply.add(routes, id("sources/node_vis/" + name), vis(name), List.of(Input.keep(VIS_SOURCE, 1)),
                    1, 1, 0, 2, 0, "natural_primal_charge/" + name);
        }
    }

    private static void arcane(AcquisitionNativeRecipes source, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                               AcquisitionNativeRecipes.Entry entry, AcquisitionRecipes.Product product, String research,
                               Wand wood, Wand greatwood) {
        var row = entry.data();
        var inputs = new ArrayList<Input>();
        if (entry.serializer().equals(ARCANE)) {
            if (!(row.get("pattern") instanceof JsonArray pattern) || !(row.get("key") instanceof JsonObject keys)) return;
            for (var line : pattern) for (int i = 0; i < line.getAsString().length(); i++) {
                String key = line.getAsString().substring(i, i + 1);
                if (!key.equals(" ") && !appendItem(source, inputs, keys, key)) return;
            }
        } else {
            if (!(row.get("ingredients") instanceof JsonArray ingredients)) return;
            for (var entryIngredient : ingredients) {
                var input = source.input(entryIngredient, false);
                if (input == null) return;
                inputs.add(input);
            }
        }
        var vis = row.get("vis") instanceof JsonObject required ? required : new JsonObject();
        var wand = canPay(wood, vis) ? wood : greatwood;
        if (wand == null || !canPay(wand, vis)) return;
        inputs.addAll(List.of(Input.keep(WORKTABLE, 1), Input.keep(wand.resource(), 1)));
        for (var reagent : vis.entrySet()) {
            int quantity = (int) Math.ceil(reagent.getValue().getAsDouble() * wand.cost());
            if (quantity > 0) inputs.add(Input.consume(vis(normalize(reagent.getKey())), quantity));
        }
        AcquisitionSpecialSupply.add(routes, entry.id(), product.resource(), inputs, product.count(), product.count(), 0, 2, 0,
                "native_arcane_worktable" + researchCondition(research));
    }

    private static boolean canPay(Wand wand, JsonObject charges) {
        return charges.entrySet().stream().allMatch(entry -> Math.ceil(entry.getValue().getAsDouble() * wand.cost()) <= wand.capacity());
    }

    private record Wand(AcquisitionResource resource, int capacity, double cost) {}

    @SuppressWarnings("unchecked")
    private static Wand wand(AcquisitionResource resource, String rodItem, String capItem) throws ReflectiveOperationException {
        var api = Class.forName(API + "ThaumcraftApi");
        var rodMap = (DataMapType<net.minecraft.world.item.Item, Object>) api.getField("WAND_ROD_DATA").get(null);
        var capMap = (DataMapType<net.minecraft.world.item.Item, Object>) api.getField("WAND_CAP_DATA").get(null);
        var rodId = rodItem.contains(":") ? ResourceLocation.parse(rodItem) : id(rodItem);
        var rod = BuiltInRegistries.ITEM.getHolder(rodId).map(holder -> holder.getData(rodMap)).orElse(null);
        var cap = BuiltInRegistries.ITEM.getHolder(id(capItem)).map(holder -> holder.getData(capMap)).orElse(null);
        if (rod == null || cap == null) return null;
        int capacity = ((Number) rod.getClass().getMethod("capacity").invoke(rod)).intValue();
        double cost = ((Number) cap.getClass().getMethod("baseCostModifier").invoke(cap)).doubleValue();
        return capacity > 0 && cost > 0 ? new Wand(resource, capacity, cost) : null;
    }

    private static void objectAspects(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                      Set<String> required) throws ReflectiveOperationException {
        if (required.isEmpty()) return;
        var resolve = Class.forName("dev.tc4port.thaumcraft.common.ObjectAspectResolver").getMethod("resolve", ItemStack.class);
        var serialized = Class.forName(API + "aspect.AspectId").getMethod("serialized");
        var sources = new TreeMap<String, Map<Integer, List<AcquisitionResource>>>();
        for (var item : BuiltInRegistries.ITEM) {
            var id = BuiltInRegistries.ITEM.getKey(item);
            if (!Set.of("minecraft", "thaumcraft", "thaumadds").contains(id.getNamespace())) continue;
            var stack = item.getDefaultInstance();
            if (stack.isEmpty() || stack.getMaxStackSize() == 1) continue;
            for (var entry : ((Map<?, ?>) resolve.invoke(null, stack)).entrySet()) {
                var aspect = normalize(serialized.invoke(entry.getKey()).toString());
                if (!required.contains(aspect) || !(entry.getValue() instanceof Integer amount) || amount <= 0) continue;
                sources.computeIfAbsent(aspect, unused -> new TreeMap<>())
                        .computeIfAbsent(amount, unused -> new ArrayList<>()).add(item(id));
            }
        }
        sources.forEach((aspect, amounts) -> amounts.forEach((amount, donors) ->
                AcquisitionSpecialSupply.add(routes, id("sources/object_aspects/" + aspect + "/" + amount), aspect(aspect),
                        List.of(new Input(donors.stream().distinct().sorted().toList(), 1, false)),
                        amount, amount, 0, 1, 0, "native_object_aspects_per_item")));
    }

    private static List<Input> crucibleSetup() {
        return List.of(Input.keep(CAULDRON, 1),
                Input.keep(new AcquisitionResource(AcquisitionResource.Kind.FLUID, ResourceLocation.withDefaultNamespace("water")), 1000),
                Input.keep(new AcquisitionResource(AcquisitionResource.Kind.FLUID, ResourceLocation.withDefaultNamespace("lava")), 1000));
    }

    private static boolean appendItem(AcquisitionNativeRecipes source, List<Input> inputs, JsonObject row, String key) {
        var value = source.input(row.get(key), false);
        if (value == null) return false;
        inputs.add(value);
        return true;
    }

    static final class Research {
        private final Method parse;
        private final Map<?, ?> entries;
        private final Map<String, Boolean> resolved = new LinkedHashMap<>();

        Research() throws ReflectiveOperationException {
            parse = Class.forName(API + "research.ResearchKey").getMethod("parse", String.class);
            var registry = Class.forName(API + "research.ResearchApi").getMethod("registry").invoke(null);
            entries = (Map<?, ?>) Class.forName(API + "research.ResearchRegistryView").getMethod("entries").invoke(registry);
        }

        boolean available(String key) throws ReflectiveOperationException {
            if (key.isBlank()) return true;
            var prior = resolved.get(key);
            if (prior != null) return prior;
            boolean available = entries.containsKey(parse.invoke(null, key));
            resolved.put(key, available);
            return available;
        }
    }

    static AcquisitionResource vis(String name) { return item(id("vis")).state(name); }
    private static AcquisitionResource aspect(String name) { return item(id("essentia")).state(name); }
    private static String normalize(String name) { return name.startsWith("thaumcraft:") ? name.substring("thaumcraft:".length()) : name.replace(':', '/'); }
    private static String researchCondition(String key) { return key.isBlank() ? "" : "/research_" + key.toLowerCase(java.util.Locale.ROOT); }
    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("thaumcraft", path); }
}
