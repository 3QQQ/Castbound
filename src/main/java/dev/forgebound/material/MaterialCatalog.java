package dev.forgebound.material;

import dev.forgebound.material.MaterialData.Adjustment;
import dev.forgebound.material.MaterialData.Element;
import dev.forgebound.material.MaterialData.Elements;
import dev.forgebound.material.MaterialData.Material;
import dev.forgebound.material.MaterialData.MaterialAdjustment;
import dev.forgebound.material.MaterialData.Measurement;
import dev.forgebound.material.MaterialData.Part;
import dev.forgebound.material.MaterialData.Property;
import dev.forgebound.material.MaterialData.Provenance;
import dev.forgebound.material.MaterialData.Rules;
import dev.forgebound.material.MaterialData.Stat;
import dev.forgebound.material.MaterialData.Term;
import net.minecraft.resources.ResourceLocation;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Predicate;

public final class MaterialCatalog {
    static final int MAX_STATS = 64;
    static final int MAX_STAT_NAME_LENGTH = 64;
    static final int MAX_TERMS_PER_STAT = 64;
    private static final ResourceLocation CONDUCTIVITY = ResourceLocation.fromNamespaceAndPath("forgebound","electrical_conductivity");
    private static final ResourceLocation RESISTIVITY = ResourceLocation.fromNamespaceAndPath("forgebound","electrical_resistivity");
    private static final Set<String> CATEGORIES = Set.of("element", "metal", "alloy", "mineral", "crystal",
            "ceramic", "organic", "polymer", "composite", "fictional", "magic");

    public record Entry<T>(T data, ResourceLocation id, String pack) {
        @Override
        public String toString() {
            return id + " [" + pack + "]";
        }
    }

    public record Observed(Measurement measurement, String origin) {}

    public record Contribution(ResourceLocation property, Optional<Observed> observed, double ratio,
                               TermTransform.Mapping mapping, double weight, double contribution) {}

    public record Calculation(String model, double base, List<Contribution> terms, double automatic, double multiplier,
                              double scaled, Optional<Double> fixed, Optional<String> override, double result,
                              Optional<Integer> acquisitionTier, Optional<String> acquisitionBasis, double acquisitionMultiplier,
                              Optional<Double> acquisitionPosition, Optional<EquipmentBenchmarks.Minimum> equipmentMinimum) {
        public Calculation(String model, double base, List<Contribution> terms, double automatic, double multiplier,
                           double scaled, Optional<Double> fixed, Optional<String> override, double result,
                           Optional<Integer> acquisitionTier, Optional<String> acquisitionBasis, double acquisitionMultiplier,
                           Optional<Double> acquisitionPosition) {
            this(model,base,terms,automatic,multiplier,scaled,fixed,override,result,acquisitionTier,acquisitionBasis,
                    acquisitionMultiplier,acquisitionPosition,Optional.empty());
        }
        public Calculation(String model, double base, List<Contribution> terms, double automatic, double multiplier,
                           double scaled, Optional<Double> fixed, Optional<String> override, double result,
                           Optional<Integer> acquisitionTier, Optional<String> acquisitionBasis, double acquisitionMultiplier) {
            this(model, base, terms, automatic, multiplier, scaled, fixed, override, result,
                    acquisitionTier, acquisitionBasis, acquisitionMultiplier, Optional.empty());
        }

        public Calculation(String model, double base, List<Contribution> terms, double automatic, double multiplier,
                           double scaled, Optional<Double> fixed, Optional<String> override, double result) {
            this(model, base, terms, automatic, multiplier, scaled, fixed, override, result, Optional.empty(), Optional.empty(), 1);
        }
    }

    public enum Restriction {
        BLACKLISTED, OUTSIDE_WHITELIST, CATEGORY, MISSING_PROPERTY, PROPERTY_RANGE, ADVANCEMENT
    }

    public record Blocker(Restriction restriction, String detail) {}

    private record Target(ResourceLocation material, ResourceLocation part) {}
    private record EvaluationTarget(Target model, ResourceLocation fittedModel) {}

    private final Map<String, Element> elements;
    private final ResourceLocation preset;
    private final Map<ResourceLocation, Entry<Property>> properties;
    private final Map<ResourceLocation, Entry<Material>> definitions;
    private final Map<ResourceLocation, Map<ResourceLocation, Observed>> authoredMeasurements;
    private final Map<ResourceLocation, Map<ResourceLocation, Observed>> materials;
    private final Map<ResourceLocation, Entry<Part>> parts;
    private final Map<Target, Entry<Adjustment>> overrides;
    private final Optional<AcquisitionBalance.Resolved> acquisition;

    public Optional<Integer> acquisitionTier(ResourceLocation material) {
        return acquisition.map(prices -> prices.costs().get(material)).map(AcquisitionBalance.Cost::tier);
    }

