package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.BlockFamily;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Uses empty storage as the stock condition, with distinct input and output identities for double chests. */
final class AcquisitionStorage {
    private static final String NAMESPACE = "sophisticatedstorage";
    private static final String PACKAGE = "net.p3pp3rf1y.sophisticatedstorage.";
    private static final ResourceLocation DOUBLE = id("double_chest_tier_upgrade");
    private static final ResourceLocation DOUBLE_SHAPELESS = id("double_chest_tier_upgrade_shapeless");
    private static final ResourceLocation SINGLE = id("storage_tier_upgrade");
    private static final ResourceLocation SINGLE_SHAPELESS = id("storage_tier_upgrade_shapeless");
    private static final ResourceLocation WOOD = id("generic_wood_storage");
    private static final ResourceLocation CHEST_TO_SHULKER = id("shulker_box_from_chest");
    private static final ResourceLocation VANILLA_SHULKER = id("shulker_box_from_vanilla_shapeless");
    private static final Set<ResourceLocation> TYPES = Set.of(SINGLE, SINGLE_SHAPELESS, DOUBLE, DOUBLE_SHAPELESS, WOOD, CHEST_TO_SHULKER, VANILLA_SHULKER);
    private static final Set<String> APPEARANCE = Set.of("sophisticatedstorage:wood_type", "sophisticatedcore:main_color", "sophisticatedcore:accent_color");

    private record Job(ResourceLocation type, AcquisitionProcessSources.Job cost, Recipe<?> recipe) {}

    private final List<Job> jobs = new ArrayList<>();

    static boolean supports(ResourceLocation serializer) { return TYPES.contains(serializer); }

    void add(ResourceLocation serializer, AcquisitionProcessSources.Job cost, Recipe<?> recipe) { jobs.add(new Job(serializer, cost, recipe)); }

