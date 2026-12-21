package dev.forgebound.material;

import dev.forgebound.processing.RecipeSource;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.BoltCastingDefaults;
import dev.forgebound.equipment.Chiseling;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.PartCastingDefaults;
import dev.forgebound.equipment.ShieldCastingDefaults;
import dev.forgebound.equipment.ToolDefinition;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.equipment.ToolPartDefinition;
import dev.forgebound.equipment.WorkshopDefaults;
import dev.forgebound.material.MaterialCatalog.Entry;
import dev.forgebound.metallurgy.CastingRecipe;
import dev.forgebound.metallurgy.MeltingRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.util.Unit;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import java.util.function.BiFunction;
import java.util.stream.Stream;

public final class MaterialReload implements PreparableReloadListener {
    static final ResourceLocation ELEMENTS = ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "forgebound/elements.json");
    private static final Map<ResourceManager, Snapshot> CATALOGS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ResourceManager, FinishedRecipeCosts> LIVE_COSTS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ResourceLocation, Extension<?>> EXTENSIONS = new java.util.concurrent.ConcurrentSkipListMap<>();
    private static final Extension<CropRules> CROPS = registerData(
            ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID,"crop_rules"),(packs,catalog) -> CropRules.load(packs));

    private final ReloadableServerResources serverResources;

    private MaterialReload(ReloadableServerResources serverResources) { this.serverResources = serverResources; }

    /** Add-on table loaded and validated as part of the same candidate snapshot as core data. */
    public record Extension<T>(BiFunction<PackData, MaterialCatalog, T> loader) {
        @SuppressWarnings("unchecked")
        public T get(ResourceManager manager) {
            return (T) snapshot(manager).extensions().get(this);
        }
    }

    public static <T> Extension<T> registerData(ResourceLocation id, BiFunction<PackData, MaterialCatalog, T> loader) {
        var extension = new Extension<>(loader);
        if (EXTENSIONS.putIfAbsent(id, extension) != null) throw new IllegalArgumentException("Duplicate Forgebound data table " + id);
        return extension;
    }

    public static CropRules cropRules(ResourceManager resources) { return CROPS.get(resources); }

    record Snapshot(MaterialCatalog catalog, MaterialServerConfig config, MaterialSync.Manifest manifest, AcquisitionRecipes acquisitionRecipes,
                    Map<ResourceLocation, ToolDefinition> tools, ToolRouting routing,
                    Map<ResourceLocation, ToolPartDefinition> toolParts,
                    MaterialTraits traits,
                    Map<ResourceLocation, MaterialSurvey.Batch> surveys, MaterialInputIndex inputs,
                    Map<ResourceLocation, WorkshopDefaults.Plan> workshop,
                    List<RecipeHolder<CastingRecipe>> boltCasts, List<RecipeHolder<CastingRecipe>> shieldCasts,
                    Map<Block, Block> chiseling, PartCastingDefaults.Recipes partCasting,
                    Map<ResourceLocation, Integer> castIngotUnits, Map<Extension<?>, Object> extensions,
                    PendingCosts pendingCosts) {
        Snapshot {
            var details = EXTENSIONS.values().stream().map(extensions::get)
                    .filter(MaterialTraits.TraitDetails.class::isInstance).map(MaterialTraits.TraitDetails.class::cast).toList();
            traits = traits.withCatalog(catalog,details);
        }

        Snapshot priced(MaterialCatalog materials, AcquisitionRecipes graph, MaterialInputIndex effectiveInputs, Map<Extension<?>, Object> tables,
                        PendingCosts pending) {
            return new Snapshot(materials, config, MaterialSync.createManifest(materials), graph, tools, routing, toolParts,
                    traits, surveys, effectiveInputs, workshop, boltCasts, shieldCasts, chiseling, partCasting, castIngotUnits, tables, pending);
        }
    }

    record PendingCosts(AcquisitionRecipes stock, AcquisitionShieldCasting.States shields) {}
    private record FinishedRecipeCosts(Snapshot prepared, RecipeSource source, AcquisitionRecipes.LiveRecipeBatch batch,
                                       Map<AcquisitionResource, List<AcquisitionRecipes.Route>> live) {}

    record PartPair(ResourceLocation primary, ResourceLocation accessory) {}
    record WorkshopPair(ResourceLocation tool, Set<ResourceLocation> accessories) {}
    record ToolRouting(Map<ResourceLocation, ResourceLocation> models, Map<ResourceLocation, ResourceLocation> parts,
                       Map<PartPair, ResourceLocation> pairs, Map<ResourceLocation, WorkshopPair> workshopPairs,
                       Map<PartPair, ResourceLocation> workshopShields,
                       Map<PartPair, ResourceLocation> workshopGuardRoutes, Map<ResourceLocation, ResourceLocation> workshopGuardModels,
                       Map<ResourceLocation, ResourceLocation> warhammers,
                       Map<ResourceLocation, ResourceLocation> longbows, Map<ResourceLocation, ResourceLocation> javelins,
                       Map<ResourceLocation, ResourceLocation> throwingKnives) {}

    public static void register(AddReloadListenerEvent event) {
        event.addListener(new MaterialReload(event.getServerResources()));
    }

    public static void prepareServerCatalog(ServerAboutToStartEvent event) {
        var manager = event.getServer().getResourceManager();
        var prepared = CATALOGS.get(manager);
        if (prepared == null || prepared.acquisitionRecipes().serverSettingsChanged()) {
            // Finalize with the world settings if configurations loaded after recipe preparation differ.
            var server = event.getServer();
            var recipes = AcquisitionRecipes.capture(manager, server.getRecipeManager(), server.registryAccess(), null);
            apply(prepare(manager, recipes), manager);
        }
    }

    public static MaterialCatalog get(ResourceManager manager) {
        return snapshot(manager).catalog();
    }

    public static void finishMachineCosts(net.minecraft.server.MinecraftServer server) {
        var resources = server.getResourceManager();
        var current = snapshot(resources);
        var previous = LIVE_COSTS.get(resources);
        boolean reprice = current.pendingCosts() == null;
        if (reprice && previous == null) return;
        var source = RecipeSource.current(server.overworld());
        if (reprice && source.sameRecipes(previous.source())) return;
        var prepared = reprice ? previous.prepared() : current;
        var nativeRules = new AcquisitionRecipes.NativeRules(server);
        var batch = nativeRules.liveRecipes();
        if (reprice && batch.sameRecipes(previous.batch())) {
            LIVE_COSTS.put(resources, new FinishedRecipeCosts(prepared, source, batch, previous.live()));
            return;
        }
        var live = new HashMap<AcquisitionResource, List<AcquisitionRecipes.Route>>();
        nativeRules.appendLive(batch, live);
        if (reprice && previous.live().equals(live)) {
            LIVE_COSTS.put(resources, new FinishedRecipeCosts(prepared, source, batch, live));
            return;
        }
        var machines = AcquisitionCastingMachines.installed() ? AcquisitionCastingMachines.read(server.overworld(), prepared) : null;
        var base = machines == null ? prepared.pendingCosts().stock() : machines.stock();
        var stock = AcquisitionWorldSources.append(server, base, nativeRules, live);
        var inputs = MaterialConversionInputs.resolve(resources, stock, prepared.inputs(), prepared.catalog().materialIds());
        var catalog = prepared.catalog().price(stock, inputs.rules());
        // The bridge builds fitted shields through the level's catalog, including their calculated durability.
        CATALOGS.put(resources, prepared.priced(catalog, stock, inputs, prepared.extensions(), null));
        try {
            var shieldTraits = prepared.traits().withCatalog(catalog);
            var graph = AcquisitionShieldCasting.append(stock, server.getRecipeManager(), resources, server.registryAccess(), equipmentCasts(resources),
                    (mold, template) -> EquipmentContent.preparedShieldCasting(mold, template, catalog, prepared.toolParts(),
                            prepared.tools(), (core, plate) -> toolForPair(prepared.routing(), core, plate), shieldTraits), prepared.pendingCosts().shields());
            if (machines != null) graph = machines.shields(graph);
            var finalCatalog = machines != null && machines.convertsShieldToStock() ? catalog.price(graph, inputs.rules()) : catalog;
            CATALOGS.put(resources, prepared.priced(finalCatalog, graph, inputs, loadExtensions(resources, finalCatalog), null));
            if (!batch.bindings().isEmpty()) LIVE_COSTS.put(resources, new FinishedRecipeCosts(prepared, source, batch, live));
        } catch (RuntimeException | Error failure) {
            CATALOGS.put(resources, current);
            throw failure;
        }
    }

    public static ToolDefinition tool(ResourceManager manager, ResourceLocation item) {
        ToolDefinition definition = snapshot(manager).tools().get(item);
        if (definition == null) {
            throw new IllegalArgumentException("Unknown Forgebound tool " + item);
        }
        return definition;
    }

    public static ResourceLocation toolForHead(ResourceManager manager, ResourceLocation part, ResourceLocation model) {
        var routing = snapshot(manager).routing();
        return routing.parts().getOrDefault(part, routing.models().get(model));
    }

    public static ResourceLocation toolForPair(ResourceManager manager, ResourceLocation primary, ResourceLocation secondary) {
        return toolForPair(snapshot(manager).routing(), primary, secondary);
    }

    private static ResourceLocation toolForPair(ToolRouting routing, ResourceLocation primary, ResourceLocation secondary) {
        var pair = new PartPair(primary, secondary);
        var explicit = routing.pairs().get(pair);
        if (explicit != null) return explicit;
        var guardModel = routing.workshopGuardModels().get(secondary);
        if (guardModel != null) {
            var guard = routing.workshopGuardRoutes().get(new PartPair(primary, guardModel));
            if (guard != null) return guard;
        }
        var shield = routing.workshopShields().get(pair);
        if (shield != null) return shield;
        var workshop = routing.workshopPairs().get(primary);
        return workshop != null && workshop.accessories().contains(secondary) ? workshop.tool() : null;
    }

    public static ResourceLocation warhammerForHead(ResourceManager manager, ResourceLocation head) {
        return snapshot(manager).routing().warhammers().get(head);
    }

    public static ResourceLocation longbowForLimb(ResourceManager manager, ResourceLocation limb) {
        return snapshot(manager).routing().longbows().get(limb);
    }

    public static ResourceLocation javelinForHead(ResourceManager manager, ResourceLocation head) {
        return snapshot(manager).routing().javelins().get(head);
    }

    public static ResourceLocation throwingKnifeForBlade(ResourceManager manager, ResourceLocation head) {
        return snapshot(manager).routing().throwingKnives().get(head);
    }

    public static ToolPartDefinition part(ResourceManager manager, ResourceLocation id) {
        return snapshot(manager).toolParts().get(id);
    }

    public static Map<ResourceLocation, ToolPartDefinition> toolParts(ResourceManager manager) {
        return snapshot(manager).toolParts();
    }

    public static Map<ResourceLocation, ToolDefinition> tools(ResourceManager manager) {
        return snapshot(manager).tools();
    }

    public static UUID revision(ResourceManager manager) {
        return snapshot(manager).manifest().revision();
    }

    public static List<ResourceLocation> traits(ResourceManager manager, ResourceLocation material) {
        return materialTraits(manager).getOrDefault(material, List.of());
    }

    public static Map<ResourceLocation, List<ResourceLocation>> materialTraits(ResourceManager manager) {
        return snapshot(manager).traits().materialIds();
    }

    public static MaterialTraits traitRules(ResourceManager manager) {
        return snapshot(manager).traits();
    }

    public static Map<ResourceLocation, MaterialSurvey.Batch> surveys(ResourceManager manager) {
        return snapshot(manager).surveys();
    }

    static Snapshot snapshot(ResourceManager manager) {
        Snapshot snapshot = CATALOGS.get(manager);
        if (snapshot == null) {
            throw new IllegalArgumentException("Castbound material data has not loaded");
        }
        return snapshot;
    }

    static List<ResourceLocation> presets(ResourceManager manager) {
        var converter = FileToIdConverter.json("forgebound/presets");
        return converter.listMatchingResources(manager).keySet().stream().map(converter::fileToId).sorted().toList();
    }

    static MaterialCatalog comparePreset(ResourceManager manager, ResourceLocation preset) {
        var current = snapshot(manager);
        if (current.catalog().preset().equals(preset)) return current.catalog();
        var config = current.config();
        return load(manager, new MaterialServerConfig(preset, config.partModels(), config.globalOverrides(), config.overrides()),
                current.acquisitionRecipes(), Optional.of(BuiltInRegistries.ITEM));
    }

    @Override
    public CompletableFuture<Void> reload(PreparationBarrier barrier, ResourceManager manager, ProfilerFiller preparationProfiler,
                                          ProfilerFiller reloadProfiler, Executor background, Executor gameThread) {
        // The barrier waits for the tag and recipe listeners before Forgebound reads this reload's data.
        return barrier.wait(Unit.INSTANCE).thenApplyAsync(unused -> {
            var recipes = AcquisitionRecipes.capture(manager, serverResources.getRecipeManager(), serverResources.getRegistryLookup(),
                    serverResources.getConditionContext());
            return prepare(manager, recipes);
        }, background).thenAcceptAsync(snapshot -> apply(snapshot, manager), gameThread);
    }

    private static Snapshot prepare(ResourceManager manager, AcquisitionRecipes recipes) {
        Path config = FMLPaths.CONFIGDIR.get().resolve(MaterialServerConfig.FILE_NAME);
        var settings = MaterialServerConfig.read(config);
        boolean lateCasting = AcquisitionCastingMachines.installed();
        // Ordinary catalog consumers can already use the prepared recipes during reload.
        // Enthalpy imports generated parts from this first snapshot before its active recipe list is complete.
        MaterialCatalog catalog = load(manager, settings, lateCasting ? AcquisitionRecipes.EMPTY : recipes, Optional.of(BuiltInRegistries.ITEM));
        var toolEntries = loadDirectory(manager, "tool_definitions", ToolDefinition.CODEC, Map.of());
        var pacing = new PackData(manager).read("forgebound/melee_timing",
                com.mojang.serialization.Codec.unboundedMap(ResourceLocation.CODEC, com.mojang.serialization.Codec.intRange(1, 200))
                        .fieldOf("hit_intervals").codec()).get(settings.preset());
        var damage = new PackData(manager).read("forgebound/melee_damage",
                Codec.unboundedMap(ResourceLocation.CODEC, dev.forgebound.equipment.ClassicAttack.CODEC)
                        .fieldOf("attacks").codec()).get(settings.preset());
        var tools = toolDefinitions(toolEntries, pacing == null ? Map.of() : pacing.value(), damage == null ? Map.of() : damage.value());
        var parts = loadToolParts(manager, catalog, BuiltInRegistries.ITEM::containsKey);
        var modPack = "mod/" + Forgebound.MOD_ID;
        var partFiles = FileToIdConverter.json("forgebound/tool_parts");
        var builtInPlates = new java.util.LinkedHashSet<ResourceLocation>();
        new TreeMap<>(parts).forEach((id, part) -> {
            if (id.getNamespace().equals(Forgebound.MOD_ID) && part.role() == ToolPartDefinition.Role.PLATE
                    && manager.getResourceStack(partFiles.idToFile(id)).stream()
                    .anyMatch(resource -> resource.sourcePackId().equals(modPack))) {
                builtInPlates.add(part.model());
            }
        });
        var profiles = workshopProfiles(manager);
        var defaults = WorkshopDefaults.generate(catalog, profiles, tools, parts, BuiltInRegistries.ITEM::containsKey,
                id -> coreTemplate(id, toolEntries.get(id).pack()),
                id -> coreTemplate(id, toolEntries.get(id).pack()) || agricultureAccessoryTemplate(id,toolEntries.get(id).pack()),
                builtInPlates);
        var boltProfiles = new TreeMap<ResourceLocation, BoltCastingDefaults.Profile>();
        loadDirectory(manager, "bolt_casting", BoltCastingDefaults.Profile.CODEC, Map.of())
                .forEach((id, entry) -> boltProfiles.put(id, entry.data()));
        var shieldProfiles = new TreeMap<ResourceLocation, ShieldCastingDefaults.Profile>();
        loadDirectory(manager, "shield_casting", ShieldCastingDefaults.Profile.CODEC, Map.of())
                .forEach((id, entry) -> shieldProfiles.put(id, entry.data()));
        var allTools = new TreeMap<>(defaults.tools());
        var allParts = new TreeMap<>(defaults.parts());
        var partCastingProfiles = new TreeMap<ResourceLocation, PartCastingDefaults.Profile>();
        loadDirectory(manager, "part_casting", PartCastingDefaults.Profile.CODEC, Map.of())
                .forEach((id, entry) -> partCastingProfiles.put(id, entry.data()));
        var boltCasts = BoltCastingDefaults.generate(catalog, boltProfiles, allTools, allParts, partCastingProfiles);
        var shieldCasts = ShieldCastingDefaults.generate(catalog, shieldProfiles, allTools, allParts, defaults.plans(), partCastingProfiles);
        var partCasting = PartCastingDefaults.generate(partCastingProfiles, defaults.plans(), allParts);
        var generatedTools = new HashSet<>(allTools.keySet());
        generatedTools.removeAll(tools.keySet());
        var routing = validateTools(catalog, allTools, EquipmentContent.toolIds(), allParts, generatedTools,
                defaults.plans().keySet());
        // Shields are finished equipment and never feed the ordinary stock-material calculation above.
        var inputs = new MaterialInputIndex(loadInputs(manager, catalog));
        var traits = loadTraitBindings(manager, catalog, inputs.activeMaterials(catalog.materialIds(), recipes.tags()));
        // Resolve shield precedence in finishMachineCosts, after the new tags are bound.
        // Testing other molds against a shield here would pin stale tag members in
        // Ingredient's item cache, including the mold for casting gold nuggets.
        var chiselProfiles = new HashMap<ResourceLocation, Chiseling.Profile>();
        loadDirectory(manager, "chiseling", Chiseling.Profile.CODEC, Map.of())
                .forEach((id, entry) -> chiselProfiles.put(id, entry.data()));
        return new Snapshot(catalog, settings, MaterialSync.createManifest(catalog), recipes, Map.copyOf(allTools), routing,
                Map.copyOf(allParts), traits, loadSurveys(manager, catalog), inputs,
                defaults.plans(), boltCasts, shieldCasts, Chiseling.compile(chiselProfiles), partCasting,
                PartCastingDefaults.ingotUnits(partCastingProfiles), loadExtensions(manager, catalog),
                new PendingCosts(recipes, new AcquisitionShieldCasting.States()));
    }

    private static Map<Extension<?>, Object> loadExtensions(ResourceManager manager, MaterialCatalog catalog) {
        var extensions = new HashMap<Extension<?>, Object>();
        var packs = new PackData(manager);
        EXTENSIONS.forEach((id, extension) -> {
            try {
                extensions.put(extension, extension.loader().apply(packs, catalog));
            } catch (RuntimeException failure) {
                throw new IllegalArgumentException("Invalid Forgebound data table " + id + ": " + failure.getMessage(), failure);
            }
        });
        return Map.copyOf(extensions);
    }

    public static Map<ResourceLocation, Integer> castIngotUnits(ResourceManager manager) {
        return snapshot(manager).castIngotUnits();
    }

    public static Map<ResourceLocation, WorkshopDefaults.Plan> workshop(ResourceManager manager) {
        return snapshot(manager).workshop();
    }

    public static boolean requiresPartCasting(ResourceManager manager, String pattern, ResourceLocation material) {
        return snapshot(manager).partCasting().castingOnly().contains(new PartCastingDefaults.StockForm(pattern, material));
    }

    public static List<RecipeHolder<CastingRecipe>> boltCasts(ResourceManager manager) {
        return snapshot(manager).boltCasts();
    }

    public static Stream<RecipeHolder<CastingRecipe>> equipmentCasts(ResourceManager manager) {
        var snapshot = snapshot(manager);
        return Stream.of(snapshot.boltCasts(), snapshot.shieldCasts(), snapshot.partCasting().casting()).flatMap(List::stream);
    }

    public static Map<ResourceLocation, RecipeHolder<MeltingRecipe>> partMelts(ResourceManager manager) {
        return snapshot(manager).partCasting().recycling();
    }

    public static Map<PartCastingDefaults.RecyclingInput, RecipeHolder<MeltingRecipe>> chargedPartMelts(ResourceManager manager) {
        return snapshot(manager).partCasting().chargedRecycling();
    }

    public static Block chiselResult(ResourceManager manager, Block input) {
        return snapshot(manager).chiseling().get(input);
    }

    static List<MaterialInput> loadInputs(ResourceManager manager, MaterialCatalog catalog) {
        return materialInputRules(manager).entrySet().stream().map(entry -> {
            var input = entry.getValue();
            if (input.enabled()) {
                catalog.materialDefinition(input.material());
                input.model().ifPresent(catalog::partStatNames);
            }
            if (input.items().isEmpty() && input.tags().isEmpty()) {
                throw new IllegalArgumentException("Missing item or tag in " + entry.getKey());
            }
            return input;
        }).toList();
    }

    public static Map<ResourceLocation, MaterialInput> materialInputRules(ResourceManager manager) {
        var rules = new TreeMap<ResourceLocation, MaterialInput>();
        new PackData(manager).read("forgebound/material_inputs", MaterialInput.CODEC)
                .forEach((id, entry) -> rules.put(id, entry.value().fromPack(entry.priority())));
        return Collections.unmodifiableMap(rules);
    }

    public static Map<ResourceLocation, WorkshopDefaults.Profile> workshopProfiles(ResourceManager manager) {
        var profiles = new TreeMap<ResourceLocation, WorkshopDefaults.Profile>();
        loadDirectory(manager, "workshop_profiles", WorkshopDefaults.Profile.CODEC, Map.of())
                .forEach((id, entry) -> profiles.put(id, entry.data()));
        return Collections.unmodifiableMap(profiles);
    }

    public static Map<ResourceLocation, ResourceLocation> authoredPartMaterials(ResourceManager manager) {
        var parts = new HashMap<ResourceLocation, ResourceLocation>();
        loadDirectory(manager, "tool_parts", ToolPartDefinition.CODEC, Map.of())
                .forEach((id, entry) -> parts.put(id, entry.data().material()));
        return Map.copyOf(parts);
    }

    public static List<MaterialInput> inputMatches(ResourceManager manager, net.minecraft.world.item.ItemStack input) {
        return snapshot(manager).inputs().matches(input);
    }

    public static List<net.minecraft.world.item.ItemStack> variantInputSamples(ResourceManager manager) {
        return snapshot(manager).inputs().variantSamples();
    }

    public static List<MaterialInput> selectedInputs(ResourceManager manager, net.minecraft.world.item.ItemStack input) {
        return selectedInputs(inputMatches(manager, input), input);
    }

    public static List<MaterialInput> selectedInputs(List<MaterialInput> matches, net.minecraft.world.item.ItemStack input) {
        return selectedInputs(matches, BuiltInRegistries.ITEM.getKey(input.getItem()));
    }

    public static List<MaterialInput> selectedInputs(List<MaterialInput> matches, ResourceLocation item) {
        boolean custom = matches.stream().anyMatch(MaterialInput::custom);
        if (custom) {
            int priority = matches.stream().filter(MaterialInput::custom).mapToInt(MaterialInput::packPriority).max().orElseThrow();
            return matches.stream().filter(rule -> rule.custom() && rule.packPriority() == priority && rule.enabled()).toList();
        }
        var enabled = matches.stream().filter(MaterialInput::enabled).toList();
        if (enabled.isEmpty()) return enabled;
        var specific = enabled.stream().filter(rule -> !rule.fallback()).toList();
        if (!specific.isEmpty()) enabled = specific;
        var exact = enabled.stream().filter(rule -> rule.items().contains(item)).toList();
        if (!exact.isEmpty()) enabled = exact;
        var componentSpecific = enabled.stream().filter(rule -> !rule.componentValues().isEmpty()).toList();
        return componentSpecific.isEmpty() ? enabled : componentSpecific;
    }

    public static java.util.Optional<ResourceLocation> inputModel(ResourceManager manager, net.minecraft.world.item.ItemStack input,
                                                                  ResourceLocation material) {
        var choices = selectedInputs(manager, input).stream().filter(rule -> rule.material().equals(material))
                .flatMap(rule -> rule.model().stream()).distinct().toList();
        return choices.size() == 1 ? java.util.Optional.of(choices.getFirst()) : java.util.Optional.empty();
    }

    static Map<ResourceLocation, MaterialSurvey.Batch> loadSurveys(ResourceManager manager, MaterialCatalog catalog) {
        var result = new TreeMap<ResourceLocation, MaterialSurvey.Batch>();
        loadDirectory(manager, "material_surveys", MaterialSurvey.Batch.CODEC, Map.of()).forEach((id, entry) -> {
            try {
                entry.data().validate(catalog);
            } catch (IllegalArgumentException failure) {
                throw new IllegalArgumentException(entry + ": " + failure.getMessage(), failure);
            }
            result.put(id, entry.data());
        });
        return Collections.unmodifiableMap(result);
    }

    private static MaterialTraits loadTraitBindings(ResourceManager manager, MaterialCatalog catalog, Set<ResourceLocation> activeMaterials) {
        var packs = new PackData(manager);
        var fixed = new java.util.ArrayList<MaterialTraits.MaterialBinding>();
        var replacements = new java.util.ArrayList<PackData.Entry<MaterialTraits.MaterialBinding>>();
        var files = FileToIdConverter.json("forgebound/material_traits");
        packs.read("forgebound/material_traits",MaterialTraits.MaterialBinding.CODEC).forEach((id,entry) -> {
            var binding = entry.value();
            if (binding.custom() || manager.getResourceStack(files.idToFile(id)).size() > 1) {
                replacements.add(new PackData.Entry<>(id,new MaterialTraits.MaterialBinding(binding.material(),binding.traits(),binding.bindings(),true),
                        entry.source(),entry.priority()));
            } else fixed.add(binding);
        });
        PackData.byTarget(replacements,MaterialTraits.MaterialBinding::material).values().forEach(entry -> fixed.add(entry.value()));
        var rules = loadDirectory(manager, "material_trait_rules", MaterialTraits.EvidenceRule.CODEC, Map.of());
        var groups = packs.read("forgebound/material_trait_groups",MaterialTraits.Group.CODEC);
        var stats = new TreeMap<ResourceLocation,MaterialTraits.StatRule>();
        packs.read("forgebound/trait_stat_modifiers",MaterialTraits.StatRule.CODEC).forEach((id,entry) -> stats.put(id,entry.value()));
        var actions = new TreeMap<ResourceLocation,TraitAction>();
        packs.read("forgebound/material_trait_effects", TraitAction.CODEC).forEach((id, entry) -> {
            var rule = entry.value();
            rule.effect().ifPresent(effect -> {
                if (!BuiltInRegistries.MOB_EFFECT.containsKey(effect)) throw new IllegalArgumentException(entry + ": unknown mob effect " + effect);
            });
            actions.put(id, rule);
        });
        var upgrades = new TreeMap<ResourceLocation, dev.forgebound.equipment.TraitUpgradeDefinition>();
        packs.read("forgebound/trait_upgrades", dev.forgebound.equipment.TraitUpgradeDefinition.CODEC)
                .forEach((id, entry) -> upgrades.put(id, entry.value()));
        var equipment = new TreeMap<ResourceLocation,MaterialTraits.EquipmentBinding>();
        packs.read("forgebound/equipment_traits", MaterialTraits.EquipmentBinding.CODEC)
                .forEach((id, entry) -> equipment.put(id, entry.value()));
        return new MaterialTraits(catalog,fixed,rules.values().stream().map(Entry::data).toList(),ForgeboundApi.traitIds(),
                groups.values().stream().map(entry -> entry.value().presentIn(activeMaterials)).toList(),stats,actions,upgrades,equipment);
    }

    static Map<ResourceLocation, ToolDefinition> loadTools(ResourceManager manager) {
        return toolDefinitions(loadDirectory(manager, "tool_definitions", ToolDefinition.CODEC, Map.of()), Map.of(), Map.of());
    }

    // The core JAR now owns several resource namespaces. Only original templates
    // receive global defaults. Keep the other definitions' authored stats and slots.
    private static boolean coreTemplate(ResourceLocation id, String source) {
        return id.getNamespace().equals(Forgebound.MOD_ID) && source.equals("mod/" + Forgebound.MOD_ID);
    }

    private static boolean agricultureAccessoryTemplate(ResourceLocation id,String source) {
        return source.equals("mod/" + Forgebound.MOD_ID) && id.getNamespace().equals("forgebound_agriculture")
                && (id.getPath().equals("field_hoe") || id.getPath().equals("harvest_sickle"));
    }

    private static Map<ResourceLocation, ToolDefinition> toolDefinitions(Map<ResourceLocation, Entry<ToolDefinition>> entries,
                                                                        Map<ResourceLocation, Integer> timing,
                                                                        Map<ResourceLocation, dev.forgebound.equipment.ClassicAttack> damage) {
        Map<ResourceLocation, ToolDefinition> tools = new TreeMap<>();
        entries.forEach((id, entry) -> {
            var definition = entry.data();
            // A pack-authored tool definition owns its attack speed. Generated tools inherit the selected template.
            if (coreTemplate(id, entry.pack()))
                definition = definition.withPresetCombat(timing.get(definition.kind().typeId()), damage.get(definition.kind().typeId()));
            tools.put(id, definition);
        });
        return Map.copyOf(tools);
    }

    static Map<ResourceLocation, ToolPartDefinition> loadToolParts(
            ResourceManager manager, MaterialCatalog catalog, Predicate<ResourceLocation> registeredItem) {
        Map<ResourceLocation, ToolPartDefinition> parts = new HashMap<>();
        loadDirectory(manager, "tool_parts", ToolPartDefinition.CODEC, Map.of()).forEach((id, entry) -> {
            ToolPartDefinition part = entry.data();
            if (registeredItem.test(id)) {
                throw new IllegalArgumentException("Data tool part " + id + " conflicts with a registered item");
            }
            if (!catalog.materialIds().contains(part.material())) {
                throw new IllegalArgumentException("Unknown tool part material " + part.material() + " for " + id);
            }
            validatePartModel(catalog, part.model(), part.role(), id);
            part.core().ifPresent(core -> {
                if (part.role() != ToolPartDefinition.Role.HEAD || !catalog.materialIds().contains(core.material())
                        || !catalog.partStatNames(core.model()).contains("handle_multiplier")) {
                    throw new IllegalArgumentException("Invalid compound core for " + id);
                }
            });
            parts.put(id, part);
        });
        return Map.copyOf(parts);
    }

    private static void apply(Snapshot snapshot, ResourceManager manager) {
        CATALOGS.put(manager, snapshot);
        LIVE_COSTS.remove(manager);
        MaterialCatalog catalog = snapshot.catalog();
        Forgebound.LOGGER.info("Castbound DME loaded {} elements, {} materials, {} part models, {} tools and {} data parts (preset {})",
                catalog.elementCount(), catalog.materialIds().size(), catalog.partIds().size(),
                snapshot.tools().size(), snapshot.toolParts().size(), catalog.preset());
    }

    static ToolRouting validateTools(MaterialCatalog catalog, Map<ResourceLocation, ToolDefinition> definitions,
                                     Set<ResourceLocation> registered, Map<ResourceLocation, ToolPartDefinition> parts) {
        return validateTools(catalog, definitions, registered, parts, Set.of(), Set.of());
    }

    private static ToolRouting validateTools(MaterialCatalog catalog, Map<ResourceLocation, ToolDefinition> definitions,
                                             Set<ResourceLocation> registered, Map<ResourceLocation, ToolPartDefinition> parts,
                                             Set<ResourceLocation> generatedTools, Set<ResourceLocation> generatedParts) {
        if (!definitions.keySet().containsAll(registered)) {
            throw new IllegalArgumentException("Missing definitions for registered modular items " + registered);
        }
        Map<ResourceLocation, ResourceLocation> heads = new HashMap<>();
        Map<ResourceLocation, ResourceLocation> explicitHeads = new HashMap<>();
        Map<PartPair, ResourceLocation> pairs = new HashMap<>();
        Map<ResourceLocation, WorkshopPair> workshopPairs = new HashMap<>();
        Map<PartPair, ResourceLocation> workshopShields = new HashMap<>();
        Map<PartPair, ResourceLocation> workshopGuardRoutes = new HashMap<>();
        Map<ResourceLocation, ResourceLocation> workshopGuardModels = new HashMap<>();
        Map<ResourceLocation, List<ResourceLocation>> authoredGuards = new HashMap<>();
        parts.forEach((id, part) -> {
            if (part.role() != ToolPartDefinition.Role.BINDING) return;
            if (generatedParts.contains(id)) workshopGuardModels.put(id, part.model());
            else authoredGuards.computeIfAbsent(part.model(), ignored -> new java.util.ArrayList<>()).add(id);
        });
        var generatedGuardModels = new HashSet<>(workshopGuardModels.values());
        Map<ResourceLocation, ResourceLocation> warhammers = new HashMap<>();
        Map<ResourceLocation, ResourceLocation> longbows = new HashMap<>();
        Map<ResourceLocation, ResourceLocation> javelins = new HashMap<>();
        Map<ResourceLocation, ResourceLocation> throwingKnives = new HashMap<>();
        definitions.forEach((id, definition) -> {
            boolean nativeTool = registered.contains(id);
            var kind = definition.kind();
            if (!nativeTool && definition.type().isEmpty()) {
                throw new IllegalArgumentException("Tool definition " + id + " must declare a supported type");
            }
            if (nativeTool && definition.kind() != ToolKind.PICKAXE) {
                throw new IllegalArgumentException("Native pickaxe " + id + " must use the pickaxe type");
            }
            if (!nativeTool && definition.assemblyHeads().isEmpty()) {
                throw new IllegalArgumentException("Data tool definition " + id + " needs assembly_heads");
            }
            for (ResourceLocation head : definition.headModels()) {
                validatePartModel(catalog, head, ToolPartDefinition.Role.HEAD, id);
                if (definition.kind().isPlateArmor() && !catalog.partStatNames(head).contains("armor")) {
                    throw new IllegalArgumentException("Missing armor stat for plating model " + head + " in " + id);
                }
                if (nativeTool) {
                    registerHead(heads, head, id, "model");
                }
            }
            // All heads in a workshop chassis share one set of valid secondary parts.
            var workshopPair = generatedTools.contains(id) && (kind == ToolKind.MATTOCK || kind == ToolKind.BATTLEAXE)
                    ? new WorkshopPair(id, Set.copyOf(definition.secondaryHead().orElseThrow().parts())) : null;
            for (ResourceLocation head : definition.assemblyHeads()) {
                var part = parts.get(head);
                if (part == null || part.role() != ToolPartDefinition.Role.HEAD
                        || !definition.headModels().contains(part.model())) {
                    throw new IllegalArgumentException("Invalid assembly head part " + head + " for " + id);
                }
                // The legacy first head still owns its standalone route when a workshop part can also be mixed in.
                if ((kind == ToolKind.SHORTBOW || kind == ToolKind.LONGBOW || kind == ToolKind.SHEARS)
                        && generatedTools.contains(id) && !generatedParts.contains(head)) continue;
                if (workshopPair != null) {
                    var previous = workshopPairs.putIfAbsent(head, workshopPair);
                    if (previous != null) {
                        throw new IllegalArgumentException("Ambiguous workshop pair for " + head + " in " + previous.tool() + " and " + id);
                    }
                } else if (kind == ToolKind.MATTOCK || kind == ToolKind.BATTLEAXE) {
                    for (var extra : definition.secondaryHead().orElseThrow().parts()) {
                        registerPair(pairs, head, extra, id);
                    }
                } else if (kind.usesGuard()) {
                    for (var model : definition.bindingModels()) {
                        for (var guard : authoredGuards.getOrDefault(model, List.of())) registerPair(pairs, head, guard, id);
                        // Matching by model keeps a large family of stock guards from multiplying every blade route.
                        if (generatedGuardModels.contains(model)) registerPair(workshopGuardRoutes, head, model, id);
                    }
                    if (kind == ToolKind.BROADSWORD || kind == ToolKind.DAGGER) registerHead(explicitHeads, head, id, "part");
                } else if (kind == ToolKind.WARHAMMER) {
                    registerHead(warhammers, head, id, "warhammer part");
                } else if (kind == ToolKind.LONGBOW) {
                    registerHead(longbows, head, id, "longbow limb");
                } else if (kind == ToolKind.JAVELIN) {
                    registerHead(javelins, head, id, "javelin part");
                } else if (kind == ToolKind.THROWING_KNIFE) {
                    registerHead(throwingKnives, head, id, "throwing knife blade");
                } else if (kind.isShield()) {
                    boolean workshopShield = generatedTools.contains(id);
                    var routes = workshopShield ? workshopShields : pairs;
                    parts.forEach((materialPartId, materialPart) -> {
                        if (materialPart.role() == ToolPartDefinition.Role.HANDLE
                                && definition.handleModels().contains(materialPart.model())) {
                            registerPair(routes, head, materialPartId, id);
                        }
                    });
                    if (!workshopShield || kind == ToolKind.TRAVELERS_SHIELD) {
                        registerHead(explicitHeads, head, id, "shield core");
                    }
                } else {
                    registerHead(explicitHeads, head, id, "part");
                }
            }
            definition.secondaryHead().ifPresent(extra -> extra.parts().forEach(part -> {
                if (!parts.containsKey(part) || parts.get(part).role() != ToolPartDefinition.Role.HEAD) {
                    throw new IllegalArgumentException("Invalid secondary head " + part + " for " + id);
                }
            }));
            definition.handleModels().forEach(handle -> validatePartModel(catalog, handle, definition.kind().roles().get(1), id));
            definition.bindingModels().forEach(binding -> validatePartModel(catalog, binding, ToolPartDefinition.Role.BINDING, id));
            definition.plateModels().forEach(plate -> validatePartModel(catalog, plate, ToolPartDefinition.Role.PLATE, id));
            definition.toughBindingModels().forEach(binding -> validatePartModel(catalog, binding, ToolPartDefinition.Role.TOUGH_BINDING, id));
        });
        return new ToolRouting(Map.copyOf(heads), Map.copyOf(explicitHeads), Map.copyOf(pairs), Map.copyOf(workshopPairs),
                Map.copyOf(workshopShields), Map.copyOf(workshopGuardRoutes), Map.copyOf(workshopGuardModels), Map.copyOf(warhammers),
                Map.copyOf(longbows), Map.copyOf(javelins), Map.copyOf(throwingKnives));
    }

    private static void registerPair(Map<PartPair, ResourceLocation> routes, ResourceLocation head, ResourceLocation accessory,
                                     ResourceLocation tool) {
        if (routes.putIfAbsent(new PartPair(head, accessory), tool) != null) {
            throw new IllegalArgumentException("Ambiguous tool parts " + head + " and " + accessory);
        }
    }

    private static void registerHead(Map<ResourceLocation, ResourceLocation> routes, ResourceLocation head,
                                     ResourceLocation tool, String kind) {
        var previous = routes.putIfAbsent(head, tool);
        if (previous != null) {
            throw new IllegalArgumentException("Ambiguous tool head " + kind + " " + head + " for " + previous + " and " + tool);
        }
    }

    private static void validatePartModel(MaterialCatalog catalog, ResourceLocation model, ToolPartDefinition.Role role,
                                          ResourceLocation owner) {
        var stats = catalog.partStatNames(model);
        boolean valid = switch (role) {
            case HEAD, PLATE -> stats.contains("durability") && stats.contains("mining_speed");
            case HANDLE, LIMB, GRIP -> stats.contains("durability");
            case BINDING -> stats.isEmpty() || stats.equals(Set.of("handle_multiplier"));
            case STRING -> Set.of("draw_multiplier", "velocity_multiplier", "durability_multiplier").containsAll(stats);
            case FLETCHING -> Set.of("accuracy", "break_chance", "durability_multiplier").containsAll(stats);
            case TOUGH_HANDLE, TOUGH_BINDING -> stats.contains("handle_multiplier");
        };
        if (!valid) {
            throw new IllegalArgumentException("Invalid " + role.getSerializedName() + " model " + model + " for " + owner);
        }
    }

    static MaterialCatalog load(ResourceManager manager, MaterialServerConfig config) {
        return load(manager, config, AcquisitionRecipes.EMPTY, Optional.empty());
    }

    private static MaterialCatalog load(ResourceManager manager, MaterialServerConfig config, AcquisitionRecipes recipes,
                                        Optional<net.minecraft.core.Registry<net.minecraft.world.item.Item>> installedItems) {
        Resource table = manager.getResource(ELEMENTS)
                .orElseThrow(() -> new IllegalArgumentException("Missing Forgebound element table " + ELEMENTS));
        var converter = FileToIdConverter.json("forgebound/presets");
        ResourceLocation path = converter.idToFile(config.preset());
        Resource presetResource = manager.getResource(path)
                .orElseThrow(() -> new IllegalArgumentException("Unknown Forgebound gameplay preset " + config.preset()));
        MaterialPreset preset = PackData.decode(path, presetResource, MaterialPreset.CODEC);
        Map<ResourceLocation, MaterialCatalog.Entry<MaterialData.Part>> models =
                loadDirectory(manager, "part_models", MaterialData.Part.CODEC, config.partModels());
        preset.partModels().forEach((id, part) -> {
            var existing = models.get(id);
            if (existing == null || existing.pack().equals("mod/" + Forgebound.MOD_ID)) {
                models.put(id, new Entry<>(part, id, "preset " + config.preset() + " / " + presetResource.sourcePackId()));
            }
        });
        var explicit = loadDirectory(manager, "materials", MaterialData.Material.CODEC, Map.of());
        Map<ResourceLocation, Entry<MaterialData.Material>> definitions = new TreeMap<>(explicit);
        var inputs = new PackData(manager).read("forgebound/material_inputs", MaterialInput.CODEC);
        inputs.forEach((id, entry) -> {
            var input = entry.value();
            if (!input.enabled() || explicit.containsKey(input.material())) return;
            input.definition().ifPresent(data -> {
                var previous = definitions.putIfAbsent(input.material(), new Entry<>(data, input.material(), entry.source()));
                if (previous != null && !previous.data().equals(data)) {
                    throw new IllegalArgumentException("Conflicting input definitions for " + input.material());
                }
            });
        });
        // A data-only catalogue has no installed item registry or live recipe graph.
        var registeredInputs = installedItems.isPresent() ? inputs.values().stream()
                .map(entry -> entry.value().fromPack(entry.priority())).toList() : List.<MaterialInput>of();
        var balanceId = ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "forgebound/acquisition_balance.json");
        var acquisition = manager.getResource(balanceId).map(resource -> PackData.decode(balanceId, resource, AcquisitionBalance.CODEC))
                .map(balance -> {
                    var costs = new TreeMap<ResourceLocation, AcquisitionBalance.Cost>();
                    loadDirectory(manager, "acquisition_costs", AcquisitionBalance.Cost.CODEC, Map.of())
                            .forEach((id, entry) -> costs.put(id, entry.data()));
                    return balance.resolve(recipes, preset.acquisitionWeight(), preset.powerBandWeight(), costs,
                            registeredInputs, definitions.keySet());
                });
        return new MaterialCatalog(
                config.preset(),
                PackData.decode(ELEMENTS, table, MaterialData.Elements.CODEC),
                loadDirectory(manager, "properties", MaterialData.Property.CODEC, Map.of()),
                definitions,
                models,
                loadDirectory(manager, "global_overrides", MaterialData.MaterialAdjustment.CODEC, config.globalOverrides()),
                loadDirectory(manager, "overrides", MaterialData.Adjustment.CODEC, config.overrides()), acquisition,
                installedItems.map(items -> EquipmentBenchmarks.load(manager, items, definitions, registeredInputs)).orElseGet(Map::of));
    }

    private static <T> Map<ResourceLocation, Entry<T>> loadDirectory(
            ResourceManager manager, String directory, Codec<T> codec, Map<ResourceLocation, T> configured) {
        Map<ResourceLocation, Entry<T>> entries = new TreeMap<>();
        new PackData(manager).read("forgebound/" + directory, codec, configured, "config/" + MaterialServerConfig.FILE_NAME)
                .forEach((id, entry) -> entries.put(id, new Entry<>(entry.value(), id, entry.source())));
        return entries;
    }
}