    public record AcquisitionQuote(int tier, Optional<Integer> powerTier, String basis,
                                   Optional<Double> unitCost, Optional<ResourceLocation> workRecipe) {}

    private record QuotePlan(AcquisitionQuote summary, ResourceLocation stock, Optional<AcquisitionBalance.UnitQuotes> units) {
        AcquisitionQuote resolve() {
            if (units.isEmpty()) return summary;
            var estimate = units.get().estimate(stock,summary.tier());
            return new AcquisitionQuote(summary.tier(),summary.powerTier(),summary.basis(),
                    estimate.map(AcquisitionBalance.UnitEstimate::cost),estimate.map(AcquisitionBalance.UnitEstimate::recipe));
        }
    }

    private Optional<QuotePlan> quotePlan(ResourceLocation material) {
        return acquisition.flatMap(prices -> Optional.ofNullable(prices.costs().get(material)).map(quote -> {
            boolean authored = prices.configuredMaterials().contains(material);
            var powerTier = prices.bandWeight() > 0
                    ? Optional.of(prices.curve().powerTier(material, quote, authored)) : Optional.<Integer>empty();
            boolean ingredient = quote.basis().startsWith("ingredient_tier/");
            var cost = authored ? quote.unitCost() : ingredient ? Optional.of(1.0) : Optional.<Double>empty();
            var summary = new AcquisitionQuote(quote.tier(),powerTier,quote.basis(),cost,Optional.empty());
            var source = quote.basis().contains("/equivalent_stock/") ? prices.curve().quoteAliases().getOrDefault(material, material) : material;
            return new QuotePlan(summary,source,authored || ingredient || quote.basis().equals("material_baseline")
                    ? Optional.empty() : prices.unitQuotes());
        }));
    }

    /** Cheap lookup for the server tick. Only explicit or directly priced stock already has a unit cost. */
    public Optional<AcquisitionQuote> acquisitionSummary(ResourceLocation material) {
        return quotePlan(material).map(QuotePlan::summary);
    }

    /** Synchronous exact lookup for offline comparisons. */
    public Optional<AcquisitionQuote> acquisitionQuote(ResourceLocation material) {
        return quotePlan(material).map(QuotePlan::resolve);
    }

    private final Map<ResourceLocation,CompletableFuture<Optional<AcquisitionQuote>>> scheduledQuotes = new HashMap<>();
    private CompletableFuture<Void> quoteTail = CompletableFuture.completedFuture(null);

    /** The search owns mutable scratch arrays. Queue one worker at a time per catalog,
     * coalesce identical requests and do not let one cancelled caller cancel the shared work. */
    public CompletableFuture<Optional<AcquisitionQuote>> acquisitionQuoteAsync(ResourceLocation material,Executor worker) {
        var plan = quotePlan(material);
        if (plan.isEmpty() || plan.get().units().isEmpty())
            return CompletableFuture.completedFuture(plan.map(QuotePlan::summary));
        synchronized (scheduledQuotes) {
            var pending = scheduledQuotes.get(material);
            if (pending == null || pending.isCompletedExceptionally()) {
                pending = quoteTail.thenApplyAsync(ignored -> plan.map(QuotePlan::resolve),worker);
                scheduledQuotes.put(material,pending);
                quoteTail = pending.handle((value,error) -> null);
            }
            return pending.copy();
        }
    }
    private final Map<ResourceLocation,Map<EquipmentBenchmarks.Role,EquipmentBenchmarks.ItemValues>> equipmentReferences;
    private final Map<ResourceLocation, Set<ResourceLocation>> customProperties;
    private final com.google.common.cache.Cache<EvaluationTarget, Map<String, Calculation>> evaluations =
            com.google.common.cache.CacheBuilder.newBuilder().maximumSize(4096).build();

    public MaterialCatalog(ResourceLocation preset, Elements table, Map<ResourceLocation, Entry<Property>> properties,
                           Map<ResourceLocation, Entry<Material>> definitions, Map<ResourceLocation, Entry<Part>> parts,
                           Map<ResourceLocation, Entry<MaterialAdjustment>> globalOverrides,
                           Map<ResourceLocation, Entry<Adjustment>> overrides) {
        this(preset, table, properties, definitions, parts, globalOverrides, overrides, Optional.empty());
    }

    MaterialCatalog(ResourceLocation preset, Elements table, Map<ResourceLocation, Entry<Property>> properties,
                    Map<ResourceLocation, Entry<Material>> definitions, Map<ResourceLocation, Entry<Part>> parts,
                    Map<ResourceLocation, Entry<MaterialAdjustment>> globalOverrides,
                    Map<ResourceLocation, Entry<Adjustment>> overrides, Optional<AcquisitionBalance.Resolved> acquisition) {
        this(preset,table,properties,definitions,parts,globalOverrides,overrides,acquisition,Map.of());
    }

