package dev.forgebound.material;

import dev.forgebound.equipment.TraitUpgradeDefinition;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi.Part;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Resolves live rules against the physical parts stored in a finished item. */
public final class MaterialTraits {
    private static final int MAX_LEVEL = 64;
    private static final Set<String> ROLES = Set.of("head", "handle", "binding", "tough_handle", "plate",
            "tough_binding", "limb", "grip", "string", "fletching", "bolt_core");

    /** A compiled data table can describe the effects it supplies for an active trait. */
    @FunctionalInterface
    public interface TraitDetails {
        Optional<Component> describe(ResourceLocation trait, int rank);
    }

    public enum Merge implements StringRepresentable {
        MAX, SUM;
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    record Binding(ResourceLocation trait, int level, List<String> roles, List<Integer> slots, Optional<Merge> merge,
                   List<ResourceLocation> models, List<String> patterns, List<ResourceLocation> presets, List<ResourceLocation> excludedPresets) {
        static final Codec<Binding> CODEC = RecordCodecBuilder.create(builder -> builder.group(
                ResourceLocation.CODEC.fieldOf("trait").forGetter(Binding::trait),
                Codec.intRange(1, MAX_LEVEL).optionalFieldOf("level", 1).forGetter(Binding::level),
                Codec.STRING.listOf(0, 16).optionalFieldOf("roles", List.of()).forGetter(Binding::roles),
                Codec.intRange(0, 3).listOf(0, 4).optionalFieldOf("slots", List.of()).forGetter(Binding::slots),
                StringRepresentable.fromEnum(Merge::values).optionalFieldOf("merge").forGetter(Binding::merge),
                ResourceLocation.CODEC.listOf(0, 32).optionalFieldOf("models", List.of()).forGetter(Binding::models),
                Codec.STRING.listOf(0, 32).optionalFieldOf("patterns", List.of()).forGetter(Binding::patterns),
                ResourceLocation.CODEC.listOf(1, 64).optionalFieldOf("presets", List.of()).forGetter(Binding::presets),
                ResourceLocation.CODEC.listOf().optionalFieldOf("excluded_presets", List.of()).forGetter(Binding::excludedPresets)
        ).apply(builder, Binding::new));

        Binding(ResourceLocation trait, int level, List<String> roles, List<Integer> slots, Optional<Merge> merge) {
            this(trait,level,roles,slots,merge,List.of(),List.of(),List.of(),List.of());
        }

        static Binding legacy(ResourceLocation trait) { return new Binding(trait, 1, List.of(), List.of(), Optional.empty()); }

        boolean applies(Part part, int slot) {
            return appliesToModel(part.model()) && (roles.isEmpty() || roles.contains(part.role())) && (slots.isEmpty() || slots.contains(slot))
                    && (patterns.isEmpty() || patterns.contains(dev.forgebound.equipment.WorkshopDefaults.patternOf(part.id())));
        }

        boolean appliesToModel(ResourceLocation model) { return model == null || models.isEmpty() || models.contains(model); }

        boolean enabledFor(ResourceLocation preset) { return permitsPreset(preset, presets, excludedPresets); }
    }

    private static boolean permitsPreset(ResourceLocation preset, List<ResourceLocation> presets, List<ResourceLocation> excluded) {
        return (presets.isEmpty() || presets.contains(preset)) && !excluded.contains(preset);
    }

    record MaterialBinding(ResourceLocation material, List<ResourceLocation> traits, List<Binding> bindings, boolean custom) {
        MaterialBinding(ResourceLocation material,List<ResourceLocation> traits,List<Binding> bindings) { this(material,traits,bindings,false); }
        static final Codec<MaterialBinding> CODEC = RecordCodecBuilder.create(builder -> builder.group(
                ResourceLocation.CODEC.fieldOf("material").forGetter(MaterialBinding::material),
                ResourceLocation.CODEC.listOf(0, 64).optionalFieldOf("traits", List.of()).forGetter(MaterialBinding::traits),
                Binding.CODEC.listOf(0, 64).optionalFieldOf("bindings", List.of()).forGetter(MaterialBinding::bindings),
                Codec.BOOL.optionalFieldOf("custom",false).forGetter(MaterialBinding::custom)
        ).apply(builder, MaterialBinding::new));
    }

