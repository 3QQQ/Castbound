package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

record DoubleHeadParts(ResourceLocation primary, ResourceLocation secondary, Optional<ResourceLocation> handle) {
    static final Codec<DoubleHeadParts> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("primary").forGetter(DoubleHeadParts::primary),
            ResourceLocation.CODEC.fieldOf("secondary").forGetter(DoubleHeadParts::secondary),
            ResourceLocation.CODEC.optionalFieldOf("handle").forGetter(DoubleHeadParts::handle)
    ).apply(instance, DoubleHeadParts::new));
    static final StreamCodec<ByteBuf, DoubleHeadParts> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);
}