    MaterialCatalog(ResourceLocation preset, Elements table, Map<ResourceLocation, Entry<Property>> properties,
                    Map<ResourceLocation, Entry<Material>> definitions, Map<ResourceLocation, Entry<Part>> parts,
                    Map<ResourceLocation, Entry<MaterialAdjustment>> globalOverrides, Map<ResourceLocation, Entry<Adjustment>> overrides,
                    Optional<AcquisitionBalance.Resolved> acquisition, Map<ResourceLocation,Map<EquipmentBenchmarks.Role,EquipmentBenchmarks.ItemValues>> references) {
        this.preset = preset;
        this.acquisition = acquisition;
        this.equipmentReferences = references;
        var authoredProperties = new HashMap<ResourceLocation, Set<ResourceLocation>>();
        globalOverrides.values().stream().filter(entry -> !entry.pack().equals("mod/forgebound"))
                .forEach(entry -> {
                    var keys = new HashSet<ResourceLocation>();
                    addAuthoredProperties(keys,entry.data().properties());
                    authoredProperties.put(entry.data().material(),Set.copyOf(keys));
                });
        this.customProperties = Map.copyOf(authoredProperties);
        this.elements = validateElements(table);
        this.properties = Map.copyOf(properties);
        properties.values().forEach(entry -> {
            require(!entry.data.unit().isBlank(), entry + ": blank unit");
            validateRange(entry.data.min(), entry.data.max(), entry.toString());
        });
        this.definitions = Map.copyOf(definitions);
        this.authoredMeasurements = applyGlobalOverrides(resolveMaterials(this.definitions),globalOverrides);
        var observations = new HashMap<>(authoredMeasurements);
        observations.replaceAll((id,values) -> withElectricalCounterpart(values));
        this.materials = Map.copyOf(observations);
        this.parts = Map.copyOf(parts);
        parts.values().forEach(this::validatePart);
        acquisition.ifPresent(balance -> balance.bands().forEach((part, stats) -> stats.forEach((stat, rule) -> {
            for (Term term : rule.materialTerms()) validateTerm(part + " acquisition " + stat, term);
        })));
        Map<Target, Entry<Adjustment>> indexed = new HashMap<>();
        overrides.values().forEach(entry -> validateOverride(entry, indexed));
        this.overrides = Map.copyOf(indexed);
    }

    public Set<ResourceLocation> materialIds() {
        return materials.keySet();
    }

    private MaterialCatalog(MaterialCatalog basis, AcquisitionBalance.Resolved prices) {
        preset = basis.preset;
        elements = basis.elements;
        properties = basis.properties;
        definitions = basis.definitions;
        authoredMeasurements = basis.authoredMeasurements;
        materials = basis.materials;
        parts = basis.parts;
        overrides = basis.overrides;
        equipmentReferences = basis.equipmentReferences;
        customProperties = basis.customProperties;
        acquisition = Optional.of(prices);
    }

    MaterialCatalog price(AcquisitionRecipes recipes, List<MaterialInput> inputs) {
        return acquisition.map(previous -> {
            var configured = new HashMap<ResourceLocation, AcquisitionBalance.Cost>();
            previous.configuredMaterials().forEach(id -> {
                if (previous.costs().containsKey(id)) configured.put(id, previous.costs().get(id));
            });
            return new MaterialCatalog(this, previous.curve().resolve(recipes, previous.weight(), previous.bandWeight(),
                    configured, inputs, materialIds()));
        }).orElse(this);
    }

    public ResourceLocation preset() {
        return preset;
    }

    public Entry<Material> materialDefinition(ResourceLocation id) {
        return lookup(definitions, id, "material");
    }

    public Set<ResourceLocation> partIds() {
        return parts.keySet();
    }

    public Set<String> partStatNames(ResourceLocation id) {
        return lookup(parts, id, "part").data().stats().keySet();
    }

    public Set<ResourceLocation> propertyIds() {
        return properties.keySet();
    }

    public Property propertyDefinition(ResourceLocation id) {
        return lookup(properties, id, "property").data;
    }

    public Map<ResourceLocation, Observed> observations(ResourceLocation material) {
        return effectiveMeasurements(material, null);
    }

    public Map<ResourceLocation, Observed> observations(ResourceLocation material, ResourceLocation part) {
        lookup(parts, part, "part");
        return effectiveMeasurements(material, overrides.get(new Target(material, part)));
    }

    public int elementCount() {
        return elements.size();
    }

    public List<Element> elements() {
        return elements.values().stream().sorted(java.util.Comparator.comparingInt(Element::atomicNumber)).toList();
    }

