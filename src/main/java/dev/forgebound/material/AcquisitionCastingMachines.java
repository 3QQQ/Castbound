package dev.forgebound.material;

import com.google.gson.JsonObject;
import dev.forgebound.Forgebound;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.PartRecipe;
import dev.forgebound.equipment.ToolPartDefinition;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.metallurgy.CastingRecipe;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;

import java.lang.reflect.Method;
import java.util.*;
import java.util.stream.Stream;

/** Captures Enthalpy's installed casting bridge after both mods have finished importing the active pack. */
final class AcquisitionCastingMachines {
    private static final ResourceLocation COLD = ResourceLocation.parse("mekenthalpy:cold_forming");
    private static final ResourceLocation ROCK = ResourceLocation.parse("mekenthalpy:rock_melting");
    private static final ResourceLocation FOUNDRY = ResourceLocation.parse("forgebound:casting");
    private static final String COLD_PATH = "integration/forgebound/cold_forming/generated/";
    private static final String ROCK_PATH = "integration/forgebound/rock_melting/generated/";
    private static final String PART_MELT = ROCK_PATH + "parts/";

    static boolean imported(ResourceLocation id, ResourceLocation serializer) {
        return id.getNamespace().equals("mekenthalpy") && (serializer.equals(COLD) && id.getPath().startsWith(COLD_PATH)
                || serializer.equals(ROCK) && id.getPath().startsWith(ROCK_PATH));
    }

    private record Bridge(Method cold, Method rock) {
        private static final Bridge API = bind();

        private static Bridge bind() {
            try {
                var prefix = "dev.mekenthalpy.integration.forgebound.";
                return new Bridge(Class.forName(prefix + "ForgeboundCastingBridge").getMethod("output", ServerLevel.class,
                        RecipeHolder.class, ItemStack.class, FluidStack.class), Class.forName(prefix + "ForgeboundMeltingBridge")
                        .getMethod("output", ServerLevel.class, RecipeHolder.class, ItemStack.class));
            } catch (ClassNotFoundException ignored) {
                return null;
            } catch (ReflectiveOperationException | LinkageError incompatible) {
                Forgebound.LOGGER.warn("Could not bind the installed Enthalpy casting bridge", incompatible);
                return null;
            }
        }
    }

    static boolean installed() {
        return BuiltInRegistries.RECIPE_SERIALIZER.containsKey(COLD) && Bridge.API != null;
    }

    private record Cold(RecipeHolder<?> holder, JsonObject json, SizedFluidIngredient liquid, Optional<Ingredient> mold) {
        boolean accepts(ItemStack stack, FluidStack fluid) {
            return liquid.test(fluid) && mold.map(value -> value.test(stack)).orElseGet(stack::isEmpty);
        }
    }
    private record Melt(RecipeHolder<?> holder, JsonObject json, SizedIngredient input) {
        int priority() {
            return !imported(holder.id(), ROCK) ? 0 : holder.id().getPath().startsWith(PART_MELT) ? 2 : 1;
        }
    }
    private record ProducedPart(ItemStack stack, AcquisitionResource resource, AcquisitionRecipes.Route source) {}
    private record FoundryLiquid(boolean basin, net.minecraft.world.level.material.Fluid fluid) {}

    private final ServerLevel level;
    private final MaterialReload.Snapshot snapshot;
    private final AcquisitionRecipes.LiveMachines formats;
    private final List<Cold> cold = new ArrayList<>();
    private final List<Melt> melts = new ArrayList<>();
    private final Map<net.minecraft.world.level.material.Fluid, List<Cold>> byLiquid = new HashMap<>();
    private final Map<AcquisitionResource, Set<AcquisitionRecipes.Route>> added = new LinkedHashMap<>();
    private final Set<AcquisitionResource> shieldQueue = new HashSet<>();
    private final ArrayDeque<ItemStack> shields = new ArrayDeque<>();
    private final List<ProducedPart> castParts = new ArrayList<>();
    private boolean convertsShieldToStock;
    private final Set<net.minecraft.world.item.Item> carriers = Set.copyOf(EquipmentContent.dataPartItems());
    private final Map<ResourceLocation, ToolPartDefinition> nativeParts = EquipmentContent.nativeParts();
    private final Map<net.minecraft.world.item.Item, List<ItemStack>> carrierStock = new HashMap<>();

