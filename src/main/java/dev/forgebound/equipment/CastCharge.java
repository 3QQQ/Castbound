package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Liquid actually paid for a loose part or for one slot of fitted equipment. */
public record CastCharge(ResourceLocation fluid, int amount, Optional<Core> core) {
    static final int MAX_AMOUNT = 10000;
    private static final Codec<Integer> AMOUNT = Codec.intRange(1, MAX_AMOUNT);

    public record Core(ResourceLocation fluid, int amount) {
        static final Codec<Core> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("fluid").forGetter(Core::fluid),
                AMOUNT.fieldOf("amount").forGetter(Core::amount)
        ).apply(fields, Core::new));
    }

    static final Codec<CastCharge> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            ResourceLocation.CODEC.fieldOf("fluid").forGetter(CastCharge::fluid),
            AMOUNT.fieldOf("amount").forGetter(CastCharge::amount),
            Core.CODEC.optionalFieldOf("core").forGetter(CastCharge::core)
    ).apply(fields, CastCharge::new));

    public CastCharge(ResourceLocation fluid, int amount) {
        this(fluid, amount, Optional.empty());
    }

    public static int amountPerItem(int paid, int count) {
        return Math.min(MAX_AMOUNT, paid / count);
    }

    private static final Set<String> SLOTS = Set.of("0", "1", "2", "3");
    static final Codec<Map<String, CastCharge>> FITTED = Codec.unboundedMap(Codec.STRING, CODEC).validate(
            entries -> SLOTS.containsAll(entries.keySet()) ? DataResult.success(Map.copyOf(entries))
                    : DataResult.error(() -> "Invalid fitted cast slot"));
}
