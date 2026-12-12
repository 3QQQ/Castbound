package dev.forgebound.metallurgy;

import dev.forgebound.processing.BlockInventoryDrops;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

import java.util.Objects;

/** Owns a chamber, its ordered liquid storage and the drains belonging to the current shape. */
abstract class FoundryController extends MetalBlockEntity {
    static final int MAX_CELLS = SmelteryStructure.MAX_WIDTH * SmelteryStructure.MAX_WIDTH * 4064;
    private final SmelteryStructure.Profile profile;
    private final int cellCapacity;
    private final String sizeKey;
    private SmelteryStructure structure;
    private FoundryStructureSnapshot structureSnapshot;
    private int cells;
    private int lastDrainSignal = -1;
    private int[] chamberBounds = {};
    final SmelteryTank tank = new SmelteryTank(this::capacity, this::liquidsChanged);

    FoundryController(BlockEntityType<?> type, BlockPos pos, BlockState state, SmelteryStructure.Profile profile,
                      int cellCapacity, String sizeKey) {
        super(type, pos, state);
        this.profile = profile;
        this.cellCapacity = cellCapacity;
        this.sizeKey = sizeKey;
    }

    final SmelteryStructure structure() { return structure; }
    final int cells() { return cells; }
    final int cellCapacity() { return cellCapacity; }
    final int capacity() { return (int) Math.min(Integer.MAX_VALUE, (long) cells * cellCapacity); }
    final int[] chamberBounds() { return chamberBounds; }

    final boolean refreshStructure() {
        if (!(level instanceof ServerLevel server) || isRemoved()) return false;
        if (structureSnapshot != null && structureSnapshot.current(server)) return structure != null;
        structureSnapshot = FoundryStructureSnapshot.capture(server, worldPosition);
        var state = getBlockState();
        var next = SmelteryStructure.find(level, worldPosition, state.getValue(MetalStationBlock.FACING), state.getBlock(), profile);
        int size = next == null ? 0 : next.slots();
        if (!Objects.equals(structure, next) || cells != size || state.getValue(MetalStationBlock.FORMED) != (next != null)) {
            var previous = structure;
            structure = next;
            cells = size;
            chamberBounds = next == null ? new int[0] : next.bounds();
            if (previous != null && next != null) {
                var active = next.drains();
                for (var pos : previous.drains()) {
                    if (!active.contains(pos)) disconnectDrain(pos);
                }
            } else if (previous != null) {
                // Invalid chambers keep their port links so an intact structure can be found again on access.
                notifyDrains(previous);
            }
            chamberChanged(size);
            setFormedState(next != null);
            lastDrainSignal = -1;
            contentsChanged();
        }
        if (next == null) return false;
        for (var pos : next.drains()) {
            if (level.getBlockEntity(pos) instanceof SmelteryDrainBlockEntity drain) drain.connect(worldPosition);
        }
        publishDrainSignal();
        return true;
    }

    void chamberChanged(int size) {}

    private void setFormedState(boolean formed) {
        var current = getBlockState();
        var next = current.setValue(MetalStationBlock.FORMED, formed);
        if (!formed && next.hasProperty(MetalStationBlock.LIT)) next = next.setValue(MetalStationBlock.LIT, false);
        if (next != current) level.setBlock(worldPosition, next, Block.UPDATE_CLIENTS);
    }

    final boolean includesDrain(BlockPos drain) { return structure != null && structure.drains().contains(drain); }

    final boolean canDrainAt(BlockPos drain) { return refreshStructure() && includesDrain(drain); }

    int fillFromDrain(FluidStack fluid, FluidAction action) {
        return tank.fill(fluid, action);
    }

    static void disconnectRemovedController(Level level, BlockPos pos, BlockState state, BlockState replacement) {
        if (BlockInventoryDrops.onRemoval(level, state, replacement)
                && level.getBlockEntity(pos) instanceof FoundryController controller && controller.structure != null) {
            controller.structure.drains().forEach(controller::disconnectDrain);
        }
    }

    private void disconnectDrain(BlockPos pos) {
        if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof SmelteryDrainBlockEntity drain) {
            drain.disconnect(worldPosition);
        }
    }

    final int tankSignal() { return liquidSignal(tank.volume(), capacity()); }

    private void liquidsChanged() {
        contentsChanged();
        publishDrainSignal();
    }

    private void publishDrainSignal() {
        if (structure == null || !(level instanceof ServerLevel)) return;
        int current = tankSignal();
        if (lastDrainSignal == current) return;
        lastDrainSignal = current;
        notifyDrains(structure);
    }

    private void notifyDrains(SmelteryStructure frame) {
        for (var pos : frame.drains()) {
            if (level.hasChunkAt(pos) && level.getBlockState(pos).is(MetallurgyContent.DRAIN.get())) {
                level.updateNeighbourForOutputSignal(pos, MetallurgyContent.DRAIN.get());
            }
        }
    }

    final CompoundTag chamberData(HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        tag.put("liquids", tank.save(registries));
        tag.putInt(sizeKey, cells);
        if (chamberBounds.length != 0) tag.putIntArray("chamber_bounds", chamberBounds);
        return tag;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.merge(chamberData(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        structure = null;
        structureSnapshot = null;
        lastDrainSignal = -1;
        cells = Math.clamp(tag.getInt(sizeKey), 0, MAX_CELLS);
        chamberBounds = tag.getIntArray("chamber_bounds");
        if (tag.contains("liquids", Tag.TAG_LIST)) tank.load(tag.getList("liquids", Tag.TAG_COMPOUND), registries);
    }
}
