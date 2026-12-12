package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

/** NeoForge capability transfers for faucets and powered automation. */
public final class FoundryTransfer {
    private FoundryTransfer() {}

    public static IFluidHandler port(Level level, BlockPos pos, Direction side) {
        return level != null && level.hasChunkAt(pos) ? level.getCapability(Capabilities.FluidHandler.BLOCK, pos, side) : null;
    }

    /** Held fluid stays in the caller's serialized tank when the destination backs up or changes. */
    public static void pump(IFluidHandler source, IFluidHandler destination, FluidTank buffer) {
        transfer(source, destination, buffer);
    }

    static int transfer(IFluidHandler source, IFluidHandler destination, FluidTank buffer) {
        if (destination == null) return 0;
        if (buffer.isEmpty()) {
            if (source == null || source == destination) return 0;
            var offered = source.drain(buffer.getCapacity(), FluidAction.SIMULATE);
            if (offered.isEmpty()) return 0;
            int accepted = acceptedBy(destination, offered);
            if (accepted == 0) return 0;
            buffer.fill(source.drain(offered.copyWithAmount(accepted), FluidAction.EXECUTE), FluidAction.EXECUTE);
        }
        return deliver(buffer, destination, buffer.getCapacity());
    }

    static int acceptedBy(IFluidHandler destination, FluidStack offered) {
        return destination == null || offered.isEmpty() ? 0
                : Math.clamp(destination.fill(offered, FluidAction.SIMULATE), 0, offered.getAmount());
    }

    static int deliver(FluidTank buffer, IFluidHandler destination, int limit) {
        if (destination == null || limit <= 0) return 0;
        var pending = buffer.getFluid().copyWithAmount(Math.min(limit, buffer.getFluidAmount()));
        if (pending.isEmpty()) return 0;
        int moved = Math.clamp(destination.fill(pending, FluidAction.EXECUTE), 0, pending.getAmount());
        buffer.drain(moved, FluidAction.EXECUTE);
        return moved;
    }
}
