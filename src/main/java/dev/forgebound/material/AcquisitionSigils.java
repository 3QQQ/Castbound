package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.neoforge.common.conditions.ICondition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static dev.forgebound.material.AcquisitionRecipes.count;
import static dev.forgebound.material.AcquisitionRecipes.location;
import static dev.forgebound.material.AcquisitionResource.item;

/** Native division recipes apply their state checks in addition to the ordinary shaped ingredients. */
final class AcquisitionSigils {
    private static final ResourceLocation DIVISION = id("shaped_division");
    private static final ResourceLocation UNSTABLE = id("shaped_unstable");
    static final AcquisitionResource SIGIL = item(id("division_sigil"));
    static final AcquisitionResource INACTIVE = state(SIGIL, "inactive");
    static final AcquisitionResource USE = state(SIGIL, "use");
    static final AcquisitionResource INVERTED = state(SIGIL, "inverted");
    static final String CHARGE_PREFIX = SIGIL.id().getPath() + "/charges/";
    private static final AcquisitionResource INGOT = item(id("unstable_ingot"));
    private static final AcquisitionResource TIMED = state(INGOT, "timed");
    private static final AcquisitionResource RING = item(id("angel_ring"));
    private static final Set<String> RING_VARIANTS = Set.of("gold", "bat", "butterfly", "feather", "demon");

    private record Craft(AcquisitionProcessSources.Job job, boolean division) {}

    private final ResourceManager resources;
    private final HolderLookup.Provider registries;
    private final ICondition.IContext context;
    private final Map<ResourceLocation, Set<ResourceLocation>> itemTags;
    private final Function<JsonElement, List<AcquisitionResource>> ingredients;
    private final List<Craft> crafts = new ArrayList<>();

    AcquisitionSigils(ResourceManager resources, HolderLookup.Provider registries, ICondition.IContext context,
                     Map<ResourceLocation, Set<ResourceLocation>> itemTags, Function<JsonElement, List<AcquisitionResource>> ingredients) {
        this.resources = resources;
        this.registries = registries;
        this.context = context;
        this.itemTags = itemTags;
        this.ingredients = ingredients;
    }

    static boolean supports(ResourceLocation serializer) {
        return DIVISION.equals(serializer) || UNSTABLE.equals(serializer);
    }

    void add(ResourceLocation serializer, AcquisitionProcessSources.Job job) {
        if (job.tier() > 0) crafts.add(new Craft(job, DIVISION.equals(serializer)));
    }

