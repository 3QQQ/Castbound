package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.Tags;

import java.util.ArrayList;
import java.util.List;

/** Tinkers' Construct 1's open chamber, cornerless wall rings, and full seared floor. */
record SmelteryStructure(int minX, int maxX, int minZ, int maxZ, int bottomY, int topY,
                         List<BlockPos> fuelTanks, List<BlockPos> drains) {
    static final int MAX_WIDTH = 7;

    enum Profile { SMELTERY, DEEP_TANK }

    int footprint() { return (maxX - minX + 1) * (maxZ - minZ + 1); }
    int slots() { return footprint() * (topY - bottomY + 1); }
    int[] bounds() { return new int[]{minX, maxX, minZ, maxZ, bottomY, topY}; }

    AABB interior() { return new AABB(minX, bottomY, minZ, maxX + 1, topY + 1, maxZ + 1); }

    static SmelteryStructure find(Level level, BlockPos controller, Direction facing, Block controllerBlock, Profile profile) {
        boolean sealed = profile == Profile.DEEP_TANK;
        var chamber = controller.relative(facing.getOpposite());
        if (!level.hasChunkAt(chamber) || !level.isEmptyBlock(chamber)) return null;
        int minX = edge(level, chamber, Direction.WEST).getX();
        int maxX = edge(level, chamber, Direction.EAST).getX();
        int minZ = edge(level, chamber, Direction.NORTH).getZ();
        int maxZ = edge(level, chamber, Direction.SOUTH).getZ();
        if (maxX - minX + 1 > MAX_WIDTH || maxZ - minZ + 1 > MAX_WIDTH) return null;
        int y = controller.getY();
        var boundary = new Bounds(minX, maxX, minZ, maxZ, controller, controllerBlock, sealed);
        var base = boundary.ring(level, y);
        if (base == null || !sealed && base.tanks.isEmpty()) return null;
        var tanks = new ArrayList<>(base.tanks);
        var drains = new ArrayList<>(base.drains);
        int bottom = y;
        while (bottom > level.getMinBuildHeight()) {
            if (boundary.floor(level, bottom - 1)) break;
            var below = boundary.ring(level, bottom - 1);
            if (below == null) return null;
            tanks.addAll(below.tanks);
            drains.addAll(below.drains);
            bottom--;
        }
        if (bottom == level.getMinBuildHeight()) return null;

        int top = y;
        while (top + 1 < level.getMaxBuildHeight()) {
            var above = boundary.ring(level, top + 1);
            if (above == null) break;
            tanks.addAll(above.tanks);
            drains.addAll(above.drains);
            top++;
        }
        if (sealed && (top + 1 >= level.getMaxBuildHeight() || !boundary.roof(level, top + 1))) return null;
        return new SmelteryStructure(minX, maxX, minZ, maxZ, bottom, top, List.copyOf(tanks), List.copyOf(drains));
    }

    private static BlockPos edge(Level level, BlockPos start, Direction step) {
        var edge = start;
        for (int distance = 0; distance < MAX_WIDTH; distance++) {
            var next = edge.relative(step);
            if (!level.hasChunkAt(next) || !level.isEmptyBlock(next)) break;
            edge = next;
        }
        return edge;
    }

    private record Ring(List<BlockPos> tanks, List<BlockPos> drains) {
        Ring() { this(new ArrayList<>(), new ArrayList<>()); }
    }

    private record Bounds(int minX, int maxX, int minZ, int maxZ, BlockPos controller, Block controllerBlock, boolean sealed) {
        boolean floor(Level level, int y) {
            for (var p : BlockPos.betweenClosed(minX, y, minZ, maxX, y, maxZ)) {
                if (!level.hasChunkAt(p) || !level.getBlockState(p).is(MetallurgyContent.SEARED_BRICKS.get())) return false;
            }
            return true;
        }

        boolean roof(Level level, int y) {
            for (var p : BlockPos.betweenClosed(minX, y, minZ, maxX, y, maxZ)) {
                if (!level.hasChunkAt(p)) return false;
                var state = level.getBlockState(p);
                if (!state.is(MetallurgyContent.SEARED_BRICKS.get()) && !state.is(Tags.Blocks.GLASS_BLOCKS)) return false;
            }
            return true;
        }

        Ring ring(Level level, int y) {
            for (var p : BlockPos.betweenClosed(minX, y, minZ, maxX, y, maxZ)) {
                if (!level.hasChunkAt(p) || !level.isEmptyBlock(p)) return null;
            }
            var ring = new Ring();
            for (int x = minX; x <= maxX; x++) {
                if (!wall(level, new BlockPos(x, y, minZ - 1), Direction.NORTH, ring)
                        || !wall(level, new BlockPos(x, y, maxZ + 1), Direction.SOUTH, ring)) return null;
            }
            for (int z = minZ; z <= maxZ; z++) {
                if (!wall(level, new BlockPos(minX - 1, y, z), Direction.WEST, ring)
                        || !wall(level, new BlockPos(maxX + 1, y, z), Direction.EAST, ring)) return null;
            }
            return ring;
        }

        private boolean wall(Level level, BlockPos pos, Direction outside, Ring ring) {
            if (!level.hasChunkAt(pos)) return false;
            var state = level.getBlockState(pos);
            if (state.is(MetallurgyContent.SEARED_BRICKS.get())) return true;
            if (pos.equals(controller)) return state.is(controllerBlock);
            if (sealed && state.is(Tags.Blocks.GLASS_BLOCKS)) return true;
            if (!sealed && (state.is(MetallurgyContent.TANK.get()) || state.is(MetallurgyContent.GAUGE.get()))) {
                ring.tanks.add(pos);
                return true;
            }
            if (state.is(MetallurgyContent.DRAIN.get())) {
                if (state.getValue(MetalStationBlock.FACING) == outside) ring.drains.add(pos);
                return true;
            }
            return false;
        }
    }
}
