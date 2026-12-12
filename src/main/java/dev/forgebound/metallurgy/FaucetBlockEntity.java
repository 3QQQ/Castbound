package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

final class FaucetBlockEntity extends MetalBlockEntity {
    private static final int BATCH_SIZE = 144;
    private static final int FLOW_PER_TICK = 6;
    static final int FULL_BATCH_TICKS = BATCH_SIZE / FLOW_PER_TICK;

    private final FluidTank held = new FluidTank(BATCH_SIZE) {
        @Override protected void onContentsChanged() { setChanged(); }
    };
    private long nextPourAt;
    private boolean transferring;

    FaucetBlockEntity(BlockPos pos, BlockState state) {
        super(MetallurgyContent.FAUCET_ENTITY.get(), pos, state);
    }

    int readyIn(long time) { return (int) Math.clamp(nextPourAt - time, 0L, FULL_BATCH_TICKS); }
    boolean canOpen(long time) { return !transferring && readyIn(time) == 0; }

    int transfer(IFluidHandler source, IFluidHandler destination, long time) {
        if (!canOpen(time)) return 0;
        transferring = true;
        try {
            int amount = FoundryTransfer.transfer(source, destination, held);
            if (amount > 0) {
                nextPourAt = time + Math.ceilDiv(amount, FLOW_PER_TICK);
                setChanged();
            }
            return amount;
        } finally {
            transferring = false;
        }
    }

    @Override boolean hasContents() { return !held.isEmpty(); }

    @Override public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server && getBlockState().getValue(BlockStateProperties.OPEN)) {
            server.scheduleTick(worldPosition, getBlockState().getBlock(), Math.max(1, readyIn(server.getGameTime())));
        }
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (nextPourAt != 0) tag.putLong("next_pour_at", nextPourAt);
        if (hasContents()) tag.put("held", held.writeToNBT(registries, new CompoundTag()));
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        nextPourAt = tag.getLong("next_pour_at");
        held.readFromNBT(registries, tag.getCompound("held"));
    }
}
