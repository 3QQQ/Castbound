package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.RandomSource;

/** Tinkers' Construct 1 ModLapis progress and promotion rules. */
record LuckUpgrade(int units, int fortune, int looting) {
    static final int CAP = 450;
    static final LuckUpgrade EMPTY = new LuckUpgrade(0, 0, 0);

    private static final Codec<Integer> LEVEL = Codec.intRange(0, 3);
    static final Codec<LuckUpgrade> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.intRange(0, CAP).fieldOf("units").forGetter(LuckUpgrade::units),
            LEVEL.fieldOf("fortune").forGetter(LuckUpgrade::fortune),
            LEVEL.fieldOf("looting").forGetter(LuckUpgrade::looting)
    ).apply(instance, LuckUpgrade::new));

    LuckUpgrade addMaterial(int count) {
        int progress = units + count;
        int level = progress >= CAP ? 3 : progress >= 300 ? 2 : progress >= 100 ? 1 : 0;
        return new LuckUpgrade(progress, Math.max(level, fortune), Math.max(level, looting));
    }

    LuckUpgrade use(RandomSource random, boolean harvest, boolean weapon) {
        if (units == 0 || units == CAP) {
            return this;
        }
        int progress = units + (random.nextInt(50) == 0 ? 1 : 0);
        int newFortune = harvest ? Math.max(fortune, rollLevel(progress, random)) : fortune;
        int newLooting = weapon ? Math.max(looting, rollLevel(progress, random)) : looting;
        return new LuckUpgrade(progress, newFortune, newLooting);
    }

    private static int rollLevel(int units, RandomSource random) {
        if (units >= CAP) {
            return 3;
        }
        if (units >= 350) {
            return random.nextInt(1300 - units) == 0 ? 3 : 0;
        }
        if (units >= 125) {
            return random.nextInt(775 - units) == 0 ? 2 : 0;
        }
        return units >= 10 && random.nextInt(275 - units) == 0 ? 1 : 0;
    }
}
