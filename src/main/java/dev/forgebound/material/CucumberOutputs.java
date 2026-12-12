package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

import java.lang.reflect.Method;
import java.util.Set;

/** Uses Cucumber's active tag mapping, including the pack's Almost Unified preferences. */
final class CucumberOutputs {
    private static final Method SELECTOR = findSelector();

    private CucumberOutputs() {}

    static Set<ResourceLocation> select(ResourceLocation tag, Set<ResourceLocation> candidates) {
        if (candidates.size() <= 1) return candidates;
        if (SELECTOR == null) return Set.of();
        try {
            if (SELECTOR.invoke(null, tag.toString()) instanceof Item item) {
                var selected = BuiltInRegistries.ITEM.getKey(item);
                if (candidates.contains(selected)) return Set.of(selected);
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // An unresolved choice cannot supply any of the tag's alternatives.
        }
        return Set.of();
    }

    private static Method findSelector() {
        try {
            return Class.forName("com.blakebr0.cucumber.crafting.TagMapper").getMethod("getItemForTag", String.class);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }
}