    public Optional<Element> element(String symbol) {
        return Optional.ofNullable(elements.get(symbol));
    }

    public record Range(double lower, double upper) {}

    public record Composition(Range meanMolarMass, Map<String, Range> atomicFractions) {}

    /** Converts the recorded nominal mass fractions using standard atomic weights, including interval bounds. */
    public Optional<Composition> composition(ResourceLocation material) {
        var massFractions = materialDefinition(material).data().nominalMassFractions();
        if (massFractions.isEmpty()) return Optional.empty();
        var quantities = new TreeMap<String, Range>();
        for (var entry : massFractions.entrySet()) {
            var weight = elements.get(entry.getKey()).standardAtomicWeight();
            if (weight.isEmpty()) return Optional.empty();
            var atomic = standardWeight(weight.orElseThrow());
            quantities.put(entry.getKey(), new Range(entry.getValue() / atomic.upper(), entry.getValue() / atomic.lower()));
        }
        var fractions = new TreeMap<String, Range>();
        double minTotal = quantities.values().stream().mapToDouble(Range::lower).sum();
        double maxTotal = quantities.values().stream().mapToDouble(Range::upper).sum();
        quantities.forEach((symbol, amount) -> {
            double maximumOthers = maxTotal - amount.upper();
            double minimumOthers = minTotal - amount.lower();
            fractions.put(symbol, new Range(amount.lower() / (amount.lower() + maximumOthers),
                    amount.upper() / (amount.upper() + minimumOthers)));
        });
        return Optional.of(new Composition(new Range(1 / maxTotal, 1 / minTotal), Collections.unmodifiableMap(fractions)));
    }

    private static Range standardWeight(String text) {
        if (text.startsWith("[")) {
            var limits = text.substring(1, text.length() - 1).split(",");
            return new Range(Double.parseDouble(limits[0]), Double.parseDouble(limits[1]));
        }
        int uncertainty = text.indexOf('(');
        double nominal = Double.parseDouble(uncertainty < 0 ? text : text.substring(0, uncertainty));
        return new Range(nominal, nominal);
    }

    public Optional<Blocker> blocker(ResourceLocation material, ResourceLocation part,
                                    Predicate<ResourceLocation> hasAdvancement) {
        String category = materialDefinition(material).data.category();
        Rules rules = lookup(parts, part, "part").data.rules();
        if (rules.blacklist().contains(material)) {
            return blocked(Restriction.BLACKLISTED, material.toString());
        }
        if (rules.whitelist().isPresent() && !rules.whitelist().get().contains(material)) {
            return blocked(Restriction.OUTSIDE_WHITELIST, material.toString());
        }
        if (!rules.allowedCategories().isEmpty() && !rules.allowedCategories().contains(category)) {
            return blocked(Restriction.CATEGORY, category);
        }
        if (!rules.requiredProperties().isEmpty()) {
            Map<ResourceLocation, Observed> measurements = effectiveMeasurements(material, overrides.get(new Target(material, part)));
            for (var rule : new TreeMap<>(rules.requiredProperties()).entrySet()) {
                ResourceLocation property = rule.getKey();
                Observed observed = measurements.get(property);
                if (observed == null) {
                    return blocked(Restriction.MISSING_PROPERTY, property.toString());
                }
                if (!rule.getValue().contains(observed.measurement.value())) {
                    return blocked(Restriction.PROPERTY_RANGE, property.toString());
                }
            }
        }
        return rules.requiredAdvancements().stream()
                .filter(id -> !hasAdvancement.test(id)).findFirst()
                .map(id -> new Blocker(Restriction.ADVANCEMENT, id.toString()));
    }

    private static Optional<Blocker> blocked(Restriction restriction, String detail) {
        return Optional.of(new Blocker(restriction, detail));
    }

    public Map<String, Calculation> calculate(ResourceLocation material, ResourceLocation part) {
        return calculateForPart(material,part,null);
    }

    /** Uses a fitted part's observations with a separate action model and its own adjustments. */
    public Map<String, Calculation> calculateForPart(ResourceLocation material, ResourceLocation model, ResourceLocation fittedModel) {
        var target = new Target(material,model);
        var fitted = fittedModel == null || model.equals(fittedModel) ? null : overrides.get(new Target(material,fittedModel));
        var measuredBy = fitted == null || fitted.data.properties().isEmpty() ? null : fittedModel;
        return evaluations.asMap().computeIfAbsent(new EvaluationTarget(target,measuredBy),this::calculate);
    }

    public boolean hasIngredientAnchor(ResourceLocation material) {
        return acquisition.filter(balance -> balance.ingredientAnchors().contains(material)).isPresent();
    }

