package dev.forgebound.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

final class WorkshopLinks {
    private static final int FIRST_BUTTON = 100;
    private static final List<BlockPos> PART_BUILDER_ORDER = columnOrder();
    private static final List<BlockPos> CRAFTING_ORDER = PART_BUILDER_ORDER.stream()
            .sorted(Comparator.comparingInt(pos -> switch (pos.getY()) {
                case 0 -> 0;
                case -1 -> 1;
                default -> 2;
            })).toList();

    record LinkedInventory(Container inventory, Predicate<Player> attached) {
        static LinkedInventory client(Container inventory) { return new LinkedInventory(inventory, player -> true); }
        boolean stillValid(Player player) { return attached.test(player) && inventory.stillValid(player); }
    }

    enum Station {
        CRAFTING(WorkshopStations.CRAFTING), STENCIL(PartStationContent.STENCIL), BUILDER(PartStationContent.BUILDER),
        ASSEMBLY(EquipmentContent.BENCH), FORGE(EquipmentContent.FORGE), PATTERN_CHEST(WorkshopStations.PATTERN_CHEST);

        private final Supplier<? extends Block> block;
        Station(Supplier<? extends Block> block) { this.block = block; }
        Block block() { return block.get(); }
        Component title() { return block().getName(); }
        int button() { return FIRST_BUTTON + ordinal(); }
        int bit() { return 1 << ordinal(); }
    }

    private final ContainerLevelAccess access;
    private final Player viewer;
    private Map<Station, BlockPos> targets = Map.of();
    private long refreshAt = Long.MIN_VALUE;
    private int maskValue;
    private final DataSlot mask = new DataSlot() {
        @Override public int get() {
            refresh();
            return maskValue;
        }

        @Override public void set(int value) { maskValue = value; }
    };

    WorkshopLinks(Player player, ContainerLevelAccess access) {
        this.access = access;
        this.viewer = player;
        refresh();
    }

    private void refresh() {
        if (!(viewer instanceof ServerPlayer)) return;
        long now = viewer.level().getGameTime();
        if (now < refreshAt) return;
        refreshAt = now + 10;
        targets = access.evaluate((level, origin) -> findTargets(level, origin, viewer), Map.of());
        maskValue = targets.keySet().stream().mapToInt(Station::bit).reduce(0, (a, b) -> a | b);
    }

    DataSlot mask() { return mask; }
    boolean contains(Station station) { return (mask.get() & station.bit()) != 0; }
    static boolean isNavigation(int id) { return id >= FIRST_BUTTON && id < FIRST_BUTTON + Station.values().length; }

    boolean open(Player player, int id) {
        if (!(player instanceof ServerPlayer server) || player != viewer || !isNavigation(id)) return false;
        var station = Station.values()[id - FIRST_BUTTON];
        var destination = targets.get(station);
        if (destination == null) return false;
        return access.evaluate((level, origin) -> {
            if (!destination.equals(findTargets(level, origin, player).get(station))) return false;
            var provider = level.getBlockState(destination).getMenuProvider(level, destination);
            return provider != null && server.openMenu(provider).isPresent();
        }, false);
    }

    private static Map<Station, BlockPos> findTargets(Level level, BlockPos origin, Player player) {
        var links = new EnumMap<Station, BlockPos>(Station.class);
        for (var entry : connected(level, origin, player)) {
            links.putIfAbsent(entry.station(), entry.pos());
        }
        if (!links.containsKey(Station.CRAFTING)) return Map.of();
        links.values().removeIf(origin::equals);
        return links;
    }

    static LinkedInventory nearbyPatterns(Level level, BlockPos origin, Player player) {
        for (var entry : connected(level, origin, player)) {
            if (entry.station() != Station.PATTERN_CHEST) continue;
            var pos = entry.pos();
            if (level.getBlockEntity(pos) instanceof WorkshopStorage storage && storage.isPatternChest()) {
                var link = new LinkedInventory(storage, viewer -> viewer.level() == level && loadedAndReachable(level, viewer, pos)
                        && level.getBlockEntity(pos) == storage && storage.isPatternChest() && storage.canOpen(viewer)
                        && connected(level, origin, viewer).stream().anyMatch(attached -> attached.pos().equals(pos)));
                if (link.stillValid(player)) return link;
            }
        }
        return null;
    }

