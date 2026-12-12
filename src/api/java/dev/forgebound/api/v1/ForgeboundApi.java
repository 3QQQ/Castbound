package dev.forgebound.api.v1;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Versioned public contract for Forgebound add-ons. The SDK artifact is compile-only.
 * Read live world data on its server thread, and register extensions during mod setup.
 */
public final class ForgeboundApi {
    private static final Version VERSION = new Version(1, 5, 0);
    private static volatile Runtime bridge;
    static final Map<ResourceLocation, Trait> TRAITS = new ConcurrentSkipListMap<>();
    static final Map<ResourceLocation, EquipmentListener> EQUIPMENT_LISTENERS = new ConcurrentSkipListMap<>();
    private static final Map<ResourceLocation, EquipmentInformation> EQUIPMENT_INFORMATION = new ConcurrentSkipListMap<>();
    private static final Map<String, Integer> WORKSHOP_NAMESPACES = new ConcurrentSkipListMap<>();
    static final Map<ResourceLocation, ResourceLocation> PART_SPRITES = new ConcurrentSkipListMap<>();
    static final Map<ResourceLocation, Alias> ALIASES = new ConcurrentSkipListMap<>();
    static final Map<ResourceLocation, Function<ItemStack, Optional<Progression>>> PROGRESSION = new ConcurrentSkipListMap<>();

    private ForgeboundApi() {}

    /** Returns the version of the API supplied by the installed Core. */
    public static Version version() { return VERSION; }

    /** Requires the same major and at least the specified minor version. */
    public static void requireCompatible(int major, int minor) {
        if (!VERSION.supports(major, minor)) {
            throw new IllegalStateException("Forgebound API " + major + "." + minor + " required; got " + VERSION);
        }
    }

    /** Returns a read view pinned to the current data pack revision. */
    public static Catalog catalog(ServerLevel level) { return runtime().catalog(Objects.requireNonNull(level)); }

    /** Reads installed equipment parts and wear from a stack. */
    public static Optional<Equipment> equipment(ItemStack stack) { return runtime().equipment(stack); }

    /** Reads modifier levels and slot budgets without changing the stack. */
    public static Optional<Modifiers> modifiers(ServerLevel level, ItemStack stack) { return runtime().modifiers(level, stack); }

    /** Lists active foundry recipes, including unshadowed workshop defaults. Generic recycling lists the configured maximum. */
    public static List<Process> metallurgy(ServerLevel level) { return runtime().metallurgy(level); }

    /** Active timed machine routes after stock, station and die checks. @since 1.5 */
    public static List<MachineProcess> machineProcesses(ServerLevel level) {
        return runtime().machineProcesses(Objects.requireNonNull(level));
    }

    /** Active part-building routes, after authored recipe precedence and stock availability are resolved. */
    public static List<PartProcessing> forming(ServerLevel level) { return runtime().forming(level); }

    /** Returns authored matches at this temperature, or the workshop fallback resolved using the stack's paid liquid. */
    public static List<Process> meltingFor(ServerLevel level, ItemStack input, int temperature) {
        return runtime().meltingFor(level, input, temperature);
    }

    /** Registers a namespaced trait. A data pack binds its ID to one or more materials. */
    public static void registerTrait(ResourceLocation id, Trait trait) { register(TRAITS, id, trait); }

    /** IDs registered by Core and installed Java extensions. */
    public static Set<ResourceLocation> traitIds() { return Set.copyOf(TRAITS.keySet()); }

    /** Registers shared equipment callbacks that do not require a particular material trait. */
    public static void registerEquipmentListener(ResourceLocation id, EquipmentListener listener) {
        register(EQUIPMENT_LISTENERS, id, listener);
    }

    /** Registers read-only descriptions for live stacks and item or equipment definitions. */
    public static void registerEquipmentInformation(ResourceLocation id, EquipmentInformation information) {
        register(EQUIPMENT_INFORMATION, id, information);
    }

    public static void registerEquipmentInformation(ResourceLocation id,
            Function<ItemStack, List<net.minecraft.network.chat.Component>> describe,
            Function<ResourceLocation, List<net.minecraft.network.chat.Component>> reference) {
        registerEquipmentInformation(id, new EquipmentInformation() {
            @Override public List<net.minecraft.network.chat.Component> describe(ItemStack stack) { return describe.apply(stack); }
            @Override public List<net.minecraft.network.chat.Component> reference(ResourceLocation definition) { return reference.apply(definition); }
        });
    }

