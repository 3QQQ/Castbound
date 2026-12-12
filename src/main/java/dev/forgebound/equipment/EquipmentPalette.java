package dev.forgebound.equipment;

import java.util.Arrays;
import java.util.Comparator;
import java.util.NavigableMap;

/** Converts the luminance of a part template to the shades of an installed material texture. */
final class EquipmentPalette {
    private static final int[] LEVELS = {0, 63, 102, 140, 178, 216, 255};
    private static final double[] QUANTILES = {0, 0.08, 0.25, 0.47, 0.66, 0.84, 0.98};
    private final int[] colors = new int[256];

    private EquipmentPalette(int[] stops) {
        for (int i = 1; i < LEVELS.length; i++) {
            int first = LEVELS[i - 1], last = LEVELS[i];
            for (int light = first; light <= last; light++) {
                colors[light] = interpolate(stops[i - 1], stops[i], light - first, last - first);
            }
        }
    }

    static EquipmentPalette fromArgb(NavigableMap<Integer, Integer> stops) {
        var result = new EquipmentPalette(new int[LEVELS.length]);
        for (int light = 0; light < 256; light++) {
            var low = stops.floorEntry(light);
            var high = stops.ceilingEntry(light);
            if (low == null) low = high;
            if (high == null) high = low;
            int a = Integer.reverseBytes(low.getValue()) >>> 8;
            int b = Integer.reverseBytes(high.getValue()) >>> 8;
            result.colors[light] = low.getKey().equals(high.getKey()) ? a
                    : interpolate(a, b, light - low.getKey(), high.getKey() - low.getKey());
        }
        return result;
    }

    static int grayscale(int pixel) {
        int shade = light(pixel);
        return (pixel & 0xFF000000) | shade | (shade << 8) | (shade << 16);
    }

    /** NativeImage pixels use ABGR byte order. Ignore transparent padding when sampling. */
    static EquipmentPalette sample(int[] pixels) {
        var colors = Arrays.stream(pixels).filter(pixel -> (pixel >>> 24) >= 128)
                .boxed().sorted(Comparator.comparingInt(EquipmentPalette::light)).toList();
        if (colors.isEmpty()) return null;
        var stops = new int[LEVELS.length];
        for (int i = 1; i < stops.length; i++) {
            stops[i] = colors.get((int) ((colors.size() - 1) * QUANTILES[i])) & 0xFFFFFF;
        }
        return new EquipmentPalette(stops);
    }

    int render(int pixel) {
        int alpha = pixel & 0xFF000000;
        return alpha == 0 ? pixel : alpha | colors[light(pixel)];
    }

    static int brightestVisible(int[] pixels) {
        return Arrays.stream(pixels).filter(pixel -> (pixel >>> 24) >= 128).map(EquipmentPalette::light).max().orElse(0);
    }

    int renderDarkPart(int pixel, int brightest) {
        int alpha = pixel & 0xFF000000;
        int shade = Math.min(255, Math.round((float) light(pixel) * LEVELS[4] / brightest));
        return alpha == 0 ? pixel : alpha | colors[shade];
    }

    private static int light(int abgr) {
        return Math.round(0.2126F * (abgr & 255) + 0.7152F * ((abgr >>> 8) & 255) + 0.0722F * ((abgr >>> 16) & 255));
    }

    private static int interpolate(int low, int high, int position, int range) {
        int result = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = (low >>> shift) & 255, b = (high >>> shift) & 255;
            result |= ((a * (range - position) + b * position) / range) << shift;
        }
        return result;
    }
}
