package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;

/** Stable subtype ranks for equipment upgraded by an optional provider. */
public record ExternalUpgradeState(String slot, Map<ResourceLocation,Integer> levels) {
    static final Codec<ExternalUpgradeState> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.STRING.fieldOf("slot").forGetter(ExternalUpgradeState::slot),
            Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(1,Integer.MAX_VALUE))
                    .fieldOf("levels").forGetter(ExternalUpgradeState::levels)
    ).apply(fields,ExternalUpgradeState::new));

    public ExternalUpgradeState {
        levels = Map.copyOf(levels);
    }
}
