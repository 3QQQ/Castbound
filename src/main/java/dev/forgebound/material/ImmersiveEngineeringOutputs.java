package dev.forgebound.material;

import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/** Uses the optional mod's published selector with the tags prepared for this reload. */
final class ImmersiveEngineeringOutputs {
    private static final Method SELECTOR = findSelector();

    private ImmersiveEngineeringOutputs() {}

    static Set<ResourceLocation> select(Set<ResourceLocation> candidates) {
        if (candidates.size() <= 1) return candidates;
        if (SELECTOR == null) return Set.of();
        Function<ResourceLocation, ResourceLocation> location = Function.identity();
        try {
            var result = SELECTOR.invoke(null, candidates.stream(), location);
            if (result instanceof Optional<?> selected && selected.orElse(null) instanceof ResourceLocation id && candidates.contains(id)) {
                return Set.of(id);
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Unsupported versions leave ambiguous outputs unpriced.
        }
        return Set.of();
    }

    private static Method findSelector() {
        try {
            return Class.forName("blusunrize.immersiveengineering.api.IEApi")
                    .getMethod("getPreferredElementbyMod", Stream.class, Function.class);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }
}