    public static List<net.minecraft.network.chat.Component> equipmentInformation(ItemStack stack) {
        if (stack.isEmpty()) return List.of();
        return EQUIPMENT_INFORMATION.values().stream().flatMap(info -> info.describe(stack).stream()).toList();
    }

    public static List<net.minecraft.network.chat.Component> equipmentReference(ResourceLocation definition) {
        return EQUIPMENT_INFORMATION.values().stream().flatMap(info -> info.reference(definition).stream()).toList();
    }

    /** Makes a mod's own items and recipes discoverable in the workshop tab and guide. */
    public static void registerWorkshopContent(String namespace, int displayOrder) {
        ResourceLocation.fromNamespaceAndPath(namespace, "workshop");
        if (WORKSHOP_NAMESPACES.putIfAbsent(namespace, displayOrder) != null) {
            throw new IllegalArgumentException("Duplicate Forgebound workshop namespace: " + namespace);
        }
    }

    public static List<String> workshopNamespaces() {
        return WORKSHOP_NAMESPACES.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue()
                .thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).toList();
    }

    /** Calculates the equipped trait levels from the current rules and the saved parts. */
    public static Map<ResourceLocation, Integer> traitLevels(ServerLevel level, ItemStack stack) {
        return runtime().traitLevels(level, stack);
    }

    /**
     * Supplies an atlas sprite for a data-defined part item. IDs omit textures/ and .png.
     * Register on both sides during setup. The model selects it on client resource reload.
     */
    public static void registerPartSprite(ResourceLocation partId, ResourceLocation sprite) {
        register(PART_SPRITES, partId, sprite);
    }

    /** Returns the Java-registered raw part sprites, as an immutable view. */
    public static Map<ResourceLocation, ResourceLocation> partSprites() { return Map.copyOf(PART_SPRITES); }

    /** Registers a tag alias with an explicit DME material ID. */
    public static void registerMaterialAlias(ResourceLocation id, ResourceLocation itemTag, ResourceLocation material) {
        register(ALIASES, id, new Alias(itemTag, material));
    }

    /**
     * Returns all explicit aliases matching the item and current catalog. A unique match
     * identifies a material. Multiple different materials indicate an ambiguous input.
     */
    public static List<ResourceLocation> identify(ServerLevel level, ItemStack input) {
        return runtime().identify(level, input);
    }

    /** Registers an optional provider of equipment training data. */
    public static void registerProgression(ResourceLocation provider, Function<ItemStack, Optional<Progression>> reader) {
        register(PROGRESSION, provider, reader);
    }

    /** Reads installed providers. Returns an empty map when none recognize the stack. */
    public static Map<ResourceLocation, Progression> progression(ItemStack stack) {
        var result = new java.util.LinkedHashMap<ResourceLocation, Progression>();
        PROGRESSION.forEach((id, reader) -> reader.apply(stack).ifPresent(value -> result.put(id, value)));
        return Map.copyOf(result);
    }

    private static <T> void register(Map<ResourceLocation, T> registry, ResourceLocation id, T value) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(value);
        if (registry.putIfAbsent(id, value) != null) throw new IllegalArgumentException("Duplicate Forgebound API registration: " + id);
    }

    static synchronized void install(Runtime implementation) {
        if (bridge != null) throw new IllegalStateException("Forgebound API already initialized");
        bridge = Objects.requireNonNull(implementation);
    }

    private static Runtime runtime() {
        var implementation = bridge;
        if (implementation == null) throw new IllegalStateException("Forgebound Core has not initialized its API");
        return implementation;
    }

    interface Runtime {
        Catalog catalog(ServerLevel level);
        Optional<Equipment> equipment(ItemStack stack);
        Optional<Modifiers> modifiers(ServerLevel level, ItemStack stack);
        List<Process> metallurgy(ServerLevel level);
        default List<MachineProcess> machineProcesses(ServerLevel level) { return List.of(); }
        List<PartProcessing> forming(ServerLevel level);
        List<Process> meltingFor(ServerLevel level, ItemStack stack, int temperature);
        List<ResourceLocation> identify(ServerLevel level, ItemStack stack);
        Map<ResourceLocation, Integer> traitLevels(ServerLevel level, ItemStack stack);
    }

    record Alias(ResourceLocation tag, ResourceLocation material) {
        Alias { Objects.requireNonNull(tag); Objects.requireNonNull(material); }
    }

    /** SemVer version values for this public contract. */
    public record Version(int major, int minor, int patch) {
        public boolean supports(int requestedMajor, int requestedMinor) {
            return major == requestedMajor && requestedMinor >= 0 && minor >= requestedMinor;
        }
        @Override public String toString() { return major + "." + minor + "." + patch; }
    }

    /** Immutable access to elements, materials, properties, parts and assembly definitions. */
    public interface Catalog {
        UUID revision();
        ResourceLocation preset();
        List<Element> elements();
        Optional<Element> element(String symbol);
        Set<ResourceLocation> materialIds();
        Optional<Material> material(ResourceLocation id);
        Map<ResourceLocation, Property> properties();
        Map<ResourceLocation, Part> parts();
        Map<ResourceLocation, Assembly> assemblies();
        /** Trait IDs assigned to this material in the pinned revision. */
        List<ResourceLocation> traits(ResourceLocation materialId);
        /**
         * Returns this part's material contributions in a zero-based assembly slot, including
         * the insert of a compound bolt. Empty Optional means the part or slot is unavailable.
         * A compatible part with no contributions returns an immutable empty map.
         * This preview does not test player advancements, whole-set bonuses or installed upgrades.
         * Use {@link ForgeboundApi#traitLevels} for an assembled item.
         * @since 1.5
         */
        default Optional<Map<ResourceLocation,Integer>> partTraits(ResourceLocation assemblyId, int slot, ResourceLocation partId) {
            return Optional.empty();
        }
        /** Constructs one registered part item. The returned stack belongs to the caller. */
        Optional<ItemStack> partStack(ResourceLocation partId);
        /** Uses the active preset and server overrides; does not apply changes to an item. */
        Evaluation evaluate(ResourceLocation material, ResourceLocation partModel, Predicate<ResourceLocation> hasAdvancement);
    }

    public record Element(int atomicNumber, String symbol, String name, Optional<String> atomicWeight,
                          Optional<Integer> representativeMassNumber) {}
    public record Property(String unit, double minimum, double maximum, String group) {}
    public record Source(String evidence, String citation, String conditions, Optional<String> url, Optional<String> locator,
                         Optional<Double> temperatureK, Optional<Double> pressurePa, Optional<Double> standardUncertainty) {}
    public record Observation(double value, String unit, Source source, String dataOrigin) {}
    public record Material(ResourceLocation id, String category, String state, Optional<ResourceLocation> parent,
                           Map<String, Double> nominalMassFractions, Map<ResourceLocation, Observation> observations) {
        public Material {
            nominalMassFractions = Map.copyOf(nominalMassFractions);
            observations = Map.copyOf(observations);
        }
    }
    public record Part(ResourceLocation id, String role, ResourceLocation material, ResourceLocation model) {}
    public record Assembly(ResourceLocation id, String type, List<String> slotRoles, boolean needsToolForge,
                           List<ResourceLocation> assemblyHeads) {
        public Assembly { slotRoles = List.copyOf(slotRoles); assemblyHeads = List.copyOf(assemblyHeads); }
    }
    public record Contribution(ResourceLocation property, Optional<Observation> observation, double normalizedRatio,
                               double contribution) {}
    public record Stat(double result, double automatic, double multiplier, Optional<Double> fixed,
                       List<Contribution> contributions) {
        public Stat { contributions = List.copyOf(contributions); }
    }
    /** Restricted calculations can still expose stats for previews. Check restriction before enabling an action. */
    public record Evaluation(Map<String, Stat> stats, Optional<String> restriction, Optional<String> calculationError) {
        public Evaluation { stats = Map.copyOf(stats); }
    }

    public record Equipment(ResourceLocation definition, String type, List<Part> installedParts, int wear, int durability,
                            boolean broken) {
        public Equipment { installedParts = List.copyOf(installedParts); }
    }
    public record Modifiers(int freeSlots, Map<String, Integer> levels) {
        public Modifiers { levels = Map.copyOf(levels); }
    }
    public record Progression(int level, int experience, int practice, int awardedSlots, String focus) {}

    public enum ProcessKind { MELTING, CASTING, ALLOY }
    public record ItemSample(ResourceLocation item, int count, Optional<ResourceLocation> part) {}
    public record PartProcessing(ResourceLocation recipe, String pattern, List<ItemSample> inputs,
                                 ItemSample result, Optional<ItemSample> byproduct, boolean generated) {
        public PartProcessing { inputs = List.copyOf(inputs); }
    }
    public record Fluid(ResourceLocation id, int amountMb) {}
    /** Temperatures are in degrees Celsius. Cooling is optional and follows the timed stage. */
    public record HeatRange(int minimum, int maximum, Optional<Integer> coolTo) {}

    /**
     * An active furnace or press variant. Each stock or retained list contains interchangeable
     * alternatives, not a sum of ingredients. The retained list can be empty. The variant ID
     * identifies the matching display row even if one recipe has multiple die groups.
     * @since 1.5
     */
    public record MachineProcess(ResourceLocation recipe, ResourceLocation variant, List<ResourceLocation> stations,
                                 List<ItemSample> stock, List<ItemSample> retained, ItemSample output,
                                 int ticks, Optional<HeatRange> heat, boolean singleBatchTransfer) {
        public MachineProcess {
            stations = List.copyOf(stations);
            stock = List.copyOf(stock);
            retained = List.copyOf(retained);
        }
    }
    /**
     * Item inputs are alternative stacks for a single native ingredient or mold.
     * A casting recipe without a mold has an empty item input list.
     */
    public record Process(ResourceLocation recipe, ProcessKind kind, List<ItemSample> itemInputs, List<Fluid> fluidInputs,
                          Optional<ItemSample> itemOutput, Optional<Fluid> fluidOutput, int minimumTemperature,
                          int coolingTicks, boolean basin, boolean consumesMold) {
        public Process { itemInputs = List.copyOf(itemInputs); fluidInputs = List.copyOf(fluidInputs); }
    }

    /** Callback for actual server-side mining drops and direct melee damage. */
    public interface Trait {
        default void afterMining(Mining context) {}
        default void afterMelee(Melee context) {}
        default void afterMining(Mining context, int level) { afterMining(context); }
        default void afterMelee(Melee context, int level) { afterMelee(context); }
        default void afterShot(Shot context, int level) {}
        default void afterProjectileHit(ProjectileHit context, int level) {}
        default void afterArmorDamage(ArmorDamage context, int level) {}
        default void afterShieldBlock(ShieldBlock context, int level) {}
        default void afterRepair(Repair context, int level) {}
    }

    public interface EquipmentListener {
        default void afterMining(Mining context) {}
        default void afterMelee(Melee context) {}
        default void afterShot(Shot context) {}
        default void afterProjectileHit(ProjectileHit context) {}
        default void afterArmorDamage(ArmorDamage context) {}
        default void afterShieldBlock(ShieldBlock context) {}
        default void afterRepair(Repair context) {}

        /**
         * Called by a timed repair that names this listener's ID. Consume the whole
         * payment and return true, or leave the payer and equipment unchanged and
         * return false. Core applies the restored wear after a successful payment.
         */
        default boolean tryPayForRepair(RepairPayment context) { return false; }

        /** Formats a repair amount in the provider's display units. This has no payment side effects. */
        default Optional<Component> repairAmountText(ResourceLocation resource,int amount) { return Optional.empty(); }
    }

    public interface EquipmentInformation {
        default List<net.minecraft.network.chat.Component> describe(ItemStack stack) { return List.of(); }
        default List<net.minecraft.network.chat.Component> reference(ResourceLocation definition) { return List.of(); }
    }
    public record Mining(ServerPlayer player, ItemStack tool, BlockPos position, BlockState block) {}
    public record Melee(ServerPlayer player, ItemStack tool, LivingEntity target, float damage) {}
    public record Shot(ServerPlayer player, ItemStack launcher, net.minecraft.world.entity.projectile.AbstractArrow projectile) {}
    public record ProjectileHit(ServerPlayer player, ItemStack ammunition, LivingEntity target, float damage) {}
    public record ArmorDamage(ServerPlayer player, ItemStack armor, float damage) {}
    public record ShieldBlock(ServerPlayer player, ItemStack shield, float blockedDamage,
                              Optional<net.minecraft.world.damagesource.DamageSource> source) {
        public ShieldBlock(ServerPlayer player, ItemStack shield, float blockedDamage) {
            this(player, shield, blockedDamage, Optional.empty());
        }
    }
    public record Repair(ServerPlayer player, ItemStack result, int restoredWear) {}
    public record RepairPayment(ServerPlayer player, ItemStack gear, int restoredWear, Map<ResourceLocation, Integer> cost) {
        public RepairPayment {
            cost = Map.copyOf(cost);
        }
    }
}