    private AcquisitionCastingMachines(ServerLevel level, MaterialReload.Snapshot snapshot) {
        this.level = level;
        this.snapshot = snapshot;
        formats = new AcquisitionRecipes.LiveMachines(level.getServer().getResourceManager(), level.registryAccess());
    }

    static AcquisitionCastingMachines read(ServerLevel level, MaterialReload.Snapshot snapshot) {
        var machines = new AcquisitionCastingMachines(level, snapshot);
        var manager = level.getRecipeManager();
        for (var holder : manager.getRecipes()) {
            var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer());
            if (!COLD.equals(type) && !ROCK.equals(type)) continue;
            var json = machines.encode(holder);
            if (COLD.equals(type)) {
                var liquid = SizedFluidIngredient.FLAT_CODEC.parse(machines.formats.ops, json.get("liquid")).getOrThrow();
                var mold = Optional.ofNullable(json.get("mold")).map(raw -> Ingredient.CODEC_NONEMPTY.parse(machines.formats.ops, raw).getOrThrow());
                machines.cold.add(new Cold(holder, json, liquid, mold));
            } else {
                var input = SizedIngredient.FLAT_CODEC.parse(machines.formats.ops, json.get("input")).getOrThrow();
                machines.melts.add(new Melt(holder, json, input));
            }
        }
        machines.cold.sort(Comparator.comparing(c -> c.holder().id()));
        machines.melts.sort(Comparator.comparingInt(Melt::priority).thenComparing(m -> m.holder().id()));
        return machines;
    }

    AcquisitionRecipes stock() {
        try {
            casting(false);
            foundryParts();
            recycling();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not evaluate installed Enthalpy casting recipes", failure);
        }
        return merge(snapshot.pendingCosts().stock());
    }

    AcquisitionRecipes shields(AcquisitionRecipes base) {
        try {
            casting(true);
            meltCastParts();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not evaluate installed Enthalpy shield casts", failure);
        }
        return merge(base);
    }

    boolean convertsShieldToStock() { return convertsShieldToStock; }

    private AcquisitionRecipes merge(AcquisitionRecipes base) {
        var graph = base.withAdditions(added);
        added.clear();
        castParts.clear();
        return graph;
    }

    private JsonObject encode(RecipeHolder<?> holder) {
        return Recipe.CODEC.encodeStart(formats.ops, holder.value()).getOrThrow().getAsJsonObject();
    }

    private void casting(boolean shieldPhase) throws ReflectiveOperationException {
        if (!shieldPhase) for (var recipe : cold) {
            var liquids = new HashSet<net.minecraft.world.level.material.Fluid>();
            for (var example : recipe.liquid().getFluids()) {
                if (liquids.add(example.getFluid())) byLiquid.computeIfAbsent(example.getFluid(), ignored -> new ArrayList<>()).add(recipe);
            }
        }
        var replates = new ArrayList<Cold>();
        if (shieldPhase) snapshot.pendingCosts().shields().samples().forEach(this::queueShield);
        for (var recipe : cold) {
            if (!imported(recipe.holder().id(), COLD)) continue;
            boolean shieldMold = recipe.mold().stream().flatMap(i -> Arrays.stream(i.getItems()))
                    .anyMatch(s -> EquipmentContent.gearKind(s) == ToolKind.PLATE_SHIELD);
            boolean shieldOutput = EquipmentContent.gearKind(recipe.holder().value().getResultItem(level.registryAccess())) == ToolKind.PLATE_SHIELD;
            if (shieldOutput == shieldPhase) {
                for (var mold : examples(recipe.mold())) {
                    if (EquipmentContent.gearKind(mold) != ToolKind.PLATE_SHIELD) coldBatch(recipe, mold);
                }
            }
            if (shieldPhase && shieldMold) replates.add(recipe);
        }
        while (!shields.isEmpty()) {
            var mold = shields.remove();
            for (var recipe : replates) if (recipe.mold().orElseThrow().test(mold)) coldBatch(recipe, mold);
        }
    }

    private void coldBatch(Cold recipe, ItemStack mold) throws ReflectiveOperationException {
        var input = stock(mold);
        if (!mold.isEmpty() && input == null) return;
        for (var example : recipe.liquid().getFluids()) {
            var fluid = new FluidStack(example.getFluid(), recipe.liquid().amount());
            if (!recipe.accepts(mold, fluid)) continue;
            var winner = byLiquid.get(fluid.getFluid()).stream().filter(c -> c.accepts(mold, fluid)).findFirst().orElseThrow();
            if (winner != recipe) continue;
            var output = (ItemStack) Bridge.API.cold().invoke(null, level, recipe.holder(), mold, fluid);
            var key = stock(output);
            if (key == null) continue;
            var fields = castingFields("liquid", "output", input, fluid, key);
            var rows = formats.batch(COLD, recipe.holder().id(), recipe.json(), fields);
            if (input != null && input.kind() == AcquisitionResource.Kind.SHIELD && key.kind() != AcquisitionResource.Kind.SHIELD
                    && !rows.isEmpty()) convertsShieldToStock = true;
            remember(output, key, rows);
        }
    }

    /** A foundry part can also be fed to the rock melter. Use the casting station's selection order. */
    private void foundryParts() {
        var manager = level.getRecipeManager();
        var defaults = MaterialReload.equipmentCasts(level.getServer().getResourceManager()).filter(h -> manager.byKey(h.id()).isEmpty());
        var groups = new LinkedHashMap<FoundryLiquid, List<RecipeHolder<CastingRecipe>>>();
        Stream.concat(MetallurgyContent.authoredCasting(level).stream(), defaults).filter(h -> !h.value().treatsWorkpiece()).forEach(h -> groups.computeIfAbsent(
                new FoundryLiquid(h.value().basin(), h.value().fluid().getFluid()), ignored -> new ArrayList<>()).add(h));
        for (var group : groups.values()) for (var holder : group) {
            var recipe = holder.value();
            if (EquipmentContent.castPartId(recipe.result()) == null || !recipe.fluid().getComponentsPatch().isEmpty()) continue;
            var json = encode(holder);
            for (var mold : examples(recipe.mold())) {
                var input = stock(mold);
                if (!mold.isEmpty() && input == null) continue;
                var slot = new SingleRecipeInput(mold);
                var winner = group.stream().filter(h -> h.value().matches(recipe.basin(), slot, recipe.fluid())).findFirst();
                if (winner.orElse(null) != holder) continue;
                var result = EquipmentContent.castingResult(level, mold, recipe.result());
                EquipmentContent.recordCastCharge(level, mold, result, recipe.fluid());
                var key = stock(result);
                if (key == null) continue;
                remember(result, key, formats.batch(FOUNDRY, holder.id(), json, castingFields("fluid", "result", input, recipe.fluid(), key)));
            }
        }
    }

    private static Map<String, AcquisitionResource> castingFields(String fluidField, String outputField, AcquisitionResource mold,
                                                                   FluidStack fluid, AcquisitionResource output) {
        var liquid = new AcquisitionResource(AcquisitionResource.Kind.FLUID, BuiltInRegistries.FLUID.getKey(fluid.getFluid()));
        return mold == null ? Map.of(fluidField, liquid, outputField, output) : Map.of(fluidField, liquid, outputField, output, "mold", mold);
    }

    private List<ItemStack> examples(Optional<Ingredient> operand) {
        if (operand.isEmpty()) return List.of(ItemStack.EMPTY);
        var result = new ArrayList<ItemStack>();
        var ingredient = operand.orElseThrow();
        for (var sample : ingredient.getItems()) {
            var part = EquipmentContent.partId(sample);
            if (part == null && carriers.contains(sample.getItem())) {
                var candidates = carrierStock.computeIfAbsent(sample.getItem(), carrier -> snapshot.toolParts().entrySet().stream()
                        .map(e -> EquipmentContent.apiPartStack(e.getKey(), e.getValue())).filter(s -> s.getItem() == carrier).toList());
                candidates.stream().filter(ingredient::test).forEach(result::add);
                continue;
            }
            var id = part == null ? BuiltInRegistries.ITEM.getKey(sample.getItem()) : part;
            var definition = definition(id);
            var canonical = definition == null ? sample.getItem().getDefaultInstance()
                    : EquipmentContent.apiPartStack(id, definition);
            if (ingredient.test(canonical)) result.add(canonical);
        }
        return result;
    }

    private AcquisitionResource stock(ItemStack stack) {
        if (stack.isEmpty()) return null;
        if (EquipmentContent.gearKind(stack) == ToolKind.PLATE_SHIELD) {
            return EquipmentContent.gearPartIds(stack).size() == 2 ? snapshot.pendingCosts().shields().key(stack) : null;
        }
        var id = EquipmentContent.castPartId(stack);
        if (id != null) {
            var definition = definition(id);
            if (definition == null || EquipmentContent.partRole(stack) != definition.role()) return null;
            if (!EquipmentContent.isStockPart(stack, id, definition)) return null;
            return EquipmentContent.partId(stack) == null ? AcquisitionResource.item(id) : new AcquisitionResource(AcquisitionResource.Kind.PART, id);
        }
        return carriers.contains(stack.getItem()) || !ItemStack.isSameItemSameComponents(stack, stack.getItem().getDefaultInstance())
                ? null : AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private ToolPartDefinition definition(ResourceLocation id) {
        return nativeParts.getOrDefault(id, snapshot.toolParts().get(id));
    }

    private void remember(ItemStack output, AcquisitionResource key, List<AcquisitionRecipes.Route> rows) {
        for (var row : rows) {
            add(row);
            if (row.outputs().equals(Set.of(key)) && EquipmentContent.castPartId(output) != null && row.products() == output.getCount())
                castParts.add(new ProducedPart(output, key, row));
            if (row.outputs().contains(key) && key.kind() == AcquisitionResource.Kind.SHIELD) queueShield(output);
        }
    }

    private void queueShield(ItemStack stack) {
        if (shieldQueue.add(snapshot.pendingCosts().shields().key(stack))) shields.add(stack);
    }

    private void recycling() throws ReflectiveOperationException {
        for (var melt : melts) {
            if (!imported(melt.holder().id(), ROCK) || melt.holder().id().getPath().startsWith(PART_MELT)) continue;
            for (var stack : examples(Optional.of(melt.input().ingredient()))) {
                var key = stock(stack);
                if (key == null) continue;
                if (EquipmentContent.castPartId(stack) == null) {
                    melt(stack, key, null, melt);
                    continue;
                }
                // Raw and charged copies have the same part identity but different refunds.
                for (var route : snapshot.acquisitionRecipes().routes().getOrDefault(key, List.of())) {
                    var source = level.getRecipeManager().byKey(route.id()).orElse(null);
                    if (source == null) continue;
                    var recipe = source.value();
                    if (!(recipe instanceof PartRecipe) && !ResourceLocation.parse("forgebound_engineering:pressing")
                            .equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer()))) continue;
                    var result = recipe.getResultItem(level.registryAccess());
                    if (ItemStack.isSameItemSameComponents(result, stack) && result.getCount() == route.expectedProducts())
                        melt(result, key, route, melt);
                }
            }
        }
        meltCastParts();
    }

    private void meltCastParts() throws ReflectiveOperationException {
        for (var producer : castParts) melt(producer.stack(), producer.resource(), producer.source(), null);
    }

    private void melt(ItemStack stack, AcquisitionResource key, AcquisitionRecipes.Route producer, Melt required) throws ReflectiveOperationException {
        var batch = stack.copyWithCount(required == null ? 1 : required.input().count());
        for (var candidate : melts) {
            if (!candidate.input().test(batch)) continue;
            var result = (FluidStack) Bridge.API.rock().invoke(null, level, candidate.holder(), batch);
            if (result.isEmpty()) continue;
            if (!imported(candidate.holder().id(), ROCK) || required != null && required != candidate || !result.getComponentsPatch().isEmpty()) return;
            var id = candidate.holder().id();
            var output = new AcquisitionResource(AcquisitionResource.Kind.FLUID, BuiltInRegistries.FLUID.getKey(result.getFluid()));
            var input = key;
            if (producer != null) {
                var stateId = id.withSuffix("/stock/" + key.id().getNamespace() + "/" + key.id().getPath() + "/" + result.getAmount());
                input = new AcquisitionResource(AcquisitionResource.Kind.RECYCLABLE_PART, stateId);
            }
            var json = candidate.json().deepCopy();
            json.getAsJsonObject("output").addProperty("amount", result.getAmount());
            var rows = formats.batch(ROCK, id, json, Map.of("input", input, "output", output));
            if (producer != null && !rows.isEmpty()) add(new AcquisitionRecipes.Route(producer.id(), producer.inputs(),
                    producer.process(), producer.products(), producer.machine(), Set.of(input), producer.usageTicks(),
                    producer.minimumTier(), producer.expectedProducts(), producer.operationUnits(), producer.conditions()));
            rows.forEach(this::add);
            return;
        }
    }

    private void add(AcquisitionRecipes.Route row) {
        for (var key : row.outputs()) added.computeIfAbsent(key, unused -> new LinkedHashSet<>()).add(row);
    }
}
