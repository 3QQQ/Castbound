package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A local item or tag identity. A scan label does not constitute a match. */
public record MaterialInput(ResourceLocation material, List<ResourceLocation> items, List<ResourceLocation> tags,
                            boolean custom, boolean enabled, Optional<MaterialData.Material> definition,
                            Optional<ResourceLocation> model, boolean fallback, List<ResourceLocation> absentComponents,
                            Map<ResourceLocation, String> componentValues, Optional<ResourceLocation> textureSource, int packPriority) {
    public MaterialInput(ResourceLocation material, List<ResourceLocation> items, List<ResourceLocation> tags,
                         boolean custom, boolean enabled, Optional<MaterialData.Material> definition,
                         Optional<ResourceLocation> model, boolean fallback) {
        this(material, items, tags, custom, enabled, definition, model, fallback, List.of(), Map.of(), Optional.empty(), 0);
    }

    public MaterialInput(ResourceLocation material,List<ResourceLocation> items,List<ResourceLocation> tags,
                         boolean custom,boolean enabled,Optional<MaterialData.Material> definition,
                         Optional<ResourceLocation> model,boolean fallback,int packPriority) {
        this(material,items,tags,custom,enabled,definition,model,fallback,List.of(),Map.of(),Optional.empty(),packPriority);
    }

    public MaterialInput(ResourceLocation material,List<ResourceLocation> items,List<ResourceLocation> tags,
                         boolean custom,boolean enabled,Optional<MaterialData.Material> definition,
                         Optional<ResourceLocation> model,boolean fallback,List<ResourceLocation> absentComponents,int packPriority) {
        this(material,items,tags,custom,enabled,definition,model,fallback,absentComponents,Map.of(),Optional.empty(),packPriority);
    }

    private MaterialInput(ResourceLocation material,List<ResourceLocation> items,List<ResourceLocation> tags,
                          boolean custom,boolean enabled,Optional<MaterialData.Material> definition,
                          Optional<ResourceLocation> model,boolean fallback,List<ResourceLocation> absentComponents,
                          Map<ResourceLocation, String> componentValues, Optional<ResourceLocation> textureSource) {
        this(material,items,tags,custom,enabled,definition,model,fallback,absentComponents,componentValues,textureSource,0);
    }

    MaterialInput fromPack(int priority) {
        return new MaterialInput(material,items,tags,custom,enabled,definition,model,fallback,absentComponents,componentValues,textureSource,priority);
    }

    public boolean acceptsState(ItemStack stack) {
        for (var component : absentComponents) {
            var type = BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(component).orElse(null);
            if (type != null && stack.has(type)) return false;
        }
        return componentValues.isEmpty() || MaterialComponentInputs.matches(stack, componentValues);
    }

    public boolean acceptsDefaultState(ResourceLocation item) {
        return absentComponents.isEmpty() && componentValues.isEmpty() || BuiltInRegistries.ITEM.getOptional(item)
                .map(value -> acceptsState(value.getDefaultInstance())).orElse(false);
    }

    static final Codec<MaterialInput> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("material").forGetter(MaterialInput::material),
            ResourceLocation.CODEC.listOf(0, 64).optionalFieldOf("items", List.of()).forGetter(MaterialInput::items),
            ResourceLocation.CODEC.listOf(0, 64).optionalFieldOf("tags", List.of()).forGetter(MaterialInput::tags),
            Codec.BOOL.optionalFieldOf("custom", false).forGetter(MaterialInput::custom),
            Codec.BOOL.optionalFieldOf("enabled", true).forGetter(MaterialInput::enabled),
            MaterialData.Material.CODEC.optionalFieldOf("definition").forGetter(MaterialInput::definition),
            ResourceLocation.CODEC.optionalFieldOf("model").forGetter(MaterialInput::model),
            Codec.BOOL.optionalFieldOf("fallback", false).forGetter(MaterialInput::fallback),
            ResourceLocation.CODEC.listOf(1,16).optionalFieldOf("absent_components",List.of()).forGetter(MaterialInput::absentComponents),
            Codec.unboundedMap(ResourceLocation.CODEC,Codec.STRING).optionalFieldOf("component_values",Map.of()).forGetter(MaterialInput::componentValues),
            ResourceLocation.CODEC.optionalFieldOf("texture_source").forGetter(MaterialInput::textureSource)
    ).apply(instance, MaterialInput::new));

}
