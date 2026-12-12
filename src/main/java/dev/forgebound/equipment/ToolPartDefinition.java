package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public record ToolPartDefinition(Role role, ResourceLocation material, ResourceLocation model, Optional<Core> core) {
    public ToolPartDefinition(Role role, ResourceLocation material, ResourceLocation model) {
        this(role, material, model, Optional.empty());
    }

    public record Core(ResourceLocation material, ResourceLocation model) {
        static final Codec<Core> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("material").forGetter(Core::material),
                ResourceLocation.CODEC.fieldOf("model").forGetter(Core::model)
        ).apply(instance, Core::new));
    }
    public enum Role implements StringRepresentable {
        HEAD, HANDLE, BINDING, TOUGH_HANDLE, PLATE, TOUGH_BINDING, LIMB, GRIP, STRING, FLETCHING;

        String carrierPath() { return "data_" + (this == STRING ? "bowstring" : getSerializedName()); }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final Codec<ToolPartDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            StringRepresentable.fromEnum(Role::values).fieldOf("role").forGetter(ToolPartDefinition::role),
            ResourceLocation.CODEC.fieldOf("material").forGetter(ToolPartDefinition::material),
            ResourceLocation.CODEC.fieldOf("model").forGetter(ToolPartDefinition::model),
            Core.CODEC.optionalFieldOf("core").forGetter(ToolPartDefinition::core)
    ).apply(instance, ToolPartDefinition::new));

    static final Codec<Map<ResourceLocation, ToolPartDefinition>> INSTALLED = Codec
            .unboundedMap(ResourceLocation.CODEC, CODEC)
            .validate(parts -> parts.size() <= 4
                    ? DataResult.success(Map.copyOf(parts))
                    : DataResult.error(() -> "Too many installed modular tool parts"));
}
