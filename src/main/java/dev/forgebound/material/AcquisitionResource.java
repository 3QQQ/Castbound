package dev.forgebound.material;

import com.mojang.serialization.Codec;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

import java.util.Locale;

record AcquisitionResource(Kind kind, ResourceLocation id) implements Comparable<AcquisitionResource> {
    static AcquisitionResource item(ResourceLocation id) { return new AcquisitionResource(Kind.ITEM, id); }
    static AcquisitionResource item(String id) { return item(ResourceLocation.parse(id)); }

    AcquisitionResource state(String suffix) { return new AcquisitionResource(Kind.ITEM_STATE, id.withSuffix("/" + suffix)); }

    AcquisitionResource master() { return new AcquisitionResource(Kind.COPY_MASTER, id.withPrefix(kind.getSerializedName() + "/")); }

    @Override public int compareTo(AcquisitionResource other) {
        int type = kind.compareTo(other.kind);
        return type == 0 ? id.compareTo(other.id) : type;
    }

    enum Kind implements StringRepresentable {
        ITEM(Registries.ITEM), FLUID(Registries.FLUID),
        CHEMICAL(ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("mekanism", "chemical"))),
        SOUL_JAR(null), PART(null), RECYCLABLE_PART(null), SHIELD(null), DOUBLE_CHEST(null),
        ITEM_STATE(null), COPY_MASTER(null), CRAFT_INPUT(null), AUTO(null);

        static final Codec<Kind> CODEC = StringRepresentable.fromEnum(() -> new Kind[]{ITEM, FLUID, CHEMICAL, AUTO});
        final ResourceKey<? extends Registry<?>> registry;

        Kind(ResourceKey<? extends Registry<?>> registry) { this.registry = registry; }

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }
}