    int append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        if (!BuiltInRegistries.ITEM.containsKey(SIGIL.id())) return 0;
        for (var craft : crafts) {
            if (craft.division()) {
                var mode = location(craft.job().recipe().get("inversion"));
                if (!is(mode, "inverted")) collect(routes, craft, false, is(mode, "uninverted") ? "" : "accepts_either");
                if (!is(mode, "uninverted")) collect(routes, craft, true, is(mode, "inverted") ? "" : "accepts_either");
            } else {
                collect(routes, craft, false, "");
            }
        }
        return SigilAcquisitionSites.append(routes, resources, registries, context, itemTags);
    }

    private void collect(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Craft craft, boolean inverted, String divisionMode) {
        var job = craft.job();
        var recipe = job.recipe();
        if (!(recipe.get("pattern") instanceof JsonObject pattern) || !(recipe.get("result") instanceof JsonObject result)) return;
        var output = output(result, craft.division());
        int products = count(result, "count", 1, 256);
        if (output == null || products == 0) return;
        var stability = location(recipe.get("stability"));
        var inputs = new ArrayList<AcquisitionRecipes.Input>();
        if (!AcquisitionRecipes.collectPattern(pattern.get("key"), pattern.get("pattern"), value -> {
            var options = ingredients.apply(value);
            boolean retained = false;
            if (craft.division() && options.contains(SIGIL)) {
                // A mixed slot can spend a charge or a normal item. An inverted sigil survives crafting.
                if (inverted && options.size() != 1) return false;
                options = replace(options, SIGIL, inverted ? List.of(INVERTED) : List.of(USE));
                retained = inverted;
            }
            if (!craft.division() && options.contains(INGOT) && !is(stability, "stable")) {
                options = replace(options, INGOT, is(stability, "unstable") ? List.of(TIMED) : List.of(INGOT, TIMED));
            }
            options = options.stream().filter(option -> !option.equals(output)).toList();
            return !options.isEmpty() && inputs.add(new AcquisitionRecipes.Input(options, 1, retained));
        }) || inputs.isEmpty()) return;

        boolean usesSigil = inputs.stream().flatMap(input -> input.resources().stream()).anyMatch(
                input -> input.equals(INVERTED) || input.equals(USE));
        if (inverted && !usesSigil) return;
        boolean acceptsTimed = inputs.stream().anyMatch(input -> input.resources().contains(TIMED));
        String conditions = usesSigil ? (inverted ? "inverted_sigil_retained" : "active_sigil_use")
                + (divisionMode.isEmpty() ? "" : "/" + divisionMode) : "";
        if (output.equals(TIMED)) {
            int ticks = count(result.getAsJsonObject("components"), "excessive_utilities:countdown", 0, Integer.MAX_VALUE);
            conditions = conditions + "/vanilla_crafting_menu/" + ticks + "_ticks";
        } else if (acceptsTimed) conditions = "same_vanilla_crafting_menu_before_countdown";
        else if (is(stability, "stable")) conditions = "stable_ingot_only";
        var route = new AcquisitionRecipes.Route(job.id(), AcquisitionRecipes.combineInputs(inputs), job.process(), products,
                false, Set.of(output), 0, job.tier(), products, 0, conditions);
        routes.computeIfAbsent(output, unused -> new ArrayList<>()).add(route);
    }

    private static AcquisitionResource output(JsonObject result, boolean division) {
        var id = location(result.get("id"));
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) return null;
        var resource = item(id);
        if (!result.has("components")) return resource;
        var sigil = componentProduct(result);
        if (sigil != null) return sigil.resource();
        if (!(result.get("components") instanceof JsonObject components)) return null;
        if (division && resource.equals(INGOT) && components.keySet().equals(Set.of("excessive_utilities:countdown", "minecraft:max_stack_size"))
                && count(components, "excessive_utilities:countdown", 0, Integer.MAX_VALUE) > 0
                && count(components, "minecraft:max_stack_size", 0, 1) == 1) return TIMED;
        // Wing appearance has no effect on the ingredient cost or on other recipes using the ring.
        var variant = location(components.get("excessive_utilities:angel_ring_type"));
        return resource.equals(RING) && components.size() == 1 && variant != null && RING_VARIANTS.contains(variant.getPath()) ? resource : null;
    }

    private static List<AcquisitionResource> replace(List<AcquisitionResource> input, AcquisitionResource target, List<AcquisitionResource> replacement) {
        var options = new ArrayList<>(input);
        options.remove(target);
        options.addAll(replacement);
        return options.stream().distinct().sorted().toList();
    }

    private static boolean is(ResourceLocation identifier, String name) {
        return ResourceLocation.withDefaultNamespace(name).equals(identifier);
    }

    static AcquisitionResource state(AcquisitionResource resource, String suffix) {
        return new AcquisitionResource(AcquisitionResource.Kind.ITEM_STATE, resource.id().withSuffix("/" + suffix));
    }

    static AcquisitionRecipes.Product componentProduct(JsonObject result) {
        if (!SIGIL.id().equals(location(result.get("id"))) || !(result.get("components") instanceof JsonObject components)) return null;
        int quantity = count(result, "count", 1, 256);
        if (quantity == 0) return null;
        if (components.has("!excessive_utilities:remaining_uses")) return new AcquisitionRecipes.Product(INVERTED, quantity);
        if (!(components.get("excessive_utilities:remaining_uses") instanceof com.google.gson.JsonPrimitive uses)
                || !uses.isNumber() || uses.getAsInt() < 0) return null;
        var state = uses.getAsInt() == 0 ? INACTIVE : state(SIGIL, "charges/" + uses.getAsInt());
        return new AcquisitionRecipes.Product(state, quantity);
    }

    @SuppressWarnings("unchecked")
    static Integer defaultUses() {
        var component = (DataComponentType<Integer>) BuiltInRegistries.DATA_COMPONENT_TYPE.get(id("remaining_uses"));
        return component == null ? null : BuiltInRegistries.ITEM.get(SIGIL.id()).getDefaultInstance().get(component);
    }

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("excessive_utilities", path); }

    static int inversionKills() {
        try {
            var config = Class.forName("dev.aaronhowser.mods.excessive_utilities.config.ServerConfig");
            var spec = (net.neoforged.neoforge.common.ModConfigSpec.IntValue) config.getMethod("getInversionRitualKillsRequired")
                    .invoke(config.getField("CONFIG").get(null));
            try {
                return spec.get();
            } catch (IllegalStateException unloaded) {
                return spec.getDefault();
            }
        } catch (ReflectiveOperationException | LinkageError ignored) { return 0; }
    }
}
