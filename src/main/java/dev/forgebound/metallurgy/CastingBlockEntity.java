package dev.forgebound.metallurgy;

import dev.forgebound.equipment.ProcessLoadingMenu;
import dev.forgebound.processing.MachineWork;
import dev.forgebound.processing.ProcessReadout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

final class CastingBlockEntity extends MetalBlockEntity implements ProcessReadout.Source, MachineWork.BatchTicks {
    private FluidStack poured = FluidStack.EMPTY;
    private ItemStack mold = ItemStack.EMPTY;
    private ItemStack output = ItemStack.EMPTY;
    private ItemStack plannedOutput = ItemStack.EMPTY;
    private int required, coolingTicks, coolingDuration;
    private boolean consumeMold;
    private final IItemHandler top = new CastingItems(Direction.UP);
    private final IItemHandler bottom = new CastingItems(Direction.DOWN);
    private final IItemHandler unsided = new CastingItems(null);
    private final IItemHandlerModifiable menuStock = new IItemHandlerModifiable() {
        @Override public int getSlots() { return 1; }
        @Override public ItemStack getStackInSlot(int slot) { return mold; }
        @Override public int getSlotLimit(int slot) { return 1; }
        @Override public boolean isItemValid(int slot,ItemStack stack) { return CastingProcess.acceptsMold(level,isBasin(),stack); }
        @Override public ItemStack insertItem(int slot,ItemStack stack,boolean simulate) { return insertMold(stack,simulate); }
        @Override public ItemStack extractItem(int slot,int count,boolean simulate) {
            if (!canLoad() || count<=0 || mold.isEmpty()) return ItemStack.EMPTY;
            var removed = mold.copy();
            if (!simulate) setStackInSlot(slot,ItemStack.EMPTY);
            return removed;
        }
        @Override public void setStackInSlot(int slot,ItemStack stack) {
            if (!canLoad() || !stack.isEmpty() && !isItemValid(slot,stack)) return;
            mold = stack.copyWithCount(1);
            contentsChanged();
        }
    };

    final IFluidHandler fluidHandler = new IFluidHandler() {
        @Override public int getTanks() { return 1; }
        @Override public FluidStack getFluidInTank(int tank) { return poured.copy(); }
        @Override public int getTankCapacity(int tank) { return required == 0 ? MelterBlockEntity.CAPACITY : required; }
        @Override public boolean isFluidValid(int tank, FluidStack fluid) {
            if (!output.isEmpty()) return false;
            if (!poured.isEmpty()) return FluidStack.isSameFluidSameComponents(poured, fluid);
            var choice = recipe(fluid);
            return choice != null && !CastingProcess.output(level, choice, mold, fluid).isEmpty();
        }
        @Override public int fill(FluidStack fluid, FluidAction action) { return pour(fluid, action); }
        @Override public FluidStack drain(FluidStack resource, FluidAction action) { return FluidStack.EMPTY; }
        @Override public FluidStack drain(int amount, FluidAction action) { return FluidStack.EMPTY; }
    };

    CastingBlockEntity(BlockPos pos, BlockState state) {
        super(MetallurgyContent.CASTING_ENTITY.get(), pos, state);
    }

    ItemStack visibleItem() { return output.isEmpty() ? mold : output; }

    IItemHandler items(Direction side) {
        if (side == null) return unsided;
        return side == Direction.UP ? top : side == Direction.DOWN ? bottom : null;
    }

    ItemStack extractOutput(int amount, boolean simulate) {
        if (amount <= 0 || output.isEmpty()) return ItemStack.EMPTY;
        int moved = Math.min(amount, output.getCount());
        var result = output.copyWithCount(moved);
        if (!simulate) {
            output.shrink(moved);
            if (output.isEmpty()) output = ItemStack.EMPTY;
            contentsChanged();
        }
        return result;
    }

    boolean transferOutput(IItemHandler destination, int slot) {
        if (output.isEmpty()) return true;
        int available = output.getCount();
        var remainder = destination.insertItem(slot, output.copy(), false);
        extractOutput(available - remainder.getCount(), false);
        return output.isEmpty();
    }
    @Override boolean hasContents() { return !poured.isEmpty() || !mold.isEmpty() || !output.isEmpty(); }

    // Only a cooled product may start the next step of an automated line.
    int outputSignal() {
        return output.isEmpty() ? 0 : net.minecraft.world.inventory.AbstractContainerMenu
                .getRedstoneSignalFromContainer(new net.minecraft.world.SimpleContainer(output));
    }
    FluidStack poured() { return poured; }
    float fillProgress() { return required == 0 ? 0 : (float) poured.getAmount() / required; }

    boolean interact(Player player, ItemStack hand) {
        if (!poured.isEmpty()) return false;
        if (!output.isEmpty()) {
            player.getInventory().placeItemBackInInventory(output);
            output = ItemStack.EMPTY;
        } else if (hand.isEmpty() && !mold.isEmpty()) {
            player.getInventory().placeItemBackInInventory(mold);
            mold = ItemStack.EMPTY;
        } else if (canInsertMold(hand)) {
            insertMold(hand, false);
            hand.consume(1, player);
            return true;
        } else {
            return false;
        }
        contentsChanged();
        return true;
    }

    private boolean isBasin() {
        return getBlockState().is(MetallurgyContent.BASIN.get());
    }