    void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, HolderLookup.Provider registries,
                Function<JsonElement, List<AcquisitionResource>> items) {
        if (jobs.isEmpty()) return;
        try {
            var chests = Class.forName(PACKAGE + "item.ChestBlockItem");
            var storage = Class.forName(PACKAGE + "item.StorageBlockItem");
            var tanks = Class.forName(PACKAGE + "item.TankBlockItem");
            var shulkers = Class.forName(PACKAGE + "item.ShulkerBoxItem");
            var families = woodFamilies();
            var pack = dropPacked();
            var tapes = packingTape(pack);
            var packed = new LinkedHashSet<AcquisitionResource>();
            for (var job : jobs) {
                if (job.cost().tier() == 0) continue;
                var choices = slots(job.cost().recipe(), items);
                var result = job.recipe().getResultItem(registries);
                if (choices.isEmpty() || result.isEmpty() || !stockResult(job.cost().recipe())) continue;
                var output = AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(result.getItem()));
                if (job.type().equals(DOUBLE) || job.type().equals(DOUBLE_SHAPELESS)) {
                    if (chests.isInstance(result.getItem())) for (int index = 0; index < choices.size(); index++) {
                        var sources = choices.get(index).stream().filter(choice -> chests.isInstance(item(choice))).toList();
                        if (sources.isEmpty()) continue;
                        var operands = new ArrayList<>(choices);
                        operands.set(index, sources.stream().map(AcquisitionStorage::doubled).toList());
                        packed.addAll(sources);
                        emit(routes, job, operands, doubled(output), result.getCount(), "double_chest_upgrade");
                    }
                } else if (job.type().equals(SINGLE) || job.type().equals(SINGLE_SHAPELESS)) {
                    if (storage.isInstance(result.getItem()) || tanks.isInstance(result.getItem())) {
                        for (int index = 0; index < choices.size(); index++) {
                            var sources = choices.get(index).stream().filter(choice -> storage.isInstance(item(choice)) || tanks.isInstance(item(choice))).toList();
                            if (sources.isEmpty()) continue;
                            var inputs = new ArrayList<>(choices);
                            inputs.set(index, sources);
                            emit(routes, job, inputs, output, result.getCount(), "empty_storage_upgrade");
                            break;
                        }
                    }
                } else if (job.type().equals(WOOD)) {
                    woodRoutes(routes, job, choices, output, result.getCount(), families);
                } else if (shulkers.isInstance(result.getItem())) {
                    shulkerRoutes(routes, job, choices, output, result, chests);
                }
            }
            if (pack) {
                for (var source : packed) pack(routes, source, null);
            } else {
                for (var source : packed) for (var tape : tapes) pack(routes, source, tape);
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Optional versions keep their own crafting rules when the relevant APIs differ.
        }
    }

    private static boolean stockResult(JsonObject recipe) {
        return recipe.get("result") instanceof JsonObject stack && (!stack.has("components")
                || stack.get("components") instanceof JsonObject data && APPEARANCE.containsAll(data.keySet()));
    }

    private static List<List<AcquisitionResource>> slots(JsonObject recipe, Function<JsonElement, List<AcquisitionResource>> items) {
        var choices = new ArrayList<List<AcquisitionResource>>();
        if (recipe.get("pattern") instanceof JsonArray rows && recipe.get("key") instanceof JsonObject key) {
            for (var row : rows) for (char symbol : row.getAsString().toCharArray()) {
                if (symbol != ' ') choices.add(items.apply(key.get(String.valueOf(symbol))));
            }
        } else if (recipe.get("ingredients") instanceof JsonArray list) {
            for (var ingredient : list) choices.add(items.apply(ingredient));
        }
        return choices.stream().anyMatch(List::isEmpty) ? List.of() : choices;
    }

    private static void shulkerRoutes(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job,
                                      List<List<AcquisitionResource>> choices, AcquisitionResource output, ItemStack result, Class<?> chests)
            throws ReflectiveOperationException {
        boolean vanilla = job.type().equals(VANILLA_SHULKER);
        var convert = vanilla ? null : job.recipe().getClass().getDeclaredMethod("canConvert", ItemStack.class, ItemStack.class);
        if (convert != null) convert.setAccessible(true);
        var remaining = new ArrayList<>(choices);
        for (int index = 0; index < choices.size(); index++) {
            var sources = new ArrayList<AcquisitionResource>();
            var other = new ArrayList<AcquisitionResource>();
            for (var choice : choices.get(index)) {
                var item = item(choice);
                boolean source = vanilla ? item instanceof BlockItem block && block.getBlock() instanceof ShulkerBoxBlock : chests.isInstance(item);
                if (!source) other.add(choice);
                else if (vanilla || (boolean) convert.invoke(job.recipe(), item.getDefaultInstance(), result)) sources.add(choice);
            }
            if (!sources.isEmpty()) {
                var inputs = new ArrayList<>(remaining);
                inputs.set(index, List.copyOf(sources));
                emit(routes, job, inputs, output, result.getCount(), "empty_shulker_conversion");
            }
            if (other.isEmpty()) break;
            remaining.set(index, List.copyOf(other));
        }
    }

    private static Map<Item, BlockFamily> woodFamilies() throws ReflectiveOperationException {
        var block = Class.forName(PACKAGE + "block.WoodStorageBlockBase");
        var types = (Map<?, ?>) block.getField("CUSTOM_TEXTURE_WOOD_TYPES").get(null);
        var families = new LinkedHashMap<Item, BlockFamily>();
        for (var value : types.values()) {
            if (!(value instanceof BlockFamily family)) continue;
            families.put(family.getBaseBlock().asItem(), family);
            var slab = family.get(BlockFamily.Variant.SLAB);
            if (slab != null) families.put(slab.asItem(), family);
        }
        return families;
    }

    private static void woodRoutes(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job,
                                    List<List<AcquisitionResource>> choices, AcquisitionResource output, int count,
                                    Map<Item, BlockFamily> nativeFamilies) {
        // One unfamiliar timber or two known, distinct families are sufficient witnesses for the native gate.
        var checked = new LinkedHashSet<List<List<AcquisitionResource>>>();
        for (int first = 0; first < choices.size(); first++) {
            var source = choices.get(first);
            if (source.size() < 2) continue;
            var unfamiliar = source.stream().filter(choice -> !nativeFamilies.containsKey(item(choice))).toList();
            if (!unfamiliar.isEmpty()) {
                var inputs = new ArrayList<>(choices);
                inputs.set(first, unfamiliar);
                checked.add(ordered(inputs));
            }
            var groups = new LinkedHashMap<BlockFamily, List<AcquisitionResource>>();
            for (var choice : source) {
                var family = nativeFamilies.get(item(choice));
                if (family != null) groups.computeIfAbsent(family, unused -> new ArrayList<>()).add(choice);
            }
            for (int second = first + 1; second < choices.size(); second++) {
                var alternative = choices.get(second);
                if (alternative.size() < 2) continue;
                for (var family : groups.entrySet()) {
                    var other = alternative.stream().filter(choice -> {
                        var assigned = nativeFamilies.get(item(choice));
                        return assigned != null && assigned != family.getKey();
                    }).toList();
                    if (other.isEmpty()) continue;
                    var inputs = new ArrayList<>(choices);
                    inputs.set(first, List.copyOf(family.getValue()));
                    inputs.set(second, other);
                    checked.add(ordered(inputs));
                }
            }
        }
        checked.forEach(inputs -> emit(routes, job, inputs, output, count, "mixed_or_generic_wood"));
    }

    private static List<List<AcquisitionResource>> ordered(List<List<AcquisitionResource>> inputs) {
        return inputs.stream().sorted(java.util.Comparator.comparing(List::toString)).toList();
    }

    private static boolean dropPacked() throws ReflectiveOperationException {
        var common = Class.forName(PACKAGE + "Config").getField("COMMON").get(null);
        var value = common.getClass().getField("dropPacked").get(common);
        try {
            return (boolean) value.getClass().getMethod("get").invoke(value);
        } catch (InvocationTargetException error) {
            if (!(error.getCause() instanceof IllegalStateException)) throw error;
            return (boolean) value.getClass().getMethod("getDefault").invoke(value);
        }
    }

    private static List<AcquisitionRecipes.Input> packingTape(boolean droppedPacked) {
        if (droppedPacked) return List.of();
        var tapes = new ArrayList<AcquisitionRecipes.Input>();
        for (var name : List.of("packing_tape", "super_packing_tape")) {
            var location = id(name);
            if (!BuiltInRegistries.ITEM.containsKey(location)) continue;
            int life = BuiltInRegistries.ITEM.get(location).getDefaultInstance().getMaxDamage();
            if (life >= 2) tapes.add(new AcquisitionRecipes.Input(List.of(AcquisitionResource.item(location)), 1, false, 2.0 / life));
        }
        return tapes;
    }

    private static void pack(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionResource source, AcquisitionRecipes.Input tape) {
        var chest = doubled(source);
        var single = new AcquisitionRecipes.Input(List.of(source), 2, false);
        var inputs = tape == null ? List.of(single) : List.of(single, tape);
        var id = ResourceLocation.fromNamespaceAndPath("forgebound", "storage_pair/" + source.id().getNamespace() + "/" + source.id().getPath());
        var route = new AcquisitionRecipes.Route(id, inputs, 0, 1, true, Set.of(chest), 0, 1, 1, 0, "unlinked_empty_double_chest");
        routes.computeIfAbsent(chest, unused -> new ArrayList<>()).add(route);
    }

    private static void emit(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Job job,
                             List<List<AcquisitionResource>> choices, AcquisitionResource output, int count, String basis) {
        var cost = new ArrayList<AcquisitionRecipes.Input>();
        for (var slot : choices) {
            var materials = slot.stream().filter(input -> !input.equals(output)).toList();
            if (materials.isEmpty()) return;
            cost.add(new AcquisitionRecipes.Input(materials, 1, false));
        }
        AcquisitionProcessSources.emit(routes, job.cost(), cost, Map.of(output, new AcquisitionProcessSources.Amount(count, count)), job.cost().tier(), 0, basis);
    }

    private static Item item(AcquisitionResource resource) { return BuiltInRegistries.ITEM.get(resource.id()); }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(NAMESPACE, path); }
    private static AcquisitionResource doubled(AcquisitionResource chest) { return new AcquisitionResource(AcquisitionResource.Kind.DOUBLE_CHEST, chest.id()); }
}
