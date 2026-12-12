package dev.forgebound.material;

import dev.shadowsoffire.apotheosis.socket.gem.GemItem;
import dev.shadowsoffire.apotheosis.socket.gem.GemRegistry;
import dev.shadowsoffire.apotheosis.socket.gem.Purity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Uses Apotheosis's own registry and allowed purities for actual, displayable raw gems. */
final class ApotheosisGemInputs {
    private static final AcquisitionResource GEM = AcquisitionResource.item("apotheosis:gem");
    private ApotheosisGemInputs() {}

    static boolean isAvailable(ItemStack stack) {
        var holder = GemItem.getGem(stack);
        return holder.isBound() && GemItem.getPurity(stack).isAtLeast(holder.get().getMinPurity());
    }

    static List<ItemStack> examples(String name) {
        var id = ResourceLocation.tryParse(name);
        if (id == null) return List.of();
        var holder = GemRegistry.INSTANCE.holder(id);
        if (!holder.isBound()) return List.of();
        var gem = holder.get();
        return Arrays.stream(Purity.values()).filter(purity -> purity.isAtLeast(gem.getMinPurity()))
                .map(gem::toStack).filter(stack -> !stack.isEmpty()).toList();
    }

    static AcquisitionResource familyStock(ResourceLocation gem) {
        return GEM.state("family/" + gem.getNamespace() + "/" + gem.getPath());
    }

    static AcquisitionResource purityStock(ResourceLocation gem, Purity purity) {
        return GEM.state("purity/" + gem.getNamespace() + "/" + gem.getPath() + "/" + purity.getSerializedName());
    }

    static Map<AcquisitionResource,ResourceLocation> costBindings(List<MaterialInput> inputs,
            Map<ResourceLocation,Set<ResourceLocation>> tags, Set<ResourceLocation> knownMaterials) {
        var bindings = new TreeMap<AcquisitionResource,ResourceLocation>();
        if (inputs.stream().noneMatch(input -> input.componentValues().containsKey(GEM.id()))) return bindings;
        var index = new MaterialInputIndex(inputs);
        var memberships = tags.entrySet().stream().filter(entry -> entry.getValue().contains(GEM.id())).map(Map.Entry::getKey).toList();
        for (var gem : GemRegistry.INSTANCE.getValues()) {
            var valid = Arrays.stream(Purity.values()).filter(grade -> grade.isAtLeast(gem.getMinPurity())).toList();
            var materials = new EnumMap<Purity,ResourceLocation>(Purity.class);
            for (var grade : valid) {
                var rules = index.matches(gem.toStack(grade), memberships.stream());
                var selected = dev.forgebound.api.v1.CoreApi.identifyInput(rules,GEM.id(),knownMaterials,memberships::contains);
                if (selected.size()==1) materials.put(grade,selected.getFirst());
            }
            if (materials.size()==valid.size() && materials.values().stream().distinct().count()==1) {
                bindings.put(familyStock(gem.getId()),materials.values().iterator().next());
            } else {
                materials.forEach((grade, material) -> bindings.put(purityStock(gem.getId(),grade),material));
            }
        }
        return bindings;
    }
}
