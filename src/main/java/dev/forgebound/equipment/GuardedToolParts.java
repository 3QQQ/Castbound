package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

record GuardedToolParts(ResourceLocation blade, ResourceLocation handle, ResourceLocation guard) {
    static final Codec<GuardedToolParts> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("blade").forGetter(GuardedToolParts::blade),
            ResourceLocation.CODEC.fieldOf("handle").forGetter(GuardedToolParts::handle),
            ResourceLocation.CODEC.fieldOf("guard").forGetter(GuardedToolParts::guard)
    ).apply(instance, GuardedToolParts::new));
    static final StreamCodec<ByteBuf, GuardedToolParts> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);
}
