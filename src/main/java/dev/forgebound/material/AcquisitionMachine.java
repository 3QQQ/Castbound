package dev.forgebound.material;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Describes the independently priced outputs or directions of a machine serializer. */
record AcquisitionMachine(List<Format> routes) {
    static final Codec<AcquisitionMachine> CODEC = Codec.withAlternative(
            Format.CODEC.listOf(1, 8).fieldOf("routes").codec().xmap(AcquisitionMachine::new, AcquisitionMachine::routes),
            Format.CODEC, format -> new AcquisitionMachine(List.of(format)));

    record Format(String result, boolean resultList, boolean coproducts, boolean taggedResult, int process, List<Input> inputs,
                  AcquisitionResource.Kind resultKind, Optional<ResourceLocation> resultId, Optional<TickUsage> tickUsage,
                  TierRules tiers, List<String> skipWhen, TagSelection tagSelection, OutputRules outputRules,
                  Availability availability, Optional<ReagentYield> reagentYield, Optional<Sequence> sequence) {
        Optional<Condition> when() { return availability.when(); }
        boolean liveRecipes() { return availability.liveRecipes(); }
        boolean returnedInputs() { return availability.returnedInputs(); }

        static final Codec<Format> CODEC = RecordCodecBuilder.<Format>create(fields -> fields.group(
                Codec.STRING.fieldOf("result").forGetter(Format::result),
                Codec.BOOL.optionalFieldOf("result_list", false).forGetter(Format::resultList),
                Codec.BOOL.optionalFieldOf("coproducts", false).forGetter(Format::coproducts),
                Codec.BOOL.optionalFieldOf("tagged_result", false).forGetter(Format::taggedResult),
                Codec.intRange(0, 4).optionalFieldOf("process", 1).forGetter(Format::process),
                Input.CODEC.listOf(0, 9).fieldOf("inputs").forGetter(Format::inputs),
                AcquisitionResource.Kind.CODEC.optionalFieldOf("result_kind", AcquisitionResource.Kind.ITEM).forGetter(Format::resultKind),
                ResourceLocation.CODEC.optionalFieldOf("result_id").forGetter(Format::resultId),
                TickUsage.CODEC.optionalFieldOf("tick_usage").forGetter(Format::tickUsage),
                TierRules.CODEC.forGetter(Format::tiers),
                Codec.withAlternative(Codec.STRING.listOf(1, 8), Codec.STRING, List::of)
                        .optionalFieldOf("skip_when", List.of()).forGetter(Format::skipWhen),
                TagSelection.CODEC.optionalFieldOf("tag_result_selection", TagSelection.ALL).forGetter(Format::tagSelection),
                OutputRules.CODEC.forGetter(Format::outputRules),
                Availability.CODEC.forGetter(Format::availability),
                ReagentYield.CODEC.optionalFieldOf("reagent_yield").forGetter(Format::reagentYield),
                Sequence.CODEC.optionalFieldOf("sequence").forGetter(Format::sequence)
        ).apply(fields, Format::new)).validate(format -> {
            if (format.inputs.isEmpty() && format.outputRules().operationUnits() == 0
                    && format.outputRules().policy() != OutputPolicy.EXCAVATOR && format.outputRules().policy() != OutputPolicy.NATIVE_PROCESS) {
                return DataResult.error(() -> "A production route requires inputs or operation_units");
            }
            if (format.coproducts && !format.resultList) return DataResult.error(() -> "Coproducts require result_list");
            if (format.returnedInputs() && !format.coproducts) {
                return DataResult.error(() -> "Returned inputs require coproducts");
            }
            if (format.resultId.isPresent() && (format.resultList || format.taggedResult || format.resultKind == AcquisitionResource.Kind.AUTO)) {
                return DataResult.error(() -> "A fixed result_id requires an explicit resource kind and a numeric result field");
            }
            if (format.tagSelection != TagSelection.ALL && !format.taggedResult) {
                return DataResult.error(() -> "Tag result selection requires tagged_result");
            }
            if (format.outputRules().bareTag() && !format.taggedResult) {
                return DataResult.error(() -> "A bare result tag requires tagged_result");
            }
            if (format.tagSelection.sourcePreferred() && format.resultKind != AcquisitionResource.Kind.FLUID) {
                return DataResult.error(() -> "Source selection requires a fluid result");
            }
            if (format.tagSelection.itemSelector() && format.resultKind != AcquisitionResource.Kind.ITEM) {
                return DataResult.error(() -> "This tag selector requires an item result");
            }
            if ((!format.outputRules.entry().isEmpty() || format.outputRules.listOrSingle()) && !format.resultList) {
                return DataResult.error(() -> "Result entry fields and list-or-single results require result_list");
            }
            if (format.reagentYield.isPresent() && format.resultKind != AcquisitionResource.Kind.FLUID) {
                return DataResult.error(() -> "Reagent yield requires a fluid result");
            }
            if (format.sequence.isPresent() && (!format.resultList || format.coproducts || format.resultKind != AcquisitionResource.Kind.ITEM
                    || format.tickUsage.isPresent() || format.reagentYield.isPresent())) {
                return DataResult.error(() -> "An assembly sequence requires a weighted item result list and fixed batch inputs");
            }
            if (format.outputRules.sideRolls().isPresent() && (!format.resultList || !format.coproducts || format.sequence.isPresent())) {
                return DataResult.error(() -> "Secondary rolls require a coproduct result list");
            }
            if (!format.outputRules.entryRoll().isEmpty() && (!format.resultList || !format.outputRules.roll().isEmpty())) {
                return DataResult.error(() -> "Entry rolls require a result list and exclude a shared result roll");
            }
            if (format.outputRules.blockResult() && format.resultKind != AcquisitionResource.Kind.ITEM) {
                return DataResult.error(() -> "A block result is quoted as its inventory item");
            }
            if (format.tiers.heatSupply().isPresent() && (format.resultKind != AcquisitionResource.Kind.FLUID
                    || format.reagentYield.isPresent() || format.sequence.isPresent())) {
                return DataResult.error(() -> "Foundry heat supply requires a fixed fluid result");
            }
            if (format.tickUsage.flatMap(TickUsage::fuelMap).isPresent()
                    && (format.reagentYield.isPresent() || format.tiers.heatSupply().isPresent())) {
                return DataResult.error(() -> "Timed item fuel cannot be combined with heat supply or reagent yield");
            }
            return DataResult.success(format);
        });
    }

