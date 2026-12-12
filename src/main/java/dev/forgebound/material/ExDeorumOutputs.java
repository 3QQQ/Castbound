package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Map;
import java.util.Set;

/** Uses Ex Deorum's configured ore when present, then sorts the prepared tag as the native recipe does. */
final class ExDeorumOutputs {
    private ExDeorumOutputs() {}

    static Set<ResourceLocation> select(ResourceLocation tag, Set<ResourceLocation> candidates) {
        var key = TagKey.create(Registries.ITEM, tag);
        try {
            var source = Class.forName("thedarkcolour.exdeorum.compat.PreferredOres");
            var field = source.getDeclaredField("PREFERRED_ORE_ITEMS");
            if (field.trySetAccessible()) {
                if (field.get(null) instanceof Map<?, ?> preferred && preferred.get(key) instanceof Item item && item != Items.AIR) {
                    return Set.of(BuiltInRegistries.ITEM.getKey(item));
                }
            } else if (source.getMethod("getPreferredOre", TagKey.class).invoke(null, key) instanceof Item item
                    && candidates.contains(BuiltInRegistries.ITEM.getKey(item))) {
                return Set.of(BuiltInRegistries.ITEM.getKey(item));
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // The tag alone provides the native fallback for an unconfigured ore.
        }
        return candidates.stream().min(ResourceLocation::compareTo).map(Set::of).orElseGet(Set::of);
    }
}
