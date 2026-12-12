package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.StringRepresentable;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;

public record FluidUse(int dose, List<Rule> effects, Optional<TraitAction.ModelStat> doseStat) {
    public static final Codec<FluidUse> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.intRange(1,128000).fieldOf("dose").forGetter(FluidUse::dose),
            Rule.CODEC.listOf(1,32).fieldOf("effects").forGetter(FluidUse::effects),
            TraitAction.ModelStat.CODEC.optionalFieldOf("dose_stat").forGetter(FluidUse::doseStat)
    ).apply(fields,FluidUse::new));

    public FluidUse(int dose,List<Rule> effects) { this(dose,effects,Optional.empty()); }

    public int fittedDose(OptionalDouble amount) { return Math.clamp(Math.round(amount.orElse(dose)),1,128000); }

    public enum Outcome implements StringRepresentable {
        HEAL, EXTINGUISH, IGNITE, STATUS, CLEANSE, POTION;
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public record Rule(Optional<ResourceLocation> fluid, Optional<ResourceLocation> tag, Outcome outcome,
                       Optional<ResourceLocation> effect, int duration, int amplifier, float health) {
        public static final Codec<Rule> CODEC = RecordCodecBuilder.<Rule>create(fields -> fields.group(
                ResourceLocation.CODEC.optionalFieldOf("fluid").forGetter(Rule::fluid),
                ResourceLocation.CODEC.optionalFieldOf("tag").forGetter(Rule::tag),
                StringRepresentable.fromEnum(Outcome::values).fieldOf("outcome").forGetter(Rule::outcome),
                ResourceLocation.CODEC.optionalFieldOf("effect").forGetter(Rule::effect),
                Codec.intRange(0,1200).optionalFieldOf("duration_ticks",0).forGetter(Rule::duration),
                Codec.intRange(0,4).optionalFieldOf("amplifier",0).forGetter(Rule::amplifier),
                Codec.floatRange(0,8).optionalFieldOf("health",0f).forGetter(Rule::health)
        ).apply(fields,Rule::new)).validate(Rule::validate);

        public boolean matches(FluidStack sample) {
            if (outcome == Outcome.POTION) {
                var potion = sample.get(DataComponents.POTION_CONTENTS);
                if (potion == null || !potion.hasEffects()) return false;
            }
            return fluid.map(id -> sample.getFluid().builtInRegistryHolder().is(id))
                    .orElseGet(() -> sample.is(TagKey.create(Registries.FLUID,tag.orElseThrow())));
        }

        private DataResult<Rule> validate() {
            if (fluid.isPresent() == tag.isPresent())
                return DataResult.error(() -> "A fluid outcome needs exactly one fluid or tag");
            if ((outcome == Outcome.STATUS) != effect.isPresent()
                    || (outcome == Outcome.STATUS || outcome == Outcome.IGNITE) != (duration > 0)
                    || outcome != Outcome.STATUS && amplifier != 0 || (outcome == Outcome.HEAL) != (health > 0))
                return DataResult.error(() -> "Fluid outcome fields do not match the selected action");
            return DataResult.success(this);
        }
    }
}
