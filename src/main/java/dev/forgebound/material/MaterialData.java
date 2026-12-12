package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class MaterialData {
    private MaterialData() {}

    public record Element(int atomicNumber, String symbol, String name, Optional<String> standardAtomicWeight,
                          Optional<Integer> representativeIsotopeMassNumber) {
        private static final Codec<Element> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.intRange(1, 118).fieldOf("atomic_number").forGetter(Element::atomicNumber),
                Codec.STRING.fieldOf("symbol").forGetter(Element::symbol),
                Codec.STRING.fieldOf("name").forGetter(Element::name),
                Codec.STRING.optionalFieldOf("standard_atomic_weight").forGetter(Element::standardAtomicWeight),
                Codec.intRange(1, 400).optionalFieldOf("representative_isotope_mass_number")
                        .forGetter(Element::representativeIsotopeMassNumber)
        ).apply(instance, Element::new));
    }

    public record Elements(String source, List<Element> elements) {
        public static final Codec<Elements> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("source").forGetter(Elements::source),
                Element.CODEC.listOf().fieldOf("elements").forGetter(Elements::elements)
        ).apply(instance, Elements::new));
    }

    public enum PropertyGroup implements StringRepresentable {
        PHYSICAL, MECHANICAL, CHEMICAL, ELECTROMAGNETIC, PROCESSING, SUPERNATURAL, OTHER;

        private static final Codec<PropertyGroup> CODEC = StringRepresentable.fromEnum(PropertyGroup::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record Property(String unit, double min, double max, PropertyGroup group) {
        public static final Codec<Property> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("unit").forGetter(Property::unit),
                Codec.DOUBLE.fieldOf("min").forGetter(Property::min),
                Codec.DOUBLE.fieldOf("max").forGetter(Property::max),
                PropertyGroup.CODEC.optionalFieldOf("group", PropertyGroup.OTHER).forGetter(Property::group)
        ).apply(instance, Property::new));

        public Property(String unit, double min, double max) {
            this(unit, min, max, PropertyGroup.OTHER);
        }
    }

    public enum Evidence implements StringRepresentable {
        MEASURED, REFERENCE, FIT, GAME;

        private static final Codec<Evidence> CODEC = StringRepresentable.fromEnum(Evidence::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record Provenance(Evidence evidence, Optional<String> sourceUrl, Optional<String> locator,
                             Optional<Double> temperatureK, Optional<Double> pressurePa,
                             Optional<Double> standardUncertainty) {
        private static final Codec<Provenance> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Evidence.CODEC.fieldOf("evidence").forGetter(Provenance::evidence),
                Codec.STRING.optionalFieldOf("source_url").forGetter(Provenance::sourceUrl),
                Codec.STRING.optionalFieldOf("locator").forGetter(Provenance::locator),
                Codec.DOUBLE.optionalFieldOf("temperature_k").forGetter(Provenance::temperatureK),
                Codec.DOUBLE.optionalFieldOf("pressure_pa").forGetter(Provenance::pressurePa),
                Codec.DOUBLE.optionalFieldOf("standard_uncertainty").forGetter(Provenance::standardUncertainty)
        ).apply(instance, Provenance::new));
    }

    public record Measurement(double value, String unit, String source, String conditions, Optional<Provenance> provenance) {
        private static final Codec<Measurement> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.DOUBLE.fieldOf("value").forGetter(Measurement::value),
                Codec.STRING.fieldOf("unit").forGetter(Measurement::unit),
                Codec.STRING.fieldOf("source").forGetter(Measurement::source),
                Codec.STRING.fieldOf("conditions").forGetter(Measurement::conditions),
                Provenance.CODEC.optionalFieldOf("provenance").forGetter(Measurement::provenance)
        ).apply(instance, Measurement::new));

        public Measurement(double value, String unit, String source, String conditions) {
            this(value, unit, source, conditions, Optional.empty());
        }
    }

    private static final Codec<Map<ResourceLocation, Measurement>> MEASUREMENTS =
            Codec.unboundedMap(ResourceLocation.CODEC, Measurement.CODEC);

    public record Material(String category, String state, Optional<ResourceLocation> parent,
                           Map<String, Double> nominalMassFractions, Map<ResourceLocation, Measurement> properties) {
        public static final Codec<Material> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("category").forGetter(Material::category),
                Codec.STRING.fieldOf("state").forGetter(Material::state),
                ResourceLocation.CODEC.optionalFieldOf("parent").forGetter(Material::parent),
                Codec.unboundedMap(Codec.STRING, Codec.DOUBLE)
                        .optionalFieldOf("nominal_mass_fractions", Map.of()).forGetter(Material::nominalMassFractions),
                MEASUREMENTS.optionalFieldOf("properties", Map.of()).forGetter(Material::properties)
        ).apply(instance, Material::new));
    }

    public record Term(ResourceLocation property, double weight, double reference, Optional<Double> missingRatio,
                       TermTransform transform) {
        static final Codec<Term> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("property").forGetter(Term::property),
                Codec.DOUBLE.fieldOf("weight").forGetter(Term::weight),
                Codec.DOUBLE.fieldOf("reference").forGetter(Term::reference),
                Codec.DOUBLE.optionalFieldOf("missing_ratio").forGetter(Term::missingRatio),
                TermTransform.CODEC.optionalFieldOf("transform", TermTransform.Linear.INSTANCE).forGetter(Term::transform)
        ).apply(instance, Term::new));
    }

    public record PricingBasis(ResourceLocation model, double scale) {
        static final Codec<PricingBasis> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("model").forGetter(PricingBasis::model),
                Codec.doubleRange(0.000001, 10000).fieldOf("scale").forGetter(PricingBasis::scale)
        ).apply(fields, PricingBasis::new));
    }

    public record Stat(double base, double min, double max, List<Term> terms, Optional<PricingBasis> priceAs) {
        public Stat(double base, double min, double max, List<Term> terms) { this(base,min,max,terms,Optional.empty()); }
        private static final Codec<Stat> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.DOUBLE.fieldOf("base").forGetter(Stat::base),
                Codec.DOUBLE.fieldOf("min").forGetter(Stat::min),
                Codec.DOUBLE.fieldOf("max").forGetter(Stat::max),
                Term.CODEC.listOf().fieldOf("terms").forGetter(Stat::terms),
                PricingBasis.CODEC.optionalFieldOf("price_as").forGetter(Stat::priceAs)
        ).apply(instance, Stat::new));
    }

    public record PropertyRange(Optional<Double> min, Optional<Double> max) {
        private static final Codec<PropertyRange> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.DOUBLE.optionalFieldOf("min").forGetter(PropertyRange::min),
                Codec.DOUBLE.optionalFieldOf("max").forGetter(PropertyRange::max)
        ).apply(instance, PropertyRange::new));

        boolean contains(double value) {
            return min.map(bound -> value >= bound).orElse(true) && max.map(bound -> value <= bound).orElse(true);
        }
    }

    public record Rules(Optional<List<ResourceLocation>> whitelist, List<ResourceLocation> blacklist,
                        List<String> allowedCategories, Map<ResourceLocation, PropertyRange> requiredProperties,
                        List<ResourceLocation> requiredAdvancements) {
        private static final Rules UNRESTRICTED =
                new Rules(Optional.empty(), List.of(), List.of(), Map.of(), List.of());

        private static final Codec<Rules> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.listOf().optionalFieldOf("material_whitelist").forGetter(Rules::whitelist),
                ResourceLocation.CODEC.listOf().optionalFieldOf("material_blacklist", List.of()).forGetter(Rules::blacklist),
                Codec.STRING.listOf().optionalFieldOf("allowed_categories", List.of()).forGetter(Rules::allowedCategories),
                Codec.unboundedMap(ResourceLocation.CODEC, PropertyRange.CODEC)
                        .optionalFieldOf("required_properties", Map.of()).forGetter(Rules::requiredProperties),
                ResourceLocation.CODEC.listOf().optionalFieldOf("required_advancements", List.of())
                        .forGetter(Rules::requiredAdvancements)
        ).apply(instance, Rules::new));
    }

    public record Part(Map<String, Stat> stats, Rules rules, boolean traitOnly, Optional<EquipmentBenchmarks.Role> equipmentReference) {
        public Part(Map<String, Stat> stats, Rules rules, boolean traitOnly) { this(stats,rules,traitOnly,Optional.empty()); }
        public static final Codec<Part> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.unboundedMap(Codec.STRING, Stat.CODEC).fieldOf("stats").forGetter(Part::stats),
                Rules.CODEC.optionalFieldOf("rules", Rules.UNRESTRICTED).forGetter(Part::rules),
                Codec.BOOL.optionalFieldOf("trait_only", false).forGetter(Part::traitOnly),
                EquipmentBenchmarks.Role.CODEC.optionalFieldOf("equipment_reference").forGetter(Part::equipmentReference)
        ).apply(instance, Part::new));
    }

    public record MaterialAdjustment(ResourceLocation material, Map<ResourceLocation, Measurement> properties) {
        public static final Codec<MaterialAdjustment> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("material").forGetter(MaterialAdjustment::material),
                MEASUREMENTS.fieldOf("properties").forGetter(MaterialAdjustment::properties)
        ).apply(instance, MaterialAdjustment::new));
    }

    public record Adjustment(ResourceLocation material, ResourceLocation part, Map<ResourceLocation, Measurement> properties,
                           Map<String, Double> multipliers, Map<String, Double> fixed) {
        public static final Codec<Adjustment> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("material").forGetter(Adjustment::material),
                ResourceLocation.CODEC.fieldOf("part").forGetter(Adjustment::part),
                MEASUREMENTS.optionalFieldOf("properties", Map.of()).forGetter(Adjustment::properties),
                Codec.unboundedMap(Codec.STRING, Codec.DOUBLE)
                        .optionalFieldOf("multipliers", Map.of()).forGetter(Adjustment::multipliers),
                Codec.unboundedMap(Codec.STRING, Codec.DOUBLE)
                        .optionalFieldOf("fixed", Map.of()).forGetter(Adjustment::fixed)
        ).apply(instance, Adjustment::new));
    }
}
