package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.TreeMap;

/** The last repair or scheduled random attempt for each timed effect on an item. */
record RepairTiming(Map<ResourceLocation,Long> periodic, long mossTick) {
    private static final RepairTiming EMPTY = new RepairTiming(Map.of(), -1);
    static final Codec<RepairTiming> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.unboundedMap(ResourceLocation.CODEC, Codec.LONG).optionalFieldOf("periodic", Map.of()).forGetter(RepairTiming::periodic),
            Codec.LONG.optionalFieldOf("moss", -1L).forGetter(RepairTiming::mossTick)
    ).apply(fields, RepairTiming::new));

    RepairTiming {
        periodic = Map.copyOf(periodic);
    }

    static RepairTiming get(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.REPAIR_TIMING.get(), EMPTY);
    }

    static boolean ready(long now, long previous, long initialPhase, int interval) {
        if (previous < 0 || previous > now) return initialPhase % interval == 0;
        return now - previous >= interval;
    }

    void recordMoss(ItemStack stack, long time) {
        stack.set(EquipmentContent.REPAIR_TIMING.get(), new RepairTiming(periodic, time));
    }

    static void recordPeriodic(ItemStack stack, Map<ResourceLocation,Long> attempts) {
        var current = get(stack);
        var merged = new TreeMap<>(current.periodic());
        merged.putAll(attempts);
        stack.set(EquipmentContent.REPAIR_TIMING.get(), new RepairTiming(merged, current.mossTick()));
    }
}