    private Map<String, Calculation> calculate(EvaluationTarget evaluation) {
        var target = evaluation.model();
        Entry<Part> model = lookup(parts, target.part(), "part");
        Entry<Adjustment> override = overrides.get(target);
        var fitted = evaluation.fittedModel() == null ? null : overrides.get(new Target(target.material(),evaluation.fittedModel()));
        Map<ResourceLocation, Observed> measurements = effectiveMeasurements(target.material(),fitted,override);
        Map<String, Calculation> traces = new TreeMap<>();
        var reference = model.data.equipmentReference().map(role -> equipmentReferences.getOrDefault(target.material(), Map.of()).get(role));
        var authored = new HashSet<>(customProperties.getOrDefault(target.material(), Set.of()));
        if (fitted != null) addAuthoredProperties(authored,fitted.data.properties());
        if (override != null) addAuthoredProperties(authored,override.data.properties());
        boolean customPrice = acquisition.filter(balance -> balance.configuredMaterials().contains(target.material())).isPresent();
        model.data.stats().forEach((name, stat) -> {
            // An authored band on the actual part wins over its shared pricing basis.
            var basis = stat.priceAs().filter(ignored -> acquisition.map(balance ->
                    !balance.bands().getOrDefault(model.id, Map.of()).containsKey(name)).orElse(false));
            var priceModel = basis.map(MaterialData.PricingBasis::model).orElse(model.id);
            var price = acquisition.map(balance -> balance.forStat(target.material(), priceModel, name)).orElse(AcquisitionBalance.Applied.NEUTRAL);
            boolean customStat = customPrice && price.cost().filter(cost -> cost.statPositions().containsKey(name)).isPresent();
            if (!authored.isEmpty()) customStat |= java.util.stream.Stream.concat(stat.terms().stream(), price.materialTerms().stream())
                    .anyMatch(term -> authored.contains(term.property()));
            var floor = customStat ? Optional.<EquipmentBenchmarks.Minimum>empty()
                    : reference.flatMap(stock -> stock.minimum(name, stat, price.multiplier()));
            traces.put(name, calculateStat(measurements, model, override, name, stat, price,
                    basis.map(MaterialData.PricingBasis::scale).orElse(1.0), floor));
        });
        return Collections.unmodifiableMap(traces);
    }

    private Map<ResourceLocation, Observed> effectiveMeasurements(ResourceLocation material, Entry<Adjustment> override) {
        return effectiveMeasurements(material,null,override);
    }

    private Map<ResourceLocation, Observed> effectiveMeasurements(ResourceLocation material,Entry<Adjustment> fitted,Entry<Adjustment> override) {
        if (fitted == null && (override == null || override.data.properties().isEmpty())) {
            return lookup(materials,material,"material");
        }
        Map<ResourceLocation, Observed> effective = new HashMap<>(lookup(authoredMeasurements,material,"material"));
        if (fitted != null) appendMeasurements(effective,fitted.data.properties(),fitted.toString());
        if (override != null) appendMeasurements(effective,override.data.properties(),override.toString());
        return withElectricalCounterpart(Map.copyOf(effective));
    }

    private static void addAuthoredProperties(Set<ResourceLocation> authored,Map<ResourceLocation,Measurement> values) {
        authored.addAll(values.keySet());
        if (values.containsKey(CONDUCTIVITY) || values.containsKey(RESISTIVITY)) {
            authored.add(CONDUCTIVITY);
            authored.add(RESISTIVITY);
        }
    }

    private Map<ResourceLocation, Observed> withElectricalCounterpart(Map<ResourceLocation, Observed> values) {
        var conductivity = values.get(CONDUCTIVITY);
        var resistivity = values.get(RESISTIVITY);
        if ((conductivity == null) == (resistivity == null)) return values;
        var counterpart = conductivity == null ? CONDUCTIVITY : RESISTIVITY;
        var source = conductivity == null ? resistivity : conductivity;
        var measurement = source.measurement();
        var targetProperty = properties.get(counterpart);
        String expectedUnit = conductivity == null ? "S/m" : "ohm*m";
        String sourceUnit = conductivity == null ? "ohm*m" : "S/m";
        if (targetProperty == null || measurement.value() <= 0 || !measurement.unit().equals(sourceUnit)
                || !targetProperty.data().unit().equals(expectedUnit)) return values;
        double reciprocal = 1 / measurement.value();
        if (!Double.isFinite(reciprocal) || reciprocal < targetProperty.data().min() || reciprocal > targetProperty.data().max()) return values;
        var provenance = measurement.provenance().map(original -> new Provenance(original.evidence(),original.sourceUrl(),
                original.locator(),original.temperatureK(),original.pressurePa(),original.standardUncertainty()
                        .map(uncertainty -> uncertainty * reciprocal / measurement.value()).filter(Double::isFinite)));
        String relation = conductivity == null ? "Reciprocal of electrical resistivity. " : "Reciprocal of electrical conductivity. ";
        var converted = new Measurement(reciprocal,expectedUnit,measurement.source(),relation+measurement.conditions(),provenance);
        var result = new HashMap<>(values);
        result.put(counterpart,new Observed(converted,source.origin()));
        return Map.copyOf(result);
    }

