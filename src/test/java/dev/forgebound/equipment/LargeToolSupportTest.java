package dev.forgebound.equipment;

import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LargeToolSupportTest {
    @Test
    void largeToolsMineOneCenteredPlaneInEveryDirection() {
        BlockPos origin = new BlockPos(8, 64, -7);
        for (Direction.Axis axis : Direction.Axis.values()) {
            var positions = new HashSet<BlockPos>();
            ToolAreaMining.plane(origin, axis).forEach(pos -> positions.add(pos.immutable()));
            assertEquals(9, positions.size());
            assertTrue(positions.contains(origin));
            assertTrue(positions.stream().allMatch(pos -> pos.get(axis) == origin.get(axis) && pos.distManhattan(origin) <= 2));
        }
    }

    @Test
    void fourPartComponentsKeepBothPositionsEvenForTheSamePlate() {
        var plate = ResourceLocation.parse("example:plate");
        var parts = new FourPartToolParts(ResourceLocation.parse("example:head"), ResourceLocation.parse("example:rod"), plate, plate);
        var json = FourPartToolParts.CODEC.encodeStart(JsonOps.INSTANCE, parts).getOrThrow();
        assertEquals(parts, FourPartToolParts.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
        var buffer = Unpooled.buffer();
        try {
            FourPartToolParts.STREAM_CODEC.encode(buffer, parts);
            assertEquals(parts, FourPartToolParts.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
