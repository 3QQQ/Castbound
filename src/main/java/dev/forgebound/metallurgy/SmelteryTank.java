package dev.forgebound.metallurgy;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.ListTag;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;

/** Ordered fluids. A normal drain draws the bottom liquid, as in Tinkers' Construct 1. */
final class SmelteryTank implements IFluidHandler {
    private final List<FluidStack> layers = new ArrayList<>();
    private final IntSupplier capacity;
    private final Runnable changed;
    private int volume;

    SmelteryTank(IntSupplier capacity, Runnable changed) {
        this.capacity = capacity;
        this.changed = changed;
    }

    int volume() { return volume; }
    boolean isEmpty() { return layers.isEmpty(); }
    List<FluidStack> layers() { return layers.stream().map(FluidStack::copy).toList(); }

    void load(List<FluidStack> contents) {
        layers.clear();
        volume = 0;
        for (var fluid : contents) {
            if (!fluid.isEmpty() && fluid.getAmount() <= Integer.MAX_VALUE - volume) insert(fluid, false);
        }
    }

    ListTag save(HolderLookup.Provider registries) {
        var result = new ListTag();
        for (var fluid : layers) result.add(fluid.save(registries));
        return result;
    }

    void load(ListTag contents, HolderLookup.Provider registries) {
        var fluids = new ArrayList<FluidStack>();
        for (int i = 0; i < contents.size(); i++) fluids.add(FluidStack.parseOptional(registries, contents.getCompound(i)));
        load(fluids);
    }

    void rotateBottom() {
        if (layers.size() > 1) {
            layers.add(layers.removeFirst());
            changed.run();
        }
    }

    boolean select(int index) {
        if (index <= 0 || index >= layers.size()) return false;
        layers.addFirst(layers.remove(index));
        changed.run();
        return true;
    }

    private int find(FluidStack fluid) {
        for (int index = 0; index < layers.size(); index++) {
            if (FluidStack.isSameFluidSameComponents(fluid, layers.get(index))) return index;
        }
        return -1;
    }

    private void insert(FluidStack fluid, boolean atBottom) {
        int index = find(fluid);
        if (index >= 0) {
            layers.get(index).grow(fluid.getAmount());
        } else if (atBottom) {
            layers.addFirst(fluid.copy());
        } else {
            layers.add(fluid.copy());
        }
        volume += fluid.getAmount();
    }

    @Override public int getTanks() { return Math.max(layers.size(), 1); }
    @Override public FluidStack getFluidInTank(int tank) {
        return tank >= 0 && tank < layers.size() ? layers.get(tank).copy() : FluidStack.EMPTY;
    }
    @Override public int getTankCapacity(int tank) { return capacity.getAsInt(); }
    @Override public boolean isFluidValid(int tank, FluidStack fluid) { return !fluid.isEmpty(); }

    @Override public int fill(FluidStack fluid, FluidAction action) {
        int amount = Math.min(fluid.getAmount(), Math.max(0, capacity.getAsInt() - volume));
        if (amount > 0 && action.execute()) {
            insert(fluid.copyWithAmount(amount), false);
            changed.run();
        }
        return amount;
    }

    @Override public FluidStack drain(FluidStack fluid, FluidAction action) {
        if (fluid.isEmpty()) return FluidStack.EMPTY;
        int index = find(fluid);
        return index < 0 ? FluidStack.EMPTY : drain(index, fluid.getAmount(), action);
    }

    @Override public FluidStack drain(int amount, FluidAction action) {
        return layers.isEmpty() ? FluidStack.EMPTY : drain(0, amount, action);
    }

    private FluidStack drain(int index, int amount, FluidAction action) {
        if (amount <= 0) return FluidStack.EMPTY;
        var available = layers.get(index);
        int removed = Math.min(amount, available.getAmount());
        var result = available.copyWithAmount(removed);
        if (action.execute()) {
            remove(index, removed);
            changed.run();
        }
        return result;
    }

    private void remove(int index, int amount) {
        var fluid = layers.get(index);
        if (fluid.getAmount() == amount) layers.remove(index);
        else fluid.shrink(amount);
        volume -= amount;
    }

    boolean alloy(AlloyRecipe recipe) {
        int batches = Integer.MAX_VALUE;
        for (var input : recipe.inputs()) {
            int index = find(input);
            if (index < 0) return false;
            batches = Math.min(batches, layers.get(index).getAmount() / input.getAmount());
        }
        int limit = capacity.getAsInt();
        long difference = (long) recipe.result().getAmount() - recipe.inputVolume();
        if (difference > 0) batches = (int) Math.min(batches, Math.max(0L, limit - (long) volume) / difference);
        if (batches <= 0 || volume + batches * difference > limit) return false;

        // Preflight the whole batch before touching any layer. A failed recipe leaves all inputs intact.
        for (var input : recipe.inputs()) remove(find(input), input.getAmount() * batches);
        insert(recipe.result().copyWithAmount(recipe.result().getAmount() * batches), true);
        changed.run();
        return true;
    }
}