    private Calculation calculateStat(Map<ResourceLocation, Observed> measurements, Entry<Part> model,
                                      Entry<Adjustment> override, String name, Stat stat, AcquisitionBalance.Applied acquisition,
                                      double priceScale, Optional<EquipmentBenchmarks.Minimum> floor) {
        double multiplier = override == null ? 1 : override.data.multipliers().getOrDefault(name, 1.0);
        Double fixed = override == null ? null : override.data.fixed().get(name);
        List<Contribution> terms = new ArrayList<>();
        double automatic = stat.base();
        for (Term term : stat.terms()) {
            var contribution = contribution(measurements, term, name, 1);
            terms.add(contribution);
            automatic += contribution.contribution;
        }
        double modeled = automatic;
        for (Term term : acquisition.materialTerms()) {
            if (measurements.containsKey(term.property()) || term.missingRatio().isPresent()) {
                var contribution = contribution(measurements, term, name, acquisition.bandWeight() * priceScale);
                terms.add(contribution);
                automatic += contribution.contribution;
            }
        }
        double physical = modeled >= stat.min() && modeled <= stat.max() ? Math.clamp(automatic, stat.min(), stat.max()) : automatic;
        double adjusted = priceScale == 1 ? acquisition.apply(physical, stat.min(), stat.max())
                : priceScale * acquisition.apply(physical / priceScale, stat.min() / priceScale, stat.max() / priceScale);
        if (priceScale != 1 && physical >= stat.min() && physical <= stat.max()) adjusted = Math.clamp(adjusted, stat.min(), stat.max());
        double priceMultiplier = physical > 0 ? adjusted / physical : 1;
        double scaled = (floor.isPresent() ? Math.max(adjusted,floor.get().minimum()) : adjusted) * multiplier;
        double result = fixed == null ? scaled : fixed;
        require(Double.isFinite(automatic) && Double.isFinite(scaled), model + ": non-finite intermediate " + name);
        require(Double.isFinite(result) && result >= stat.min() && result <= stat.max(),
                model + ": " + name + " result " + result + " outside [" + stat.min() + ", " + stat.max() + "]");
        return new Calculation(model.toString(), stat.base(), List.copyOf(terms), automatic, multiplier, scaled, Optional.ofNullable(fixed),
                Optional.ofNullable(override).map(Entry::toString), result, acquisition.cost().map(AcquisitionBalance.Cost::tier),
                acquisition.cost().map(AcquisitionBalance.Cost::basis), priceMultiplier, acquisition.position(),floor);
    }

    private Contribution contribution(Map<ResourceLocation, Observed> measurements, Term term, String stat, double scale) {
        Observed observed = measurements.get(term.property());
        double ratio = observed == null
                ? term.missingRatio().orElseThrow(() -> new IllegalArgumentException(stat + ": missing " + term.property()))
                : observed.measurement.value() / term.reference();
        String context = stat + ": " + term.property();
        require(Double.isFinite(ratio), context + ": normalized input is not finite");
        TermTransform.Mapping mapping = term.transform().map(ratio);
        double weight = term.weight() * scale;
        double contribution = mapping.value() * weight;
        require(Double.isFinite(mapping.value()) && Double.isFinite(contribution),
                context + ": non-finite " + mapping.description() + " contribution");
        return new Contribution(term.property(), Optional.ofNullable(observed), ratio, mapping, weight, contribution);
    }

    private Map<ResourceLocation, Map<ResourceLocation, Observed>> resolveMaterials(
            Map<ResourceLocation, Entry<Material>> definitions) {
        Map<ResourceLocation, Map<ResourceLocation, Observed>> resolved = new HashMap<>();
        for (ResourceLocation id : definitions.keySet()) {
            Set<ResourceLocation> visited = new HashSet<>();
            Deque<Entry<Material>> path = new ArrayDeque<>();
            ResourceLocation next = id;
            while (next != null && !resolved.containsKey(next)) {
                require(visited.add(next), "Material inheritance cycle at " + next + " in " + path);
                Entry<Material> entry = lookup(definitions, next, "material parent");
                validateMaterial(entry);
                path.push(entry);
                next = entry.data.parent().orElse(null);
            }

            Map<ResourceLocation, Observed> inherited = next == null ? Map.of() : resolved.get(next);
            while (!path.isEmpty()) {
                Entry<Material> entry = path.pop();
                Map<ResourceLocation, Observed> merged = new HashMap<>(inherited);
                appendMeasurements(merged, entry.data.properties(), entry.toString());
                inherited = Map.copyOf(merged);
                resolved.put(entry.id, inherited);
            }
        }
        return Map.copyOf(resolved);
    }