    private boolean canInsertMold(ItemStack stack) {
        return canLoad() && mold.isEmpty() && CastingProcess.acceptsMold(level, isBasin(), stack);
    }

    private boolean canLoad() { return poured.isEmpty() && output.isEmpty(); }

    boolean openLoading(ServerPlayer player) {
        return ProcessLoadingMenu.open(player,this,isBasin() ? ProcessLoadingMenu.Kind.CASTING_BASIN : ProcessLoadingMenu.Kind.CASTING_TABLE,
                menuStock,this::canLoad,this::processReadout);
    }

    @Override
    public ProcessReadout processReadout() {
        if (!output.isEmpty()) return ProcessReadout.phase(ProcessReadout.Phase.READY);
        if (coolingTicks>0) {
            int duration=Math.max(coolingDuration,coolingTicks);
            return ProcessReadout.progress(ProcessReadout.Phase.CAST_COOLING,duration-coolingTicks,duration);
        }
        if (!poured.isEmpty()) return ProcessReadout.progress(ProcessReadout.Phase.POURING,poured.getAmount(),required);
        return ProcessReadout.phase(ProcessReadout.Phase.WAITING_FLUID);
    }

    private ItemStack insertMold(ItemStack stack, boolean simulate) {
        if (!canInsertMold(stack)) return stack;
        if (!simulate) {
            mold = stack.copyWithCount(1);
            contentsChanged();
        }
        return stack.copyWithCount(stack.getCount() - 1);
    }

    private CastingRecipe recipe(FluidStack fluid) { return CastingProcess.select(level, isBasin(), mold, fluid); }

    private int pour(FluidStack fluid, IFluidHandler.FluidAction action) {
        if (fluid.isEmpty() || !output.isEmpty()) return 0;
        var choice = poured.isEmpty() ? recipe(fluid) : null;
        if (poured.isEmpty() ? choice == null : !FluidStack.isSameFluidSameComponents(poured, fluid)) return 0;
        int capacity = choice == null ? required : choice.amount();
        int amount = Math.min(fluid.getAmount(), capacity - poured.getAmount());
        var result = choice == null || amount <= 0 ? ItemStack.EMPTY
                : CastingProcess.output(level, choice, mold, fluid);
        if (choice != null && result.isEmpty()) return 0;
        if (amount > 0 && action.execute()) {
            if (choice != null) {
                CastingProcess.recordCharge(level, choice, mold, result);
                required = capacity;
                plannedOutput = result;
                consumeMold = choice.consumeMold();
                coolingDuration = choice.coolingTicks();
            }
            poured = fluid.copyWithAmount(poured.getAmount() + amount);
            if (poured.getAmount() == required) coolingTicks = coolingDuration;
            contentsChanged();
        }
        return amount;
    }

    void cool() {
        cool(1);
    }

    @Override public boolean supportsBatchTicks() { return true; }

    @Override public void advanceAdditionalTicks(int ticks) {
        if (level instanceof ServerLevel) cool(ticks);
    }

    private void cool(int ticks) {
        if (coolingTicks <= 0 || ticks <= 0) return;
        coolingTicks -= Math.min(coolingTicks, ticks);
        if (coolingTicks == 0) {
            if (consumeMold) mold = ItemStack.EMPTY;
            output = plannedOutput;
            poured = FluidStack.EMPTY;
            plannedOutput = ItemStack.EMPTY;
            required = coolingDuration = 0;
            consumeMold = false;
            contentsChanged();
        } else {
            setChanged();
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!poured.isEmpty()) tag.put("poured", poured.save(registries));
        if (!mold.isEmpty()) tag.put("mold", mold.save(registries));
        if (!output.isEmpty()) tag.put("output", output.save(registries));
        if (!plannedOutput.isEmpty()) tag.put("planned_output", plannedOutput.save(registries));
        tag.putInt("required", required);
        tag.putInt("cooling_ticks", coolingTicks);
        tag.putInt("cooling_duration", coolingDuration);
        tag.putBoolean("consume_mold", consumeMold);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        poured = FluidStack.parseOptional(registries, tag.getCompound("poured"));
        mold = ItemStack.parseOptional(registries, tag.getCompound("mold"));
        output = ItemStack.parseOptional(registries, tag.getCompound("output"));
        plannedOutput = ItemStack.parseOptional(registries, tag.getCompound("planned_output"));
        required = tag.getInt("required");
        coolingTicks = tag.getInt("cooling_ticks");
        coolingDuration = tag.getInt("cooling_duration");
        consumeMold = tag.getBoolean("consume_mold");
    }

    private final class CastingItems implements IItemHandler {
        private final Direction side;

        CastingItems(Direction side) { this.side = side; }

        private boolean input(int slot) { return slot == 0 && side != Direction.DOWN; }
        private boolean result(int slot) { return side != Direction.UP && slot == (side == null ? 1 : 0); }
        @Override public int getSlots() { return side == null ? 2 : 1; }
        @Override public ItemStack getStackInSlot(int slot) {
            return input(slot) ? mold.copy() : result(slot) ? output.copy() : ItemStack.EMPTY;
        }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return input(slot) ? insertMold(stack, simulate) : stack;
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return result(slot) ? extractOutput(amount, simulate) : ItemStack.EMPTY;
        }
        @Override public int getSlotLimit(int slot) { return input(slot) ? 1 : result(slot) ? 64 : 0; }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return input(slot) && CastingProcess.acceptsMold(level, isBasin(), stack);
        }
    }
}
