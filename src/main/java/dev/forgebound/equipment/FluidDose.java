package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.FluidUse;
import net.neoforged.neoforge.fluids.SimpleFluidContent;

record FluidDose(SimpleFluidContent contents,FluidUse.Rule outcome,int returnLimit) {
    static final Codec<FluidDose> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            SimpleFluidContent.CODEC.fieldOf("contents").forGetter(FluidDose::contents),
            FluidUse.Rule.CODEC.fieldOf("outcome").forGetter(FluidDose::outcome),
            Codec.intRange(0,Integer.MAX_VALUE).optionalFieldOf("return_limit",0).forGetter(FluidDose::returnLimit)
    ).apply(fields,FluidDose::new));
}
