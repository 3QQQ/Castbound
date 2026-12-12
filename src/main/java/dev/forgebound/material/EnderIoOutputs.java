package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

import java.lang.reflect.Method;
import java.util.Set;

/** Ender IO first asks Almost Unified, then picks its own item or the first tag member. */
final class EnderIoOutputs {
    private static final Method UNIFIED_SELECTOR = findSelector();

    private EnderIoOutputs() {}

    static Set<ResourceLocation> select(ResourceLocation tag, Set<ResourceLocation> candidates) {
        if (UNIFIED_SELECTOR != null) {
            try {
                var value = UNIFIED_SELECTOR.invoke(null, TagKey.create(Registries.ITEM, tag));
                if (value instanceof Item item) {
                    var id = BuiltInRegistries.ITEM.getKey(item);
                    if (candidates.contains(id)) return Set.of(id);
                }
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // The native fallback only needs the current tag members.
            }
        }
        return candidates.stream().filter(id -> id.getNamespace().equals("enderio")).findFirst()
                .or(() -> candidates.stream().findFirst()).map(Set::of).orElseGet(Set::of);
    }

    private static Method findSelector() {
        try {
            return Class.forName("com.enderio.enderio.compat.almostunified.AlmostUnifiedCompat")
                    .getMethod("getTagTargetItem", TagKey.class);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }
}
