package dev.forgebound.metallurgy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

/** The classic smeltery heat, fuel and one-item melt cycle shared by both furnace sizes. */
final class MeltingCycle {
    static final int AMBIENT_HEAT = 200;
    static final int LAVA_TEMPERATURE = 1300;
    static final int LAVA_AMOUNT = 15;
    static final int FUEL_TICKS = 80;
    static final int HEAT_INTERVAL = 4;

    private final Supplier<Level> world;
    private final IntPredicate acceptsSlot;
    private final Runnable changed;
    final Inputs inventory = new Inputs();
    private int[] heat = {};
    private int fuelTicks;

    MeltingCycle(Supplier<Level> world, IntPredicate acceptsSlot, Runnable changed) {
        this.world = world;
        this.acceptsSlot = acceptsSlot;
        this.changed = changed;
    }

    void grow(int slots) {
        if (slots <= heat.length) return;
        inventory.grow(slots);
        int previous = heat.length;
        heat = Arrays.copyOf(heat, slots);
        Arrays.fill(heat, previous, slots, AMBIENT_HEAT);
    }

    boolean hasContents() {
        if (fuelTicks != 0) return true;
        for (int i = 0; i < inventory.getSlots(); i++) if (!inventory.getStackInSlot(i).isEmpty()) return true;
        return false;
    }

    FoundrySlotStatus status(int slot,int activeSlots,boolean formed,boolean fuelAvailable,IFluidHandler output) {
        if (slot<0 || slot>=inventory.getSlots()) return FoundrySlotStatus.EMPTY;
        var input=inventory.getStackInSlot(slot);
        if (input.isEmpty()) return FoundrySlotStatus.EMPTY;
        if (!formed) return new FoundrySlotStatus(FoundrySlotStatus.State.UNFORMED,0);
        if (slot>=activeSlots) return new FoundrySlotStatus(FoundrySlotStatus.State.OUTSIDE_CHAMBER,0);
        var recipe=recipe(input);
        if (recipe==null) return new FoundrySlotStatus(FoundrySlotStatus.State.NO_RECIPE,0);
        int progress=progress(recipe,heat[slot]);
        if (!fuelAvailable) return new FoundrySlotStatus(FoundrySlotStatus.State.NO_FUEL,progress);
        if (!MetallurgyContent.canHeatInFoundry(recipe.temperature())) return new FoundrySlotStatus(FoundrySlotStatus.State.TOO_COLD,progress);
        if (!hasOutputRoom(recipe,output)) return new FoundrySlotStatus(FoundrySlotStatus.State.NO_ROOM,progress);
        return new FoundrySlotStatus(FoundrySlotStatus.State.HEATING,progress);
    }

    boolean burning() { return fuelTicks>0; }

    boolean tick(int slots, IFluidHandler output, BooleanSupplier fuel) {
        if (fuelTicks == 0 && hasMeltableInput(slots, output) && fuel.getAsBoolean()) fuelTicks = FUEL_TICKS;
        if (fuelTicks == 0) return false;
        for (int i = 0; i < slots; i++) {
            var recipe = recipe(inventory.getStackInSlot(i));
            if (!canMelt(recipe, output)) continue;
            int target = recipe.temperature() * 10;
            heat[i] = Math.min(target, heat[i] + LAVA_TEMPERATURE / 100);
            if (heat[i] >= target) {
                var molten = recipe.fluid();
                if (output.fill(molten, IFluidHandler.FluidAction.EXECUTE) != molten.getAmount()) {
                    throw new IllegalStateException("Foundry capacity changed while committing a melt");
                }
                inventory.extractItem(i, 1, false);
            }
        }
        fuelTicks = Math.max(0, fuelTicks - HEAT_INTERVAL);
        return true;
    }

    private boolean hasMeltableInput(int slots, IFluidHandler output) {
        for (int i = 0; i < slots; i++) if (canMelt(recipe(inventory.getStackInSlot(i)), output)) return true;
        return false;
    }

    void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("items", inventory.serializeNBT(registries));
        tag.putIntArray("heat", heat);
        tag.putInt("fuel_ticks", fuelTicks);
    }

    void load(CompoundTag tag, HolderLookup.Provider registries, int minimumSlots, int maximumSlots) {
        var items = tag.getCompound("items").copy();
        int slots = Math.clamp(items.getInt("Size"), minimumSlots, maximumSlots);
        if (tag.contains("items", Tag.TAG_COMPOUND)) {
            items.putInt("Size", slots);
            inventory.deserializeNBT(registries, items);
        }
        var savedHeat = tag.getIntArray("heat");
        heat = Arrays.copyOf(savedHeat, inventory.getSlots());
        for (int i = 0; i < heat.length; i++) heat[i] = Math.clamp(heat[i], AMBIENT_HEAT, LAVA_TEMPERATURE * 10);
        fuelTicks = Math.clamp(tag.getInt("fuel_ticks"), 0, FUEL_TICKS);
    }

    private MeltingRecipe recipe(ItemStack stack) { return MetallurgyContent.activeMelting(world.get(),stack).map(RecipeHolder::value).orElse(null); }

    static boolean canMelt(MeltingRecipe recipe, IFluidHandler output) {
        return recipe != null && MetallurgyContent.canHeatInFoundry(recipe.temperature()) && hasOutputRoom(recipe,output);
    }

    private static boolean hasOutputRoom(MeltingRecipe recipe,IFluidHandler output) {
        return output.fill(recipe.fluid(),IFluidHandler.FluidAction.SIMULATE)==recipe.fluid().getAmount();
    }

    static int progress(MeltingRecipe recipe, int heat) {
        return recipe == null ? 0 : Math.clamp((heat - AMBIENT_HEAT) * 100 / (recipe.temperature() * 10 - AMBIENT_HEAT), 0, 100);
    }

    static boolean useFuel(IFluidHandler fuel) {
        return fuelAvailable(fuel) && fuel.drain(new FluidStack(Fluids.LAVA,LAVA_AMOUNT),IFluidHandler.FluidAction.EXECUTE).getAmount()==LAVA_AMOUNT;
    }

    static boolean fuelAvailable(IFluidHandler fuel) {
        var lava = new FluidStack(Fluids.LAVA, LAVA_AMOUNT);
        return fuel != null && fuel.drain(lava,IFluidHandler.FluidAction.SIMULATE).getAmount()==LAVA_AMOUNT;
    }

    static IFluidHandler fuelAt(Level level, BlockPos pos) {
        return FoundryTransfer.port(level, pos, Direction.UP);
    }

    static int lavaStored(IFluidHandler fuel) {
        return fuel == null ? 0 : fuel.drain(new FluidStack(Fluids.LAVA, Integer.MAX_VALUE), IFluidHandler.FluidAction.SIMULATE).getAmount();
    }

    final class Inputs extends ItemStackHandler {
        Inputs() { super(0); }

        private void grow(int slots) {
            var grown = NonNullList.withSize(slots, ItemStack.EMPTY);
            for (int i = 0; i < getSlots(); i++) grown.set(i, stacks.get(i));
            stacks = grown;
        }

        @Override public int getSlotLimit(int slot) { return 1; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return acceptsSlot.test(slot) && recipe(stack.getCount() == 1 ? stack : stack.copyWithCount(1)) != null;
        }
        @Override protected void onContentsChanged(int slot) {
            heat[slot] = AMBIENT_HEAT;
            changed.run();
        }
    }
}
