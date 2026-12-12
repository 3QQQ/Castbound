package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

public record PickaxeParts(int version, ResourceLocation head, ResourceLocation handle, Optional<ResourceLocation> binding) {
    private static final int LEGACY_VERSION = 1;
    private static final int CURRENT_VERSION = 2;

    public static final Codec<PickaxeParts> CODEC = RecordCodecBuilder.<PickaxeParts>create(instance -> instance.group(
            Codec.intRange(LEGACY_VERSION, CURRENT_VERSION).optionalFieldOf("version", LEGACY_VERSION)
                    .forGetter(PickaxeParts::version),
            ResourceLocation.CODEC.fieldOf("head").forGetter(PickaxeParts::head),
            ResourceLocation.CODEC.fieldOf("handle").forGetter(PickaxeParts::handle),
            ResourceLocation.CODEC.optionalFieldOf("binding").forGetter(PickaxeParts::binding)
    ).apply(instance, PickaxeParts::new)).validate(PickaxeParts::validate);

    static final StreamCodec<ByteBuf, PickaxeParts> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, PickaxeParts::version,
            ResourceLocation.STREAM_CODEC, PickaxeParts::head,
            ResourceLocation.STREAM_CODEC, PickaxeParts::handle,
            ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), PickaxeParts::binding,
            (version, head, handle, binding) -> new PickaxeParts(version, head, handle, binding).validate().getOrThrow());

    private DataResult<PickaxeParts> validate() {
        if (version == LEGACY_VERSION && binding.isEmpty() || version == CURRENT_VERSION && binding.isPresent()) {
            return DataResult.success(this);
        }
        return DataResult.error(() -> "Invalid Forgebound pickaxe part structure for version " + version);
    }

    public PickaxeParts(ResourceLocation head, ResourceLocation handle, ResourceLocation binding) {
        this(CURRENT_VERSION, head, handle, Optional.of(binding));
    }

    static PickaxeParts fromSlots(ResourceLocation head, ResourceLocation handle, Optional<ResourceLocation> binding) {
        return new PickaxeParts(binding.isPresent() ? CURRENT_VERSION : LEGACY_VERSION, head, handle, binding);
    }

    Optional<ResourceLocation> displacedBy(PickaxeParts replacement) {
        return new EquippedToolParts(head, handle, binding.stream().toList()).displacedBy(
                new EquippedToolParts(replacement.head(), replacement.handle(), replacement.binding().stream().toList()));
    }
}
