package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

record PickaxeCondition(int repairCount, boolean broken) {
    static final PickaxeCondition NEW = new PickaxeCondition(0, false);
    private static final Codec<Integer> REPAIR_COUNT = Codec.intRange(0, Integer.MAX_VALUE);
    static final Codec<PickaxeCondition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            REPAIR_COUNT.fieldOf("repair_count").forGetter(PickaxeCondition::repairCount),
            Codec.BOOL.fieldOf("broken").forGetter(PickaxeCondition::broken)
    ).apply(instance, PickaxeCondition::new));

    static final StreamCodec<ByteBuf, PickaxeCondition> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, PickaxeCondition::repairCount,
            ByteBufCodecs.BOOL, PickaxeCondition::broken,
            PickaxeCondition::new);

    PickaxeCondition {
        if (repairCount < 0) {
            throw new IllegalArgumentException("Negative pickaxe repair count");
        }
    }

    static PickaxeCondition get(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.PICKAXE_CONDITION.get(), NEW);
    }

    PickaxeCondition repaired(int materialsUsed) {
        return new PickaxeCondition((int) Math.min(Integer.MAX_VALUE, (long) repairCount + materialsUsed), false);
    }
}
