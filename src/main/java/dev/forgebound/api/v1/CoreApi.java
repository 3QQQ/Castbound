package dev.forgebound.api.v1;

import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.ForgeboundApi.Process;
import dev.forgebound.compat.recipes.BrowserProcess;
import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.EffectiveRecipeCatalog;
import dev.forgebound.equipment.EquipmentActions;
import dev.forgebound.equipment.PartInformation;
import dev.forgebound.equipment.ProjectileTraitSnapshot;
import dev.forgebound.equipment.StockTraits;
import dev.forgebound.equipment.ToolDefinition;
import dev.forgebound.equipment.ToolPartDefinition;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialData;
import dev.forgebound.material.MaterialInput;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.metallurgy.AlloyRecipe;
import dev.forgebound.metallurgy.CastingRecipe;
import dev.forgebound.metallurgy.MeltingRecipe;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static dev.forgebound.api.v1.ForgeboundApi.*;

/** Runtime implementation, omitted from the compile-only SDK. */
public final class CoreApi implements ForgeboundApi.Runtime {
    private static final ThreadLocal<Boolean> DISPATCHING = new ThreadLocal<>();
    private static final Set<ResourceLocation> LOGGED_TRAITS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final ResourceLocation REINFORCED = ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "reinforced");

    private final Map<net.minecraft.server.MinecraftServer,Snapshot> snapshots = new WeakHashMap<>();

    private CoreApi() {}

    public static void initialize() {
        ForgeboundApi.install(new CoreApi());
        StockTraits.register();
        for (String id : List.of("reinforced", "lightweight", "dense", "conductive", "ductile", "soft")) {
            ForgeboundApi.registerTrait(ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, id), new Trait() {});
        }
        // Older projectiles carry the native callback ID. New shots carry the data-defined hit rule.
        ForgeboundApi.registerTrait(ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "fire"),
                EquipmentActions.impactTrait((target, level) -> {
                    if (!target.fireImmune()) target.setRemainingFireTicks(Math.max(target.getRemainingFireTicks(), 20 * level));
                }));
        NeoForge.EVENT_BUS.addListener(CoreApi::mined);
        NeoForge.EVENT_BUS.addListener(CoreApi::melee);
        NeoForge.EVENT_BUS.addListener(CoreApi::shot);
    }

    @Override
    public synchronized Catalog catalog(ServerLevel level) {
        var server = level.getServer();
        var resources = server.getResourceManager();
        var revision = MaterialReload.revision(resources);
        var cached = snapshots.get(server);
        if (cached != null && cached.revision().equals(revision)) return cached;
        var definitions = new java.util.HashMap<>(EquipmentContent.nativeParts());
        definitions.putAll(MaterialReload.toolParts(resources));
        var snapshot = new Snapshot(MaterialReload.get(resources),revision,definitions,MaterialReload.tools(resources),
                MaterialReload.materialTraits(resources),MaterialReload.traitRules(resources));
        snapshots.put(server,snapshot);
        return snapshot;
    }

    @Override
    public Optional<Equipment> equipment(ItemStack stack) {
        return EquipmentContent.apiEquipment(stack);
    }

    @Override
    public Optional<Modifiers> modifiers(ServerLevel level, ItemStack stack) {
        return EquipmentContent.apiModifiers(level, stack);
    }

    @Override
    public List<Process> metallurgy(ServerLevel level) {
        return EffectiveRecipeCatalog.current(level).workshopRecipes(level).stream()
                .flatMap(entry -> process(entry).stream())
                .sorted(java.util.Comparator.comparing(Process::recipe)).toList();
    }

    @Override
    public List<MachineProcess> machineProcesses(ServerLevel level) {
        var catalog = EffectiveRecipeCatalog.current(level);
        var result = new java.util.ArrayList<MachineProcess>();
        for (var entry : catalog.recipes()) {
            var holder = entry.holder();
            if (!(holder.value() instanceof BrowserProcess process) || process.processTicks() <= 0) continue;
            for (var row : catalog.machineRows(level,holder.id(),process)) {
                if (row.outputs().size()!=1 || row.outputs().getFirst().items().size()!=1) continue;
                var places = row.station() == BrowserRecipe.Station.SHARED_HEATING
                        ? List.of(BrowserRecipe.Station.HIGH_OVEN,BrowserRecipe.Station.REFINING_FURNACE) : List.of(row.station());
                var stations = places.stream().map(s -> BuiltInRegistries.ITEM.getKey(s.stack().getItem())).toList();
                var inputs = row.inputs().stream().filter(i -> !i.catalyst()).flatMap(i -> i.items().stream())
                        .map(CoreApi::sample).toList();
                var retained = row.inputs().stream().filter(BrowserRecipe.Ingredient::catalyst).flatMap(i -> i.items().stream())
                        .map(CoreApi::sample).toList();
                result.add(new MachineProcess(holder.id(),row.id(),stations,inputs,retained,
                        sample(row.outputs().getFirst().items().getFirst()),process.processTicks(),process.processHeat(),row.singleBatchTransfer()));
            }
        }
        result.sort(java.util.Comparator.comparing(MachineProcess::variant));
        return List.copyOf(result);
    }

    @Override
    public List<PartProcessing> forming(ServerLevel level) {
        return EffectiveRecipeCatalog.current(level).forming().stream().map(route -> new PartProcessing(
                route.id(), route.pattern(), route.inputs().stream().map(input -> sample(input.copyWithCount(route.count()))).toList(),
                sample(route.result()), route.byproduct().isEmpty() ? Optional.empty() : Optional.of(sample(route.byproduct())),
                route.generated())).toList();
    }

    @Override
    public List<Process> meltingFor(ServerLevel level, ItemStack input, int temperature) {
        return MetallurgyContent.activeMelting(level, input).stream()
                .filter(holder -> holder.value().temperature() <= temperature)
                .map(holder -> new EffectiveRecipeCatalog.Entry(holder, false, Arrays.asList(holder.value().ingredient().getItems()), null))
                .flatMap(entry -> process(entry).stream()).sorted(java.util.Comparator.comparing(Process::recipe)).toList();
    }

    private static Optional<Process> process(EffectiveRecipeCatalog.Entry entry) {
        var holder = entry.holder();
        var id = holder.id();
        return switch (holder.value()) {
            case MeltingRecipe recipe -> Optional.of(new Process(id, ProcessKind.MELTING, entry.inputs().stream().map(CoreApi::sample).toList(), List.of(),
                    Optional.empty(), Optional.of(fluid(recipe.fluid())), recipe.temperature(), 0, false, false));
            case CastingRecipe recipe -> Optional.ofNullable(entry.casting()).map(preview -> new Process(id, ProcessKind.CASTING,
                    preview.molds().stream().map(CoreApi::sample).toList(), List.of(fluid(preview.liquid(recipe))),
                    Optional.of(sample(preview.output())), Optional.empty(), 0, recipe.coolingTicks(), recipe.basin(), recipe.consumeMold()));
            case AlloyRecipe recipe -> Optional.of(new Process(id, ProcessKind.ALLOY, List.of(),
                    recipe.inputs().stream().map(CoreApi::fluid).toList(), Optional.empty(),
                    Optional.of(fluid(recipe.result())), 0, 0, false, false));
            default -> Optional.empty();
        };
    }

    private static ItemSample sample(ItemStack stack) {
        return new ItemSample(BuiltInRegistries.ITEM.getKey(stack.getItem()), stack.getCount(),
                Optional.ofNullable(EquipmentContent.partId(stack)));
    }

    private static Fluid fluid(FluidStack stack) {
        return new Fluid(BuiltInRegistries.FLUID.getKey(stack.getFluid()), stack.getAmount());
    }

    @Override
    public List<ResourceLocation> identify(ServerLevel level, ItemStack input) {
        if (input.isEmpty()) return List.of();
        var resources = level.getServer().getResourceManager();
        var matches = MaterialReload.inputMatches(resources, input);
        return identifyInput(matches, BuiltInRegistries.ITEM.getKey(input.getItem()), MaterialReload.get(resources).materialIds(),
                tag -> input.is(TagKey.create(Registries.ITEM, tag)));
    }

    public static java.util.Set<ResourceLocation> materialAliasTags() {
        return ALIASES.values().stream().map(Alias::tag).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    public static List<ResourceLocation> identifyInput(List<MaterialInput> matches, ResourceLocation item,
                                                       java.util.Set<ResourceLocation> materialIds, java.util.function.Predicate<ResourceLocation> inTag) {
        if (matches.stream().noneMatch(MaterialInput::custom)) {
            var explicit = ALIASES.values().stream().filter(alias -> materialIds.contains(alias.material())
                    && inTag.test(alias.tag()))
                    .map(Alias::material).distinct().sorted().toList();
            if (!explicit.isEmpty()) return explicit;
        }
        return MaterialReload.selectedInputs(matches, item).stream()
                .map(MaterialInput::material).distinct().sorted().toList();
    }

    private static Element element(MaterialData.Element entry) {
        return new Element(entry.atomicNumber(), entry.symbol(), entry.name(), entry.standardAtomicWeight(),
                entry.representativeIsotopeMassNumber());
    }

    private static Observation observation(MaterialCatalog.Observed observed) {
        var measurement = observed.measurement();
        var provenance = measurement.provenance();
        var source = new Source(provenance.map(value -> value.evidence().getSerializedName()).orElse("legacy"),
                measurement.source(), measurement.conditions(), provenance.flatMap(MaterialData.Provenance::sourceUrl),
                provenance.flatMap(MaterialData.Provenance::locator), provenance.flatMap(MaterialData.Provenance::temperatureK),
                provenance.flatMap(MaterialData.Provenance::pressurePa), provenance.flatMap(MaterialData.Provenance::standardUncertainty));
        return new Observation(measurement.value(), measurement.unit(), source, observed.origin());
    }

    private static final class Snapshot implements Catalog {
        private final MaterialCatalog materials;
        private final UUID revision;
        private final Map<ResourceLocation,ToolPartDefinition> partDefinitions;
        private final Map<ResourceLocation,ToolDefinition> tools;
        private final Map<ResourceLocation,List<ResourceLocation>> bindings;
        private final MaterialTraits traitRules;
        private Map<ResourceLocation,Part> partViews;
        private Map<ResourceLocation,Assembly> assemblyViews;

        Snapshot(MaterialCatalog materials, UUID revision, Map<ResourceLocation, ToolPartDefinition> partDefinitions,
                 Map<ResourceLocation, ToolDefinition> tools, Map<ResourceLocation, List<ResourceLocation>> bindings,
                 MaterialTraits traitRules) {
            this.materials = materials;
            this.revision = revision;
            this.partDefinitions = Map.copyOf(partDefinitions);
            this.tools = Map.copyOf(tools);
            this.bindings = Map.copyOf(bindings);
            this.traitRules = traitRules;
        }

        @Override public UUID revision() { return revision; }
        @Override public ResourceLocation preset() { return materials.preset(); }
        @Override public List<Element> elements() { return materials.elements().stream().map(CoreApi::element).toList(); }
        @Override public Optional<Element> element(String symbol) { return materials.element(symbol).map(CoreApi::element); }
        @Override public Set<ResourceLocation> materialIds() { return Set.copyOf(materials.materialIds()); }
        @Override public List<ResourceLocation> traits(ResourceLocation material) { return bindings.getOrDefault(material, List.of()); }

        @Override
        public Optional<Map<ResourceLocation,Integer>> partTraits(ResourceLocation assembly, int slot, ResourceLocation part) {
            return PartInformation.fittedTraits(materials,traitRules,tools.get(assembly),slot,part,partDefinitions.get(part));
        }

        @Override
        public Optional<Material> material(ResourceLocation id) {
            if (!materials.materialIds().contains(id)) return Optional.empty();
            var original = materials.materialDefinition(id).data();
            var observations = new TreeMap<ResourceLocation, Observation>();
            materials.observations(id).forEach((property, value) -> observations.put(property, observation(value)));
            return Optional.of(new Material(id, original.category(), original.state(), original.parent(),
                    original.nominalMassFractions(), observations));
        }

        @Override
        public Map<ResourceLocation, Property> properties() {
            var result = new TreeMap<ResourceLocation, Property>();
            for (var id : materials.propertyIds()) {
                var info = materials.propertyDefinition(id);
                result.put(id, new Property(info.unit(), info.min(), info.max(), info.group().getSerializedName()));
            }
            return Map.copyOf(result);
        }

        @Override
        public synchronized Map<ResourceLocation, Part> parts() {
            if (partViews != null) return partViews;
            var result = new TreeMap<ResourceLocation, Part>();
            partDefinitions.forEach((id, def) ->
                    result.put(id, new Part(id, def.role().getSerializedName(), def.material(), def.model())));
            partViews = java.util.Collections.unmodifiableMap(result);
            return partViews;
        }

        @Override
        public synchronized Map<ResourceLocation, Assembly> assemblies() {
            if (assemblyViews != null) return assemblyViews;
            var result = new TreeMap<ResourceLocation, Assembly>();
            tools.forEach((id, def) -> {
                var kind = def.kind();
                var roles = kind.roles().stream().map(ToolPartDefinition.Role::getSerializedName).toList();
                result.put(id, new Assembly(id, kind.typeId().toString(), roles, kind.requiresForge(), def.assemblyHeads()));
            });
            assemblyViews = java.util.Collections.unmodifiableMap(result);
            return assemblyViews;
        }

        @Override
        public Optional<ItemStack> partStack(ResourceLocation id) {
            var definition = partDefinitions.get(id);
            return definition == null ? Optional.empty() : Optional.of(EquipmentContent.apiPartStack(id, definition));
        }

        @Override
        public Evaluation evaluate(ResourceLocation material, ResourceLocation model, Predicate<ResourceLocation> hasAdvancement) {
            Optional<String> restriction = Optional.empty();
            try {
                restriction = materials.blocker(material, model, hasAdvancement)
                        .map(blocker -> blocker.restriction().name() + ": " + blocker.detail());
                var stats = new TreeMap<String, Stat>();
                materials.calculate(material, model).forEach((name, calculated) -> {
                    var contributions = calculated.terms().stream().map(term -> new Contribution(term.property(),
                            term.observed().map(CoreApi::observation), term.ratio(), term.contribution())).toList();
                    stats.put(name, new Stat(calculated.result(), calculated.automatic(), calculated.multiplier(),
                            calculated.fixed(), contributions));
                });
                return new Evaluation(stats, restriction, Optional.empty());
            } catch (IllegalArgumentException exception) {
                return new Evaluation(Map.of(), restriction, Optional.of(exception.getMessage()));
            }
        }
    }

    private static void mined(BlockDropsEvent event) {
        if (event.getBreaker() instanceof ServerPlayer player && !player.hasInfiniteMaterials()) {
            var tool = event.getTool();
            if (!EquipmentActions.meleeTool(tool)) return;
            var context = new Mining(player, tool, event.getPos().immutable(), event.getState());
            dispatch(event.getLevel(), tool, (trait, level) -> trait.afterMining(context, level), listener -> listener.afterMining(context));
        }
    }

    private static void melee(LivingDamageEvent.Post event) {
        float damage = event.getNewDamage();
        if (damage <= 0) return;
        var source = event.getSource();
        var attack = EquipmentActions.playerAttack(source);
        if (attack != null && attack.attacker() instanceof ServerPlayer player && !player.hasInfiniteMaterials()) {
            if (attack.ranged()) {
                projectileHit(player,attack,event.getEntity(),damage);
            } else if (!attack.gear().isEmpty()) {
                var context = new Melee(player, attack.gear(), event.getEntity(), damage);
                dispatch(player.serverLevel(), attack.gear(), (trait, level) -> trait.afterMelee(context, level), listener -> listener.afterMelee(context));
            }
        }
        if (!source.is(DamageTypeTags.BYPASSES_ARMOR) && event.getEntity() instanceof ServerPlayer player && !player.hasInfiniteMaterials()) {
            EquipmentActions.armor(player).forEach(armor -> {
                var context = new ArmorDamage(player, armor, damage);
                dispatch(player.serverLevel(), armor, (trait, level) -> trait.afterArmorDamage(context, level), listener -> listener.afterArmorDamage(context));
            });
        }
    }

    private static void projectileHit(ServerPlayer player,EquipmentActions.Attack attack,LivingEntity target,float damage) {
        var level = player.serverLevel();
        var projected = ProjectileTraitSnapshot.read(level,attack.projectile());
        var gear = attack.gear();
        if (projected.isEmpty()) {
            if (!gear.isEmpty()) {
                var context = new ProjectileHit(player,gear,target,damage);
                dispatch(level,gear,(trait,rank) -> trait.afterProjectileHit(context,rank),listener -> listener.afterProjectileHit(context));
            }
            return;
        }
        var snapshot = projected.orElseThrow();
        if (snapshot.levels().isEmpty() && gear.isEmpty()) return;
        var ammo = gear;
        if (ammo.isEmpty()) ammo = attack.projectile() instanceof ItemSupplier carrier ? carrier.getItem() : snapshot.ammunition();
        var context = new ProjectileHit(player,ammo,target,damage);
        dispatch(snapshot.levels(),(trait,rank) -> StockTraits.projectileImpact(trait,context,rank,snapshot.hitDurations()),
                gear.isEmpty() ? null : listener -> listener.afterProjectileHit(context));
    }

    private static void shot(dev.forgebound.equipment.GearShotEvent event) {
        if (!(event.player() instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return;
        var context = new Shot(player, event.gear(), event.projectile());
        dispatch(player.serverLevel(), event.gear(), (trait, level) -> trait.afterShot(context, level), listener -> listener.afterShot(context));
    }

    public static void shieldBlocked(ServerPlayer player, ItemStack shield, float blocked) {
        shieldBlocked(player, shield, blocked, null);
    }

    public static void shieldBlocked(ServerPlayer player, ItemStack shield, float blocked,
                                     net.minecraft.world.damagesource.DamageSource source) {
        if (player.hasInfiniteMaterials() || blocked <= 0) return;
        var context = new ShieldBlock(player, shield, blocked, Optional.ofNullable(source));
        dispatch(player.serverLevel(), shield, (trait, level) -> trait.afterShieldBlock(context, level), listener -> listener.afterShieldBlock(context));
    }

    public static void repaired(ServerPlayer player, ItemStack result, int restored) {
        if (restored <= 0) return;
        var context = new Repair(player, result.copy(), restored);
        dispatch(player.serverLevel(), result, (trait, level) -> trait.afterRepair(context, level), listener -> listener.afterRepair(context));
    }

    public static boolean tryPayForRepair(ResourceLocation id, ServerPlayer player, ItemStack gear,
                                          int restored, Map<ResourceLocation, Integer> cost) {
        var listener = EQUIPMENT_LISTENERS.get(id);
        if (listener == null || DISPATCHING.get() != null) return false;
        DISPATCHING.set(true);
        try {
            return listener.tryPayForRepair(new RepairPayment(player, gear, restored, cost));
        } catch (RuntimeException exception) {
            if (LOGGED_TRAITS.add(id)) Forgebound.LOGGER.error("Forgebound repair payment failed: {}", id, exception);
            return false;
        } finally {
            DISPATCHING.remove();
        }
    }

    public static Optional<net.minecraft.network.chat.Component> repairAmountText(ResourceLocation provider,ResourceLocation resource,int amount) {
        var listener = EQUIPMENT_LISTENERS.get(provider);
        return listener == null ? Optional.empty() : listener.repairAmountText(resource,amount);
    }

    @Override
    public Map<ResourceLocation, Integer> traitLevels(ServerLevel level, ItemStack stack) {
        return EquipmentActions.equipmentTraits(level, stack, false);
    }

    public static int reinforcedWear(ServerLevel level, ItemStack stack, int wear, net.minecraft.util.RandomSource random) {
        if (wear <= 0) return 0;
        int resistance = reinforcement(stack, EquipmentActions.nativeTraits(level, stack));
        if (resistance == 0) return wear;
        if (resistance >= 10) return 0;
        int remaining = wear;
        for (int i = 0; i < wear; i++) if (random.nextInt(10) < resistance) remaining--;
        return remaining;
    }

    public static int reinforcement(ItemStack stack, Map<ResourceLocation, Integer> nativeTraits) {
        if (nativeTraits.containsKey(StockTraits.TRANSCENDENT)) return 10;
        return (int)Math.clamp((long) nativeTraits.getOrDefault(REINFORCED, 0)
                + EquipmentContent.classicReinforcement(stack), 0, 10);
    }

    private static void dispatch(ServerLevel level, ItemStack stack, BiConsumer<Trait, Integer> action,
                                 Consumer<EquipmentListener> notifyListener) {
        if (DISPATCHING.get() != null || !EquipmentContent.isWorkingGear(stack)) return;
        var traits = TRAITS.isEmpty() ? Map.<ResourceLocation, Integer>of() : EquipmentActions.nativeTraits(level, stack);
        dispatch(traits,action,notifyListener);
    }

    private static void dispatch(Map<ResourceLocation,Integer> traits,BiConsumer<Trait,Integer> action,
                                 @org.jetbrains.annotations.Nullable Consumer<EquipmentListener> notifyListener) {
        if (DISPATCHING.get() != null || traits.isEmpty() && (notifyListener == null || EQUIPMENT_LISTENERS.isEmpty())) return;
        DISPATCHING.set(true);
        try {
            for (var entry : traits.entrySet()) {
                var id = entry.getKey();
                try {
                    var trait = TRAITS.get(id);
                    if (trait != null) action.accept(trait, entry.getValue());
                } catch (RuntimeException exception) {
                    if (LOGGED_TRAITS.add(id)) Forgebound.LOGGER.error("Forgebound trait callback failed: {}", id, exception);
                }
            }
            if (notifyListener != null) EQUIPMENT_LISTENERS.forEach((id, listener) -> {
                try {
                    notifyListener.accept(listener);
                } catch (RuntimeException exception) {
                    if (LOGGED_TRAITS.add(id)) Forgebound.LOGGER.error("Forgebound equipment listener failed: {}", id, exception);
                }
            });
        } finally {
            DISPATCHING.remove();
        }
    }
}
