package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Acquisition is a gameplay input. The material model continues to own the unscaled stat. */
record AcquisitionBalance(List<Double> positions, Map<String, Double> responses,
                          Map<ResourceLocation, Integer> defaults, Map<ResourceLocation, Integer> ingredients,
                          List<ModelBands> powerBands, Map<ResourceLocation, Cost> progression,
                          Map<String, StatProfiles> stockProfiles, Map<ResourceLocation, Integer> ingredientTags,
                          Map<ResourceLocation, Source> fluidSources, Map<ResourceLocation, Source> chemicalSources,
                          Map<ResourceLocation, ResourceLocation> quoteAliases, Set<ResourceLocation> productionFirst) {
    private static final int MAX_TIER = 5;
    private static final Codec<Integer> TIER = Codec.intRange(1, MAX_TIER);
    static final Codec<AcquisitionBalance> CODEC = RecordCodecBuilder.<AcquisitionBalance>create(fields -> fields.group(
            Codec.doubleRange(0, 1).listOf(5, 5).fieldOf("positions").forGetter(AcquisitionBalance::positions),
            Codec.unboundedMap(Codec.STRING, Codec.doubleRange(-0.5, 3)).fieldOf("stat_responses").forGetter(AcquisitionBalance::responses),
            Codec.unboundedMap(ResourceLocation.CODEC, TIER).fieldOf("material_defaults").forGetter(AcquisitionBalance::defaults),
            Codec.unboundedMap(ResourceLocation.CODEC, TIER).fieldOf("ingredient_tiers").forGetter(AcquisitionBalance::ingredients),
            ModelBands.CODEC.listOf().optionalFieldOf("power_bands", List.of()).forGetter(AcquisitionBalance::powerBands),
            Codec.unboundedMap(ResourceLocation.CODEC, Cost.CODEC).optionalFieldOf("material_progression", Map.of())
                    .forGetter(AcquisitionBalance::progression),
            Codec.unboundedMap(Codec.STRING, StatProfiles.CODEC).optionalFieldOf("stock_stat_profiles", Map.of())
                    .forGetter(AcquisitionBalance::stockProfiles),
            Codec.unboundedMap(ResourceLocation.CODEC, TIER).optionalFieldOf("ingredient_tag_tiers", Map.of())
                    .forGetter(AcquisitionBalance::ingredientTags),
            Codec.unboundedMap(ResourceLocation.CODEC, Source.CODEC).optionalFieldOf("fluid_sources", Map.of()).forGetter(AcquisitionBalance::fluidSources),
            Codec.unboundedMap(ResourceLocation.CODEC, Source.CODEC).optionalFieldOf("chemical_sources", Map.of()).forGetter(AcquisitionBalance::chemicalSources),
            Codec.unboundedMap(ResourceLocation.CODEC, ResourceLocation.CODEC).optionalFieldOf("quote_aliases", Map.of())
                    .forGetter(AcquisitionBalance::quoteAliases),
            ResourceLocation.CODEC.listOf().xmap(values -> Set.copyOf(values), List::copyOf)
                    .optionalFieldOf("production_first", Set.of()).forGetter(AcquisitionBalance::productionFirst)
    ).apply(fields, AcquisitionBalance::new)).validate(balance -> {
        double previous = -1;
        for (double value : balance.positions) {
            if (!(value > previous)) return com.mojang.serialization.DataResult.error(() -> "Acquisition positions must increase");
            previous = value;
        }
        var covered = new HashSet<ResourceLocation>();
        for (var group : balance.powerBands) {
            for (var model : group.models) {
                if (!covered.add(model)) return com.mojang.serialization.DataResult.error(() -> "Duplicate acquisition bands for " + model);
            }
        }
        for (var entry : balance.stockProfiles.entrySet()) {
            var memberIds = new HashSet<ResourceLocation>();
            for (var profile : entry.getValue().profiles.values()) {
                for (var member : profile.materials) {
                    if (!memberIds.add(member)) {
                        return com.mojang.serialization.DataResult.error(() -> "Duplicate stock profile for " + entry.getKey() + " on " + member);
                    }
                }
            }
        }
        return com.mojang.serialization.DataResult.success(balance);
    });

    record Range(double minimum, double maximum) {
        private static final Codec<Range> CODEC = Codec.doubleRange(0, 1_000_000).listOf(2, 2)
                .flatXmap(values -> values.get(0) <= values.get(1)
                        ? com.mojang.serialization.DataResult.success(new Range(values.get(0), values.get(1)))
                        : com.mojang.serialization.DataResult.error(() -> "Acquisition band maximum is below its minimum"),
                        range -> com.mojang.serialization.DataResult.success(List.of(range.minimum, range.maximum)));
    }

    record StatBands(double reference, List<Range> tiers, Map<String, Range> positionRanges, double positionWeight,
                     boolean lowerIsBetter, boolean sharedPosition, boolean positionIsTarget,
                     double repricingWeight, List<MaterialData.Term> materialTerms,
                     Map<ResourceLocation, Double> materialFactors) {
        private static final Codec<StatBands> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(0.0001, 1_000_000).optionalFieldOf("quality_reference", 1.0).forGetter(StatBands::reference),
                Range.CODEC.listOf(5, 5).optionalFieldOf("tiers", List.of()).forGetter(StatBands::tiers),
                Codec.unboundedMap(Codec.STRING, Range.CODEC).optionalFieldOf("position_ranges", Map.of())
                        .forGetter(StatBands::positionRanges),
                Codec.doubleRange(0, 1).optionalFieldOf("position_weight", 0.9).forGetter(StatBands::positionWeight),
                Codec.BOOL.optionalFieldOf("lower_is_better", false).forGetter(StatBands::lowerIsBetter),
                Codec.BOOL.optionalFieldOf("use_shared_position", true).forGetter(StatBands::sharedPosition),
                Codec.BOOL.optionalFieldOf("position_is_target", false).forGetter(StatBands::positionIsTarget),
                Codec.doubleRange(0, 1).optionalFieldOf("repricing_weight", 1.0).forGetter(StatBands::repricingWeight),
                MaterialData.Term.CODEC.listOf(0, MaterialCatalog.MAX_TERMS_PER_STAT)
                        .optionalFieldOf("material_terms", List.of()).forGetter(StatBands::materialTerms),
                Codec.unboundedMap(ResourceLocation.CODEC, Codec.doubleRange(0.01, 3))
                        .optionalFieldOf("material_factors", Map.of()).forGetter(StatBands::materialFactors)
        ).apply(fields, StatBands::new));

        double adjust(double raw, double scaled, int tier, Optional<Double> position, double weight, double profileInfluence) {
            double quality = (lowerIsBetter ? reference : raw) / (raw + reference);
            var positionedRange = positionRanges.get(Integer.toString(tier));
            double regular = scaled;
            if (!tiers.isEmpty() && raw != 0) {
                var band = tiers.get(tier - 1);
                regular = adjustWithin(scaled, band, band.minimum == 0 && !lowerIsBetter ? 0 : quality * 0.55, weight, false);
            }
            if (positionedRange == null || position.isEmpty()) return regular;
            double fraction = positionWeight * position.orElseThrow() + (1 - positionWeight) * quality;
            double profiled = adjustWithin(scaled, positionedRange, fraction, weight, positionIsTarget);
            return profileInfluence == 1 ? profiled : Math.fma(profiled - regular, profileInfluence, regular);
        }

        private double adjustWithin(double scaled, Range band, double fraction, double weight, boolean isTarget) {
            double span = (band.maximum - band.minimum) * fraction;
            double positionedValue = lowerIsBetter ? band.maximum - span : band.minimum + span;
            double target = isTarget ? positionedValue : lowerIsBetter ? Math.clamp(scaled, band.minimum, positionedValue)
                    : Math.clamp(scaled, positionedValue, band.maximum);
            return Math.fma(target - scaled, weight, scaled);
        }
    }

    record ModelBands(List<ResourceLocation> models, Map<String, StatBands> stats) {
        private static final Codec<ModelBands> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.listOf(1, 64).fieldOf("models").forGetter(ModelBands::models),
                Codec.unboundedMap(Codec.STRING, StatBands.CODEC).fieldOf("stats").forGetter(ModelBands::stats)
        ).apply(fields, ModelBands::new));
    }

    record StockProfile(double position, List<ResourceLocation> materials) {
        private static final Codec<StockProfile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(0, 1).fieldOf("position").forGetter(StockProfile::position),
                ResourceLocation.CODEC.listOf().fieldOf("materials").forGetter(StockProfile::materials)
        ).apply(fields, StockProfile::new));
    }

    record StatProfiles(Map<String, Double> tierInfluence, Map<String, StockProfile> profiles) {
        private static final Codec<StatProfiles> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.unboundedMap(Codec.STRING, Codec.doubleRange(0, 1)).fieldOf("tier_influence").forGetter(StatProfiles::tierInfluence),
                Codec.unboundedMap(Codec.STRING, StockProfile.CODEC).fieldOf("profiles").forGetter(StatProfiles::profiles)
        ).apply(fields, StatProfiles::new));
    }

    record ProfilePosition(String name, double position, double influence) {}

    record Source(int tier, int amount) {
        static final Codec<Source> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                TIER.fieldOf("tier").forGetter(Source::tier),
                Codec.intRange(1, 1_000_000).fieldOf("amount").forGetter(Source::amount)
        ).apply(fields, Source::new));

        Price price() { return new Price(tier, null, 1.0 / amount); }
    }

    record Cost(int tier, String basis, Optional<Double> position, Map<String, Double> statPositions,
                Optional<Double> unitCost) {
        static final Codec<Cost> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                TIER.fieldOf("tier").forGetter(Cost::tier),
                Codec.STRING.optionalFieldOf("basis", "configured").forGetter(Cost::basis),
                Codec.doubleRange(0, 1).optionalFieldOf("position").forGetter(Cost::position),
                Codec.unboundedMap(Codec.STRING, Codec.doubleRange(0, 1)).optionalFieldOf("stat_positions", Map.of())
                        .forGetter(Cost::statPositions),
                Codec.doubleRange(0, Double.MAX_VALUE).optionalFieldOf("unit_cost").forGetter(Cost::unitCost)
        ).apply(fields, Cost::new));

        Cost(int tier, String basis) {
            this(tier, basis, Optional.empty(), Map.of(), Optional.empty());
        }

        Cost traced(String source, Optional<Double> preferredPosition, Map<String, Double> preferredStats) {
            return new Cost(tier, source, preferredPosition, preferredStats, unitCost);
        }
    }

    record PriceReference(int tier, double multiplier) {}

    record Applied(Optional<Cost> cost, double multiplier, Optional<StatBands> bands, double bandWeight,
                   Optional<Double> position, boolean explicitPosition, double profileInfluence,
                   Optional<PriceReference> priceReference, double materialFactor, int powerTier) {
        static final Applied NEUTRAL = new Applied(Optional.empty(), 1, Optional.empty(), 0, Optional.empty(), false, 1,
                Optional.empty(), 1, 1);

        List<MaterialData.Term> materialTerms() {
            return bandWeight > 0 ? bands.map(StatBands::materialTerms).orElseGet(List::of) : List.of();
        }

        double apply(double raw, double minimum, double maximum) {
            if (raw < 0 || raw < minimum || raw > maximum || raw == 0 && !explicitPosition) return raw;
            double scaled = raw * multiplier;
            if (bandWeight > 0 && bands.isPresent() && cost.isPresent()) {
                var rule = bands.orElseThrow();
                scaled = rule.adjust(raw, scaled, powerTier, position, bandWeight, profileInfluence);
                if (priceReference.isPresent()) {
                    var reference = priceReference.orElseThrow();
                    double baseline = rule.adjust(raw, raw * reference.multiplier, reference.tier, Optional.empty(), bandWeight, 1);
                    scaled = Math.fma(scaled - baseline, rule.repricingWeight, baseline);
                }
            }
            return Math.clamp(scaled * materialFactor, minimum, maximum);
        }
    }

    record Resolved(AcquisitionBalance curve, double weight, double bandWeight, Map<ResourceLocation, Cost> costs,
                    Map<ResourceLocation, Map<String, StatBands>> bands,
                    Map<ResourceLocation, Map<String, ProfilePosition>> profiles, Set<ResourceLocation> configuredMaterials,
                    Set<ResourceLocation> ingredientAnchors, Optional<UnitQuotes> unitQuotes) {
        Applied forStat(ResourceLocation material, ResourceLocation model, String stat) {
            var cost = costs.get(material);
            var band = Optional.ofNullable(bands.getOrDefault(model, Map.of()).get(stat));
            boolean configured = configuredMaterials.contains(material);
            double authoredFactor = configured ? 1 : band.map(rule -> rule.materialFactors.getOrDefault(material, 1.0)).orElse(1.0);
            double factor = Math.fma(authoredFactor - 1, bandWeight, 1);
            if (cost == null) return new Applied(Optional.empty(), 1, band, bandWeight, Optional.empty(), false, 1,
                    Optional.empty(), factor, 1);
            int powerTier = curve.powerTier(material, cost, configured);
            var statPosition = Optional.ofNullable(cost.statPositions.get(stat));
            var positionedBand = band.filter(rule -> rule.positionRanges.containsKey(Integer.toString(powerTier)));
            var usablePosition = positionedBand.flatMap(rule -> statPosition.or(() -> rule.sharedPosition ? cost.position : Optional.empty()));
            double multiplier = multiplier(cost.tier, stat);
            var profile = profiles.getOrDefault(material, Map.of()).get(stat);
            if (usablePosition.isEmpty() && profile != null && bandWeight > 0 && positionedBand.isPresent()) {
                var tracedCost = cost.traced(cost.basis + "/stock_profile/" + profile.name, cost.position, cost.statPositions);
                return new Applied(Optional.of(tracedCost), multiplier, band, bandWeight, Optional.of(profile.position), false,
                        profile.influence, Optional.empty(), factor, powerTier);
            }
            // The progression tier caps equipment power. Repricing blends from the original material grade.
            int baselineTier = curve.defaults.getOrDefault(material, curve.baselineTier(material, cost.tier));
            if ((baselineTier != powerTier || powerTier != cost.tier) && usablePosition.isEmpty() && bandWeight > 0 && !configured
                    && band.filter(rule -> rule.repricingWeight < 1).isPresent()) {
                var tracedCost = cost.traced(cost.basis + "/blend_from_tier_" + baselineTier, cost.position, cost.statPositions);
                var reference = new PriceReference(baselineTier, multiplier(baselineTier, stat));
                return new Applied(Optional.of(tracedCost), multiplier, band, bandWeight, Optional.empty(), false, 1,
                        Optional.of(reference), factor, powerTier);
            }
            return new Applied(Optional.of(cost), multiplier, band, bandWeight, usablePosition,
                    usablePosition.isPresent() && statPosition.isPresent(), 1, Optional.empty(), factor, powerTier);
        }

        private double multiplier(int tier, String stat) {
            double normalized = (curve.positions.get(tier - 1) - curve.positions.getFirst())
                    / (curve.positions.getLast() - curve.positions.getFirst());
            return 1 + weight * normalized * curve.responses.getOrDefault(stat, 0.0);
        }
    }

    record UnitEstimate(double cost, ResourceLocation recipe) {}

    private int baselineTier(ResourceLocation material, int otherwise) {
        var profile = progression.get(material);
        return profile == null ? defaults.getOrDefault(material, otherwise) : profile.tier();
    }

    int powerTier(ResourceLocation material, Cost quote, boolean configured) {
        return configured ? quote.tier() : Math.min(quote.tier(), baselineTier(material, quote.tier()));
    }

    Resolved resolve(AcquisitionRecipes live, double weight, double bandWeight, Map<ResourceLocation, Cost> configured,
                     List<MaterialInput> inputs, Set<ResourceLocation> knownMaterials) {
        var costs = new HashMap<ResourceLocation, Cost>();
        defaults.forEach((material, tier) -> {
            if (knownMaterials.contains(material)) costs.put(material, new Cost(tier, "material_baseline"));
        });
        progression.forEach((material, profile) -> {
            if (knownMaterials.contains(material)) costs.put(material, profile);
        });
        var stocks = stockMaterials(live, inputs, knownMaterials);
        var fixedIngredients = ingredientAnchors(stocks, costs, knownMaterials);
        Optional<UnitQuotes> unitQuotes = Optional.empty();
        if (weight > 0 || bandWeight > 0) {
            var resolvedSupply = deriveCosts(live, configured, stocks, knownMaterials, costs, fixedIngredients);
            var derived = resolvedSupply.grades();
            unitQuotes = Optional.of(resolvedSupply.units());
            fixedIngredients.forEach((material, price) -> derived.merge(material, price,
                    (recipe, fixed) -> fixed.tier() < recipe.tier() ? fixed : recipe));
            derived.forEach((material, resolved) -> {
                var baseline = costs.get(material);
                if (baseline != null && baseline.tier == powerTier(material, resolved, false)
                        && (baseline.position.isPresent() || !baseline.statPositions.isEmpty())) {
                    resolved = resolved.traced(resolved.basis + "/" + baseline.basis, baseline.position, baseline.statPositions);
                }
                costs.put(material, resolved);
            });
            quoteAliases.forEach((alias, source) -> {
                if (!knownMaterials.contains(alias) || configured.containsKey(alias) || costs.containsKey(alias)) return;
                var price = configured.getOrDefault(source, derived.get(source));
                if (price != null && (configured.containsKey(source) || !price.basis().startsWith("ingredient_tier/"))) {
                    costs.put(alias, price.traced(price.basis() + "/equivalent_stock/" + source, Optional.empty(), Map.of()));
                }
            });
        }
        configured.forEach((id, cost) -> { if (knownMaterials.contains(id)) costs.put(id, cost); });
        var bands = new HashMap<ResourceLocation, Map<String, StatBands>>();
        for (var group : powerBands) for (var model : group.models) bands.put(model, Map.copyOf(group.stats));
        var profiles = new HashMap<ResourceLocation, Map<String, ProfilePosition>>();
        stockProfiles.forEach((stat, set) -> set.profiles.forEach((name, profile) -> {
            for (var material : profile.materials) {
                var cost = costs.get(material);
                if (cost == null || configured.containsKey(material)) continue;
                double influence = set.tierInfluence.getOrDefault(Integer.toString(powerTier(material, cost, false)), 0.0);
                if (influence > 0) profiles.computeIfAbsent(material, ignored -> new HashMap<>())
                        .put(stat, new ProfilePosition(name, profile.position, influence));
            }
        }));
        profiles.replaceAll((material, stats) -> Map.copyOf(stats));
        return new Resolved(this, weight, bandWeight, Map.copyOf(costs), Map.copyOf(bands), Map.copyOf(profiles),
                Set.copyOf(configured.keySet()), Set.copyOf(fixedIngredients.keySet()), unitQuotes);
    }

    private static Map<AcquisitionResource, ResourceLocation> stockMaterials(AcquisitionRecipes live, List<MaterialInput> inputs,
                                                                             Set<ResourceLocation> knownMaterials) {
        // A data-only catalog has no registered stock or optional mod providers.
        if (inputs.isEmpty()) return Map.of();
        var candidates = new java.util.TreeMap<ResourceLocation, List<MaterialInput>>();
        for (var input : inputs) {
            var candidatesForRule = new HashSet<>(input.items());
            for (var tag : input.tags()) candidatesForRule.addAll(live.tags().getOrDefault(tag, Set.of()));
            for (var item : candidatesForRule) {
                if (BuiltInRegistries.ITEM.containsKey(item) && input.acceptsDefaultState(item))
                    candidates.computeIfAbsent(item, unused -> new ArrayList<>()).add(input);
            }
        }
        var byStock = new java.util.TreeMap<AcquisitionResource, ResourceLocation>();
        candidates.forEach((item, rules) -> {
            var selected = MaterialReload.selectedInputs(rules, item).stream().map(MaterialInput::material).distinct().toList();
            if (selected.size() == 1) byStock.put(AcquisitionResource.item(item), selected.getFirst());
        });
        if (net.neoforged.fml.ModList.get().isLoaded("apotheosis")) {
            byStock.putAll(ApotheosisGemInputs.costBindings(inputs,live.tags(),knownMaterials));
        }
        return byStock;
    }

    private Map<ResourceLocation, Cost> ingredientAnchors(Map<AcquisitionResource, ResourceLocation> stocks,
                                                         Map<ResourceLocation, Cost> baselines, Set<ResourceLocation> knownMaterials) {
        var result = new HashMap<ResourceLocation, Cost>();
        stocks.forEach((stock, material) -> {
            if (stock.kind() != AcquisitionResource.Kind.ITEM || !knownMaterials.contains(material) || productionFirst.contains(material)) return;
            var tier = ingredients.get(stock.id());
            var baseline = baselines.get(material);
            // A fixed ingredient can establish the stock price across aliases. Preserve a deliberately different material grade.
            if (tier != null && (baseline == null || baseline.tier() == tier)) {
                var price = new Cost(tier, "ingredient_tier/" + stock.id());
                result.merge(material, price, (first, next) -> next.tier() < first.tier() ? next : first);
            }
        });
        return result;
    }

    private record ResolvedSupply(Map<ResourceLocation, Cost> grades, UnitQuotes units) {}

    private ResolvedSupply deriveCosts(AcquisitionRecipes live, Map<ResourceLocation, Cost> configured,
                                                   Map<AcquisitionResource, ResourceLocation> byStock, Set<ResourceLocation> knownMaterials,
                                                   Map<ResourceLocation, Cost> baselines, Map<ResourceLocation, Cost> fixedIngredients) {
        var fallback = new HashMap<AcquisitionResource, Integer>();
        ingredientTags.forEach((tag, tier) -> live.tags().getOrDefault(tag, Set.of())
                .forEach(item -> fallback.merge(AcquisitionResource.item(item), tier, Math::max)));
        var authoritative = new HashMap<AcquisitionResource, Price>();
        ingredients.forEach((id, tier) -> authoritative.put(AcquisitionResource.item(id), new Price(tier, null, 1)));
        fluidSources.forEach((id, source) -> authoritative.put(new AcquisitionResource(AcquisitionResource.Kind.FLUID, id), source.price()));
        chemicalSources.forEach((id, source) -> authoritative.put(new AcquisitionResource(AcquisitionResource.Kind.CHEMICAL, id), source.price()));
        var productionStocks = new HashSet<AcquisitionResource>();
        byStock.forEach((stock, material) -> {
            var explicit = configured.get(material);
            var baseline = baselines.get(material);
            if (explicit != null) authoritative.put(stock, new Price(explicit.tier, null, explicit.unitCost.orElse(1.0)));
            else {
                if (productionFirst.contains(material)) productionStocks.add(stock);
                if (baseline != null) fallback.put(stock, baseline.tier);
            }
        });

        for (var resource : live.routes().keySet()) {
            if (resource.kind() != AcquisitionResource.Kind.COPY_MASTER || !resource.id().getPath().startsWith("item/")) continue;
            var original = AcquisitionResource.item(resource.id().withPath(resource.id().getPath().substring("item/".length())));
            var source = authoritative.get(original);
            if (source != null) authoritative.put(resource, source);
            var preset = fallback.get(original);
            if (preset != null) fallback.put(resource, preset);
        }
        var derived = new HashMap<ResourceLocation, Cost>();
        var anchored = new HashMap<ResourceLocation, Cost>();
        var candidatesByOutput = new HashMap<AcquisitionResource, List<AcquisitionRecipes.Route>>();
        live.routes().forEach((item, routes) -> {
            var material = item.kind() == AcquisitionResource.Kind.ITEM ? byStock.get(item) : null;
            candidatesByOutput.put(item, routes.stream().filter(route -> route.outputs().size() == 1 || material != null
                    && route.outputs().stream().allMatch(output -> material.equals(byStock.get(AcquisitionResource.item(output.id()))))).toList());
        });
        // Reversibility depends on the loaded recipes and material identities, not the
        // anchors temporarily withheld during proof or the price requested by the UI.
        var exchanges = exchanges(candidatesByOutput,byStock);
        var units = new UnitQuotes(candidatesByOutput, authoritative, fallback, productionStocks, byStock,exchanges);
        var production = proveProductionStocks(candidatesByOutput, authoritative, fallback, productionStocks, exchanges);
        authoritative.putAll(production);
        var search = new Search(candidatesByOutput, authoritative, fallback, exchanges, false);
        byStock.forEach((stock, material) -> {
            if (!configured.containsKey(material) && knownMaterials.contains(material)) {
                var fixed = fixedIngredients.get(material);
                if (fixed != null && fixed.tier() == 1) return;
                var tier = stock.kind()==AcquisitionResource.Kind.ITEM ? ingredients.get(stock.id()) : null;
                if (tier != null && !baselines.containsKey(material)) {
                    anchored.merge(material, new Cost(tier, "ingredient_tier/" + stock.id()),
                            (first, next) -> next.tier < first.tier ? next : first);
                }
                var price = productionStocks.contains(stock) ? production.get(stock) : search.price(stock);
                if (price != null && price.route() != null) {
                    var basis = stock.kind()!=AcquisitionResource.Kind.ITEM ? "variant_recipe/" + stock.id() + "/" + price.route().id()
                            : price.route().machine() ? "machine_recipe/" + price.route().id()
                            : "direct_recipe/" + stock.id() + "/" + price.route().id();
                    if (price.route().usageTicks() > 0) basis += "/per_tick_" + price.route().usageTicks();
                    if (price.route().variableYield()) basis += "/expected_" + Double.toString(price.route().expectedProducts());
                    if (!price.route().conditions().isEmpty()) basis += "/" + price.route().conditions();
                    var recipePrice = new Cost(price.tier(), basis);
                    derived.merge(material, recipePrice, (old, next) -> next.tier < old.tier || next.tier == old.tier
                            && old.basis.startsWith("machine_recipe/") && !next.basis.startsWith("machine_recipe/") ? next : old);
                }
            }
        });
        anchored.forEach(derived::putIfAbsent);
        return new ResolvedSupply(derived, units);
    }

    private static Map<AcquisitionResource, Price> proveProductionStocks(
            Map<AcquisitionResource, List<AcquisitionRecipes.Route>> recipes, Map<AcquisitionResource, Price> authoritative,
            Map<AcquisitionResource, Integer> fallback, Set<AcquisitionResource> requested,
            Set<AcquisitionRecipes.Route> exchanges) {
        var targets = new HashSet<>(requested);
        targets.retainAll(recipes.keySet());
        if (targets.isEmpty()) return Map.of();
        var inputs = new HashMap<>(authoritative);
        var estimates = new HashMap<>(fallback);
        for (var stock : requested) {
            inputs.remove(stock);
            estimates.remove(stock);
            if (stock.kind() == AcquisitionResource.Kind.ITEM) {
                var copy = new AcquisitionResource(AcquisitionResource.Kind.COPY_MASTER,
                        stock.id().withPrefix("item/"));
                inputs.remove(copy);
                estimates.remove(copy);
            }
        }
        // Prove each selected stock without its own preset or the presets of the other selected stocks.
        // Publish the results once, so common ingredients can bound the ordinary downstream search again.
        return new Search(recipes, inputs, estimates, exchanges, false).proveProduction(targets);
    }

    static final class UnitQuotes {
        private final Map<AcquisitionResource, List<AcquisitionRecipes.Route>> recipes;
        private final Map<AcquisitionResource, Price> roots;
        private final Map<AcquisitionResource, Integer> fallback;
        private final Set<AcquisitionResource> productionStocks;
        private final Set<AcquisitionRecipes.Route> exchanges;
        private final Map<AcquisitionResource, ResourceLocation> stocks;
        private final Map<ResourceLocation, Optional<UnitEstimate>> estimates = new HashMap<>();
        private Search search;

        private UnitQuotes(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> recipes, Map<AcquisitionResource, Price> roots,
                           Map<AcquisitionResource, Integer> fallback, Set<AcquisitionResource> productionStocks,
                           Map<AcquisitionResource, ResourceLocation> stocks, Set<AcquisitionRecipes.Route> exchanges) {
            this.recipes = recipes;
            this.roots = Map.copyOf(roots);
            this.fallback = fallback;
            this.productionStocks = productionStocks;
            this.exchanges = exchanges;
            this.stocks = stocks;
        }

        synchronized Optional<UnitEstimate> estimate(ResourceLocation material, int tier) {
            return estimates.computeIfAbsent(material, id -> calculate(id, tier));
        }

        private Optional<UnitEstimate> calculate(ResourceLocation material, int tier) {
            if (search == null) {
                var inputs = new HashMap<>(roots);
                var baselines = new HashMap<>(fallback);
                for (var stock : productionStocks) {
                    if (!recipes.containsKey(stock)) continue;
                    inputs.remove(stock);
                    baselines.remove(stock);
                    if (stock.kind() == AcquisitionResource.Kind.ITEM) {
                        var copy = new AcquisitionResource(AcquisitionResource.Kind.COPY_MASTER, stock.id().withPrefix("item/"));
                        inputs.remove(copy);
                        baselines.remove(copy);
                    }
                }
                search = new Search(recipes, inputs, baselines, exchanges, true);
            }
            Price best = null;
            for (var stock : stocks.entrySet()) {
                if (!stock.getValue().equals(material)) continue;
                var price = search.price(stock.getKey());
                if (price != null && price.route() != null && price.tier() <= tier
                        && betterItem(price.tier(), price.route(), price.costPerProduct(), best)) best = price;
            }
            return best == null ? Optional.empty() : Optional.of(new UnitEstimate(best.costPerProduct(), best.route().id()));
        }
    }

    record Price(int tier, AcquisitionRecipes.Route route, double costPerProduct) {}

    private record SearchKey(AcquisitionResource resource, int remainingDepth, BlockedPath blocked) {}

    record Cycle(int component, int index, BitSet oneStep, BitSet twoSteps) {}

    private static final class BlockedPath {
        private static final BlockedPath EMPTY = new BlockedPath(new int[0]);
        private final int[] members;
        private final int hash;

        private BlockedPath(int[] members) {
            this.members = members;
            this.hash = Arrays.hashCode(members);
        }

        private boolean contains(int index) { return Arrays.binarySearch(members, index) >= 0; }

        private BlockedPath add(int index) {
            int position = -Arrays.binarySearch(members, index) - 1;
            int[] added = new int[members.length + 1];
            System.arraycopy(members, 0, added, 0, position);
            added[position] = index;
            System.arraycopy(members, position, added, position + 1, members.length - position);
            return new BlockedPath(added);
        }

        private BlockedPath restrict(BitSet nearby) {
            int count = 0;
            for (int index : members) if (nearby.get(index)) count++;
            if (count == members.length) return this;
            if (count == 0) return EMPTY;
            int[] restricted = new int[count];
            int position = 0;
            for (int index : members) if (nearby.get(index)) restricted[position++] = index;
            return new BlockedPath(restricted);
        }

        @Override public int hashCode() { return hash; }

        @Override public boolean equals(Object other) {
            return this == other || other instanceof BlockedPath path && hash == path.hash && Arrays.equals(members, path.members);
        }
    }

    private static final class SearchFrame {
        private final Price[] bestOutputs = new Price[MAX_TIER];
        private final Price[] bestInputs = new Price[MAX_TIER];
        private final int[] stages = new int[MAX_TIER];
        private final double[] amounts = new double[MAX_TIER];
    }

    record TierBounds(Map<AcquisitionResource, Integer> resources, Map<AcquisitionRecipes.Route, Integer> routes) {}

    static final class Search {
        static final int MAX_DEPTH = 8;
        private final Map<AcquisitionResource, List<AcquisitionRecipes.Route>> recipes;
        private final Map<AcquisitionResource, Price> authoritative;
        private final Map<AcquisitionResource, Integer> fallback;
        private final Set<AcquisitionRecipes.Route> stockExchanges;
        private Map<AcquisitionResource, Cycle> cycles;
        private final TierBounds bounds;
        private AcquisitionWorkBounds work;
        private final Map<AcquisitionRecipes.Input,List<AcquisitionResource>> tierOrderedInputs;
        private final Map<AcquisitionResource,Boolean> installedMachineProducts = new HashMap<>();
        private Map<SearchKey, List<Price>> cache = new HashMap<>();
        private SearchFrame[] frames = frames();
        private Map<SearchKey, List<Price>> installationCache;
        private SearchFrame[] installationFrames;
        private final boolean trackWork;
        private boolean pricingInstallation;
        private Map<AcquisitionResource, Price> provenProducts;
        private Map<AcquisitionResource, List<Price>> previousWave;

        Search(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> candidates, Map<AcquisitionResource, Price> authoritative,
               Map<AcquisitionResource, Integer> fallback) {
            this(candidates, authoritative, fallback, Map.of());
        }

        Search(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> candidates, Map<AcquisitionResource, Price> authoritative,
               Map<AcquisitionResource, Integer> fallback, Map<AcquisitionResource, ResourceLocation> stocks) {
            this(candidates, authoritative, fallback, stocks, true);
        }

        private Search(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> candidates, Map<AcquisitionResource, Price> authoritative,
                       Map<AcquisitionResource, Integer> fallback, Map<AcquisitionResource, ResourceLocation> stocks, boolean trackWork) {
            this(candidates,authoritative,fallback,exchanges(candidates,stocks),trackWork);
        }

        private Search(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> candidates, Map<AcquisitionResource, Price> authoritative,
                       Map<AcquisitionResource, Integer> fallback, Set<AcquisitionRecipes.Route> exchanges, boolean trackWork) {
            this.stockExchanges = exchanges;
            this.recipes = sourcedRoutes(candidates, authoritative.keySet(), fallback.keySet(), exchanges);
            this.authoritative = authoritative;
            this.fallback = fallback;
            this.bounds = tierBounds(recipes, authoritative, fallback);
            this.trackWork = trackWork;
            this.tierOrderedInputs = new IdentityHashMap<>();
        }

        Price price(AcquisitionResource item) {
            // The breadth-first production proof never walks a recursive path.
            if (cycles == null) {
                cycles = cycles(recipes);
                if (trackWork) work = new AcquisitionWorkBounds(recipes,authoritative,fallback,cycles);
            }
            var options = estimate(item, this, MAX_DEPTH, -1, BlockedPath.EMPTY);
            var result = options.isEmpty() ? null : options.getFirst();
            if (result != null || !recipes.containsKey(item)) return result;
            if (provenProducts == null) provenProducts = proveBatches();
            return provenProducts.get(item);
        }

        private Search(Search source) {
            recipes = source.recipes;
            authoritative = source.authoritative;
            fallback = source.fallback;
            bounds = source.bounds;
            trackWork = source.trackWork;
            tierOrderedInputs = source.tierOrderedInputs;
            stockExchanges = source.stockExchanges;
            cycles = Map.of();
            pricingInstallation = true;
            previousWave = new HashMap<>();
            authoritative.forEach((key, value) -> previousWave.put(key, List.of(value)));
            fallback.forEach((key, tier) -> previousWave.putIfAbsent(key, List.of(new Price(tier, null, 1))));
        }

        /** Prove long recipe chains from already available inputs, one complete production step at a time. */
        private Map<AcquisitionResource, Price> proveBatches() {
            var proof = new Search(this);
            var pending = new HashSet<>(recipes.keySet());
            pending.removeAll(authoritative.keySet());
            var proven = new HashMap<AcquisitionResource, Price>();
            while (!pending.isEmpty()) {
                var next = new HashMap<AcquisitionResource, List<Price>>();
                for (var output : pending) {
                    var prices = estimate(output, proof, 0, -1, BlockedPath.EMPTY);
                    // A baseline supplies an estimate, but only a proved recipe establishes stock for compression.
                    if (prices.isEmpty() || prices.getFirst().route() == null) continue;
                    next.put(output, prices);
                    proven.put(output, prices.getFirst());
                }
                if (next.isEmpty()) break;
                // Publishing a whole wave at once prevents a returned tool or reversible recipe
                // from establishing its own source, regardless of registry iteration order.
                proof.previousWave.putAll(next);
                pending.removeAll(next.keySet());
                proof.cache.clear();
            }
            return proven;
        }

        private Map<AcquisitionResource, Price> proveProduction(Set<AcquisitionResource> targets) {
            var proof = new Search(this);
            var consumers = new HashMap<AcquisitionResource, Set<AcquisitionResource>>();
            var pending = new HashSet<>(recipes.keySet());
            pending.removeAll(authoritative.keySet());
            for (var output : pending) {
                for (var route : recipes.get(output)) for (var input : route.inputs()) for (var ingredient : input.resources()) {
                    consumers.computeIfAbsent(ingredient, unused -> new HashSet<>()).add(output);
                }
            }
            while (!pending.isEmpty()) {
                var next = new HashMap<AcquisitionResource, List<Price>>();
                for (var output : pending) {
                    var prices = estimate(output, proof, 0, -1, BlockedPath.EMPTY);
                    if (prices.isEmpty() || prices.getFirst().route() == null) continue;
                    var previous = proof.previousWave.get(output);
                    // A real batch can replace a preset, and a later cheaper tier can replace the first batch.
                    // Equal-tier rewrites could otherwise let a reversible recipe replace its own source.
                    if (previous == null || previous.getFirst().route() == null
                            || prices.getFirst().tier() < previous.getFirst().tier()) next.put(output, prices);
                }
                proof.previousWave.putAll(next);
                proof.cache.clear();
                pending.clear();
                for (var output : next.keySet()) {
                    var uses = consumers.get(output);
                    if (uses != null) pending.addAll(uses);
                }
            }
            var result = new HashMap<AcquisitionResource, Price>();
            for (var output : targets) {
                var prices = proof.previousWave.get(output);
                if (prices != null && prices.getFirst().route() != null) result.put(output, prices.getFirst());
            }
            return result;
        }

        private static SearchFrame[] frames() {
            var frames = new SearchFrame[MAX_DEPTH + 1];
            Arrays.setAll(frames, unused -> new SearchFrame());
            return frames;
        }

        private List<Price> independentBatch(AcquisitionResource item, int component, boolean retained) {
            if (pricingInstallation) return List.of();
            var cycle = cycles.get(item);
            if (cycle != null && cycle.component() == component || !bounds.resources().containsKey(item)) return List.of();
            if (!retained && (item.kind() != AcquisitionResource.Kind.ITEM || !installedMachineProducts.computeIfAbsent(item, resource ->
                    recipes.getOrDefault(resource,List.of()).stream()
                            .anyMatch(route -> route.machine() && route.inputs().stream().anyMatch(AcquisitionRecipes.Input::retained))))) return List.of();
            if (installationFrames == null) {
                installationFrames = frames();
                installationCache = new HashMap<>();
            }
            // Prove the installation or the product of an installed machine as a separate batch.
            var previousCache = cache;
            var previousFrames = frames;
            cache = installationCache;
            frames = installationFrames;
            pricingInstallation = true;
            try {
                return estimate(item, this, MAX_DEPTH, -1, BlockedPath.EMPTY);
            } finally {
                cache = previousCache;
                frames = previousFrames;
                pricingInstallation = false;
            }
        }

        private int tierFloor(AcquisitionResource resource) {
            return bounds.resources().getOrDefault(resource,1);
        }

        private List<AcquisitionResource> orderedInputs(AcquisitionRecipes.Input input,boolean tierOnly) {
            if (!tierOnly || input.resources().size() == 1) return input.resources();
            // Retained stock and ordinary items need only the cheapest attainable tier.
            return tierOrderedInputs.computeIfAbsent(input,key ->
                    key.resources().stream().sorted(Comparator.comparingInt(this::tierFloor)).toList());
        }
    }

    private static Map<AcquisitionResource, Cycle> cycles(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> recipes) {
        var groups = new HashMap<Integer, List<AcquisitionResource>>();
        AcquisitionComponents.cyclic(recipes).forEach((resource, component) ->
                groups.computeIfAbsent(component, unused -> new ArrayList<>()).add(resource));
        var result = new HashMap<AcquisitionResource, Cycle>();
        groups.forEach((component, members) -> {
            var indexed = new HashMap<AcquisitionResource, Integer>();
            for (var member : members) indexed.put(member, indexed.size());
            var oneStep = new BitSet[members.size()];
            indexed.forEach((resource, index) -> {
                var nearby = new BitSet();
                for (var route : recipes.get(resource)) for (var input : route.inputs()) for (var dependency : input.resources()) {
                    var member = indexed.get(dependency);
                    if (member != null) nearby.set(member);
                }
                oneStep[index] = nearby;
            });
            indexed.forEach((resource, index) -> {
                var neighbors = oneStep[index];
                var twoSteps = (BitSet) neighbors.clone();
                for (int neighbor = neighbors.nextSetBit(0); neighbor >= 0; neighbor = neighbors.nextSetBit(neighbor + 1)) {
                    twoSteps.or(oneStep[neighbor]);
                }
                result.put(resource, new Cycle(component, index, neighbors, twoSteps));
            });
        });
        return result;
    }

    private static final class PendingRoute {
        final AcquisitionResource output;
        final AcquisitionRecipes.Route route;
        int remaining;

        PendingRoute(AcquisitionResource output, AcquisitionRecipes.Route route) {
            this.output = output;
            this.route = route;
            this.remaining = route.inputs().size();
        }
    }

    private static final class PendingInput {
        final PendingRoute route;
        int remaining;

        PendingInput(PendingRoute route, AcquisitionRecipes.Input input) {
            this.route = route;
            remaining = input.distinct() ? input.count() : 1;
        }
    }

    /** Every process has a nonnegative tier increment. The last required input to arrive
     * in ascending tier order fixes the route's optimistic lower bound. Actual quotes
     * still check installation, cycles, provenance, expected yield and per-unit costs. */
    static TierBounds tierBounds(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> recipes,
            Map<AcquisitionResource, Price> authoritative, Map<AcquisitionResource, Integer> fallback) {
        var tiers = new HashMap<>(fallback);
        authoritative.forEach((resource, price) -> tiers.put(resource, price.tier()));
        var floors = new IdentityHashMap<AcquisitionRecipes.Route, Integer>();
        var consumers = new HashMap<AcquisitionResource,List<PendingInput>>();
        for (var entry : recipes.entrySet()) {
            for (var route : entry.getValue()) {
                if (route.inputs().isEmpty()) {
                    int tier = recipeTier(1,route);
                    floors.put(route,tier);
                    tiers.merge(entry.getKey(),tier,Math::min);
                    continue;
                }
                floors.put(route,MAX_TIER + 1);
                var pending = new PendingRoute(entry.getKey(),route);
                for (var input : route.inputs()) {
                    var need = new PendingInput(pending,input);
                    for (var option : input.resources())
                        consumers.computeIfAbsent(option, unused -> new ArrayList<>()).add(need);
                }
            }
        }
        var queues = new ArrayList<ArrayDeque<AcquisitionResource>>(MAX_TIER);
        for (int i=0; i<MAX_TIER; i++) queues.add(new ArrayDeque<>());
        tiers.forEach((resource,tier) -> queues.get(tier-1).add(resource));
        for (int tier=1; tier<=MAX_TIER; tier++) {
            var queue = queues.get(tier-1);
            while (!queue.isEmpty()) {
                var uses = consumers.remove(queue.remove());
                if (uses == null) continue; // Superseded higher tier or terminal product.
                for (var input : uses) {
                    if (input.remaining == 0 || --input.remaining != 0) continue;
                    var pending = input.route;
                    if (--pending.remaining != 0) continue;
                    int candidate = recipeTier(tier,pending.route);
                    floors.put(pending.route,candidate);
                    if (candidate < tiers.getOrDefault(pending.output,MAX_TIER+1)) {
                        tiers.put(pending.output,candidate);
                        queues.get(candidate-1).add(pending.output);
                    }
                }
            }
        }
        return new TierBounds(tiers, floors);
    }

    private static Set<AcquisitionRecipes.Route> exchanges(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> recipes,
                                                          Map<AcquisitionResource, ResourceLocation> stocks) {
        var exchanges = Collections.newSetFromMap(new IdentityHashMap<AcquisitionRecipes.Route,Boolean>());
        recipes.forEach((output,routes) -> {
            if (output.kind() == AcquisitionResource.Kind.ITEM) {
                for (var route : routes) if (compression(route,output,recipes,stocks)) exchanges.add(route);
            }
        });
        return exchanges;
    }

    private static Map<AcquisitionResource, List<AcquisitionRecipes.Route>> sourcedRoutes(
            Map<AcquisitionResource, List<AcquisitionRecipes.Route>> candidates,
            Set<AcquisitionResource> authoritative, Set<AcquisitionResource> fallback,
            Set<AcquisitionRecipes.Route> stockExchanges) {
        var reachable = new HashSet<>(authoritative);
        reachable.addAll(fallback);
        var supplied = new HashSet<>(authoritative);
        var remaining = new ArrayList<PendingRoute>();
        for (var entry : candidates.entrySet()) {
            var output = entry.getKey();
            if (authoritative.contains(output)) continue;
            for (var route : entry.getValue()) remaining.add(new PendingRoute(output,route));
        }
        var sourced = new HashMap<AcquisitionResource, List<AcquisitionRecipes.Route>>();
        boolean expanded;
        do {
            expanded = false;
            int unresolved = 0;
            for (var pending : remaining) {
                boolean exchange = stockExchanges.contains(pending.route);
                // Availability only grows within this proof. Remember the first unmet
                // input so the next wave does not scan every tag of every recipe again.
                var inputs = pending.route.inputs();
                while (pending.remaining > 0) {
                    var input = inputs.get(inputs.size()-pending.remaining);
                    var available = exchange && !input.retained() ? supplied : reachable;
                    int required = input.distinct() ? input.count() : 1;
                    for (var option : input.resources()) {
                        if (available.contains(option) && --required == 0) break;
                    }
                    if (required > 0) break;
                    pending.remaining--;
                }
                if (pending.remaining == 0) {
                    sourced.computeIfAbsent(pending.output,unused -> new ArrayList<>()).add(pending.route);
                    expanded |= reachable.add(pending.output);
                    expanded |= supplied.add(pending.output);
                } else {
                    remaining.set(unresolved++,pending);
                }
            }
            remaining.subList(unresolved,remaining.size()).clear();
        } while (expanded && !remaining.isEmpty());
        // Preserve recipe ordering when two reachable routes have the same tier and yield.
        sourced.replaceAll((output, routes) -> routes.stream().sorted(java.util.Comparator.comparing(AcquisitionRecipes.Route::id)).toList());
        return sourced;
    }

    private static List<Price> estimate(AcquisitionResource item, Search search, int remainingDepth, int parentComponent,
                                        BlockedPath ancestors) {
        var direct = search.authoritative.get(item);
        if (direct != null) return List.of(direct);
        if (remainingDepth < 0) return search.previousWave == null ? List.of() : search.previousWave.getOrDefault(item, List.of());
        var routes = search.recipes.get(item);
        if (routes == null) return fallbackPrice(item, search.fallback);
        var cycle = search.cycles.get(item);
        int component = cycle == null ? -1 : cycle.component();
        // A dependency in another component cannot lead back to any ancestor of this path.
        var blocked = BlockedPath.EMPTY;
        if (cycle != null && component == parentComponent && ancestors != BlockedPath.EMPTY) {
            if (ancestors.contains(cycle.index())) return List.of();
            // Only ancestors that may be reached before the search limit can affect this result.
            blocked = search.work != null && remainingDepth > 0 && remainingDepth < Search.MAX_DEPTH
                    ? ancestors.restrict(search.work.reachable(item,remainingDepth))
                    : switch (remainingDepth) {
                case 0 -> BlockedPath.EMPTY;
                case 1 -> ancestors.restrict(cycle.oneStep());
                case 2 -> ancestors.restrict(cycle.twoSteps());
                default -> ancestors;
            };
        }
        var key = new SearchKey(item, remainingDepth, blocked);
        var previous = search.cache.get(key);
        if (previous != null) return previous;
        var nextAncestors = cycle == null || remainingDepth == 0 ? BlockedPath.EMPTY : blocked.add(cycle.index());
        // Recursive calls always have less depth, so each active call owns its working arrays.
        var frame = search.frames[remainingDepth];
        var bestOutputs = frame.bestOutputs;
        var bestInputs = frame.bestInputs;
        var stages = frame.stages;
        var amounts = frame.amounts;
        boolean keepYieldOptions = search.trackWork && item.kind() != AcquisitionResource.Kind.ITEM;
        if (keepYieldOptions) Arrays.fill(bestOutputs, null);
        Price bestItem = null;
        routesLoop: for (var route : routes) {
            double minimumCost = search.work==null ? 0 : search.work.minimum(route,remainingDepth);
            if (minimumCost==Double.POSITIVE_INFINITY) continue;
            if (bestItem != null && !betterItem(search.bounds.routes().getOrDefault(route, MAX_TIER + 1), route, minimumCost, bestItem)) continue;
            boolean stockExchange = search.stockExchanges.contains(route);
            Arrays.fill(stages, route.operationUnits() == 0 ? 0 : 1);
            Arrays.fill(amounts, search.trackWork ? route.operationUnits() : 0);
            var ordered = search.work==null ? route.inputs() : search.work.inputs(route);
            for (var ingredient : ordered) {
                if (ingredient.distinct()) {
                    if (!addDistinctInputs(ingredient, search, remainingDepth - 1, component, nextAncestors, stages, amounts)) continue routesLoop;
                    continue;
                }
                Arrays.fill(bestInputs, null);
                int bestInputTier = MAX_TIER + 1;
                boolean compareWork = search.trackWork && !ingredient.retained();
                boolean earliestTier = !compareWork || ingredient.onlyOrdinaryItems();
                for (var dependency : search.orderedInputs(ingredient, earliestTier)) {
                    if (earliestTier && bestInputTier <= MAX_TIER) {
                        if (!compareWork && bestInputTier == 1) break;
                        int floor = search.tierFloor(dependency);
                        if (floor > bestInputTier || !compareWork && floor == bestInputTier) break;
                    }
                    // A proven tier-one input cannot be improved by an equal or dearer
                    // alternative from the same cycle. Cross-component installations can
                    // be proved outside this path and must still be considered.
                    if (bestInputTier==1 && compareWork && earliestTier && search.work!=null
                            && AcquisitionWorkBounds.sameComponent(cycle,search.cycles.get(dependency))
                            && search.work.lower(dependency,remainingDepth)>=bestInputs[0].costPerProduct()) continue;
                    var prices = estimate(dependency, search, remainingDepth - 1, component, nextAncestors);
                    if (prices.isEmpty()) prices = search.independentBatch(dependency, component, ingredient.retained());
                    for (var price : prices) {
                        if (stockExchange && !ingredient.retained() && price.route() == null && !search.authoritative.containsKey(dependency)) continue;
                        bestInputTier = Math.min(bestInputTier, price.tier());
                        int index = price.tier() - 1;
                        var previousInput = bestInputs[index];
                        if (previousInput == null || cheaperInput(price, previousInput, !compareWork)) bestInputs[index] = price;
                    }
                }
                if (bestInputTier > MAX_TIER || bestItem != null
                        && !betterItem(Math.min(MAX_TIER, bestInputTier + route.process()), route, minimumCost, bestItem)) continue routesLoop;
                Price input = null;
                for (int cap = 0; cap < MAX_TIER; cap++) {
                    var candidate = bestInputs[cap];
                    if (candidate != null && (input == null || cheaperInput(candidate, input, !compareWork))) input = candidate;
                    if (stages[cap] < 0) continue;
                    if (input == null) stages[cap] = -1;
                    else {
                        stages[cap] = Math.max(stages[cap], input.tier());
                        if (compareWork) amounts[cap] += ingredient.expectedCount() * input.costPerProduct();
                    }
                }
                if (stages[MAX_TIER - 1] < 0) break;
            }
            for (int cap = 0; cap < MAX_TIER; cap++) {
                if (stages[cap] < 1) continue;
                double costPerProduct = amounts[cap] / route.expectedProducts();
                if (!Double.isFinite(costPerProduct)) continue;
                int tier = recipeTier(stages[cap], route);
                if (!keepYieldOptions) {
                    if (betterItem(tier, route, costPerProduct, bestItem)) bestItem = new Price(tier, route, costPerProduct);
                    continue;
                }
                var current = bestOutputs[tier - 1];
                if (betterItem(tier, route, costPerProduct, current)) {
                    bestOutputs[tier - 1] = new Price(tier, route, costPerProduct);
                }
            }
        }
        if (!keepYieldOptions) {
            var resolved = bestItem == null ? fallbackPrice(item, search.fallback) : List.of(bestItem);
            search.cache.put(key, resolved);
            return resolved;
        }
        var options = new ArrayList<Price>();
        double bestCost = Double.POSITIVE_INFINITY;
        // Keep later routes when their higher yield can reduce a downstream batch's cost.
        for (var price : bestOutputs) {
            if (price != null && price.costPerProduct() < bestCost) {
                options.add(price);
                bestCost = price.costPerProduct();
            }
        }
        var resolved = options.isEmpty() ? fallbackPrice(item, search.fallback) : List.copyOf(options);
        search.cache.put(key, resolved);
        return resolved;
    }

    private static boolean cheaperInput(Price next, Price previous, boolean retained) {
        return !retained && next.costPerProduct() != previous.costPerProduct()
                ? next.costPerProduct() < previous.costPerProduct() : next.tier() < previous.tier();
    }

    private static boolean betterItem(int tier, AcquisitionRecipes.Route route, double costPerProduct, Price current) {
        if (current == null || tier < current.tier()) return true;
        if (tier > current.tier()) return false;
        if (costPerProduct != current.costPerProduct()) return costPerProduct < current.costPerProduct();
        if (current.route().machine() != route.machine()) return !route.machine();
        return current.route().variableYield() && !route.variableYield();
    }

    private static boolean addDistinctInputs(AcquisitionRecipes.Input ingredient, Search search, int depth, int component,
                                             BlockedPath path, int[] stages, double[] amounts) {
        if (!search.trackWork) {
            int tier = distinctTier(ingredient, dependency -> {
                var prices = estimate(dependency, search, depth, component, path);
                return prices.isEmpty() ? MAX_TIER + 1 : prices.getFirst().tier();
            });
            for (int cap = 0; cap < MAX_TIER; cap++) {
                if (stages[cap] >= 0) stages[cap] = tier > cap + 1 ? -1 : Math.max(stages[cap], tier);
            }
            return stages[MAX_TIER - 1] >= 0;
        }
        var choices = new ArrayList<List<Price>>();
        for (var resource : ingredient.resources()) {
            var prices = estimate(resource, search, depth, component, path);
            if (!prices.isEmpty()) choices.add(prices);
        }
        if (choices.size() < ingredient.count()) return false;
        for (int cap = 0; cap < MAX_TIER; cap++) {
            if (stages[cap] < 0) continue;
            var affordable = new ArrayList<Price>();
            for (var prices : choices) {
                Price best = null;
                for (var price : prices) {
                    if (price.tier() > cap + 1) break;
                    if (best == null || cheaperInput(price, best, ingredient.retained())) best = price;
                }
                if (best != null) affordable.add(best);
            }
            if (affordable.size() < ingredient.count()) {
                stages[cap] = -1;
                continue;
            }
            affordable.sort(ingredient.retained() ? Comparator.comparingInt(Price::tier)
                    : Comparator.comparingDouble(Price::costPerProduct).thenComparingInt(Price::tier));
            double unitsPerKind = ingredient.expectedCount() / ingredient.count();
            for (int index = 0; index < ingredient.count(); index++) {
                var price = affordable.get(index);
                stages[cap] = Math.max(stages[cap], price.tier());
                if (!ingredient.retained()) amounts[cap] += unitsPerKind * price.costPerProduct();
            }
        }
        return stages[MAX_TIER - 1] >= 0;
    }

    private static int recipeTier(int inputTier, AcquisitionRecipes.Route route) {
        return Math.min(MAX_TIER, Math.max(inputTier + route.process(), route.minimumTier()));
    }

    private static int distinctTier(AcquisitionRecipes.Input input, java.util.function.ToIntFunction<AcquisitionResource> tierOf) {
        var available = new int[MAX_TIER + 1];
        for (var resource : input.resources()) {
            int tier = tierOf.applyAsInt(resource);
            if (tier <= MAX_TIER) available[tier]++;
        }
        int count = 0;
        for (int tier = 1; tier <= MAX_TIER; tier++) {
            count += available[tier];
            if (count >= input.count()) return tier;
        }
        return MAX_TIER + 1;
    }


    private static List<Price> fallbackPrice(AcquisitionResource resource, Map<AcquisitionResource, Integer> fallback) {
        var baseline = fallback.get(resource);
        return baseline == null ? List.of() : List.of(new Price(baseline, null, 1));
    }

    // Packing and unpacking transfer existing supply between forms.
    private static boolean compression(AcquisitionRecipes.Route route, AcquisitionResource output,
                                       Map<AcquisitionResource, List<AcquisitionRecipes.Route>> recipes,
                                       Map<AcquisitionResource, ResourceLocation> stocks) {
        var source = exchangeInput(route,output);
        if (source == null) return false;
        var choices = source.choices();
        for (var input : choices) if (input.kind()!=AcquisitionResource.Kind.ITEM) return false;
        var reversibleItems = new HashSet<AcquisitionResource>();
        var reversibleMaterials = new HashSet<ResourceLocation>();
        for (var input : choices) {
            for (var reverse : recipes.getOrDefault(input, List.of())) {
                var inverse = exchangeInput(reverse,input);
                if (inverse == null || source.amount()*inverse.amount() != (long) route.products()*reverse.products()
                        || !inverse.choices().contains(output)) continue;
                reversibleItems.add(input);
                var material = stocks.get(input);
                if (material != null) reversibleMaterials.add(material);
                break;
            }
        }
        return choices.stream().allMatch(input -> reversibleItems.contains(input) || reversibleMaterials.contains(stocks.get(input)));
    }

    private record ExchangeInput(List<AcquisitionResource> choices,long amount) {}

    private static ExchangeInput exchangeInput(AcquisitionRecipes.Route route, AcquisitionResource output) {
        boolean ordinaryConversion = route.process() == 0 && route.minimumTier() == 1;
        boolean drawerConversion = route.conditions().equals(AcquisitionBatchTransforms.COMPACTING_BASIS);
        if (output.kind()!=AcquisitionResource.Kind.ITEM || route.variableYield() || !(ordinaryConversion || drawerConversion)
                || route.outputs().size()!=1 || !route.outputs().contains(output)) return null;
        List<AcquisitionResource> choices = null;
        long amount = 0;
        for (var input : route.inputs()) {
            if (input.retained()) continue;
            if (input.distinct() || choices!=null && !choices.equals(input.resources())) return null;
            choices = input.resources();
            amount += input.count();
        }
        return amount > 0 ? new ExchangeInput(choices,amount) : null;
    }
}