    private record ConnectedStation(Station station, BlockPos pos) {}

    private static List<ConnectedStation> connected(Level level, BlockPos origin, Player player) {
        var stations = new ArrayList<ConnectedStation>();
        var visited = new HashSet<BlockPos>();
        var remaining = new ArrayDeque<BlockPos>();
        remaining.add(origin);
        while (!remaining.isEmpty()) {
            var pos = remaining.removeFirst();
            if (!visited.add(pos) || !loadedAndReachable(level, player, pos)) continue;
            var state = level.getBlockState(pos);
            for (var station : Station.values()) {
                if (!state.is(station.block())) continue;
                stations.add(new ConnectedStation(station, pos));
                for (var direction : Direction.Plane.HORIZONTAL) remaining.addLast(pos.relative(direction));
                break;
            }
        }
        return stations;
    }

    static LinkedInventory nearbyChest(Level level, BlockPos origin, Player player) {
        return nearbyStorage(level, origin, player, CRAFTING_ORDER, pos -> {
            var state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof ChestBlock chest) || !(level.getBlockEntity(pos) instanceof ChestBlockEntity left)) return null;
            var other = state.getValue(ChestBlock.TYPE) == ChestType.SINGLE ? null : pos.relative(ChestBlock.getConnectedDirection(state));
            if (other != null && !loadedAndReachable(level, player, other)) return null;
            var right = other != null && level.getBlockEntity(other) instanceof ChestBlockEntity mate ? mate : null;
            if (other != null && right == null) return null;
            var container = ChestBlock.getContainer(chest, state, level, pos, false);
            if (container == null || container.getContainerSize() != (right == null ? 27 : 54)) return null;
            var link = new LinkedInventory(container, viewer -> {
                if (viewer.level() != level || !loadedAndReachable(level, viewer, pos) || level.getBlockEntity(pos) != left) return false;
                var current = level.getBlockState(pos);
                if (!sameChestOrientation(state, current)) return false;
                if (other != null && (!loadedAndReachable(level, viewer, other) || level.getBlockEntity(other) != right)) return false;
                var combined = ChestBlock.getContainer(chest, current, level, pos, false);
                return combined != null && combined.getContainerSize() == container.getContainerSize()
                        && left.canOpen(viewer) && (right == null || right.canOpen(viewer));
            });
            if (!link.stillValid(player)) return null;
            left.unpackLootTable(player);
            if (right != null) right.unpackLootTable(player);
            return link;
        });
    }

    private static boolean sameChestOrientation(BlockState expected, BlockState current) {
        return current.is(expected.getBlock()) && current.getValue(ChestBlock.TYPE) == expected.getValue(ChestBlock.TYPE)
                && current.getValue(ChestBlock.FACING) == expected.getValue(ChestBlock.FACING);
    }

    private static LinkedInventory nearbyStorage(Level level, BlockPos origin, Player player, List<BlockPos> order,
                                                  Function<BlockPos, LinkedInventory> finder) {
        for (var offset : order) {
            var pos = origin.offset(offset);
            if (!loadedAndReachable(level, player, pos)) continue;
            var storage = finder.apply(pos);
            if (storage != null) return storage;
        }
        return null;
    }

    // The classic Part Builder searches each column bottom to top before advancing.
    private static List<BlockPos> columnOrder() {
        var positions = new ArrayList<BlockPos>(27);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                for (int y = -1; y <= 1; y++) positions.add(new BlockPos(x, y, z));
            }
        }
        return List.copyOf(positions);
    }

    private static boolean loadedAndReachable(Level level, Player player, BlockPos pos) {
        return player.distanceToSqr(pos.getCenter()) <= 64 && level.hasChunkAt(pos);
    }
}
