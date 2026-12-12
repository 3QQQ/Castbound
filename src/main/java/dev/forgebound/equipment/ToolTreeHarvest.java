package dev.forgebound.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

final class ToolTreeHarvest {
    private static final int MAX_TREE_HEIGHT = 50;
    private static final int MIN_CANOPY_LEAVES = 4;
    private static final int TREE_DISTANCE_SQUARED = 2500;

    private ToolTreeHarvest() {}

    // Canopy detection and upward neighborhood follow Tinkers' Construct 1 LumberAxe.
    // The queue and visited-set traversal follow Neo Tinkers' TreeAOEIterator.
    @Nullable
    static List<BlockPos> findTree(ServerLevel level, BlockPos origin, Block trunk) {
        if (!level.getBlockState(origin).is(BlockTags.LOGS) || !hasCanopy(level, origin, trunk)) {
            return null;
        }
        var tree = new ArrayList<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        var visited = new HashSet<BlockPos>();
        queue.add(origin);
        visited.add(origin);
        while (!queue.isEmpty()) {
            BlockPos log = queue.removeFirst();
            tree.add(log);
            for (BlockPos candidate : BlockPos.betweenClosed(log.offset(-1, 0, -1), log.offset(1, 1, 1))) {
                if (insideTree(origin, candidate) && loaded(level, candidate)
                        && level.getBlockState(candidate).is(trunk)) {
                    var next = candidate.immutable();
                    if (visited.add(next)) {
                        queue.addLast(next);
                    }
                }
            }
        }
        return tree;
    }

    private static boolean hasCanopy(ServerLevel level, BlockPos origin, Block trunk) {
        BlockPos top = origin;
        for (int height = 1; height <= MAX_TREE_HEIGHT; height++) {
            var above = origin.above(height);
            if (!loaded(level, above)) {
                return false;
            }
            if (!level.getBlockState(above).is(trunk)) {
                break;
            }
            if (height == MAX_TREE_HEIGHT) {
                return false;
            }
            top = above;
        }
        int leaves = 0;
        for (BlockPos pos : BlockPos.betweenClosed(top.offset(-1, -1, -1), top.offset(1, 1, 1))) {
            if (loaded(level, pos) && level.getBlockState(pos).is(BlockTags.LEAVES) && ++leaves >= MIN_CANOPY_LEAVES) {
                return true;
            }
        }
        return false;
    }

    static boolean insideTree(BlockPos origin, BlockPos pos) {
        int x = pos.getX() - origin.getX();
        int y = pos.getY() - origin.getY();
        int z = pos.getZ() - origin.getZ();
        return 9 * x * x + y * y + 9 * z * z < TREE_DISTANCE_SQUARED;
    }

    static boolean loaded(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.hasChunkAt(pos);
    }
}
