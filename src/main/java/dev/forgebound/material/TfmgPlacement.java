package dev.forgebound.material;

import dev.forgebound.Forgebound;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

import java.util.Map;
import java.util.function.BooleanSupplier;

final class TfmgPlacement {
    private TfmgPlacement() {}

    static boolean present(ChunkGenerator generator, PlacedFeature feature) {
        return generator.getBiomeSource().possibleBiomes().stream()
                .anyMatch(biome -> generator.getBiomeGenerationSettings(biome).hasFeature(feature));
    }

    static boolean configEnabled(PlacementModifier modifier) {
        try {
            var type = modifier.getClass();
            var option = type.getMethod("option").invoke(modifier);
            var expected = (boolean) type.getMethod("enabledWhen").invoke(modifier);
            var options = (Map<?, ?>) type.getField("OPTIONS").get(null);
            return options.get(option) instanceof BooleanSupplier value && value.getAsBoolean() == expected;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            Forgebound.LOGGER.debug("Native TFMG placement gate is unavailable", unavailable);
            return false;
        }
    }
}