    record Group(AcquisitionMachine format, Map<ResourceLocation, TierRules> machines, String conditions) {
        static final Codec<Group> CODEC = RecordCodecBuilder.<Group>create(fields -> fields.group(
                AcquisitionMachine.CODEC.fieldOf("format").forGetter(Group::format),
                Codec.unboundedMap(ResourceLocation.CODEC, TierRules.CODEC.codec()).fieldOf("machines").forGetter(Group::machines),
                Codec.STRING.optionalFieldOf("condition_list", "").forGetter(Group::conditions)
        ).apply(fields, Group::new)).validate(group -> group.machines.values().stream().anyMatch(rules -> rules.heatSupply().isPresent())
                ? DataResult.error(() -> "Grouped device tiers cannot override heat_supply") : DataResult.success(group));
    }

    record OutputRules(String entry, String count, String probability, boolean listOrSingle, int defaultCount, OutputPolicy policy,
                       String roll, int factor, boolean expectedRoll, int fortune, boolean bareTag, int operationUnits, int probabilityScale,
                       Optional<SideRolls> sideRolls, String entryRoll, boolean blockResult) {
        static final MapCodec<OutputRules> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                Codec.STRING.optionalFieldOf("result_entry", "").forGetter(OutputRules::entry),
                Codec.STRING.optionalFieldOf("result_count", "").forGetter(OutputRules::count),
                Codec.STRING.optionalFieldOf("result_probability", "").forGetter(OutputRules::probability),
                Codec.BOOL.optionalFieldOf("result_list_or_single", false).forGetter(OutputRules::listOrSingle),
                Codec.intRange(0, 1_000_000).optionalFieldOf("result_default_count", 0).forGetter(OutputRules::defaultCount),
                OutputPolicy.CODEC.optionalFieldOf("result_policy", OutputPolicy.FIXED).forGetter(OutputRules::policy),
                Codec.STRING.optionalFieldOf("result_roll", "").forGetter(OutputRules::roll),
                Codec.intRange(1, 1000).optionalFieldOf("result_factor", 1).forGetter(OutputRules::factor),
                Codec.BOOL.optionalFieldOf("expected_roll", false).forGetter(OutputRules::expectedRoll),
                Codec.intRange(0, 255).optionalFieldOf("sieve_fortune", 0).forGetter(OutputRules::fortune),
                Codec.BOOL.optionalFieldOf("result_bare_tag", false).forGetter(OutputRules::bareTag),
                Codec.intRange(0, 1_000_000).optionalFieldOf("operation_units", 0).forGetter(OutputRules::operationUnits),
                Codec.intRange(1, 1_000_000).optionalFieldOf("result_probability_scale", 1).forGetter(OutputRules::probabilityScale),
                SideRolls.CODEC.optionalFieldOf("side_rolls").forGetter(OutputRules::sideRolls),
                Codec.STRING.optionalFieldOf("result_entry_roll", "").forGetter(OutputRules::entryRoll),
                Codec.BOOL.optionalFieldOf("block_result", false).forGetter(OutputRules::blockResult)
        ).apply(fields, OutputRules::new));
    }

    record SideRolls(String field, String entry) {
        static final Codec<SideRolls> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.STRING.fieldOf("field").forGetter(SideRolls::field),
                Codec.STRING.fieldOf("entry").forGetter(SideRolls::entry)
        ).apply(fields, SideRolls::new));
    }

    enum OutputPolicy implements StringRepresentable {
        FIXED("fixed"), INDEPENDENT_ROLLS("independent_rolls"), ORITECH_REFINERY("oritech_refinery"), ACTUALLY_ADDITIONS_CRUSHER("actually_additions_crusher"),
        INDUSTRIAL_FOREGOING_ORE_DRILL("industrial_foregoing_ore_drill"), INDUSTRIAL_FOREGOING_FLUID_DRILL("industrial_foregoing_fluid_drill"),
        EXCAVATOR("excavator"), SALVAGING("salvaging"), NATIVE_PROCESS("native_process");

        static final Codec<OutputPolicy> CODEC = StringRepresentable.fromEnum(OutputPolicy::values);
        private final String id;

        OutputPolicy(String id) { this.id = id; }

        @Override public String getSerializedName() { return id; }
    }

    record TierRules(int minimumTier, List<TierRequirement> requirements, Optional<HeatSupply> heatSupply) {
        static final TierRules NONE = new TierRules(1, List.of(), Optional.empty());
        static final MapCodec<TierRules> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                Codec.intRange(1, 5).optionalFieldOf("minimum_tier", 1).forGetter(TierRules::minimumTier),
                TierRequirement.CODEC.listOf(0, 16).optionalFieldOf("tier_requirements", List.of()).forGetter(TierRules::requirements),
                HeatSupply.CODEC.optionalFieldOf("heat_supply").forGetter(TierRules::heatSupply)
        ).apply(fields, TierRules::new));
    }

    record HeatSupply(ResourceLocation fuelMap, ResourceLocation powerMap, ResourceLocation liquidHeater, String minimumTemperature) {
        static final Codec<HeatSupply> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("fuel_map").forGetter(HeatSupply::fuelMap),
                ResourceLocation.CODEC.fieldOf("power_map").forGetter(HeatSupply::powerMap),
                ResourceLocation.CODEC.fieldOf("liquid_heater").forGetter(HeatSupply::liquidHeater),
                Codec.STRING.fieldOf("minimum_temperature").forGetter(HeatSupply::minimumTemperature)
        ).apply(fields, HeatSupply::new));
    }

    record TierRequirement(String field, int tier, Optional<String> expected, Optional<Integer> atLeast) {
        static final Codec<TierRequirement> CODEC = RecordCodecBuilder.<TierRequirement>create(fields -> fields.group(
                Codec.STRING.fieldOf("field").forGetter(TierRequirement::field),
                Codec.intRange(1, 5).fieldOf("tier").forGetter(TierRequirement::tier),
                Codec.STRING.optionalFieldOf("equals").forGetter(TierRequirement::expected),
                Codec.INT.optionalFieldOf("at_least").forGetter(TierRequirement::atLeast)
        ).apply(fields, TierRequirement::new)).validate(requirement -> requirement.expected.isPresent() != requirement.atLeast.isPresent()
                ? DataResult.success(requirement) : DataResult.error(() -> "A tier requirement needs exactly one of equals or at_least"));
    }

    enum TagSelection implements StringRepresentable {
        ALL("all"), FIRST("first"), FIRST_SOURCE("first_source"), PREFER_SOURCE("prefer_source"),
        IMMERSIVE_ENGINEERING("immersive_engineering"), ENDER_IO("ender_io"), CUCUMBER("cucumber"), TITANIUM("titanium"), EX_DEORUM("ex_deorum");

        static final Codec<TagSelection> CODEC = StringRepresentable.fromEnum(TagSelection::values);
        private final String name;

        TagSelection(String name) { this.name = name; }

        boolean sourcePreferred() { return this == FIRST_SOURCE || this == PREFER_SOURCE; }
        boolean itemSelector() { return this == IMMERSIVE_ENGINEERING || this == ENDER_IO || this == CUCUMBER || this == TITANIUM || this == EX_DEORUM; }

        @Override public String getSerializedName() { return name; }
    }

    record Condition(String field, List<String> expected) {
        private static final Codec<List<String>> VALUES = Codec.either(Codec.STRING, Codec.STRING.listOf(1, Integer.MAX_VALUE))
                .xmap(value -> value.map(List::of, List::copyOf),
                        values -> values.size() == 1 ? Either.left(values.getFirst()) : Either.right(values));

        static final Codec<Condition> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.STRING.fieldOf("field").forGetter(Condition::field),
                VALUES.fieldOf("equals").forGetter(Condition::expected)
        ).apply(fields, Condition::new));
    }

    record Availability(Optional<Condition> when, boolean liveRecipes, boolean returnedInputs, List<String> skipPresent) {
        static final MapCodec<Availability> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                Condition.CODEC.optionalFieldOf("when").forGetter(Availability::when),
                Codec.BOOL.optionalFieldOf("live_recipes", false).forGetter(Availability::liveRecipes),
                Codec.BOOL.optionalFieldOf("returned_inputs", false).forGetter(Availability::returnedInputs),
                Codec.STRING.listOf(0,8).optionalFieldOf("skip_present",List.of()).forGetter(Availability::skipPresent)
        ).apply(fields, Availability::new));
    }

    record ReagentYield(ResourceLocation dataMap, List<String> tags, int capacity) {
        static final Codec<ReagentYield> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("data_map").forGetter(ReagentYield::dataMap),
                Codec.STRING.listOf(2, 2).fieldOf("tags").forGetter(ReagentYield::tags),
                Codec.intRange(1, 1_000_000).fieldOf("capacity").forGetter(ReagentYield::capacity)
        ).apply(fields, ReagentYield::new));
    }

    record Sequence(String steps, String loops, Map<ResourceLocation, Stage> stages) {
        static final Codec<Sequence> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.STRING.fieldOf("steps").forGetter(Sequence::steps),
                Codec.STRING.fieldOf("loops").forGetter(Sequence::loops),
                Codec.unboundedMap(ResourceLocation.CODEC, Stage.CODEC).fieldOf("stages").forGetter(Sequence::stages)
        ).apply(fields, Sequence::new));
    }

    record Stage(int minimumTier, List<Input> inputs) {
        static final Codec<Stage> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(1, 5).optionalFieldOf("minimum_tier", 1).forGetter(Stage::minimumTier),
                Input.CODEC.listOf(0, 8).optionalFieldOf("inputs", List.of()).forGetter(Stage::inputs)
        ).apply(fields, Stage::new));
    }

    record TickUsage(String flag, int baseTicks, String durationField, boolean fixedBatch, Optional<ResourceLocation> fuelMap) {
        static final int MAX_TICKS = 1_000_000;
        static final Codec<TickUsage> CODEC = RecordCodecBuilder.<TickUsage>create(fields -> fields.group(
                Codec.STRING.optionalFieldOf("flag", "per_tick_usage").forGetter(TickUsage::flag),
                Codec.intRange(0, MAX_TICKS).optionalFieldOf("base_ticks", 0).forGetter(TickUsage::baseTicks),
                Codec.STRING.optionalFieldOf("duration_field", "").forGetter(TickUsage::durationField),
                Codec.BOOL.optionalFieldOf("fixed_batch", false).forGetter(TickUsage::fixedBatch),
                ResourceLocation.CODEC.optionalFieldOf("fuel_map").forGetter(TickUsage::fuelMap)
        ).apply(fields, TickUsage::new)).validate(profile -> {
            boolean timed = profile.baseTicks > 0 || !profile.durationField.isEmpty();
            if (profile.fuelMap.isPresent() && (profile.fixedBatch || !timed)) {
                return DataResult.error(() -> "An item fuel map requires a timed batch");
            }
            return profile.fixedBatch || timed ? DataResult.success(profile)
                    : DataResult.error(() -> "Tick usage requires base_ticks, duration_field or fixed_batch");
        });
    }

    record Input(InputSource source, String count, boolean list, boolean optional, AcquisitionResource.Kind kind, String consumedWhen,
                 boolean perTick, boolean retained, String retainUnlessFalse, String retainWhen, String retainUnlessTrue,
                 boolean listOrSingle, String probability, int defaultCount, String entryConsumeFlag, String pattern) {
        String field() { return source.field(); }
        static final Codec<Input> CODEC = RecordCodecBuilder.<Input>create(fields -> fields.group(
                InputSource.CODEC.forGetter(Input::source),
                Codec.STRING.optionalFieldOf("count", "count").forGetter(Input::count),
                Codec.BOOL.optionalFieldOf("list", false).forGetter(Input::list),
                Codec.BOOL.optionalFieldOf("optional", false).forGetter(Input::optional),
                AcquisitionResource.Kind.CODEC.optionalFieldOf("kind", AcquisitionResource.Kind.ITEM).forGetter(Input::kind),
                Codec.STRING.optionalFieldOf("consumed_when", "").forGetter(Input::consumedWhen),
                Codec.BOOL.optionalFieldOf("per_tick", false).forGetter(Input::perTick),
                Codec.BOOL.optionalFieldOf("retained", false).forGetter(Input::retained),
                Codec.STRING.optionalFieldOf("retain_unless_false", "").forGetter(Input::retainUnlessFalse),
                Codec.STRING.optionalFieldOf("retain_when", "").forGetter(Input::retainWhen),
                Codec.STRING.optionalFieldOf("retain_unless_true", "").forGetter(Input::retainUnlessTrue),
                Codec.BOOL.optionalFieldOf("list_or_single", false).forGetter(Input::listOrSingle),
                Codec.STRING.optionalFieldOf("probability", "").forGetter(Input::probability),
                Codec.intRange(0, 1_000_000).optionalFieldOf("default_count", 0).forGetter(Input::defaultCount),
                Codec.STRING.optionalFieldOf("entry_consume_flag", "").forGetter(Input::entryConsumeFlag),
                Codec.STRING.optionalFieldOf("pattern", "").forGetter(Input::pattern)
        ).apply(fields, Input::new)).validate(input -> {
            var source = input.source();
            if ((source.fixedCount()>0 || source.fixedState().isPresent() || source.listSize()) && source.fixedResource().isEmpty()
                    || source.fixedState().filter(value -> !value.matches("[a-z0-9_./-]+")).isPresent()
                    || source.fixedState().isPresent() && input.kind()!=AcquisitionResource.Kind.ITEM) {
                return DataResult.error(() -> "Invalid fixed machine resource, count or state");
            }
            if (source.retainedItemTag().isPresent() && (input.kind()!=AcquisitionResource.Kind.ITEM || input.perTick())
                    || !source.retainTagUnlessFalse().isEmpty() && source.retainedItemTag().isEmpty()) {
                return DataResult.error(() -> "A retained ingredient tag requires an item batch");
            }
            return DataResult.success(input);
        });
    }

    record InputSource(String field, Optional<ResourceLocation> fixedResource, String requiredAmount, int fillTo, HolderField holderField,
                       Optional<String> fixedState, int fixedCount, boolean listSize,
                       Optional<ResourceLocation> retainedItemTag, String retainTagUnlessFalse, String entryIngredient, int batchLimit) {
        static final MapCodec<InputSource> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                Codec.STRING.fieldOf("field").forGetter(InputSource::field),
                ResourceLocation.CODEC.optionalFieldOf("fixed_resource").forGetter(InputSource::fixedResource),
                Codec.STRING.optionalFieldOf("required_amount", "").forGetter(InputSource::requiredAmount),
                Codec.intRange(0, 1_000_000).optionalFieldOf("fill_to", 0).forGetter(InputSource::fillTo),
                HolderField.CODEC.optionalFieldOf("holder_field", HolderField.NONE).forGetter(InputSource::holderField),
                Codec.STRING.optionalFieldOf("fixed_state").forGetter(InputSource::fixedState),
                Codec.intRange(1,1_000_000).optionalFieldOf("fixed_count",0).forGetter(InputSource::fixedCount),
                Codec.BOOL.optionalFieldOf("list_size",false).forGetter(InputSource::listSize),
                ResourceLocation.CODEC.optionalFieldOf("retained_item_tag").forGetter(InputSource::retainedItemTag),
                Codec.STRING.optionalFieldOf("retain_tag_unless_false", "").forGetter(InputSource::retainTagUnlessFalse),
                Codec.STRING.optionalFieldOf("entry_ingredient", "").forGetter(InputSource::entryIngredient),
                Codec.intRange(1, 100_000_000).optionalFieldOf("batch_limit", 0).forGetter(InputSource::batchLimit)
        ).apply(fields, InputSource::new));
    }

    enum HolderField implements StringRepresentable {
        NONE("none"), ITEMS("items"), BLOCKS("blocks");

        static final Codec<HolderField> CODEC = StringRepresentable.fromEnum(HolderField::values);
        private final String name;

        HolderField(String name) { this.name = name; }
        @Override public String getSerializedName() { return name; }
    }
}
