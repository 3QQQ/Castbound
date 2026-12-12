package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Optional;

/** Selects the visible layers of an equipment icon from the state stored on the stack. */
record EquipmentIconLayers(List<Layer> layers) {
    static final Codec<EquipmentIconLayers> CODEC = Layer.CODEC.listOf(0,12)
            .optionalFieldOf("overlays", List.of()).xmap(EquipmentIconLayers::new, EquipmentIconLayers::layers).codec();

    List<ResourceLocation> activeTextures(ItemStack stack) {
        return layers.stream().filter(layer -> layer.visible(stack)).map(Layer::texture).distinct().toList();
    }

    record Layer(ResourceLocation texture, Optional<ResourceLocation> trait, Optional<String> modifier) {
        private static final Codec<Layer> CODEC = RecordCodecBuilder.<Layer>create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("texture").forGetter(Layer::texture),
                ResourceLocation.CODEC.optionalFieldOf("trait").forGetter(Layer::trait),
                ClassicModifiers.Configuration.ID.optionalFieldOf("modifier").forGetter(Layer::modifier)
        ).apply(fields,Layer::new)).validate(layer -> layer.trait.isPresent() != layer.modifier.isPresent()
                ? DataResult.success(layer) : DataResult.error(() -> "An equipment overlay requires one trait or modifier"));

        boolean visible(ItemStack stack) {
            return trait.map(id -> EquipmentTraitSummary.includes(stack,id))
                    .orElseGet(() -> ClassicModifiers.Configuration.level(stack,modifier.orElseThrow()) > 0);
        }
    }
}