    record Group(List<ResourceLocation> materials, List<Binding> bindings, List<ResourceLocation> excludedPresets,
                 List<ResourceLocation> presets, boolean requiresMaterialInput) {
        Group presentIn(Set<ResourceLocation> active) {
            if (!requiresMaterialInput) return this;
            return new Group(materials.stream().filter(active::contains).toList(), bindings, excludedPresets, presets, true);
        }

        boolean enabledFor(ResourceLocation preset) {
            return permitsPreset(preset, presets, excludedPresets);
        }
        static final Codec<Group> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.listOf(1,2048).fieldOf("materials").forGetter(Group::materials),
                Binding.CODEC.listOf(1,64).fieldOf("bindings").forGetter(Group::bindings),
                ResourceLocation.CODEC.listOf().optionalFieldOf("excluded_presets",List.of()).forGetter(Group::excludedPresets),
                ResourceLocation.CODEC.listOf(1,64).optionalFieldOf("presets",List.of()).forGetter(Group::presets),
                Codec.BOOL.optionalFieldOf("requires_material_input",true).forGetter(Group::requiresMaterialInput)
        ).apply(fields,Group::new));
    }

    record EquipmentBinding(Map<ResourceLocation,Integer> traits) {
        static final Codec<EquipmentBinding> CODEC = Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(1,MAX_LEVEL))
                .validate(values -> values.size() <= MAX_LEVEL ? DataResult.success(values)
                        : DataResult.error(() -> "Equipment can bind up to 64 innate traits"))
                .fieldOf("traits").xmap(values -> new EquipmentBinding(Map.copyOf(values)),EquipmentBinding::traits).codec();
    }

    public enum AssemblyStatMode implements StringRepresentable {
        NORMAL, MATCHING_MATERIAL, DUPLICATE_MATERIAL, FITTED_BOLT_CORE, FULL_SET, PRIMARY_MATERIAL;
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    record PrimaryMaterial(int matchingCap,int baseCount,int fullSetBonus,int twoPartFullSetBonus) {
        private static final PrimaryMaterial DEFAULT = new PrimaryMaterial(MAX_LEVEL,0,0,0);
        private static final Codec<PrimaryMaterial> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(1,MAX_LEVEL).optionalFieldOf("matching_cap",MAX_LEVEL).forGetter(PrimaryMaterial::matchingCap),
                Codec.intRange(0,MAX_LEVEL).optionalFieldOf("base_count",0).forGetter(PrimaryMaterial::baseCount),
                Codec.intRange(0,MAX_LEVEL).optionalFieldOf("full_set_bonus",0).forGetter(PrimaryMaterial::fullSetBonus),
                Codec.intRange(0,MAX_LEVEL).optionalFieldOf("two_part_full_set_bonus",0).forGetter(PrimaryMaterial::twoPartFullSetBonus)
        ).apply(fields,PrimaryMaterial::new));
    }

    record StatRule(TraitBonuses stats, int levelCap, List<ResourceLocation> excludedPresets, double durabilityFactor,
                    AssemblyStatMode assemblyMode, PrimaryMaterial primaryMaterial) {
        StatRule(TraitBonuses stats,int levelCap,List<ResourceLocation> excludedPresets) {
            this(stats,levelCap,excludedPresets,1,AssemblyStatMode.NORMAL);
        }
        StatRule(TraitBonuses stats,int levelCap,List<ResourceLocation> excludedPresets,double durabilityFactor,AssemblyStatMode assemblyMode) {
            this(stats,levelCap,excludedPresets,durabilityFactor,assemblyMode,PrimaryMaterial.DEFAULT);
        }
        static final Codec<StatRule> CODEC = RecordCodecBuilder.<StatRule>create(fields -> fields.group(
                TraitBonuses.CODEC.fieldOf("stats").forGetter(StatRule::stats),
                Codec.intRange(1,MAX_LEVEL).optionalFieldOf("level_cap",1).forGetter(StatRule::levelCap),
                ResourceLocation.CODEC.listOf().optionalFieldOf("excluded_presets",List.of()).forGetter(StatRule::excludedPresets),
                Codec.doubleRange(0.05, 9).optionalFieldOf("durability_factor_per_level", 1d).forGetter(StatRule::durabilityFactor),
                StringRepresentable.fromEnum(AssemblyStatMode::values).optionalFieldOf("assembly_mode",AssemblyStatMode.NORMAL)
                        .forGetter(StatRule::assemblyMode),
                PrimaryMaterial.CODEC.optionalFieldOf("primary_material",PrimaryMaterial.DEFAULT).forGetter(StatRule::primaryMaterial)
        ).apply(fields,StatRule::new)).validate(rule -> rule.primaryMaterial.equals(PrimaryMaterial.DEFAULT)
                || rule.assemblyMode == AssemblyStatMode.PRIMARY_MATERIAL ? DataResult.success(rule)
                : DataResult.error(() -> "Primary material settings require primary material assembly mode"));
    }

    record EvidenceRule(Binding binding, ResourceLocation property, Optional<Double> minimum, Optional<Double> maximum,
                        List<String> categories, boolean ability) {
        static final Codec<EvidenceRule> CODEC = RecordCodecBuilder.create(builder -> builder.group(
                Binding.CODEC.fieldOf("binding").forGetter(EvidenceRule::binding),
                ResourceLocation.CODEC.fieldOf("property").forGetter(EvidenceRule::property),
                Codec.DOUBLE.optionalFieldOf("minimum").forGetter(EvidenceRule::minimum),
                Codec.DOUBLE.optionalFieldOf("maximum").forGetter(EvidenceRule::maximum),
                Codec.STRING.listOf(0, 16).optionalFieldOf("categories", List.of()).forGetter(EvidenceRule::categories),
                Codec.BOOL.optionalFieldOf("ability", false).forGetter(EvidenceRule::ability)
        ).apply(builder, EvidenceRule::new));

        boolean matches(MaterialCatalog.Observed observed) {
            if (observed == null) return false;
            var observation = observed.measurement();
            return observation.provenance().filter(p -> ability ? p.evidence() == MaterialData.Evidence.GAME
                            : p.evidence() != MaterialData.Evidence.GAME && p.sourceUrl().isPresent()).isPresent()
                    && observation.value() >= minimum.orElse(Double.NEGATIVE_INFINITY)
                    && observation.value() <= maximum.orElse(Double.POSITIVE_INFINITY);
        }
    }

    private final MaterialCatalog catalog;
    private final Map<ResourceLocation, List<Binding>> fixed;
    private final Map<ResourceLocation, List<ResourceLocation>> materialIds;
    private final Map<ResourceLocation, Merge> merges;
    private final List<EvidenceRule> rules;
    private final Set<ResourceLocation> customMaterials;
    private final Map<ResourceLocation,StatRule> statRules;
    private final Map<ResourceLocation,TraitAction> actions;
    private final Map<ResourceLocation,TraitUpgradeDefinition> upgrades;
    private final Map<ResourceLocation,EquipmentBinding> equipment;
    private final List<TraitDetails> detailProviders;
    private final com.google.common.cache.Cache<List<Part>, Map<ResourceLocation, Integer>> resolutions =
            com.google.common.cache.CacheBuilder.newBuilder().maximumSize(4096).build();
    public record DonorPart(Part part,int slot) {}
    private record ActionStat(List<Part> parts, ResourceLocation trait, ResourceLocation model, String stat, DonorPart donor) {}
    private record ActionSource(Part part, int rank) {}
    private final com.google.common.cache.Cache<ActionStat, OptionalDouble> actionStats =
            com.google.common.cache.CacheBuilder.newBuilder().maximumSize(4096).build();

    MaterialTraits(MaterialCatalog catalog, List<MaterialBinding> materials, List<EvidenceRule> rules, Set<ResourceLocation> registered) {
        this(catalog,materials,rules,registered,List.of(),Map.of());
    }

    MaterialTraits(MaterialCatalog catalog, List<MaterialBinding> materials, List<EvidenceRule> rules, Set<ResourceLocation> registered,
                   List<Group> groups, Map<ResourceLocation,StatRule> statRules) {
        this(catalog, materials, rules, registered, groups, statRules, Map.of());
    }

    MaterialTraits(MaterialCatalog catalog, List<MaterialBinding> materials, List<EvidenceRule> rules, Set<ResourceLocation> registered,
                   List<Group> groups, Map<ResourceLocation,StatRule> statRules, Map<ResourceLocation,TraitAction> actions) {
        this(catalog, materials, rules, registered, groups, statRules, actions, Map.of());
    }

    MaterialTraits(MaterialCatalog catalog, List<MaterialBinding> materials, List<EvidenceRule> rules, Set<ResourceLocation> registered,
                   List<Group> groups, Map<ResourceLocation,StatRule> statRules, Map<ResourceLocation,TraitAction> actions,
                   Map<ResourceLocation,TraitUpgradeDefinition> upgrades) {
        this(catalog,materials,rules,registered,groups,statRules,actions,upgrades,Map.of());
    }

    MaterialTraits(MaterialCatalog catalog, List<MaterialBinding> materials, List<EvidenceRule> rules, Set<ResourceLocation> registered,
                   List<Group> groups, Map<ResourceLocation,StatRule> statRules, Map<ResourceLocation,TraitAction> actions,
                   Map<ResourceLocation,TraitUpgradeDefinition> upgrades, Map<ResourceLocation,EquipmentBinding> equipment) {
        this.catalog = catalog;
        this.actions = Map.copyOf(actions);
        this.upgrades = Map.copyOf(upgrades);
        this.equipment = Map.copyOf(equipment);
        this.detailProviders = List.of();
        var known = new java.util.HashSet<>(registered);
        known.addAll(actions.keySet());
        known.addAll(statRules.keySet());
        equipment.forEach((id, binding) -> {
            for (var trait : binding.traits().keySet()) {
                if (!known.contains(trait)) throw new IllegalArgumentException("Equipment " + id + " binds unknown trait " + trait);
            }
        });
        this.upgrades.forEach((id, definition) -> {
            if (!definition.enabled()) return;
            for (var trait : definition.traits().keySet()) {
                if (!known.contains(trait)) throw new IllegalArgumentException("Trait upgrade " + id + " grants unknown trait " + trait);
            }
        });
        var fixed = new HashMap<ResourceLocation, List<Binding>>();
        var merges = new HashMap<ResourceLocation, Merge>();
        var preset = catalog.preset();
        customMaterials = materials.stream().filter(MaterialBinding::custom).map(MaterialBinding::material)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        for (var material : materials) {
            if (customMaterials.contains(material.material()) && !material.custom()) continue;
            catalog.materialDefinition(material.material());
            var bindings = material.bindings().stream().filter(binding -> binding.enabledFor(preset)).toList();
            for (var binding : bindings) validate(binding, known, merges);
            for (var trait : material.traits()) validate(Binding.legacy(trait), known, merges);
            var entries = fixed.computeIfAbsent(material.material(), unused -> new ArrayList<>());
            entries.addAll(bindings);
            material.traits().forEach(trait -> entries.add(Binding.legacy(trait)));
        }
        var explicit = new HashMap<ResourceLocation,Set<ResourceLocation>>();
        fixed.forEach((material, bindings) -> explicit.put(material,bindings.stream().map(Binding::trait).collect(java.util.stream.Collectors.toSet())));
        for (var group : groups) {
            if (!group.enabledFor(preset)) continue;
            var bindings = group.bindings().stream().filter(binding -> binding.enabledFor(preset)).toList();
            bindings.forEach(binding -> validate(binding,known,merges));
            for (var material : group.materials()) {
                if (!catalog.materialIds().contains(material) || customMaterials.contains(material)) continue;
                var entries = fixed.computeIfAbsent(material,ignored -> new ArrayList<>());
                for (var binding : bindings) {
                    if (!explicit.getOrDefault(material,Set.of()).contains(binding.trait())) entries.add(binding);
                }
            }
        }
        this.statRules = Map.copyOf(statRules);
        var activeRules = rules.stream().filter(rule -> rule.binding().enabledFor(preset)).toList();
        for (var rule : activeRules) {
            validate(rule.binding(), known, merges);
            var property = catalog.propertyDefinition(rule.property());
            if (rule.ability() && property.group() != MaterialData.PropertyGroup.SUPERNATURAL) {
                throw new IllegalArgumentException("Special trait requires a supernatural property: " + rule.property());
            }
            double min = rule.minimum().orElse(Double.NEGATIVE_INFINITY);
            double max = rule.maximum().orElse(Double.POSITIVE_INFINITY);
            if (min > max || rule.minimum().isEmpty() && rule.maximum().isEmpty()
                    || rule.minimum().filter(value -> !Double.isFinite(value)).isPresent()
                    || rule.maximum().filter(value -> !Double.isFinite(value)).isPresent()) {
                throw new IllegalArgumentException("Invalid evidence range for trait " + rule.binding().trait());
            }
        }
        var ids = new HashMap<ResourceLocation, List<ResourceLocation>>();
        fixed.replaceAll((material, values) -> values.stream().distinct().toList());
        fixed.forEach((material, values) -> ids.put(material, values.stream().map(Binding::trait).distinct().sorted().toList()));
        this.fixed = Map.copyOf(fixed);
        this.materialIds = Map.copyOf(ids);
        this.merges = Map.copyOf(merges);
        this.rules = activeRules;
    }

    private static void validate(Binding binding, Set<ResourceLocation> registered, Map<ResourceLocation, Merge> merges) {
        if (!registered.contains(binding.trait()) || !ROLES.containsAll(binding.roles())) {
            throw new IllegalArgumentException("Unknown trait or part role in " + binding);
        }
        binding.merge().ifPresent(merge -> {
            var previous = merges.putIfAbsent(binding.trait(), merge);
            if (previous != null && previous != merge) throw new IllegalArgumentException("Conflicting merge for " + binding.trait());
        });
    }

    Map<ResourceLocation, List<ResourceLocation>> materialIds() { return materialIds; }

    private MaterialTraits(MaterialTraits previous, MaterialCatalog catalog, List<TraitDetails> detailProviders) {
        this.catalog=catalog;
        fixed=previous.fixed; materialIds=previous.materialIds; merges=previous.merges; rules=previous.rules;
        customMaterials=previous.customMaterials; statRules=previous.statRules; actions=previous.actions; upgrades=previous.upgrades;
        equipment=previous.equipment;
        this.detailProviders=detailProviders;
    }

    MaterialTraits withCatalog(MaterialCatalog catalog) { return withCatalog(catalog,detailProviders); }

    MaterialTraits withCatalog(MaterialCatalog catalog, List<TraitDetails> detailProviders) {
        return this.catalog == catalog && this.detailProviders.equals(detailProviders)
                ? this : new MaterialTraits(this,catalog,List.copyOf(detailProviders));
    }

    public List<Component> details(ResourceLocation trait, int rank) {
        if (detailProviders.isEmpty()) return List.of();
        return detailProviders.stream().flatMap(provider -> provider.describe(trait,rank).stream()).toList();
    }

    public Optional<TraitAction> action(ResourceLocation trait) { return Optional.ofNullable(actions.get(trait)); }

    public Map<ResourceLocation, TraitUpgradeDefinition> upgrades() { return upgrades; }

    public Map<ResourceLocation,Integer> equipmentLevels(ResourceLocation id) {
        var binding = id == null ? null : equipment.get(id);
        return binding == null ? Map.of() : binding.traits();
    }

    /** A data-defined action replaces the Java behavior of the same ID. Material bindings and independent stat rules still resolve normally. */
    public Map<ResourceLocation,Integer> nativeLevels(List<Part> parts) {
        var levels = resolve(parts);
        if (levels.keySet().stream().noneMatch(actions::containsKey)) return levels;
        var nativeOnly = new TreeMap<>(levels);
        nativeOnly.keySet().removeAll(actions.keySet());
        return Collections.unmodifiableMap(nativeOnly);
    }

    public Set<ResourceLocation> configuredIds() {
        var ids = new TreeSet<ResourceLocation>();
        rules.forEach(rule -> ids.add(rule.binding().trait()));
        materialIds.values().forEach(ids::addAll);
        return Collections.unmodifiableSet(ids);
    }

    public Map<ResourceLocation, Integer> resolve(List<Part> parts) {
        return parts.isEmpty() ? Map.of() : resolutions.asMap().computeIfAbsent(List.copyOf(parts), this::resolveUncached);
    }

    public TraitBonuses bonuses(List<Part> parts) {
        return statRules.isEmpty() ? TraitBonuses.NONE : bonuses(resolve(parts));
    }

    public TraitBonuses bonuses(Map<ResourceLocation, Integer> levels) {
        if (statRules.isEmpty() || levels.isEmpty()) return TraitBonuses.NONE;
        var total = TraitBonuses.NONE;
        var factor = BigDecimal.ONE;
        for (var entry : levels.entrySet()) {
            var rule = statRules.get(entry.getKey());
            if (rule == null || rule.excludedPresets().contains(catalog.preset())) continue;
            int level = Math.min(entry.getValue(), rule.levelCap());
            total = total.plus(rule.stats().atLevel(level));
            if (rule.durabilityFactor() != 1) factor = factor.multiply(durabilityFactor(rule,level),MathContext.DECIMAL128);
        }
        return applyDurabilityFactor(total,factor).bounded();
    }

    public Optional<TraitBonuses> statBonus(ResourceLocation trait, int rank) {
        var rule = statRules.get(trait);
        if (rule == null) return Optional.empty();
        if (rule.excludedPresets().contains(catalog.preset())) return Optional.of(TraitBonuses.NONE);
        int level = Math.min(rank, rule.levelCap());
        var stats = rule.stats().atLevel(level);
        return Optional.of(applyDurabilityFactor(stats,durabilityFactor(rule,level)).bounded());
    }

    public AssemblyStatMode assemblyMode(ResourceLocation trait) {
        var rule = statRules.get(trait);
        return rule == null ? AssemblyStatMode.NORMAL : rule.assemblyMode();
    }

    private static BigDecimal durabilityFactor(StatRule rule, int level) {
        return rule.durabilityFactor() == 1 ? BigDecimal.ONE
                : BigDecimal.valueOf(rule.durabilityFactor()).pow(level,MathContext.DECIMAL128);
    }

    private static TraitBonuses applyDurabilityFactor(TraitBonuses stats, BigDecimal factor) {
        if (factor.compareTo(BigDecimal.ONE) == 0) return stats;
        var scaled = BigDecimal.ONE.add(BigDecimal.valueOf(stats.durability())).multiply(factor,MathContext.DECIMAL128);
        return stats.withDurability(scaled.max(BigDecimal.valueOf(.05)).min(BigDecimal.valueOf(9)).doubleValue() - 1);
    }

    /** A loose part can occupy any legal slot, but is counted only once. A compound bolt insert is always slot 2. */
    public Map<ResourceLocation,Integer> preview(Part part, Set<Integer> slots, Optional<Part> core) {
        var result = new TreeMap<ResourceLocation,Integer>();
        for (int slot : slots) contributions(part,slot).forEach((id,rank) -> result.merge(id,rank,Math::max));
        if (!slots.isEmpty()) core.ifPresent(insert -> merge(result,contributions(insert,2)));
        return Collections.unmodifiableMap(result);
    }

    public Map<ResourceLocation,Integer> materialPreview(ResourceLocation material, ResourceLocation model) {
        return materialPreview(material,model,model);
    }

    public Map<ResourceLocation,Integer> materialOverview(ResourceLocation material, ResourceLocation measurementModel) {
        return materialPreview(material,measurementModel,null);
    }

    private Map<ResourceLocation,Integer> materialPreview(ResourceLocation material, ResourceLocation measurementModel,
                                                            ResourceLocation bindingModel) {
        var result = new TreeMap<ResourceLocation,Integer>();
        for (var binding : fixed.getOrDefault(material,List.of()))
            if (binding.appliesToModel(bindingModel)) result.merge(binding.trait(),binding.level(),Math::max);
        if (!customMaterials.contains(material)) {
            var observation = measurementModel != null && catalog.partIds().contains(measurementModel)
                    ? catalog.observations(material,measurementModel) : catalog.observations(material);
            var category = catalog.materialDefinition(material).data().category();
            for (var rule : rules) if (rule.binding().appliesToModel(bindingModel)
                    && (rule.categories().isEmpty() || rule.categories().contains(category)) && rule.matches(observation.get(rule.property())))
                result.merge(rule.binding().trait(),rule.binding().level(),Math::max);
        }
        return Collections.unmodifiableMap(result);
    }

    private Map<ResourceLocation, Integer> resolveUncached(List<Part> parts) {
        var result = new TreeMap<ResourceLocation, Integer>();
        for (int slot = 0; slot < parts.size(); slot++) {
            merge(result,contributions(parts.get(slot), slot));
        }
        if (!result.isEmpty()) {
            result.replaceAll((trait,rank) -> switch (assemblyMode(trait)) {
                case NORMAL -> rank;
                case FITTED_BOLT_CORE -> parts.stream().anyMatch(part -> part.role().equals("bolt_core")) ? rank : 0;
                case DUPLICATE_MATERIAL -> duplicateMaterialRank(parts,rank);
                case MATCHING_MATERIAL -> matchingRank(trait,parts);
                case FULL_SET -> fullSetRank(trait,parts);
                case PRIMARY_MATERIAL -> primaryMaterialRank(trait,parts);
            });
            result.values().removeIf(rank -> rank <= 0);
        }
        return Collections.unmodifiableMap(result);
    }

    public static int duplicateMaterialRank(List<Part> parts,int rank) {
        var distinct = new java.util.HashSet<ResourceLocation>();
        for (var part : parts) distinct.add(part.material());
        return Math.clamp((long)(parts.size() - distinct.size()) * rank,0,MAX_LEVEL);
    }

    private int matchingRank(ResourceLocation trait, List<Part> parts) {
        int strongest = 0;
        for (int slot = 0; slot < parts.size(); slot++) {
            var material = parts.get(slot).material();
            int rank = contributions(parts.get(slot),slot).getOrDefault(trait,0);
            if (rank > 0) {
                long count = parts.stream().filter(part -> part.material().equals(material)).count();
                strongest = Math.max(strongest,(int)Math.min(MAX_LEVEL,rank * count));
            }
        }
        return strongest;
    }

    public static boolean countsForFullSet(String role) {
        return !role.equals(dev.forgebound.equipment.ToolPartDefinition.Role.STRING.getSerializedName())
                && !role.equals(dev.forgebound.equipment.ToolPartDefinition.Role.FLETCHING.getSerializedName());
    }

    private int fullSetRank(ResourceLocation trait,List<Part> parts) {
        ResourceLocation material = null;
        int rank = MAX_LEVEL;
        for (int slot=0;slot<parts.size();slot++) {
            var part = parts.get(slot);
            if (!countsForFullSet(part.role())) continue;
            if (material != null && !material.equals(part.material())) return 0;
            material = part.material();
            rank = Math.min(rank,contributions(part,slot).getOrDefault(trait,0));
            if (rank == 0) return 0;
        }
        return material == null ? 0 : rank;
    }

    private int primaryMaterialRank(ResourceLocation trait,List<Part> parts) {
        if (parts.isEmpty()) return 0;
        var primary = parts.getFirst();
        int rank = contributions(primary,0).getOrDefault(trait,0);
        if (rank == 0 || !countsForFullSet(primary.role())) return 0;
        int body = 0, matching = 0;
        for (var part : parts) {
            if (!countsForFullSet(part.role())) continue;
            body++;
            if (part.material().equals(primary.material())) matching++;
        }
        var scale = statRules.get(trait).primaryMaterial();
        int effective = Math.min(matching,scale.matchingCap());
        if (matching == body) effective += scale.fullSetBonus() + (body == 2 ? scale.twoPartFullSetBonus() : 0);
        return Math.clamp((effective - scale.baseCount()) * rank,0,MAX_LEVEL);
    }

    private void merge(Map<ResourceLocation,Integer> result,Map<ResourceLocation,Integer> source) {
        source.forEach((id,level) -> result.merge(id,level,merges.getOrDefault(id,Merge.MAX)==Merge.MAX
                ? Math::max : (first,second) -> Math.min(MAX_LEVEL,first+second)));
    }

    public OptionalDouble actionStat(List<Part> parts, ResourceLocation trait, ResourceLocation model, String stat) {
        return actionStat(parts,trait,model,stat,null);
    }

    public OptionalDouble actionStat(List<Part> parts, ResourceLocation trait, ResourceLocation model, String stat, DonorPart donor) {
        if (parts.isEmpty() && donor == null) return OptionalDouble.empty();
        return actionStats.asMap().computeIfAbsent(new ActionStat(List.copyOf(parts),trait,model,stat,donor),this::evaluateAction);
    }

    private OptionalDouble evaluateAction(ActionStat query) {
        var sources = java.util.stream.IntStream.range(0, query.parts.size())
                .mapToObj(slot -> new ActionSource(query.parts.get(slot), contributions(query.parts.get(slot), slot).getOrDefault(query.trait, 0)))
                .filter(source -> source.rank() > 0);
        var donor = query.donor();
        if (donor != null && catalog.materialIds().contains(donor.part().material())) {
            int rank = contributions(donor.part(), donor.slot()).getOrDefault(query.trait, 0);
            if (rank > 0) sources = java.util.stream.Stream.concat(sources, java.util.stream.Stream.of(new ActionSource(donor.part(), rank)));
        }
        var rule = actions.get(query.trait());
        if (rule == null || !rule.usesPartWeightedReward() || rule.scope().chanceStat()
                .filter(stat -> stat.model().equals(query.model()) && stat.stat().equals(query.stat())).isEmpty()) {
            return sources.flatMapToDouble(source -> modelStat(source.part(), query.model(), query.stat()).stream()).max();
        }
        double total = 0;
        int rank = 0;
        for (var source : sources.toList()) {
            double chance = modelStat(source.part(), query.model(), query.stat()).orElse(rule.chance());
            total += Math.clamp(chance, 0, 1) * source.rank();
            rank += source.rank();
        }
        return rank == 0 ? OptionalDouble.empty() : OptionalDouble.of(total / rank);
    }

    public OptionalDouble modelStat(Part part,ResourceLocation model,String stat) {
        if (!catalog.materialIds().contains(part.material()) || !catalog.partIds().contains(model)
                || !catalog.partStatNames(model).contains(stat)) return OptionalDouble.empty();
        var calculation = catalog.calculateForPart(part.material(),model,part.model()).get(stat);
        return calculation == null ? OptionalDouble.empty() : OptionalDouble.of(calculation.result());
    }

    public Map<ResourceLocation, Integer> partTraits(Part part, int slot) { return Map.copyOf(contributions(part, slot)); }

    private Map<ResourceLocation, Integer> contributions(Part part, int slot) {
        var contributions = new TreeMap<ResourceLocation, Integer>();
        for (var binding : fixed.getOrDefault(part.material(), List.of())) {
            if (binding.applies(part, slot)) contributions.merge(binding.trait(), binding.level(), Math::max);
        }
        if (!rules.isEmpty() && !customMaterials.contains(part.material()) && catalog.materialIds().contains(part.material())) {
            var category = catalog.materialDefinition(part.material()).data().category();
            var observations = catalog.partIds().contains(part.model()) ? catalog.observations(part.material(), part.model())
                    : catalog.observations(part.material());
            for (var rule : rules) {
                var binding = rule.binding();
                if (binding.applies(part, slot) && (rule.categories().isEmpty() || rule.categories().contains(category))
                        && rule.matches(observations.get(rule.property()))) {
                    contributions.merge(binding.trait(), binding.level(), Math::max);
                }
            }
        }
        return contributions;
    }
}
