package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;

/** Tracks the loaded columns a chamber scan can read, including the search beyond its current walls. */
public final class FoundryStructureSnapshot {
    private static final int RECHECK_TICKS = 20;
    private final long checkedAt;
    private final ResourceManager resources;
    private final List<ChunkState> chunks;

    public interface ChunkRevision {
        long forgebound$watchGeometry();
    }

    private FoundryStructureSnapshot(long checkedAt, ResourceManager resources, List<ChunkState> chunks) {
        this.checkedAt = checkedAt;
        this.resources = resources;
        this.chunks = chunks;
    }

    static FoundryStructureSnapshot capture(ServerLevel level, BlockPos controller) {
        int reach = SmelteryStructure.MAX_WIDTH + 1;
        int left = SectionPos.blockToSectionCoord(controller.getX() - reach);
        int right = SectionPos.blockToSectionCoord(controller.getX() + reach);
        int front = SectionPos.blockToSectionCoord(controller.getZ() - reach);
        int back = SectionPos.blockToSectionCoord(controller.getZ() + reach);
        var source = level.getChunkSource();
        var chunks = new ArrayList<ChunkState>();
        for (int x = left; x <= right; x++) {
            for (int z = front; z <= back; z++) {
                if (!source.hasChunk(x, z)) {
                    chunks.add(new ChunkState(x, z, null, 0));
                    continue;
                }
                var chunk = source.getChunkNow(x, z);
                if (!(chunk instanceof ChunkRevision tracked)) return null;
                chunks.add(new ChunkState(x, z, chunk, tracked.forgebound$watchGeometry()));
            }
        }
        return new FoundryStructureSnapshot(level.getGameTime(), level.getServer().getResourceManager(), List.copyOf(chunks));
    }

    boolean current(ServerLevel level) {
        long elapsed = level.getGameTime() - checkedAt;
        if (elapsed < 0 || elapsed >= RECHECK_TICKS || resources != level.getServer().getResourceManager()) return false;
        var source = level.getChunkSource();
        for (var state : chunks) if (!state.matches(source)) return false;
        return true;
    }

    private record ChunkState(int x, int z, LevelChunk chunk, long revision) {
        boolean matches(ServerChunkCache source) {
            if (!source.hasChunk(x, z)) return chunk == null;
            var loaded = source.getChunkNow(x, z);
            return loaded == chunk && loaded instanceof ChunkRevision tracked && tracked.forgebound$watchGeometry() == revision;
        }
    }
}