    private Map<ResourceLocation, Map<ResourceLocation, Observed>> applyGlobalOverrides(
            Map<ResourceLocation, Map<ResourceLocation, Observed>> baseline,
            Map<ResourceLocation, Entry<MaterialAdjustment>> overrides) {
        Map<ResourceLocation, Map<ResourceLocation, Observed>> effective = new HashMap<>(baseline);
        Set<ResourceLocation> adjusted = new HashSet<>();
        for (Entry<MaterialAdjustment> entry : overrides.values()) {
            ResourceLocation material = entry.data.material();
            Map<ResourceLocation, Observed> values = new HashMap<>(lookup(baseline, material, "global override material"));
            require(adjusted.add(material), entry + ": duplicate global override target " + material);
            appendMeasurements(values, entry.data.properties(), entry.toString());
            effective.put(material, Map.copyOf(values));
        }
        return Map.copyOf(effective);
    }

    private void validateMaterial(Entry<Material> entry) {
        Material material = entry.data;
        require(CATEGORIES.contains(material.category()), entry + ": unknown category " + material.category());
        require(!material.state().isBlank(), entry + ": blank state");
        double sum = 0;
        for (var fraction : material.nominalMassFractions().entrySet()) {
            double amount = fraction.getValue();
            require(elements.containsKey(fraction.getKey()) && Double.isFinite(amount) && amount > 0 && amount <= 1,
                    entry + ": invalid nominal mass fraction " + fraction);
            sum += amount;
        }
        require(material.nominalMassFractions().isEmpty() || Math.abs(sum - 1) < 1e-6,
                entry + ": nominal mass fractions must sum to 1");
    }

    private void appendMeasurements(Map<ResourceLocation, Observed> target, Map<ResourceLocation, Measurement> input,
                                    String origin) {
        input.forEach((id, value) -> {
            Property property = lookup(properties, id, "property").data;
            require(property.unit().equals(value.unit()), origin + ": " + id + " requires unit " + property.unit());
            require(!value.source().isBlank() && !value.conditions().isBlank(),
                    origin + ": " + id + " requires a source and measurement conditions");
            require(Double.isFinite(value.value()) && value.value() >= property.min() && value.value() <= property.max(),
                    origin + ": " + id + " value out of range");
            value.provenance().ifPresent(provenance -> validateProvenance(provenance, origin + ": " + id));
            target.put(id, new Observed(value, origin));
        });
        // A more specific electrical measurement supersedes the inherited reciprocal.
        if (input.containsKey(CONDUCTIVITY) && !input.containsKey(RESISTIVITY)) target.remove(RESISTIVITY);
        if (input.containsKey(RESISTIVITY) && !input.containsKey(CONDUCTIVITY)) target.remove(CONDUCTIVITY);
    }

    private static void validateProvenance(Provenance provenance, String context) {
        provenance.sourceUrl().ifPresent(url -> {
            URI address;
            try {
                address = URI.create(url);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException(context + ": invalid source URL", exception);
            }
            require(address.getHost() != null && ("https".equalsIgnoreCase(address.getScheme())
                            || "http".equalsIgnoreCase(address.getScheme())),
                    context + ": source URL must be an absolute HTTP(S) URL");
        });
        require(provenance.locator().map(locator -> !locator.isBlank()).orElse(true), context + ": blank source locator");
        require(provenance.temperatureK().map(value -> Double.isFinite(value) && value > 0).orElse(true),
                context + ": invalid temperature in kelvin");
        require(provenance.pressurePa().map(value -> Double.isFinite(value) && value >= 0).orElse(true),
                context + ": invalid pressure in pascals");
        require(provenance.standardUncertainty().map(value -> Double.isFinite(value) && value >= 0).orElse(true),
                context + ": invalid standard uncertainty");
    }

