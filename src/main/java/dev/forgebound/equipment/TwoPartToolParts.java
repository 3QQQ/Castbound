package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

record TwoPartToolParts(ResourceLocation head, ResourceLocation handle) {
    static final Codec<TwoPartToolParts> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("head").forGetter(TwoPartToolParts::head),
            ResourceLocation.CODEC.fieldOf("handle").forGetter(TwoPartToolParts::handle)
    ).apply(instance, TwoPartToolParts::new));

    static final StreamCodec<ByteBuf, TwoPartToolParts> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, TwoPartToolParts::head,
            ResourceLocation.STREAM_CODEC, TwoPartToolParts::handle,
            TwoPartToolParts::new);
}
