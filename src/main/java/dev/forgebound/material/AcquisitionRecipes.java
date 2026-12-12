package dev.forgebound.material;

import com.google.common.primitives.Ints;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import dev.forgebound.metallurgy.CastingRecipe;
import dev.forgebound.metallurgy.MeltingRecipe;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.common.conditions.ConditionalOps;

import dev.forgebound.material.AcquisitionResource.Kind;

/** Acquisition uses recipe forms with deterministic outputs and known inputs. */
record AcquisitionRecipes(Map<AcquisitionResource, List<Route>> routes, Map<ResourceLocation, Set<ResourceLocation>> tags,
                          Optional<AcquisitionProcessSources.ClocheConfig> clocheConfig, Optional<MachineBinding> castingBinding,
                          int inversionKills, boolean deferredPotions) {
    static final AcquisitionRecipes EMPTY = new AcquisitionRecipes(Map.of(), Map.of(), Optional.empty(), Optional.empty(), 0, false);
    private static final ResourceLocation CASTING = ResourceLocation.parse("forgebound:casting");
    private static final int MAX_CHOICES = 128;
    private static final int MAX_ITEM_TAG_CHOICES = 512;
    private static final int MAX_COUNT = 256;
    private static final int MAX_AMOUNT = 1_000_000;
    private static final Set<String> COOKING = Set.of("minecraft:smelting", "minecraft:blasting", "minecraft:smoking", "minecraft:campfire_cooking");
    private static final Set<String> SUPPORTED = Set.of("minecraft:stonecutting", "minecraft:crafting_shaped",
            "minecraft:crafting_shapeless", "ae2:transform", "create:mechanical_crafting");

    record Input(List<AcquisitionResource> resources, int count, boolean retained, double expectedCount, boolean distinct) {
        Input(List<AcquisitionResource> resources, int count, boolean retained) { this(resources, count, retained, count); }
        Input(List<AcquisitionResource> resources, int count, boolean retained, double expectedCount) {
            this(resources, count, retained, expectedCount, false);
        }

        static Input distinctSetup(List<AcquisitionResource> resources, int count) {
            return new Input(resources, count, true, count, true);
        }

        static Input distinctConsumables(List<AcquisitionResource> items, int kinds, int batches) {
            return new Input(items, kinds, false, (double) kinds * batches, true);
        }

        static Input consume(AcquisitionResource resource, int count) { return new Input(List.of(resource), count, false); }
        static Input keep(AcquisitionResource resource, int count) { return new Input(List.of(resource), count, true); }

        boolean onlyOrdinaryItems() {
            return resources.getFirst().kind() == Kind.ITEM && resources.getLast().kind() == Kind.ITEM;
        }

    }
    record Product(AcquisitionResource resource, int count) {}
    record Route(ResourceLocation id, List<Input> inputs, int process, int products, boolean machine,
                 Set<AcquisitionResource> outputs, int usageTicks, int minimumTier, double expectedProducts,
                 int operationUnits, String conditions) {
        Route(ResourceLocation id, List<Input> inputs, int process, int products, boolean machine,
              Set<AcquisitionResource> outputs, int usageTicks, int minimumTier) {
            this(id, inputs, process, products, machine, outputs, usageTicks, minimumTier, products, 0, "");
        }

        boolean variableYield() { return expectedProducts != products || operationUnits != 0; }
    }

    private record Yield(int guaranteed, double expected) {
        Yield plus(Yield other) { return new Yield(guaranteed + other.guaranteed, expected + other.expected); }
    }

    private record RegistryData(Set<ResourceLocation> resources, Map<ResourceLocation, Set<ResourceLocation>> tags,
                                RegistryOps<JsonElement> ops, AcquisitionStock stock, List<AcquisitionResource> chargedParts,
                                Map<JsonElement, AcquisitionResource> states) {
        static final RegistryData EMPTY = new RegistryData(Set.of(), Map.of(), null, null, List.of(), Map.of());

        RegistryData withChargedParts(List<AcquisitionResource> allowed) {
            return new RegistryData(resources, tags, ops, stock, allowed, states);
        }

        RegistryData withStates(Map<JsonElement, AcquisitionResource> replacements) {
            return new RegistryData(resources, tags, ops, stock, chargedParts, replacements);
        }
    }

    record MachineBinding(ResourceLocation serializer, AcquisitionMachine format, AcquisitionMachine.TierRules tiers, String conditions) {
        MachineBinding select(Predicate<AcquisitionMachine.Format> predicate) {
            return new MachineBinding(serializer, new AcquisitionMachine(format.routes().stream().filter(predicate).toList()), tiers, conditions);
        }
    }
    record CastingCost(int tier, int process) {}
    private record ChargedRecipe(ResourceLocation id, MeltingRecipe value, JsonObject encoded, MachineBinding binding) {}

    private static Map<ResourceLocation, PackData.Entry<MachineBinding>> machineFormats(ResourceManager resources) {
        var data = new PackData(resources);
        var directFormats = data.read("forgebound/acquisition_recipe_types", AcquisitionMachine.CODEC);
        var bindings = new ArrayList<PackData.Entry<MachineBinding>>();
        data.read("forgebound/acquisition_recipe_groups", AcquisitionMachine.Group.CODEC).values().forEach(entry -> {
            var group = entry.value();
            group.machines().forEach((id, tiers) -> {
                var direct = directFormats.get(id);
                if (direct == null || entry.priority() > direct.priority()) {
                    bindings.add(new PackData.Entry<>(entry.id(),
                            new MachineBinding(id, group.format(), tiers, group.conditions()), entry.source(), entry.priority()));
                }
            });
        });
        var selected = new TreeMap<>(PackData.byTarget(bindings, MachineBinding::serializer));
        directFormats.forEach((id, direct) -> {
            var current = selected.get(id);
            if (current == null || direct.priority() >= current.priority()) {
                selected.put(id, new PackData.Entry<>(id,
                        new MachineBinding(id, direct.value(), AcquisitionMachine.TierRules.NONE, ""), direct.source(), direct.priority()));
            }
        });
        return selected;
    }

    record NativeRules(net.minecraft.server.MinecraftServer server, Map<ResourceLocation,PackData.Entry<MachineBinding>> bindings) {
        NativeRules(net.minecraft.server.MinecraftServer server) { this(server,machineFormats(server.getResourceManager())); }
        List<AcquisitionProcessSources.Job> jobs(ResourceLocation serializer) { return liveJobs(server,serializer,bindings.get(serializer)); }

        LiveRecipeBatch liveRecipes() {
            var selected = new HashMap<ResourceLocation, PackData.Entry<MachineBinding>>();
            bindings.forEach((serializer, entry) -> {
                if (!BuiltInRegistries.RECIPE_SERIALIZER.containsKey(serializer)) return;
                if (entry.value().format().routes().stream().noneMatch(AcquisitionMachine.Format::liveRecipes)) return;
                var binding = entry.value().select(AcquisitionMachine.Format::liveRecipes);
                selected.put(serializer, new PackData.Entry<>(entry.id(), binding, entry.source(), entry.priority()));
            });
            if (selected.isEmpty()) return new LiveRecipeBatch(Map.of(), List.of());
            var recipes = server.getRecipeManager().getRecipes().stream()
                    .filter(holder -> selected.containsKey(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer())))
                    .sorted(java.util.Comparator.comparing(RecipeHolder::id)).toList();
            return new LiveRecipeBatch(Map.copyOf(selected), recipes);
        }

        void appendLive(Map<AcquisitionResource, List<Route>> routes) {
            appendLive(liveRecipes(), routes);
        }

        void appendLive(LiveRecipeBatch batch, Map<AcquisitionResource, List<Route>> routes) {
            if (batch.recipes().isEmpty()) return;
            var machines = new LiveMachines(server.getResourceManager(), server.registryAccess(), batch.bindings());
            machines.collect(batch.recipes(), routes);
        }
    }

    record LiveRecipeBatch(Map<ResourceLocation, PackData.Entry<MachineBinding>> bindings, List<RecipeHolder<?>> recipes) {
        boolean sameRecipes(LiveRecipeBatch previous) {
            if (!bindings.equals(previous.bindings) || recipes.size() != previous.recipes.size()) return false;
            for (int index = 0; index < recipes.size(); index++) {
                var recipe = recipes.get(index);
                var other = previous.recipes.get(index);
                if (!recipe.id().equals(other.id()) || recipe.value() != other.value()) return false;
            }
            return true;
        }
    }

    private static EnumMap<Kind, RegistryData> registriesForRecipes(ResourceManager resources, RegistryOps<JsonElement> ops,
                                                                    ICondition.IContext context) {
        var data = new EnumMap<Kind, RegistryData>(Kind.class);
        for (var kind : List.of(Kind.ITEM, Kind.FLUID, Kind.CHEMICAL)) {
            var registry = BuiltInRegistries.REGISTRY.get(kind.registry.location());
            if (registry != null) data.put(kind, registryData(registry, context, ops, kind == Kind.ITEM ? new AcquisitionStock(resources, ops) : null));
        }
        return data;
    }

    /** Apply the pack's ordinary machine format to the specific stacks accepted or returned during execution. */
    static final class LiveMachines {
        final RegistryOps<JsonElement> ops;
        private final EnumMap<Kind, RegistryData> data;
        private final Map<ResourceLocation, PackData.Entry<MachineBinding>> bindings;
        private final AcquisitionReagents reagents;
        private final AcquisitionHeatSources heat;

        LiveMachines(ResourceManager resources, HolderLookup.Provider registries) {
            this(resources, registries, machineFormats(resources));
        }

        private LiveMachines(ResourceManager resources, HolderLookup.Provider registries,
                             Map<ResourceLocation, PackData.Entry<MachineBinding>> bindings) {
            ops = RegistryOps.create(JsonOps.INSTANCE, registries);
            data = registriesForRecipes(resources, ops, null);
            this.bindings = bindings;
            var maps = new AcquisitionDataMaps(resources, new ConditionalOps<>(ops, ICondition.IContext.EMPTY));
            reagents = new AcquisitionReagents(maps, data.get(Kind.ITEM).tags());
            heat = new AcquisitionHeatSources(maps, data.get(Kind.FLUID).tags(), () -> preparedTags(BuiltInRegistries.BLOCK, null));
        }

        void collect(List<RecipeHolder<?>> recipes, Map<AcquisitionResource, List<Route>> routes) {
            for (var holder : recipes) {
                var binding = bindings.get(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()));
                if (binding == null) continue;
                try {
                    Recipe.CODEC.encodeStart(ops, holder.value()).result().filter(JsonElement::isJsonObject).ifPresent(encoded -> {
                        var recipe = encoded.getAsJsonObject();
                        var serializer = binding.value().serializer();
                        if (AcquisitionAstralSorcery.supports(serializer)) {
                            var job = nativeProcess(holder.id(),recipe,binding.value());
                            if (job.tier()>0) {
                                var items = data.getOrDefault(Kind.ITEM,RegistryData.EMPTY);
                                AcquisitionAstralSorcery.append(routes,serializer,job,holder.value(),value -> itemChoices(value,items));
                            }
                        }
                        collectMachine(routes, data, holder.id(), recipe, binding.value(), reagents, heat);
                    });
                } catch (RuntimeException ignored) {
                    // Unrepresentable native ingredients remain available through the game recipe.
                }
            }
        }

        List<Route> batch(ResourceLocation serializer, ResourceLocation id, JsonObject recipe, Map<String, AcquisitionResource> fields) {
            var binding = bindings.get(serializer);
            if (binding == null) return List.of();
            var states = new java.util.IdentityHashMap<JsonElement, AcquisitionResource>();
            fields.forEach((field, state) -> {
                var value = recipe.get(field);
                if (value != null) states.put(value, state);
            });
            var scoped = new EnumMap<>(data);
            scoped.replaceAll((kind, view) -> view.withStates(states));
            var rows = new HashMap<AcquisitionResource, List<Route>>();
            collectMachine(rows, scoped, id, recipe, binding.value(), reagents, heat);
            return rows.values().stream().flatMap(List::stream).distinct().toList();
        }
    }

    static AcquisitionRecipes capture(ResourceManager resources, RecipeManager manager, HolderLookup.Provider registries,
                                      ICondition.IContext context) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        var schemes = machineFormats(resources);
        schemes.replaceAll((id, entry) -> new PackData.Entry<>(entry.id(), entry.value().select(format -> !format.liveRecipes()),
                entry.source(), entry.priority()));
        var data = registriesForRecipes(resources, ops, context);
        var maps = new AcquisitionDataMaps(resources, new ConditionalOps<>(ops, context == null ? ICondition.IContext.EMPTY : context));
        var reagents = new AcquisitionReagents(maps, data.getOrDefault(Kind.ITEM, RegistryData.EMPTY).tags());
        var heat = new AcquisitionHeatSources(maps, data.getOrDefault(Kind.FLUID, RegistryData.EMPTY).tags(),
                () -> preparedTags(BuiltInRegistries.BLOCK, context));
        var routes = new TreeMap<AcquisitionResource, List<Route>>();
        var drill = new AcquisitionLaserDrill();
        var excavator = new AcquisitionExcavator();
        var salvage = new AcquisitionSalvaging();
        var storage = new AcquisitionStorage();
        var items = data.getOrDefault(Kind.ITEM, RegistryData.EMPTY);
        var sigils = new AcquisitionSigils(resources, registries, context, items.tags(), value -> stockChoices(value, items));
        var snow = new ArrayList<AcquisitionProcessSources.Job>();
        var brewingServer = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        boolean deferredPotions = false;
        var bulkBrews = new ArrayList<AcquisitionProcessSources.Job>();
        var potionBottles = new ArrayList<AcquisitionProcessSources.Job>();
        var nativeTypes = AcquisitionProcessSources.TYPES.stream().filter(type -> hasNativeProcess(schemes.get(type)))
                .collect(Collectors.toUnmodifiableSet());
        var nativeRecipeTypes = new HashMap<ResourceLocation, RecipeType<?>>();
        var sieve = new LinkedHashMap<ResourceLocation, Map<AcquisitionResource, List<Route>>>();
        var charged = new ArrayList<ChargedRecipe>();
        var shadowedFoundry = MetallurgyContent.shadowedFoundryRecipes(manager, resources);
        var sorted = manager.getRecipes().stream().sorted(java.util.Comparator.comparing(RecipeHolder::id)).toList();
        items.stock().index(sorted, registries);
        var stationInputs = AcquisitionStationInputs.resolve(manager, resources, ops, value -> stockChoices(value, items));
        for (var holder : sorted) {
            if (shadowedFoundry.contains(holder.id())) continue;
            var recipe = holder.value();
            var serializer = BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer());
            if (serializer == null) continue;
            if (AcquisitionCastingMachines.imported(holder.id(), serializer)) continue;
            var scheme = schemes.get(serializer);
            if (AcquisitionPotions.isGenerated(serializer)) {
                if (brewingServer == null) {
                    deferredPotions |= AcquisitionPotions.isPotionGenerator(recipe);
                    continue;
                }
                for (var entry : AcquisitionPotions.generated(recipe)) {
                    var entryScheme = schemes.get(BuiltInRegistries.RECIPE_SERIALIZER.getKey(entry.getSerializer()));
                    if (entryScheme == null) continue;
                    try {
                        Recipe.CODEC.encodeStart(ops, entry).result().filter(JsonElement::isJsonObject)
                                .ifPresent(encoded -> collectMachine(routes, data, holder.id(), encoded.getAsJsonObject(), entryScheme.value(), reagents, heat));
                    } catch (RuntimeException ignored) { }
                }
                continue;
            }
            if (nativeTypes.contains(serializer)) {
                nativeRecipeTypes.putIfAbsent(serializer, recipe.getType());
                continue;
            }
            if (AcquisitionLaserDrill.FLUID.equals(serializer)) continue;
            boolean oreDrill = AcquisitionLaserDrill.ORE.equals(serializer);
            boolean nativeOutputPool = AcquisitionExcavator.SERIALIZER.equals(serializer) || AcquisitionSalvaging.SERIALIZER.equals(serializer);
            boolean toolWear = AcquisitionToolWear.supports(serializer) && hasNativeProcess(scheme);
            boolean sigilRecipe = AcquisitionSigils.supports(serializer) && hasNativeProcess(scheme);
            boolean snowRecipe = AcquisitionSpecialSupply.SNOW.equals(serializer) && hasNativeProcess(scheme);
            boolean dough = AcquisitionSpecialSupply.DOUGH.equals(serializer) && hasNativeProcess(scheme);
            boolean bulkBrew = AcquisitionPotions.BULK.equals(serializer) && hasNativeProcess(scheme);
            if (bulkBrew && brewingServer == null) deferredPotions = true;
            if (scheme == null && !oreDrill && !SUPPORTED.contains(serializer.toString()) && !COOKING.contains(serializer.toString())) continue;
            try {
                Recipe.CODEC.encodeStart(ops, recipe).result().filter(JsonElement::isJsonObject)
                        .map(JsonElement::getAsJsonObject).ifPresent(encoded -> {
                            if (sigilRecipe) sigils.add(serializer, nativeProcess(holder.id(), encoded, scheme.value()));
                            else if (snowRecipe) snow.add(nativeProcess(holder.id(), encoded, scheme.value()));
                            else if (dough) AcquisitionSpecialSupply.dough(routes, nativeProcess(holder.id(), encoded, scheme.value()), items.tags());
                            else if (bulkBrew && !encoded.has("transformation")) bulkBrews.add(nativeProcess(holder.id(), encoded, scheme.value()));
                            else if (oreDrill) collectDrill(drill, data, holder.id(), encoded, scheme == null ? null : scheme.value(), Kind.ITEM);
                            else if (scheme == null) collect(routes, items, holder.id(), serializer.toString(), encoded, recipe, registries);
                            else {
                                var operating = scheme.value();
                                if (AcquisitionPotions.TRANSPOSING.equals(serializer) && flag(encoded, "copy_potion_contents")
                                        && hasNativeProcess(scheme)) {
                                    potionBottles.add(nativeProcess(holder.id(), encoded, operating));
                                    return;
                                }
                                if (AcquisitionStorage.supports(serializer) && hasNativeProcess(scheme)) {
                                    storage.add(serializer, nativeProcess(holder.id(), encoded, operating), recipe);
                                    return;
                                }
                                if (recipe instanceof MeltingRecipe melt && melt.matchCastCharge()) {
                                    charged.add(new ChargedRecipe(holder.id(), melt, encoded, operating));
                                    return;
                                }
                                if (nativeOutputPool && collectNativePool(excavator, salvage, items, holder.id(), recipe, encoded, operating)) return;
                                if (toolWear) {
                                    var job = nativeProcess(holder.id(), encoded, operating);
                                    if (job.tier() > 0) AcquisitionToolWear.collect(routes, serializer, job, value -> itemChoices(value, items), output -> mineralProduct(output, items),
                                            items.tags().getOrDefault(ResourceLocation.parse("ae2:knife"), Set.of()));
                                    return;
                                }
                                var target = SievePools.supports(serializer) ? sieve.computeIfAbsent(serializer, unused -> new TreeMap<>()) : routes;
                                var filters = stationInputs.get(holder.id());
                                if (filters == null) collectMachine(target, data, holder.id(), encoded, operating, reagents, heat);
                                else for (var filter : filters) collectMachine(target, data, holder.id(), encoded, operating, reagents, heat, filter);
                            }
                        });
            } catch (RuntimeException ignored) {
                // An optional recipe may not support encoding back to JSON. Its gameplay stays with the recipe manager.
            }
        }
        var fluidScheme = schemes.get(AcquisitionLaserDrill.FLUID);
        if (fluidScheme != null) for (var holder : orderedRecipes(manager, AcquisitionLaserDrill.FLUID)) {
            try {
                Recipe.CODEC.encodeStart(ops, holder.value()).result().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject)
                        .ifPresent(encoded -> collectDrill(drill, data, holder.id(), encoded, fluidScheme.value(), Kind.FLUID));
            } catch (RuntimeException ignored) {
                // Unsupported optional recipe data is left to its native machine.
            }
        }
        Optional<AcquisitionProcessSources.ClocheConfig> clocheConfig = Optional.empty();
        if (!nativeTypes.isEmpty()) {
            var processes = new AcquisitionProcessSources(value -> itemChoices(value, items), output -> mineralProduct(output, items),
                    preparedTags(BuiltInRegistries.BLOCK, context));
            for (var type : nativeTypes) for (var holder : orderedRecipes(manager, nativeRecipeTypes.get(type))) {
                if (!type.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()))) continue;
                try {
                    var binding = schemes.get(type).value();
                    Recipe.CODEC.encodeStart(ops, holder.value()).result().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject)
                            .ifPresent(encoded -> {
                                var job = nativeProcess(holder.id(), encoded, binding);
                                processes.add(type, job, holder.value());
                            });
                } catch (RuntimeException ignored) {
                    // The optional recipe's native execution is independent of the material graph.
                }
            }
            var experience = data.getOrDefault(Kind.FLUID, RegistryData.EMPTY).tags()
                    .getOrDefault(net.neoforged.neoforge.common.Tags.Fluids.EXPERIENCE.location(), Set.of());
            clocheConfig = processes.append(routes, resources, registries, experience);
            processes.appendProduction(routes, items.tags(), resources, ops, items.stock(), value -> choices(value, Kind.FLUID, data.getOrDefault(Kind.FLUID, RegistryData.EMPTY))
                    .orElseGet(Set::of).stream().filter(AcquisitionRecipes::sourceFluid).sorted().map(id -> new AcquisitionResource(Kind.FLUID, id)).toList(), registries);
            processes.appendWorkstations(routes, resources, registries, context, manager, salvage);
        }
        sieve.values().forEach(pool -> SievePools.append(routes, pool));
        storage.append(routes, registries, value -> itemChoices(value, items));
        if (!charged.isEmpty()) {
            var recycling = new AcquisitionPartRecycling(resources, manager, registries, items.stock(), routes);
            var scoped = new EnumMap<>(data);
            for (var recipe : charged) {
                var supply = recycling.sources(recipe.value(), recipe.encoded().get("ingredient"));
                if (supply.isEmpty()) continue;
                scoped.put(Kind.ITEM, items.withChargedParts(supply));
                collectMachine(routes, scoped, recipe.id(), recipe.encoded(), recipe.binding(), reagents, heat);
            }
        }
        AcquisitionPotions.waterBottle(routes);
        AcquisitionPotions.bulk(routes, bulkBrews, brewingServer);
        AcquisitionPotions.bottling(routes, potionBottles, value -> itemChoices(value, items));
        AcquisitionSpecialSupply.devices(routes, resources, registries);
        AcquisitionSpecialSupply.netherLavaDunks(routes,maps,resources,registries,items.tags(),
                data.getOrDefault(Kind.FLUID,RegistryData.EMPTY).tags());
        AcquisitionSpecialSupply.snow(routes, snow, resources, registries, context, value -> itemChoices(value, items), value -> mineralProduct(value, items));
        drill.append(routes, resources, registries, context);
        excavator.append(routes, resources, registries, context);
        salvage.append(routes, resources, ops);
        int inversionKills = sigils.append(routes);
        routes.replaceAll((id, rows) -> List.copyOf(rows));
        return new AcquisitionRecipes(Map.copyOf(routes), data.getOrDefault(Kind.ITEM, RegistryData.EMPTY).tags(), clocheConfig,
                Optional.ofNullable(schemes.get(CASTING)).map(PackData.Entry::value), inversionKills, deferredPotions);
    }

    Optional<CastingCost> shieldCost(CastingRecipe recipe, RegistryOps<JsonElement> ops) {
        return castingBinding.flatMap(binding -> Recipe.CODEC.encodeStart(ops, recipe).result().filter(JsonElement::isJsonObject)
                .map(JsonElement::getAsJsonObject).filter(encoded -> passesBindingCondition(binding, encoded)).flatMap(encoded ->
                        binding.format().routes().stream().filter(format -> format.result().equals("result") && !format.resultList()
                                        && format.outputRules().policy() == AcquisitionMachine.OutputPolicy.FIXED && applies(encoded, format))
                                .findFirst().map(format -> new CastingCost(Math.max(minimumTier(binding.tiers(), encoded),
                                        minimumTier(format.tiers(), encoded)), format.process()))));
    }

    boolean serverSettingsChanged() {
        if (deferredPotions && net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer() != null) return true;
        if (inversionKills > 0 && inversionKills != AcquisitionSigils.inversionKills()) return true;
        if (clocheConfig.isEmpty()) return false;
        var configured = AcquisitionProcessSources.ClocheConfig.read();
        return configured != null && !clocheConfig.orElseThrow().equals(configured);
    }

    AcquisitionRecipes withAdditions(Map<AcquisitionResource, ? extends java.util.Collection<Route>> additions) {
        if (additions.isEmpty()) return this;
        var merged = new HashMap<>(routes);
        additions.forEach((resource, rows) -> {
            var unique = new LinkedHashSet<>(merged.getOrDefault(resource, List.of()));
            unique.addAll(rows);
            merged.put(resource, List.copyOf(unique));
        });
        return new AcquisitionRecipes(Map.copyOf(merged), tags, clocheConfig, castingBinding, inversionKills, deferredPotions);
    }

    private static List<AcquisitionProcessSources.Job> liveJobs(net.minecraft.server.MinecraftServer server, ResourceLocation serializer,
                                                               PackData.Entry<MachineBinding> binding) {
        if (!hasNativeProcess(binding)) return List.of();
        var ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        var jobs = new ArrayList<AcquisitionProcessSources.Job>();
        for (var holder : orderedRecipes(server.getRecipeManager(), serializer)) {
            if (!serializer.equals(BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()))) continue;
            Recipe.CODEC.encodeStart(ops, holder.value()).result().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject)
                    .filter(json -> passesBindingCondition(binding.value(), json))
                    .ifPresent(json -> jobs.add(nativeProcess(holder.id(), json, binding.value())));
        }
        return List.copyOf(jobs);
    }

    private static boolean hasNativeProcess(PackData.Entry<MachineBinding> binding) {
        return binding != null && binding.value().format().routes().stream()
                .anyMatch(format -> format.outputRules().policy() == AcquisitionMachine.OutputPolicy.NATIVE_PROCESS);
    }

    private static AcquisitionProcessSources.Job nativeProcess(ResourceLocation id, JsonObject recipe, MachineBinding binding) {
        var formats = binding.format().routes().stream().filter(format -> format.outputRules().policy() == AcquisitionMachine.OutputPolicy.NATIVE_PROCESS);
        var selected = passesBindingCondition(binding, recipe) ? formats.filter(format -> applies(recipe, format)).findFirst() : Optional.<AcquisitionMachine.Format>empty();
        int tier = selected.map(format -> Math.max(minimumTier(binding.tiers(), recipe), minimumTier(format.tiers(), recipe))).orElse(0);
        return new AcquisitionProcessSources.Job(id, recipe, tier, selected.map(AcquisitionMachine.Format::process).orElse(0));
    }

    private static List<AcquisitionResource> itemChoices(JsonElement value, RegistryData items) {
        return choices(value, Kind.ITEM, items).orElseGet(Set::of).stream().map(AcquisitionResource::item).sorted().toList();
    }

    private static List<AcquisitionResource> stockChoices(JsonElement value, RegistryData items) {
        var typed = typedItemChoices(value, items);
        return typed.isEmpty() ? itemChoices(value, items) : typed;
    }

    static List<RecipeHolder<Recipe<RecipeInput>>> orderedRecipes(RecipeManager manager, ResourceLocation id) {
        return orderedRecipes(manager, BuiltInRegistries.RECIPE_TYPE.get(id));
    }

    private static List<RecipeHolder<Recipe<RecipeInput>>> orderedRecipes(RecipeManager manager, RecipeType<?> registered) {
        // Only enumerate recipe holders. Their concrete input types are never constructed here.
        @SuppressWarnings("unchecked")
        var type = (RecipeType<Recipe<RecipeInput>>) registered;
        return type == null ? List.of() : manager.getAllRecipesFor(type);
    }

    private static boolean collectNativePool(AcquisitionExcavator excavator, AcquisitionSalvaging salvage, RegistryData items,
                                             ResourceLocation id, Recipe<?> recipe, JsonObject encoded, MachineBinding binding) {
        if (!passesBindingCondition(binding, encoded)) return true;
        for (var format : binding.format().routes()) {
            var policy = format.outputRules().policy();
            if (policy != AcquisitionMachine.OutputPolicy.EXCAVATOR && policy != AcquisitionMachine.OutputPolicy.SALVAGING
                    || !applies(encoded, format)) continue;
            int tier = Math.max(minimumTier(binding.tiers(), encoded), minimumTier(format.tiers(), encoded));
            if (policy == AcquisitionMachine.OutputPolicy.EXCAVATOR) {
                excavator.add(id, encoded, tier, format.process(), output -> mineralProduct(output, items));
            } else {
                var plain = choices(encoded.get("input"), Kind.ITEM, items).orElseGet(Set::of);
                var key = encoded.get("input");
                var rarity = key instanceof JsonObject input && input.keySet().equals(Set.of("type", "rarity"))
                        && ResourceLocation.parse("apotheosis:affix").equals(location(input.get("type"))) ? location(input.get("rarity")) : null;
                salvage.add(id, recipe, plain, tier, format.process(), rarity);
            }
            return true;
        }
        return false;
    }

    private static Product mineralProduct(JsonElement value, RegistryData items) {
        if (!(value instanceof JsonObject row)) {
            var item = location(value);
            return item != null && items.resources().contains(item) ? new Product(AcquisitionResource.item(item), 1) : null;
        }
        if (row.has("components")) {
            var device = AcquisitionSigils.componentProduct(row);
            if (device != null) return device;
            var state = workstationProduct(row, items);
            return state == null ? AcquisitionPotions.product(row, Kind.ITEM) : state;
        }
        var tag = location(row.get("tag"));
        var item = location(row.has("id") ? row.get("id") : row.get("item"));
        if (item == null && tag != null) {
            item = ImmersiveEngineeringOutputs.select(items.tags().getOrDefault(tag, Set.of())).stream().findFirst().orElse(null);
        }
        int quantity = count(row, "count", 1, MAX_COUNT);
        return quantity > 0 && item != null && items.resources().contains(item)
                ? new Product(AcquisitionResource.item(item), quantity) : null;
    }

    private static void collectDrill(AcquisitionLaserDrill drill, Map<Kind, RegistryData> data, ResourceLocation id, JsonObject recipe,
                                     MachineBinding binding, Kind kind) {
        if (!(recipe.get("output") instanceof JsonObject output)) return;
        boolean fluid = kind == Kind.FLUID;
        var options = choices(output, kind, data.getOrDefault(kind, RegistryData.EMPTY)).orElseGet(Set::of);
        var nativeSelection = fluid ? options : AcquisitionLaserDrill.preferred(options);
        int amount = fluid ? count(output, "amount", 0, MAX_AMOUNT) : count(output, "count", 1, MAX_COUNT);
        if (nativeSelection.isEmpty() || amount <= 0 || !recipe.has("rarity")) return;
        var rarities = AcquisitionLaserDrill.RARITIES.parse(JsonOps.INSTANCE, recipe.get("rarity")).result().orElseGet(List::of);
        var catalysts = choices(recipe.get("catalyst"), Kind.ITEM, data.getOrDefault(Kind.ITEM, RegistryData.EMPTY)).orElseGet(Set::of);
        var policy = fluid ? AcquisitionMachine.OutputPolicy.INDUSTRIAL_FOREGOING_FLUID_DRILL
                : AcquisitionMachine.OutputPolicy.INDUSTRIAL_FOREGOING_ORE_DRILL;
        int tier = 0;
        int process = 0;
        if (binding != null) for (var format : binding.format().routes()) {
            if (format.outputRules().policy() == policy && applies(recipe, format)) {
                tier = Math.max(minimumTier(format.tiers(), recipe), minimumTier(binding.tiers(), recipe));
                process = format.process();
                break;
            }
        }
        drill.add(new AcquisitionLaserDrill.Deposit(id, new AcquisitionResource(kind, nativeSelection.iterator().next()), amount, catalysts,
                rarities, recipe.has("entity_data"), AcquisitionLaserDrill.Deposit.plainEntity(recipe), tier, process));
    }

    private static <T> RegistryData registryData(Registry<T> registry, ICondition.IContext context, RegistryOps<JsonElement> ops, AcquisitionStock stock) {
        return new RegistryData(Set.copyOf(registry.keySet()), preparedTags(registry, context), ops, stock, List.of(), Map.of());
    }

    static <T> Map<ResourceLocation, Set<ResourceLocation>> preparedTags(Registry<T> registry, ICondition.IContext context) {
        var tags = new TreeMap<ResourceLocation, Set<ResourceLocation>>();
        if (context == null) {
            registry.getTags().forEach(tag -> tags.put(tag.getFirst().location(), orderedTagMembers(tag.getSecond().stream())));
        } else {
            context.getAllTags(registry.key()).forEach((id, members) -> tags.put(id, orderedTagMembers(members.stream())));
        }
        return Map.copyOf(tags);
    }

    private static <T> Set<ResourceLocation> orderedTagMembers(Stream<Holder<T>> members) {
        // Some machines choose the first tag entry. Preserve the order of the tags prepared for this reload.
        var ordered = members.flatMap(holder -> holder.unwrapKey().stream()).map(ResourceKey::location)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return Collections.unmodifiableSet(ordered);
    }

    private static void collect(Map<AcquisitionResource, List<Route>> routes, RegistryData data,
                                ResourceLocation id, String type, JsonObject recipe, Recipe<?> nativeRecipe, HolderLookup.Provider registries) {
        boolean explosion = false;
        if (type.equals("ae2:transform") && recipe.has("circumstance")) {
            if (!(recipe.get("circumstance") instanceof JsonObject environment)) return;
            var circumstance = location(environment.get("type"));
            explosion = ResourceLocation.withDefaultNamespace("explosion").equals(circumstance);
            if (!explosion && (!ResourceLocation.withDefaultNamespace("fluid").equals(circumstance)
                    || !ResourceLocation.withDefaultNamespace("water").equals(location(environment.get("tag"))))) return;
        }
        var result = recipe.get("result");
        if (!(result instanceof JsonObject output)) return;
        var item = location(output.get("id"));
        if (item == null || !BuiltInRegistries.ITEM.containsKey(item)) return;
        var state = output.has("components") ? AcquisitionSigils.componentProduct(output) : null;
        if (state == null && output.has("components")) state = data.stock().componentProduct(output);
        if (state == null && output.has("components") && workstationCarrier(item)) {
            var stack = nativeRecipe.getResultItem(registries);
            var resolved = stack.isEmpty() ? null : AcquisitionWorkstationStacks.state(item, stack);
            if (resolved != null) state = new Product(resolved, stack.getCount());
        }
        if (output.has("components") && state == null) return;
        int products = state == null ? count(output, "count", 1, MAX_COUNT) : state.count();
        if (products < 1) return;

        var outputs = Set.of(state == null ? AcquisitionResource.item(item) : state.resource());
        var inputs = new ArrayList<Input>();
        switch (type) {
            case "minecraft:smelting", "minecraft:blasting", "minecraft:smoking", "minecraft:campfire_cooking", "minecraft:stonecutting" -> {
                if (!add(inputs, recipe.get("ingredient"), 1, Kind.ITEM, data, outputs, false)) return;
            }
            case "minecraft:crafting_shapeless", "ae2:transform" -> {
                if (!(recipe.get("ingredients") instanceof JsonArray ingredients)) return;
                for (var ingredient : ingredients) if (!add(inputs, ingredient, 1, Kind.ITEM, data, outputs, false)) return;
            }
            case "minecraft:crafting_shaped", "create:mechanical_crafting" -> {
                if (!collectPattern(recipe.get("key"), recipe.get("pattern"),
                        ingredient -> add(inputs, ingredient, 1, Kind.ITEM, data, outputs, false))) return;
            }
            default -> { return; }
        }
        int process = COOKING.contains(type) ? 1 : 0;
        boolean mechanical = type.equals("create:mechanical_crafting");
        if (explosion) {
            inputs.add(new Input(List.of(AcquisitionResource.item(ResourceLocation.withDefaultNamespace("tnt")), AcquisitionSpecialSupply.CREEPER), 1, false));
            var route = new Route(id, combineInputs(inputs), process, products, true, outputs, 0, 2, products, 1, "item_explosion_transform");
            routes.computeIfAbsent(outputs.iterator().next(), unused -> new ArrayList<>()).add(route);
            return;
        }
        register(routes, id, mechanical ? combineInputs(inputs) : inputs, process, products, mechanical, outputs, 0, mechanical ? 3 : 1);
    }

    private static void collectMachine(Map<AcquisitionResource, List<Route>> routes, Map<Kind, RegistryData> data,
                                       ResourceLocation id, JsonObject recipe, MachineBinding binding,
                                       AcquisitionReagents reagents, AcquisitionHeatSources heat) {
        collectMachine(routes, data, id, recipe, binding, reagents, heat, null);
    }

    private static void collectMachine(Map<AcquisitionResource, List<Route>> routes, Map<Kind, RegistryData> data,
                                       ResourceLocation id, JsonObject recipe, MachineBinding binding, AcquisitionReagents reagents,
                                       AcquisitionHeatSources heat, AcquisitionStationInputs.Filter filter) {
        if (binding.serializer().equals(TfmgVatSetup.SERIALIZER)) recipe = TfmgVatSetup.withHardware(recipe);
        if (!passesBindingCondition(binding, recipe)) return;
        int deviceTier = minimumTier(binding.tiers(), recipe);
        if (AcquisitionToolWear.SMITHING.equals(binding.serializer())) {
            var job = nativeProcess(id, recipe, binding);
            if (job.tier() > 0) {
                var items = data.getOrDefault(Kind.ITEM, RegistryData.EMPTY);
                AcquisitionToolWear.smithing(routes, job, value -> itemChoices(value, items), output -> mineralProduct(output, items));
            }
        }
        for (var format : binding.format().routes()) {
            if (format.outputRules().policy() == AcquisitionMachine.OutputPolicy.NATIVE_PROCESS) continue;
            if (format.outputRules().policy() == AcquisitionMachine.OutputPolicy.ORITECH_REFINERY) {
                for (var variant : OritechRefineryOutputs.variants(recipe)) {
                    collectMachine(routes, data, id, variant, format, reagents, heat, deviceTier, filter);
                }
            } else {
                collectMachine(routes, data, id, recipe, format, reagents, heat, deviceTier, filter);
            }
        }
    }

    private static boolean passesBindingCondition(MachineBinding binding, JsonObject recipe) {
        if (binding.conditions().isEmpty()) return true;
        var conditions = field(recipe, binding.conditions());
        return conditions == null || conditions instanceof JsonArray list && list.isEmpty();
    }

    private static void collectMachine(Map<AcquisitionResource, List<Route>> routes, Map<Kind, RegistryData> data,
                                       ResourceLocation id, JsonObject recipe, AcquisitionMachine.Format scheme,
                                       AcquisitionReagents reagents, AcquisitionHeatSources heat, int deviceTier, AcquisitionStationInputs.Filter filter) {
        if (!applies(recipe, scheme)) return;
        var timing = scheme.tickUsage().orElse(null);
        boolean perTick = (timing == null || !timing.fixedBatch()) && (flag(recipe, "per_tick_usage") || timing != null
                && (timing.flag().isEmpty() || flag(recipe, timing.flag())));
        int ticks = 0;
        if (perTick) {
            if (timing == null) return;
            ticks = timing.durationField().isEmpty() ? timing.baseTicks()
                    : count(field(recipe, timing.durationField()), timing.baseTicks(), AcquisitionMachine.TickUsage.MAX_TICKS);
            if (ticks < 1) return;
        }
        var results = results(recipe, scheme);
        var rules = scheme.outputRules();
        var sharedRoll = rules.roll().isEmpty() ? null : rollYield(field(recipe, rules.roll()), rules);
        if (!rules.roll().isEmpty() && sharedRoll == null) return;
        var supply = scheme.tiers().heatSupply().orElse(null);
        List<List<Input>> heaters = List.of();
        if (supply != null) {
            long volume = 0;
            for (var output : results) {
                int amount = count(output.stack(), "amount", 0, MAX_AMOUNT);
                if (amount < 1) return;
                volume += amount;
            }
            if (volume < 1 || volume > Integer.MAX_VALUE) return;
            var requiredHeat = field(recipe, supply.minimumTemperature());
            if (!(requiredHeat instanceof com.google.gson.JsonPrimitive number) || !number.isNumber()) return;
            heaters = heat.inputs(supply, number.getAsInt(), (int) volume);
            if (heaters.isEmpty()) return;
        }
        if (perTick && timing.fuelMap().isPresent()) {
            heaters = heat.timedInputs(timing.fuelMap().orElseThrow(), ticks, data.getOrDefault(Kind.ITEM, RegistryData.EMPTY).tags());
            if (heaters.isEmpty()) return;
        }
        var batch = new LinkedHashMap<Set<AcquisitionResource>, Yield>();
        for (var raw : results) {
            var productRoll = rules.entryRoll().isEmpty() ? null : field(raw.stack(), rules.entryRoll());
            var roll = productRoll == null ? sharedRoll : rollYield(productRoll, rules);
            if (productRoll != null && roll == null) continue;
            var output = machineOutput(data, scheme, recipe, raw.stack(), roll == null ? 0 : Math.max(1, roll.guaranteed()));
            if (output != null) {
                int factor = rules.factor();
                int minimum = roll == null ? output.products() : roll.guaranteed() * factor;
                double expected = roll == null ? output.products() : roll.expected() * factor;
                var quantity = new Yield(raw.chance() == 1 ? minimum : 0, expected * raw.chance());
                batch.merge(output.resources(), quantity, Yield::plus);
            }
        }
        var returned = scheme.returnedInputs() ? guaranteedReturns(batch) : Map.<AcquisitionResource, Integer>of();
        for (var entry : batch.entrySet()) {
            int limit = resultLimit(entry.getKey().iterator().next().kind(), scheme.outputRules());
            if (entry.getValue().expected() <= limit) collectMachineOutput(routes, data, id, recipe, scheme, entry.getKey(),
                    entry.getValue(), perTick, ticks, reagents, heaters, deviceTier, filter, returned);
        }
    }

    private static Map<AcquisitionResource, Integer> guaranteedReturns(Map<Set<AcquisitionResource>, Yield> batch) {
        var returns = new HashMap<AcquisitionResource, Integer>();
        batch.forEach((resources, yield) -> {
            if (resources.size() != 1 || yield.guaranteed() <= 0) return;
            returns.put(resources.iterator().next(), yield.guaranteed());
        });
        return returns;
    }

    private static List<Input> retainReturnedInputs(List<Input> inputs, Map<AcquisitionResource, Integer> returned) {
        if (returned.isEmpty()) return inputs;
        var remaining = new HashMap<>(returned);
        var retained = new LinkedHashMap<AcquisitionResource, Integer>();
        var net = new ArrayList<Input>();
        for (var input : inputs) {
            if (input.retained() || input.distinct() || input.expectedCount() != input.count()) {
                net.add(input);
                continue;
            }
            var resource = returnableResource(input.resources());
            if (resource == null) {
                net.add(input);
                continue;
            }
            int recovered = Math.min(input.count(), remaining.getOrDefault(resource, 0));
            if (recovered == 0) {
                net.add(input);
                continue;
            }
            remaining.put(resource, remaining.get(resource) - recovered);
            retained.merge(resource, recovered, Integer::sum);
            if (recovered < input.count()) net.add(Input.consume(resource, input.count() - recovered));
        }
        retained.forEach((resource, quantity) -> net.add(Input.keep(resource, quantity)));
        return net;
    }

    private static AcquisitionResource returnableResource(List<AcquisitionResource> choices) {
        var first = choices.getFirst();
        if (choices.size() == 1) return first;
        if (first.kind() != Kind.FLUID || !(BuiltInRegistries.FLUID.get(first.id()) instanceof net.minecraft.world.level.material.FlowingFluid flowing))
            return null;
        var source = flowing.getSource();
        var resource = new AcquisitionResource(Kind.FLUID, BuiltInRegistries.FLUID.getKey(source));
        // An ordinary fluid tag can contain both forms of one liquid.
        if (!choices.contains(resource)) return null;
        for (var choice : choices) {
            if (choice.kind() != Kind.FLUID
                    || !(BuiltInRegistries.FLUID.get(choice.id()) instanceof net.minecraft.world.level.material.FlowingFluid variant)
                    || variant.getSource() != source) return null;
        }
        return resource;
    }

    private static Yield rollYield(JsonElement provider, AcquisitionMachine.OutputRules rules) {
        if (provider instanceof JsonObject range && range.size() == 2 && !range.has("type")
                && range.get("min") instanceof com.google.gson.JsonPrimitive low && low.isNumber()
                && range.get("max") instanceof com.google.gson.JsonPrimitive high && high.isNumber()) {
            var uniform = range.deepCopy();
            uniform.addProperty("type", "minecraft:uniform");
            provider = uniform;
        }
        int guaranteed = minimumRoll(provider);
        double expected = rules.expectedRoll() ? LootRolls.expectedCount(provider) * (1 + 0.3 * rules.fortune()) : guaranteed;
        return expected > 0 && expected <= MAX_AMOUNT ? new Yield(guaranteed, expected) : null;
    }

    private static boolean applies(JsonObject recipe, AcquisitionMachine.Format scheme) {
        if (scheme.skipWhen().stream().anyMatch(path -> flag(recipe, path))) return false;
        if (scheme.availability().skipPresent().stream().map(path -> field(recipe,path))
                .anyMatch(value -> value!=null && !value.isJsonNull())) return false;
        if (scheme.when().isEmpty()) return true;
        var condition = scheme.when().orElseThrow();
        var actual = field(recipe, condition.field());
        if (actual instanceof JsonArray list) {
            return list.asList().equals(condition.expected().stream().map(JsonPrimitive::new).toList());
        }
        return actual instanceof JsonPrimitive value && value.isString() && condition.expected().contains(value.getAsString());
    }

    private record MachineOutput(Set<AcquisitionResource> resources, int products) {}

    private static MachineOutput machineOutput(Map<Kind, RegistryData> data, AcquisitionMachine.Format scheme,
                                               JsonObject recipe, JsonObject output, int rolledCount) {
        var kind = kindOf(scheme.resultKind(), output);
        var state = data.getOrDefault(kind, RegistryData.EMPTY).states().get(output);
        if (state == null && output.has("components")) {
            var stock = data.getOrDefault(kind, RegistryData.EMPTY).stock();
            var product = kind == Kind.ITEM ? AcquisitionSigils.componentProduct(output) : null;
            if (product == null && stock != null) product = stock.componentProduct(output);
            if (product == null && kind == Kind.ITEM) product = workstationProduct(output, data.getOrDefault(kind, RegistryData.EMPTY));
            if (product == null) product = AcquisitionPotions.product(output, kind);
            return product == null ? null : new MachineOutput(Set.of(product.resource()), product.count());
        }
        String amountField = scheme.outputRules().count();
        if (amountField.isEmpty() && kind == Kind.ITEM && output.has("amount")) return null;
        var predicate = output.get("basePredicate") instanceof JsonObject base ? base : output;
        if (state == null && predicate.has("components")) return null;
        if (scheme.outputRules().blockResult() && predicate.has("properties")) return null;
        var primary = scheme.outputRules().blockResult() ? blockItem(predicate.get("block"))
                : location(predicate.has("id") ? predicate.get("id") : predicate.get(kind.getSerializedName()));
        var tag = scheme.taggedResult() ? location(predicate.get("tag")) : null;
        var view = data.getOrDefault(kind, RegistryData.EMPTY);
        Set<ResourceLocation> choices = Set.of();
        if (primary != null && view.resources().contains(primary)) {
            if (scheme.tagSelection() != AcquisitionMachine.TagSelection.FIRST_SOURCE || sourceFluid(primary)) choices = Set.of(primary);
        } else if (tag != null) {
            choices = selectTagResult(tag, view.tags().getOrDefault(tag, Set.of()), kind, scheme.tagSelection());
        }
        if (amountField.isEmpty()) amountField = kind == Kind.ITEM ? "count" : "amount";
        int fallback = scheme.outputRules().defaultCount() > 0 ? scheme.outputRules().defaultCount()
                : kind == Kind.ITEM || !scheme.outputRules().count().isEmpty() ? 1 : 0;
        int limit = resultLimit(kind, scheme.outputRules());
        long products;
        if (amountField.startsWith("$.")) {
            var amount = field(recipe, amountField.substring(2));
            products = amount == null ? fallback : amount instanceof com.google.gson.JsonPrimitive number && number.isNumber()
                    ? (long) (number.getAsFloat() * scheme.outputRules().factor()) : 0;
        } else {
            int rawCount = rolledCount > 0 ? rolledCount : count(output, amountField, fallback, limit);
            products = (long) rawCount * scheme.outputRules().factor();
        }
        if (products < 1 || products > limit) return null;
        if (state != null) return new MachineOutput(Set.of(state), (int) products);
        if (choices.isEmpty() || choices.size() > MAX_CHOICES) return null;
        return new MachineOutput(choices.stream().map(value -> new AcquisitionResource(kind, value)).collect(Collectors.toUnmodifiableSet()), (int) products);
    }

    private static int resultLimit(Kind kind, AcquisitionMachine.OutputRules rules) {
        return kind == Kind.ITEM && rules.count().isEmpty() ? MAX_COUNT : MAX_AMOUNT;
    }

    private static void collectMachineOutput(Map<AcquisitionResource, List<Route>> routes, Map<Kind, RegistryData> data,
                                             ResourceLocation id, JsonObject recipe, AcquisitionMachine.Format scheme,
                                             Set<AcquisitionResource> outputs, Yield products, boolean perTick, int ticks,
                                             AcquisitionReagents reagents, List<List<Input>> heaters, int deviceTier,
                                             AcquisitionStationInputs.Filter filter, Map<AcquisitionResource, Integer> returned) {
        List<Input> inputs = new ArrayList<>();
        boolean metered = false;
        for (var field : scheme.inputs()) {
            int before = inputs.size();
            if (!collectInput(inputs, data, recipe, field, outputs, perTick && field.perTick() ? ticks : 1)) return;
            if (!retainTaggedInputs(inputs,before,field.source(),recipe,data.getOrDefault(Kind.ITEM,RegistryData.EMPTY).tags())) return;
            if (filter != null && !filter.restrict(field.field(), inputs, before)) return;
            metered |= field.perTick() && inputs.size() > before && !inputs.getLast().retained();
        }
        if (perTick && !metered && heaters.isEmpty()) return;
        inputs = retainReturnedInputs(inputs, returned);
        int minimumTier = Math.max(deviceTier, minimumTier(scheme.tiers(), recipe));
        if (scheme.reagentYield().isPresent()) {
            registerReagents(routes, data.getOrDefault(Kind.ITEM, RegistryData.EMPTY), id, recipe, scheme, outputs, products.guaranteed(),
                    ticks, inputs, reagents, minimumTier);
        } else if (scheme.sequence().isPresent()) {
            int devices = collectSequenceInputs(inputs, data, recipe, scheme.sequence().orElseThrow(), outputs);
            if (devices > 0) {
                register(routes, id, combineInputs(inputs), scheme.process(), products, outputs, ticks, Math.max(devices, minimumTier), scheme.outputRules().operationUnits());
            }
        } else if (!heaters.isEmpty()) {
            for (var heater : heaters) {
                if (heater.stream().anyMatch(input -> input.resources().stream().allMatch(outputs::contains))) continue;
                var heated = new ArrayList<>(inputs);
                heated.addAll(heater);
                register(routes, id, combineInputs(heated), scheme.process(), products, outputs, ticks, minimumTier, scheme.outputRules().operationUnits());
            }
        } else {
            register(routes, id, inputs, scheme.process(), products, outputs, ticks, minimumTier, scheme.outputRules().operationUnits());
        }
    }

    private static boolean retainTaggedInputs(List<Input> inputs, int first, AcquisitionMachine.InputSource source, JsonObject recipe,
                                               Map<ResourceLocation, Set<ResourceLocation>> tags) {
        var tag = source.retainedItemTag();
        if (tag.isEmpty() || !source.retainTagUnlessFalse().isEmpty() && !flag(recipe,source.retainTagUnlessFalse(),true)) return true;
        var members = tags.getOrDefault(tag.orElseThrow(),Set.of());
        if (members.isEmpty()) return true;
        for (int index = first; index < inputs.size(); index++) {
            var input = inputs.get(index);
            if (input.retained()) continue;
            long returned = input.resources().stream().filter(resource -> resource.kind() == Kind.ITEM && members.contains(resource.id())).count();
            if (returned == 0) continue;
            // This route cannot price consumable and reusable alternatives as one input.
            if (returned != input.resources().size()) return false;
            inputs.set(index,new Input(input.resources(),input.count(),true));
        }
        return true;
    }

    private static int minimumTier(AcquisitionMachine.TierRules rules, JsonObject recipe) {
        int tier = rules.minimumTier();
        for (var rule : rules.requirements()) {
            if (!(field(recipe, rule.field()) instanceof com.google.gson.JsonPrimitive value)) continue;
            boolean matches = rule.expected().isPresent()
                    ? value.isString() && rule.expected().orElseThrow().equals(value.getAsString())
                    : value.isNumber() && value.getAsDouble() >= rule.atLeast().orElseThrow();
            if (matches) tier = Math.max(tier, rule.tier());
        }
        return tier;
    }

    private static boolean collectInput(List<Input> inputs, Map<Kind, RegistryData> data, JsonObject recipe,
                                        AcquisitionMachine.Input field, Set<AcquisitionResource> outputs, int multiplier) {
        if (!field.consumedWhen().isEmpty() && !flag(recipe, field.consumedWhen())) return true;
        var operand = field(recipe, field.field());
        if (field.source().fixedResource().isPresent()) return addFixed(inputs, recipe, operand, field, data, outputs, multiplier);
        if (field.optional() && (operand == null || operand instanceof JsonArray list && list.isEmpty())) return true;
        boolean retained = field.retained()
                || !field.retainWhen().isEmpty() && flag(recipe, field.retainWhen())
                || !field.retainUnlessTrue().isEmpty() && !flag(recipe, field.retainUnlessTrue())
                || !field.retainUnlessFalse().isEmpty() && flag(recipe, field.retainUnlessFalse(), true);
        int quantity = retained ? 1 : multiplier;
        if (!field.pattern().isEmpty()) {
            return collectPattern(operand, field(recipe, field.pattern()),
                    entry -> addSized(inputs, entry, recipe, field, data, outputs, quantity, retained));
        }
        if (!field.list() && !field.listOrSingle() || field.listOrSingle() && operand instanceof JsonObject) {
            return addSized(inputs, operand, recipe, field, data, outputs, quantity, retained);
        }
        if (!(operand instanceof JsonArray list)) return false;
        for (var entry : list) if (!addSized(inputs, entry, recipe, field, data, outputs, quantity, retained)) return false;
        return true;
    }

    private static boolean addFixed(List<Input> inputs, JsonObject recipe, JsonElement operand, AcquisitionMachine.Input field,
                                    Map<Kind, RegistryData> data, Set<AcquisitionResource> outputs, int multiplier) {
        if (field.kind() == Kind.AUTO) return false;
        int maximum = inputBatchLimit(field);
        int units = field.source().fixedCount();
        if (field.source().listSize()) {
            if (!(operand instanceof JsonArray list)) return field.optional() && operand == null;
            long count = (long) list.size() * Math.max(1, units);
            if (count > maximum) return false;
            units = (int) count;
        } else if (units == 0) {
            if (!(operand instanceof com.google.gson.JsonPrimitive amount) || !amount.isNumber()) return field.optional() && operand == null;
            double numeric = amount.getAsDouble();
            units = amount.getAsInt();
            if (numeric != units || units < 0 || units > maximum) return false;
        }
        boolean retained = field.retained() || units == 0;
        if (units == 0) {
            if (field.source().requiredAmount().isEmpty()) return field.optional();
            var needed = field(recipe, field.source().requiredAmount());
            units = count(needed, 0, maximum);
            if (units == 0) return needed instanceof com.google.gson.JsonPrimitive number && number.isNumber() && number.getAsDouble() == 0;
        }
        long quantity = (long) units * (retained ? 1 : multiplier);
        var id = field.source().fixedResource().orElseThrow();
        if (quantity > maximum) return false;
        if (field.source().fixedState().isPresent()) {
            var state = AcquisitionResource.item(id).state(field.source().fixedState().orElseThrow());
            return BuiltInRegistries.ITEM.containsKey(id) && !outputs.contains(state)
                    && inputs.add(new Input(List.of(state),(int)quantity,retained));
        }
        var resource = new com.google.gson.JsonPrimitive(id.toString());
        return add(inputs, resource, (int) quantity, field.kind(), data.getOrDefault(field.kind(), RegistryData.EMPTY), outputs, retained);
    }

    static boolean collectPattern(JsonElement ingredients, JsonElement rows, Predicate<JsonElement> collect) {
        if (!(ingredients instanceof JsonObject key) || !(rows instanceof JsonArray pattern)) return false;
        for (var row : pattern) {
            if (!row.isJsonPrimitive() || !row.getAsJsonPrimitive().isString()) return false;
            for (char symbol : row.getAsString().toCharArray()) {
                if (symbol != ' ' && !collect.test(key.get(String.valueOf(symbol)))) return false;
            }
        }
        return true;
    }

    private static int collectSequenceInputs(List<Input> inputs, Map<Kind, RegistryData> data, JsonObject recipe,
                                            AcquisitionMachine.Sequence description, Set<AcquisitionResource> outputs) {
        int loops = count(field(recipe, description.loops()), 1, MAX_AMOUNT);
        if (loops < 1 || !(field(recipe, description.steps()) instanceof JsonArray steps) || steps.isEmpty()) return 0;
        int minimumTier = 1;
        for (var entry : steps) {
            if (!(entry instanceof JsonObject step)) return 0;
            var type = location(step.get("type"));
            var stage = type == null ? null : description.stages().get(type);
            if (stage == null) return 0;
            minimumTier = Math.max(minimumTier, stage.minimumTier());
            for (var input : stage.inputs()) if (!collectInput(inputs, data, step, input, outputs, loops)) return 0;
        }
        return minimumTier;
    }

    static List<Input> combineInputs(List<Input> inputs) {
        var totals = new LinkedHashMap<Input, Input>();
        for (var input : inputs) {
            var key = new Input(input.resources(), 1, input.retained(), 1, input.distinct());
            totals.merge(key, input, (first, second) -> {
                boolean retained = first.retained();
                int count = retained ? Math.max(first.count(), second.count()) : Math.addExact(first.count(), second.count());
                double expected = retained ? Math.max(first.expectedCount(), second.expectedCount()) : first.expectedCount() + second.expectedCount();
                return new Input(first.resources(), count, retained, expected, first.distinct());
            });
        }
        return List.copyOf(totals.values());
    }

    private static void registerReagents(Map<AcquisitionResource, List<Route>> routes, RegistryData items, ResourceLocation id,
                                         JsonObject recipe, AcquisitionMachine.Format scheme, Set<AcquisitionResource> outputs,
                                         int products, int ticks, List<Input> inputs, AcquisitionReagents reagents, int minimumTier) {
        var yield = scheme.reagentYield().orElseThrow();
        if (!reagents.available(yield.dataMap()) || inputs.stream().anyMatch(input -> input.resources().getFirst().kind() == Kind.FLUID
                && input.count() > yield.capacity())) return;
        var left = reagentChoices(items, recipe, yield, yield.tags().getFirst(), reagents);
        var right = reagentChoices(items, recipe, yield, yield.tags().getLast(), reagents);
        for (var first : left.entrySet()) for (var second : right.entrySet()) {
            int volume = (int) (products * (first.getKey() * second.getKey()));
            if (volume < 1 || volume > yield.capacity()) continue;
            var batch = new ArrayList<>(inputs);
            batch.add(new Input(first.getValue(), 1, false));
            batch.add(new Input(second.getValue(), 1, false));
            register(routes, id, batch, scheme.process(), volume, true, outputs, ticks, minimumTier);
        }
    }

    private static Map<Double, List<AcquisitionResource>> reagentChoices(RegistryData items, JsonObject recipe,
                                                                        AcquisitionMachine.ReagentYield yield, String field,
                                                                        AcquisitionReagents reagents) {
        var tag = location(field(recipe, field));
        if (tag == null) return Map.of();
        var members = items.tags().getOrDefault(tag, Set.of());
        var grouped = new TreeMap<Double, List<AcquisitionResource>>();
        for (var item : members.stream().sorted().toList()) {
            double factor = reagents.modifier(yield.dataMap(), item, tag);
            if (Double.isFinite(factor) && factor > 0) grouped.computeIfAbsent(factor, unused -> new ArrayList<>()).add(AcquisitionResource.item(item));
            if (grouped.size() > MAX_CHOICES) return Map.of();
        }
        grouped.replaceAll((factor, choices) -> List.copyOf(choices));
        return grouped;
    }

    private static Set<ResourceLocation> selectTagResult(ResourceLocation tag, Set<ResourceLocation> members, Kind kind,
                                                          AcquisitionMachine.TagSelection selection) {
        return switch (selection) {
            case ALL -> kind == Kind.FLUID
                    ? members.stream().filter(AcquisitionRecipes::sourceFluid).collect(Collectors.toUnmodifiableSet()) : members;
            case FIRST -> members.stream().findFirst().map(Set::of).orElseGet(Set::of);
            case FIRST_SOURCE -> members.stream().filter(AcquisitionRecipes::sourceFluid).findFirst().map(Set::of).orElseGet(Set::of);
            case PREFER_SOURCE -> members.stream().filter(AcquisitionRecipes::sourceFluid).findFirst()
                    .or(() -> members.stream().findFirst()).map(Set::of).orElseGet(Set::of);
            case IMMERSIVE_ENGINEERING -> ImmersiveEngineeringOutputs.select(members);
            case ENDER_IO -> EnderIoOutputs.select(tag, members);
            case CUCUMBER -> CucumberOutputs.select(tag, members);
            case TITANIUM -> AcquisitionLaserDrill.preferred(members);
            case EX_DEORUM -> ExDeorumOutputs.select(tag, members);
        };
    }

    private static boolean sourceFluid(ResourceLocation id) {
        var fluid = BuiltInRegistries.FLUID.get(id);
        return fluid.isSource(fluid.defaultFluidState());
    }

    private record RolledResult(JsonObject stack, double chance) {}
    private record WeightedResult(JsonObject stack, int count, float weight) {}

    private static List<RolledResult> results(JsonObject recipe, AcquisitionMachine.Format scheme) {
        var value = field(recipe, scheme.result());
        if (scheme.resultId().isPresent()) {
            if (value == null && scheme.outputRules().defaultCount() > 0) value = new com.google.gson.JsonPrimitive(scheme.outputRules().defaultCount());
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return List.of();
            var result = new JsonObject();
            result.addProperty("id", scheme.resultId().orElseThrow().toString());
            result.add(scheme.resultKind() == Kind.ITEM ? "count" : "amount", value);
            return List.of(new RolledResult(result, 1));
        }
        if (!scheme.resultList()) {
            if (value instanceof JsonObject result) {
                double chance = resultChance(recipe, result, scheme.outputRules());
                return chance > 0 ? List.of(new RolledResult(result, chance)) : List.of();
            }
            var id = location(value);
            if (id == null) return List.of();
            var result = new JsonObject();
            result.addProperty(scheme.outputRules().bareTag() ? "tag" : "id", id.toString());
            return List.of(new RolledResult(result, 1));
        }
        JsonArray products;
        if (value instanceof JsonArray list) products = list;
        else if (scheme.outputRules().listOrSingle() && value instanceof JsonObject single) {
            products = new JsonArray();
            products.add(single);
        } else return List.of();
        if (scheme.sequence().isPresent()) return sequenceResults(products);
        var results = new ArrayList<RolledResult>();
        boolean crusher = scheme.outputRules().policy() == AcquisitionMachine.OutputPolicy.ACTUALLY_ADDITIONS_CRUSHER;
        int limit = crusher ? Math.min(products.size(), 2) : products.size();
        for (int i = 0; i < limit; i++) {
            var candidate = products.get(i);
            if (!(candidate instanceof JsonObject product)) return List.of();
            double chance = crusher && i == 0 ? 1 : resultChance(recipe, product, scheme.outputRules());
            if (!(chance > 0)) continue;
            var payload = scheme.outputRules().entry().isEmpty() ? product : field(product, scheme.outputRules().entry());
            if (payload instanceof JsonObject output) results.add(new RolledResult(output, chance));
        }
        scheme.outputRules().sideRolls().ifPresent(side -> appendSideRolls(recipe, side, results));
        return scheme.coproducts() || results.size() <= 1 ? results : List.of();
    }

    private static void appendSideRolls(JsonObject recipe, AcquisitionMachine.SideRolls side, List<RolledResult> results) {
        if (!(field(recipe, side.field()) instanceof JsonArray rows)) return;
        for (var entry : rows) {
            if (!(entry instanceof JsonObject roll) || !(field(roll, side.entry()) instanceof JsonObject stack)) continue;
            var odds = roll.get("chance");
            double chance = odds == null ? 1 : Math.clamp(odds.getAsDouble(), 0, 1);
            if (chance > 0) results.add(new RolledResult(stack, chance));
        }
    }

    private static List<RolledResult> sequenceResults(JsonArray pool) {
        var outcomes = new ArrayList<WeightedResult>();
        ResourceLocation common = null;
        boolean sameProduct = true;
        int guaranteedCount = MAX_COUNT;
        float totalWeight = 0;
        for (var entry : pool) {
            if (!(entry instanceof JsonObject result)) return List.of();
            float weight = result.has("chance") ? result.get("chance").getAsFloat() : 1;
            if (!Float.isFinite(weight) || weight < 0) return List.of();
            if (weight == 0) continue;
            var product = location(result.get("id"));
            int quantity = count(result, "count", 1, MAX_COUNT);
            if (product == null || result.has("components") || quantity < 1) return List.of();
            if (common == null) common = product;
            else if (!common.equals(product)) sameProduct = false;
            guaranteedCount = Math.min(guaranteedCount, quantity);
            totalWeight += weight;
            outcomes.add(new WeightedResult(result, quantity, weight));
        }
        if (outcomes.isEmpty() || !Float.isFinite(totalWeight)) return List.of();
        var results = new ArrayList<RolledResult>();
        int minimum = sameProduct ? guaranteedCount : 0;
        if (minimum > 0) {
            var guaranteed = outcomes.getFirst().stack().deepCopy();
            guaranteed.addProperty("count", minimum);
            results.add(new RolledResult(guaranteed, 1));
        }
        for (var outcome : outcomes) {
            int additional = outcome.count() - minimum;
            if (additional == 0) continue;
            var rolled = outcome.stack().deepCopy();
            rolled.addProperty("count", additional);
            results.add(new RolledResult(rolled, outcome.weight() / (double) totalWeight));
        }
        return List.copyOf(results);
    }

    private static double resultChance(JsonObject recipe, JsonObject product, AcquisitionMachine.OutputRules rules) {
        var nativeChance = product.get("chance");
        if (rules.policy() == AcquisitionMachine.OutputPolicy.INDEPENDENT_ROLLS) {
            var specified = rules.probability().isEmpty() ? nativeChance : probabilityField(recipe, product, rules);
            return specified == null ? 1 : Math.clamp(specified.getAsDouble() / rules.probabilityScale(), 0, 1);
        }
        if (nativeChance != null && !(nativeChance.getAsDouble() >= 1)) return 0;
        if (rules.probability().isEmpty()) return 1;
        var chance = probabilityField(recipe, product, rules);
        return chance == null || chance.getAsDouble() >= rules.probabilityScale() ? 1 : 0;
    }

    private static JsonElement probabilityField(JsonObject recipe, JsonObject product, AcquisitionMachine.OutputRules rules) {
        boolean root = rules.probability().startsWith("$.");
        return root ? field(recipe, rules.probability().substring(2)) : product.get(rules.probability());
    }

    private static int minimumRoll(JsonElement value) {
        if (value instanceof com.google.gson.JsonPrimitive amount && amount.isNumber()) {
            double number = amount.getAsDouble();
            return number >= 1 && number <= MAX_AMOUNT ? (int) number : 0;
        }
        if (!(value instanceof JsonObject provider)) return 0;
        var type = location(provider.get("type"));
        if (type == null || !type.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE)) return 0;
        return switch (type.getPath()) {
            case "constant" -> minimumRoll(provider.get("value"));
            case "uniform" -> minimumRoll(provider.get("min"));
            case "binomial" -> {
                var chance = provider.get("p");
                if (chance instanceof JsonObject constant && ResourceLocation.withDefaultNamespace("constant").equals(location(constant.get("type")))) {
                    chance = constant.get("value");
                }
                yield chance instanceof com.google.gson.JsonPrimitive p && p.isNumber() && p.getAsDouble() == 1
                        ? minimumRoll(provider.get("n")) : 0;
            }
            default -> 0;
        };
    }

    private static void register(Map<AcquisitionResource, List<Route>> routes, ResourceLocation id, List<Input> inputs,
                                 int process, int products, boolean machine, Set<AcquisitionResource> outputs, int usageTicks,
                                 int minimumTier) {
        if (inputs.stream().anyMatch(input -> !input.retained())) {
            var route = new Route(id, List.copyOf(inputs), process, products, machine, outputs, usageTicks, minimumTier);
            for (var output : outputs) routes.computeIfAbsent(output, unused -> new ArrayList<>()).add(route);
        }
    }

    private static void register(Map<AcquisitionResource, List<Route>> routes, ResourceLocation id, List<Input> inputs,
                                 int process, Yield products, Set<AcquisitionResource> outputs, int usageTicks, int minimumTier, int operationUnits) {
        if (operationUnits > 0 || inputs.stream().anyMatch(input -> !input.retained())) {
            var route = new Route(id, List.copyOf(inputs), process, products.guaranteed(), true, outputs, usageTicks, minimumTier,
                    products.expected(), operationUnits, "");
            for (var output : outputs) routes.computeIfAbsent(output, unused -> new ArrayList<>()).add(route);
        }
    }

    private static boolean addSized(List<Input> inputs, JsonElement value, JsonObject recipe, AcquisitionMachine.Input field,
                                    Map<Kind, RegistryData> data, Set<AcquisitionResource> outputs, int multiplier, boolean retained) {
        var kind = kindOf(field.kind(), value);
        var view = data.getOrDefault(kind, RegistryData.EMPTY);
        var ingredientField = field.source().entryIngredient();
        int maximum = inputBatchLimit(field);
        if (!(value instanceof JsonObject sized)) {
            if (field.source().holderField() != AcquisitionMachine.HolderField.NONE || !ingredientField.isEmpty()) return false;
            long quantity = (long) inputCount(field, recipe, null, kind) * (retained ? 1 : multiplier);
            return kind == Kind.ITEM && quantity <= maximum && add(inputs, value, (int) quantity, kind, view, outputs, retained);
        }
        if (!field.probability().isEmpty() && sized.has(field.probability())) {
            double chance = sized.get(field.probability()).getAsDouble();
            if (chance == 0) retained = true;
            else if (chance != 1) return false;
        }
        if (!field.entryConsumeFlag().isEmpty()) retained |= !flag(sized, field.entryConsumeFlag(), true);
        if (kind == Kind.ITEM && (sized.has("fluid") || sized.has("chemical") || sized.has("amount") && !field.count().equals("amount"))) return false;
        var ingredient = ingredientField.isEmpty()
                ? sized.has("ingredient") ? sized.get("ingredient") : sized.has("basePredicate") ? sized.get("basePredicate") : sized
                : sized.get(ingredientField);
        if (ingredient == null) return false;
        int rate = inputCount(field, recipe, sized, kind);
        long quantity = (long) rate * (retained ? 1 : multiplier);
        if (field.source().holderField() != AcquisitionMachine.HolderField.NONE) {
            var holders = holderIngredient(sized, field);
            return kind == Kind.ITEM && holders != null && quantity <= maximum
                    && add(inputs, holders, (int) quantity, kind, view, outputs, retained);
        }
        var state = view.states().get(sized);
        if (state != null) return quantity > 0 && quantity <= maximum && !outputs.contains(state)
                && inputs.add(new Input(List.of(state), (int) quantity, retained));
        if (kind == Kind.ITEM && field.field().equals("ingredient") && !view.chargedParts().isEmpty()) {
            return quantity > 0 && quantity <= maximum && inputs.add(new Input(view.chargedParts(), (int) quantity, retained));
        }
        return quantity <= maximum && add(inputs, ingredient, (int) quantity, kind, view, outputs, retained);
    }

    private static JsonElement holderIngredient(JsonObject operand, AcquisitionMachine.Input field) {
        var format = field.source().holderField();
        String name = format.getSerializedName();
        if (operand.keySet().stream().anyMatch(key -> !key.equals(name) && !key.equals(field.count()))) return null;
        var holders = operand.get(name);
        if (holders == null) return null;
        if (format == AcquisitionMachine.HolderField.ITEMS) {
            if (!(holders instanceof com.google.gson.JsonPrimitive tag) || !tag.isString() || !tag.getAsString().startsWith("#")) return holders;
            var ingredient = new JsonObject();
            ingredient.addProperty("tag", tag.getAsString().substring(1));
            return ingredient;
        }
        if (holders instanceof JsonArray blocks) {
            var items = new JsonArray();
            for (var block : blocks) {
                var item = blockItem(block);
                if (item == null) return null;
                items.add(item.toString());
            }
            return items;
        }
        var item = blockItem(holders);
        return item == null ? null : new com.google.gson.JsonPrimitive(item.toString());
    }

    private static ResourceLocation blockItem(JsonElement value) {
        var id = location(value);
        if (id == null) return null;
        return BuiltInRegistries.BLOCK.getOptional(id).map(block -> block.asItem())
                .filter(item -> item != net.minecraft.world.item.Items.AIR).map(BuiltInRegistries.ITEM::getKey).orElse(null);
    }

    private static int inputCount(AcquisitionMachine.Input field, JsonObject recipe, JsonObject operand, Kind kind) {
        boolean defaultItemCount = field.source().batchLimit() == 0 && kind == Kind.ITEM
                && !field.count().equals("amount") && field.source().fillTo() == 0;
        int limit = defaultItemCount ? MAX_COUNT : inputBatchLimit(field);
        int fallback = field.defaultCount() > 0 ? field.defaultCount() : kind == Kind.ITEM ? 1 : 0;
        var amount = field.count().startsWith("$.") ? field(recipe, field.count().substring(2))
                : operand == null ? null : operand.get(kind == Kind.ITEM ? field.count() : "amount");
        int rate = count(amount, fallback, limit);
        return rate > 0 && field.source().fillTo() > 0 ? Math.ceilDiv(field.source().fillTo(), rate) : rate;
    }

    private static int inputBatchLimit(AcquisitionMachine.Input field) {
        return field.source().batchLimit() > 0 ? field.source().batchLimit() : MAX_AMOUNT;
    }

    private static Kind kindOf(Kind configured, JsonElement value) {
        if (configured != Kind.AUTO) return configured;
        if (value instanceof JsonObject resource) {
            if (resource.has("chemical")) return Kind.CHEMICAL;
            if (resource.has("fluid") || resource.has("amount")) return Kind.FLUID;
        }
        return Kind.ITEM;
    }

    private static JsonElement field(JsonObject value, String path) {
        if (path.indexOf('.') < 0 || value.has(path)) return value.get(path);
        JsonElement current = value;
        for (var key : path.split("\\.")) {
            if (current instanceof JsonObject object) {
                current = object.get(key);
            } else if (current instanceof JsonArray array) {
                var index = Ints.tryParse(key);
                if (index == null || index < 0 || index >= array.size()) return null;
                current = array.get(index);
            } else {
                return null;
            }
        }
        return current;
    }

    static boolean flag(JsonObject value, String key) { return flag(value, key, false); }

    private static boolean flag(JsonObject value, String key, boolean fallback) {
        var flag = field(value, key);
        return flag != null && flag.isJsonPrimitive() && flag.getAsJsonPrimitive().isBoolean() ? flag.getAsBoolean() : fallback;
    }

    static int count(JsonObject value, String key, int fallback, int limit) {
        return count(value.get(key), fallback, limit);
    }

    private static int count(JsonElement value, int fallback, int limit) {
        long amount = value == null ? fallback : value.getAsLong();
        return amount > 0 && amount <= limit ? (int) amount : 0;
    }

    private static boolean add(List<Input> inputs, JsonElement value, int count, Kind kind, RegistryData data,
                               Set<AcquisitionResource> outputs, boolean retained) {
        if (count < 1) return false;
        var typed = switch (kind) {
            case ITEM -> typedItemChoices(value, data);
            case FLUID -> typedFluidChoices(value, data);
            default -> List.<AcquisitionResource>of();
        };
        var available = typed.isEmpty() ? choices(value, kind, data).orElseGet(Set::of).stream().map(id -> new AcquisitionResource(kind, id))
                : typed.stream();
        var items = available.filter(id -> !outputs.contains(id))
                .sorted().toList();
        // Plain tags have a single common cost and can use the expanded item registry alternatives.
        int limit = kind == Kind.ITEM && typed.isEmpty() && value instanceof JsonObject object && object.has("tag") && !object.has("type")
                ? MAX_ITEM_TAG_CHOICES : MAX_CHOICES;
        if (items.isEmpty() || items.size() > limit) return false;
        return inputs.add(new Input(items, count, retained));
    }

    private static List<AcquisitionResource> typedItemChoices(JsonElement value, RegistryData data) {
        if (value instanceof JsonObject ingredient) {
            if (!ingredient.has("type")) return List.of();
            if (ingredient.has("type") && ingredient.get("type").getAsString().equals("neoforge:compound")) {
                var children = ingredient.has("children") ? ingredient.get("children") : ingredient.get("ingredients");
                return typedItemChoices(children, data);
            }
            var typed = new TreeSet<AcquisitionResource>();
            if (data.stock() != null) typed.addAll(data.stock().ingredient(ingredient));
            var potion = AcquisitionPotions.ingredient(ingredient, Kind.ITEM);
            if (potion != null) typed.add(potion);
            if (ingredient.get("components") instanceof JsonObject && ingredient.has("items")) {
                var carrier = location(ingredient.get("items"));
                if (carrier != null && workstationCarrier(carrier) && data.ops() != null) {
                    var predicate = Ingredient.CODEC_NONEMPTY.parse(data.ops(), value).result();
                    predicate.ifPresent(test -> typed.addAll(AcquisitionWorkstationStacks.ingredients(carrier, test)));
                }
            }
            var captured = SigilAcquisitionSites.capturedIngredient(ingredient);
            typed.addAll(captured);
            if (typed.isEmpty() || ResourceLocation.parse("mysticalagriculture:soul_jar").equals(location(ingredient.get("items"))))
                typed.addAll(AcquisitionSoulJars.ingredient(ingredient, data.ops()));
            return List.copyOf(typed);
        }
        if (!(value instanceof JsonArray alternatives)) return List.of();
        var choices = new TreeSet<AcquisitionResource>();
        var ordinary = new ArrayList<JsonElement>();
        for (var alternative : alternatives) {
            var typed = typedItemChoices(alternative, data);
            if (typed.isEmpty()) ordinary.add(alternative);
            else choices.addAll(typed);
        }
        if (choices.isEmpty()) return List.of();
        for (var alternative : ordinary) choices.addAll(itemChoices(alternative, data));
        return List.copyOf(choices);
    }

    static boolean workstationCarrier(ResourceLocation carrier) {
        return BuiltInRegistries.ITEM.containsKey(carrier) && (carrier.toString().equals("apotheosis:potion_charm")
                || carrier.getNamespace().equals("mariculture") && Set.of("fish_eggs", "ring", "bracelet", "necklace").contains(carrier.getPath()));
    }

    private static Product workstationProduct(JsonObject data, RegistryData items) {
        var carrier = location(data.get("id"));
        if (carrier == null || !workstationCarrier(carrier) || items.ops() == null) return null;
        return net.minecraft.world.item.ItemStack.STRICT_CODEC.parse(items.ops(), data).result()
                .map(stack -> {
                    var state = AcquisitionWorkstationStacks.state(carrier, stack);
                    return state == null ? null : new Product(state, stack.getCount());
                }).orElse(null);
    }

    private static List<AcquisitionResource> typedFluidChoices(JsonElement value, RegistryData data) {
        var potion = AcquisitionPotions.ingredient(value, Kind.FLUID);
        if (potion != null) return List.of(potion);
        if (value instanceof JsonObject object && ResourceLocation.parse("neoforge:compound").equals(location(object.get("type")))) {
            value = object.has("children") ? object.get("children") : object.get("ingredients");
        }
        if (!(value instanceof JsonArray list)) return List.of();
        var resolved = new TreeSet<AcquisitionResource>();
        boolean foundTyped = false;
        for (var raw : list) {
            var typed = typedFluidChoices(raw, data);
            if (!typed.isEmpty()) {
                resolved.addAll(typed);
                foundTyped = true;
            } else {
                choices(raw, Kind.FLUID, data).orElseGet(Set::of).forEach(id -> resolved.add(new AcquisitionResource(Kind.FLUID, id)));
            }
        }
        return foundTyped ? List.copyOf(resolved) : List.of();
    }

    private static Optional<Set<ResourceLocation>> choices(JsonElement value, Kind kind, RegistryData data) {
        if (value instanceof JsonArray alternatives) return combine(alternatives, kind, data, false);
        var direct = location(value);
        if (direct != null) return data.resources().contains(direct) ? Optional.of(Set.of(direct)) : Optional.empty();
        if (!(value instanceof JsonObject ingredient) || ingredient.has("components")) return Optional.empty();
        if (ingredient.get("type") != null) {
            return switch (ingredient.get("type").getAsString()) {
                case "neoforge:difference", "mekanism:difference" -> choices(ingredient.get("base"), kind, data).flatMap(base ->
                        choices(ingredient.get("subtracted"), kind, data).map(excluded -> {
                            var choices = new TreeSet<>(base);
                            choices.removeAll(excluded);
                            return Set.copyOf(choices);
                        }));
                case "neoforge:intersection", "mekanism:intersection" -> combine(ingredient.get("children"), kind, data, true);
                case "neoforge:compound", "mekanism:compound" -> combine(ingredient.has("children") ? ingredient.get("children") : ingredient.get("ingredients"), kind, data, false);
                case "draconicevolution:stack" -> kind == Kind.ITEM ? itemHolders(ingredient.get("items"), data) : Optional.empty();
                case "functionalstorage:tag_without_component" -> kind == Kind.ITEM ? simple(ingredient, kind, data).map(members ->
                        members.stream().filter(id -> BuiltInRegistries.ITEM.get(id).getDefaultInstance().getComponentsPatch().isEmpty())
                                .collect(Collectors.toUnmodifiableSet())) : Optional.empty();
                case "mysticalagriculture:crop_component", "mysticalagriculture:all_hoes", "enderio:empty_soul_storage" -> kind == Kind.ITEM && data.ops() != null
                        ? Ingredient.CODEC_NONEMPTY.parse(data.ops(), ingredient).result().map(nativeIngredient ->
                                java.util.Arrays.stream(nativeIngredient.getItems())
                                        .filter(stack -> !stack.isEmpty() && stack.getComponentsPatch().isEmpty()
                                                && nativeIngredient.test(stack.getItem().getDefaultInstance()))
                                        .map(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()))
                                        .collect(Collectors.toUnmodifiableSet())) : Optional.empty();
                case "neoforge:single", "neoforge:tag", "mekanism:single", "mekanism:tag" ->
                        kind == Kind.ITEM ? Optional.empty() : simple(ingredient, kind, data);
                case "immersiveengineering:fluid_stack" -> kind == Kind.FLUID ? simple(ingredient, kind, data) : Optional.empty();
                default -> Optional.empty();
            };
        }
        return simple(ingredient, kind, data);
    }

    private static Optional<Set<ResourceLocation>> itemHolders(JsonElement value, RegistryData data) {
        if (value instanceof JsonArray list) {
            var items = new TreeSet<ResourceLocation>();
            for (var entry : list) {
                var item = location(entry);
                if (item == null || !data.resources().contains(item)) return Optional.empty();
                items.add(item);
            }
            return Optional.of(Set.copyOf(items));
        }
        var ingredient = new JsonObject();
        ingredient.add("item", value);
        return simple(ingredient, Kind.ITEM, data);
    }

    private static Optional<Set<ResourceLocation>> simple(JsonObject ingredient, Kind kind, RegistryData data) {
        var tag = location(ingredient.get("tag"));
        var resource = ingredient.has("id") ? ingredient.get("id") : ingredient.get(kind.getSerializedName());
        if (resource == null && kind == Kind.ITEM && ingredient.size() == 1) resource = ingredient.get("block");
        if (tag == null && resource != null && resource.isJsonPrimitive() && resource.getAsJsonPrimitive().isString()
                && resource.getAsString().startsWith("#")) {
            tag = ResourceLocation.tryParse(resource.getAsString().substring(1));
        }
        if (tag != null) return Optional.of(data.tags().getOrDefault(tag, Set.of()));
        var item = location(resource);
        return item != null && data.resources().contains(item) ? Optional.of(Set.of(item)) : Optional.empty();
    }

    private static Optional<Set<ResourceLocation>> combine(JsonElement value, Kind kind, RegistryData data,
                                                           boolean intersect) {
        if (!(value instanceof JsonArray list) || list.isEmpty()) return Optional.empty();
        var combined = new TreeSet<ResourceLocation>();
        for (int index = 0; index < list.size(); index++) {
            var child = choices(list.get(index), kind, data);
            if (child.isEmpty()) return Optional.empty();
            if (intersect && index > 0) combined.retainAll(child.orElseThrow());
            else combined.addAll(child.orElseThrow());
        }
        return Optional.of(Set.copyOf(combined));
    }

    static ResourceLocation location(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? ResourceLocation.tryParse(value.getAsString()) : null;
    }
}
