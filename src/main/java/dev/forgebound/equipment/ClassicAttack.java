package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** A tool's flat attack and final damage multiplier in the 1.7 combat rules. */
public record ClassicAttack(int base, float multiplier) {
    public static final Codec<ClassicAttack> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("base").forGetter(ClassicAttack::base),
            Codec.floatRange(0, 64).optionalFieldOf("multiplier", 1F).forGetter(ClassicAttack::multiplier)
    ).apply(fields, ClassicAttack::new));

    ClassicAttack fitted(ToolAssemblyStats stats) {
        long attack = base + (long) (stats.classicHeadSum() / stats.attackHeads());
        if (attack % stats.attackHeads() != 0) attack++;
        return new ClassicAttack((int) Math.clamp(attack, 0, Integer.MAX_VALUE), multiplier);
    }

    int damage(int quartz) {
        return (int) (Math.max(1L, (long) base + quartz) * multiplier);
    }
}
