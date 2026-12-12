package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
/** The additive durability effect of Tinkers' Construct 1 ModDurability. */
record DiamondUpgrade(int remainingSlots, boolean raiseHarvestLevel) {
    static final int BONUS = 500;
    static final Codec<DiamondUpgrade> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("remaining_slots").forGetter(DiamondUpgrade::remainingSlots),
            Codec.BOOL.fieldOf("raise_harvest_level").forGetter(DiamondUpgrade::raiseHarvestLevel)
    ).apply(instance, DiamondUpgrade::new));
    static final StreamCodec<ByteBuf, DiamondUpgrade> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);

    record Configuration(int slots, boolean raiseHarvestLevel) {
        static final Codec<Configuration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.intRange(1, Integer.MAX_VALUE).fieldOf("slots").forGetter(Configuration::slots),
                Codec.BOOL.fieldOf("raise_harvest_level").forGetter(Configuration::raiseHarvestLevel)
        ).apply(instance, Configuration::new));
    }

}