    private void validatePart(Entry<Part> entry) {
        require(entry.data.traitOnly() == entry.data.stats().isEmpty(),
                entry + ": empty stats require trait_only and trait-only models cannot declare stats");
        require(entry.data.stats().size() <= MAX_STATS, entry + ": more than " + MAX_STATS + " stats");
        entry.data.stats().forEach((name, stat) -> {
            String context = entry + ": " + name;
            require(name.length() <= MAX_STAT_NAME_LENGTH && name.matches("[a-z][a-z0-9_]*")
                    && Double.isFinite(stat.base()), context + ": invalid stat");
            validateRange(stat.min(), stat.max(), context);
            stat.priceAs().ifPresent(basis -> require(Double.isFinite(basis.scale()) && basis.scale() > 0
                    && parts.containsKey(basis.model()) && parts.get(basis.model()).data().stats().containsKey(name),
                    context + ": invalid pricing basis " + basis.model()));
            require(stat.terms().size() <= MAX_TERMS_PER_STAT, context + ": more than " + MAX_TERMS_PER_STAT + " terms");
            for (Term term : stat.terms()) validateTerm(context, term);
        });
        Rules rules = entry.data.rules();
        rules.whitelist().ifPresent(ids -> ids.forEach(id -> lookup(definitions, id, entry + " whitelisted material")));
        rules.blacklist().forEach(id -> lookup(definitions, id, entry + " blacklisted material"));
        rules.allowedCategories().forEach(category ->
                require(CATEGORIES.contains(category), entry + ": unknown allowed category " + category));
        rules.requiredProperties().forEach((id, range) -> {
            Property type = lookup(properties, id, entry + " required property").data;
            require(range.min().isPresent() || range.max().isPresent(), entry + ": empty requirement for " + id);
            double min = range.min().orElse(type.min());
            double max = range.max().orElse(type.max());
            validateRange(min, max, entry + ": requirement for " + id);
            require(min >= type.min() && max <= type.max(), entry + ": requirement outside property range for " + id);
        });
    }

    private void validateTerm(String context, Term term) {
        lookup(properties, term.property(), "model property");
        require(Double.isFinite(term.weight()) && Double.isFinite(term.reference()) && term.reference() > 0,
                context + ": invalid weight or reference for " + term.property());
        require(term.missingRatio().map(Double::isFinite).orElse(true), context + ": invalid missing ratio");
    }

    private void validateOverride(Entry<Adjustment> entry, Map<Target, Entry<Adjustment>> indexed) {
        Adjustment data = entry.data;
        lookup(materials, data.material(), "override material");
        Part model = lookup(parts, data.part(), "override part").data;
        appendMeasurements(new HashMap<>(), data.properties(), entry.toString());
        data.multipliers().forEach((name, value) -> {
            require(model.stats().containsKey(name), entry + ": unknown stat " + name);
            require(Double.isFinite(value) && value >= 0, entry + ": invalid multiplier for " + name);
        });
        data.fixed().forEach((name, value) -> {
            Stat stat = model.stats().get(name);
            require(stat != null, entry + ": unknown stat " + name);
            require(Double.isFinite(value) && value >= stat.min() && value <= stat.max(),
                    entry + ": invalid fixed value for " + name);
        });
        Target target = new Target(data.material(), data.part());
        Entry<Adjustment> previous = indexed.putIfAbsent(target, entry);
        require(previous == null, entry + ": duplicate target " + target + " already defined by " + previous);
    }

    private static Map<String, Element> validateElements(Elements table) {
        Map<String, Element> bySymbol = new HashMap<>();
        Set<Integer> numbers = new HashSet<>();
        require(!table.source().isBlank(), "Element table requires a source");
        for (Element element : table.elements()) {
            require(element.atomicNumber() >= 1 && element.atomicNumber() <= 118
                            && element.symbol().matches("[A-Z][a-z]?")
                            && element.name().matches("[A-Z][a-z]+")
                            && element.standardAtomicWeight().map(MaterialCatalog::validAtomicWeight).orElse(true)
                            && element.representativeIsotopeMassNumber()
                                    .map(mass -> mass >= element.atomicNumber() && element.standardAtomicWeight().isEmpty())
                                    .orElse(true)
                            && bySymbol.putIfAbsent(element.symbol(), element) == null
                            && numbers.add(element.atomicNumber()),
                    "Invalid or duplicate element " + element);
        }
        require(numbers.size() == 118, "Expected 118 elements, got " + numbers.size());
        return Map.copyOf(bySymbol);
    }

    private static boolean validAtomicWeight(String weight) {
        if (!weight.matches("[0-9]+(?:\\.[0-9]+)?(?:\\([0-9]+\\))?")
                && !weight.matches("\\[[0-9]+(?:\\.[0-9]+)?,[0-9]+(?:\\.[0-9]+)?\\]")) return false;
        var range = standardWeight(weight);
        return range.lower() > 0 && Double.isFinite(range.upper()) && range.lower() <= range.upper();
    }

    private static void validateRange(double min, double max, String context) {
        require(Double.isFinite(min) && Double.isFinite(max) && min <= max, context + ": invalid numeric range");
    }

    private static <K, T> T lookup(Map<K, T> map, K id, String kind) {
        T value = map.get(id);
        require(value != null, "Unknown " + kind + " " + id);
        return value;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
