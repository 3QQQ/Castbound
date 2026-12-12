package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** A center tank and four lateral tanks, with the classic six- and twelve-tick steps. */
final class CastingChannelBlockEntity extends MetalBlockEntity {
    static final List<Direction> LATERAL = List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST);
    private static final List<Direction> OUTLETS = List.of(Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST);
    private static final int BATCH = 144;
    private final FluidTank center = storage(3 * BATCH);
    private final Map<Direction, FluidTank> arms = new EnumMap<>(Direction.class);
    private final Map<Direction, IFluidHandler> ports = new EnumMap<>(Direction.class);
    private final IFluidHandler inspection = new Port(null);
    private int feedSides;
    private int nextOutlet;
    private int closed;
    private int step;
    private boolean sync;

    CastingChannelBlockEntity(BlockPos pos, BlockState state) {
        super(MetallurgyContent.CHANNEL_ENTITY.get(), pos, state);
        ports.put(Direction.UP, new Port(Direction.UP));
        ports.put(Direction.DOWN, new Port(Direction.DOWN));
        for (var side : LATERAL) {
            arms.put(side, storage(3 * BATCH / 4));
            ports.put(side, new Port(side));
        }
    }

    private FluidTank storage(int capacity) {
        return new FluidTank(capacity) {
            @Override protected void onContentsChanged() {
                setChanged();
                sync = true;
            }
        };
    }

    IFluidHandler port(Direction side) { return side == null ? inspection : ports.get(side); }

    FluidTank fluid(Direction side) {
        return side == null || side.getAxis().isVertical() ? center : arms.get(localSide(side));
    }

    private Direction localSide(Direction side) { return CastingChannelBlock.localSide(getBlockState(), side); }
    private Direction worldSide(Direction side) { return CastingChannelBlock.worldSide(getBlockState(), side); }

    @Override boolean hasContents() { return closed != 0 || hasFluid(); }

    private boolean hasFluid() {
        if (!center.isEmpty()) return true;
        for (var tank : arms.values()) if (!tank.isEmpty()) return true;
        return false;
    }

    static void tick(Level level, BlockPos pos, BlockState state, CastingChannelBlockEntity channel) {
        if (level instanceof ServerLevel server) channel.advance(server);
    }

    private void advance(ServerLevel level) {
        if (++step == 6 && hasFluid()) redistribute(refreshConnections(level));
        if (step == 12) {
            var neighbors = refreshConnections(level);
            if (hasFluid()) output(neighbors);
            step = 0;
        }
        if (feedSides != 0 && !hasFluid()) {
            feedSides = 0;
            setChanged();
        }
        if (sync) {
            sync = false;
            contentsChanged();
        }
    }

    Map<Direction, IFluidHandler> refreshConnections(ServerLevel level) {
        var state = getBlockState();
        var visible = state;
        var neighbors = new EnumMap<Direction, IFluidHandler>(Direction.class);
        for (var side : OUTLETS) {
            var destination = enabled(side) ? FoundryTransfer.port(level, worldPosition.relative(side), side.getOpposite()) : null;
            if (destination != null && level.getBlockEntity(worldPosition.relative(side)) instanceof CastingChannelBlockEntity peer
                    && !peer.enabled(side.getOpposite())) destination = null;
            if (destination != null) neighbors.put(side, destination);
            visible = CastingChannelBlock.connected(visible, side, destination != null);
        }
        if (visible != state) level.setBlock(worldPosition, visible, Block.UPDATE_CLIENTS);
        return neighbors;
    }

    boolean toggle(ServerLevel level, Direction side) {
        var neighbor = worldPosition.relative(side);
        if (FoundryTransfer.port(level, neighbor, side.getOpposite()) == null) return false;
        boolean open = !enabled(side);
        setEnabled(side, open);
        if (side.getAxis().isHorizontal() && level.getBlockEntity(neighbor) instanceof CastingChannelBlockEntity peer) {
            peer.setEnabled(side.getOpposite(), open);
            peer.refreshConnections(level);
        }
        refreshConnections(level);
        return true;
    }

    private boolean enabled(Direction side) { return (closed & (1 << localSide(side).ordinal())) == 0; }
    private boolean isInlet(Direction side) { return (feedSides & (1 << localSide(side).ordinal())) != 0; }

    private void setEnabled(Direction side, boolean enabled) {
        int bit = 1 << localSide(side).ordinal();
        closed = enabled ? closed & ~bit : closed | bit;
        setChanged();
    }

    private void redistribute(Map<Direction, IFluidHandler> neighbors) {
        reserveLateralFlow(neighbors);
        for (var local : LATERAL) {
            var side = worldSide(local);
            if (isInlet(side) || !neighbors.containsKey(side)) FoundryTransfer.deliver(arms.get(local), center, BATCH);
        }
    }

    private void reserveLateralFlow(Map<Direction, IFluidHandler> neighbors) {
        var fluid = center.getFluid();
        if (fluid.isEmpty()) return;
        int below = FoundryTransfer.acceptedBy(neighbors.get(Direction.DOWN), fluid.copyWithAmount(Math.min(BATCH, fluid.getAmount())));
        int sideVolume = Math.min(BATCH, fluid.getAmount() - below);
        if (sideVolume == 0) return;

        var sample = fluid.copyWithAmount(1);
        var outlets = new ArrayList<Direction>(LATERAL.size());
        for (int offset = 0; offset < LATERAL.size(); offset++) {
            var local = LATERAL.get((nextOutlet + offset) % LATERAL.size());
            var side = worldSide(local);
            if (!isInlet(side) && neighbors.containsKey(side) && FoundryTransfer.acceptedBy(arms.get(local), sample) != 0) outlets.add(local);
        }
        if (outlets.isEmpty()) return;

        int each = sideVolume / outlets.size();
        int extra = sideVolume % outlets.size();
        for (int index = 0; index < outlets.size(); index++) {
            FoundryTransfer.deliver(center, arms.get(outlets.get(index)), each + (index < extra ? 1 : 0));
        }
        if (extra > 0) {
            nextOutlet = (LATERAL.indexOf(outlets.get(extra - 1)) + 1) % LATERAL.size();
            setChanged();
        }
    }

    private void output(Map<Direction, IFluidHandler> neighbors) {
        FoundryTransfer.deliver(center, neighbors.get(Direction.DOWN), BATCH);
        for (var local : LATERAL) {
            var side = worldSide(local);
            if (!isInlet(side)) FoundryTransfer.deliver(arms.get(local), neighbors.get(side), BATCH);
        }
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("center", center.writeToNBT(registries, new CompoundTag()));
        arms.forEach((side, tank) -> tag.put(side.getSerializedName(), tank.writeToNBT(registries, new CompoundTag())));
        tag.putInt("closed_ports", closed);
        tag.putInt("flow_step", step);
        tag.putInt("feed_sides", feedSides);
        tag.putInt("next_outlet", nextOutlet);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        center.readFromNBT(registries, tag.getCompound("center"));
        arms.forEach((side, tank) -> tank.readFromNBT(registries, tag.getCompound(side.getSerializedName())));
        closed = tag.getInt("closed_ports");
        step = Math.clamp(tag.getInt("flow_step"), 0, 11);
        feedSides = tag.getInt("feed_sides");
        var legacyProvider = Direction.byName(tag.getString("last_provider"));
        if (!tag.contains("feed_sides") && legacyProvider != null && legacyProvider.getAxis().isHorizontal()) {
            feedSides = 1 << legacyProvider.ordinal();
        }
        nextOutlet = Math.floorMod(tag.getInt("next_outlet"), LATERAL.size());
    }

    private final class Port implements IFluidHandler {
        private final Direction side;

        private Port(Direction side) {
            this.side = side;
        }

        @Override public int getTanks() { return 1; }
        @Override public FluidStack getFluidInTank(int index) { return index == 0 ? fluid(side).getFluid().copy() : FluidStack.EMPTY; }
        @Override public int getTankCapacity(int index) { return index == 0 ? fluid(side).getCapacity() : 0; }
        @Override public boolean isFluidValid(int index, FluidStack fluid) { return index == 0 && canFill() && !fluid.isEmpty(); }

        private boolean canFill() { return side != null && side != Direction.DOWN && enabled(side); }
        private boolean canDrain() { return side != null && side != Direction.UP && enabled(side); }

        @Override public int fill(FluidStack fluid, FluidAction action) {
            if (!canFill()) return 0;
            boolean empty = action.execute() && !hasFluid();
            int amount = fluid(side).fill(fluid, action);
            if (amount > 0 && action.execute()) {
                if (empty) feedSides = 0;
                if (side.getAxis().isHorizontal()) feedSides |= 1 << localSide(side).ordinal();
            }
            return amount;
        }

        @Override public FluidStack drain(FluidStack fluid, FluidAction action) {
            return canDrain() ? fluid(side).drain(fluid, action) : FluidStack.EMPTY;
        }

        @Override public FluidStack drain(int amount, FluidAction action) {
            return canDrain() ? fluid(side).drain(amount, action) : FluidStack.EMPTY;
        }
    }
}
