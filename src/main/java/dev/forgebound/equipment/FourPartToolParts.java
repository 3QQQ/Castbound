package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

record FourPartToolParts(ResourceLocation head, ResourceLocation handle, ResourceLocation accessory, ResourceLocation extra) {
    static final Codec<FourPartToolParts> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("head").forGetter(FourPartToolParts::head),
            ResourceLocation.CODEC.fieldOf("handle").forGetter(FourPartToolParts::handle),
            ResourceLocation.CODEC.fieldOf("accessory").forGetter(FourPartToolParts::accessory),
            ResourceLocation.CODEC.fieldOf("extra").forGetter(FourPartToolParts::extra)
    ).apply(instance, FourPartToolParts::new));

    static final StreamCodec<ByteBuf, FourPartToolParts> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, FourPartToolParts::head,
            ResourceLocation.STREAM_CODEC, FourPartToolParts::handle,
            ResourceLocation.STREAM_CODEC, FourPartToolParts::accessory,
            ResourceLocation.STREAM_CODEC, FourPartToolParts::extra,
            FourPartToolParts::new);
}
