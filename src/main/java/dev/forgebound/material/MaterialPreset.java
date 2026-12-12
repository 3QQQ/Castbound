package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;

record MaterialPreset(Map<ResourceLocation, MaterialData.Part> partModels, double acquisitionWeight, double powerBandWeight) {
    static final ResourceLocation DEFAULT_ID = ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "hybrid");
    static final Codec<MaterialPreset> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.unboundedMap(ResourceLocation.CODEC, MaterialData.Part.CODEC)
                    .optionalFieldOf("part_models", Map.of()).forGetter(MaterialPreset::partModels),
            Codec.doubleRange(0, 1).optionalFieldOf("acquisition_weight", 0.0).forGetter(MaterialPreset::acquisitionWeight),
            Codec.doubleRange(0, 1).optionalFieldOf("power_band_weight", 0.0).forGetter(MaterialPreset::powerBandWeight)
    ).apply(fields, MaterialPreset::new));
}
