package dev.forgebound.engineering;

import dev.forgebound.equipment.ProcessLoadingMenu;
import dev.forgebound.metallurgy.MetallurgyContent;
import dev.forgebound.metallurgy.FoundryTransfer;
import dev.forgebound.processing.MachineWork;
import dev.forgebound.processing.ProcessReadout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

final class MachineEntity extends BlockEntity implements ProcessReadout.Source, MachineWork.BatchTicks {
    private static final int BATCH = 144;
    static final int DIE_SLOT = 2;
    private final MachineBlock.Kind kind;
    private final FluidTank buffer = new FluidTank(BATCH) {
        @Override protected void onContentsChanged() { setChanged(); }
    };
    private final ItemStackHandler inventory;
    private final MachineWork work = new MachineWork(this::setChanged);
    private PressBatch pressBatch;


    private record PressBatch(MachineWork.Signature signature, ItemStack die) {
        boolean matches(ItemStack stack, ItemStack installedDie, PressRecipe recipe) {
            return signature.matches(stack, recipe.product(), recipe.count(), recipe.ticks())
                    && ItemStack.isSameItemSameComponents(die, installedDie);
        }

        CompoundTag save(HolderLookup.Provider registries) {
            var tag = new CompoundTag();
            tag.put("input", signature.input().save(registries));
            tag.put("die", die.saveOptional(registries));
            tag.put("result", signature.result().save(registries));
            tag.putInt("count", signature.count());
            tag.putInt("ticks", signature.ticks());
            return tag;
        }

        static PressBatch read(HolderLookup.Provider registries, CompoundTag tag) {
            var input = ItemStack.parseOptional(registries, tag.getCompound("input"));
            var result = ItemStack.parseOptional(registries, tag.getCompound("result"));
            int count = tag.getInt("count");
            int ticks = tag.getInt("ticks");
            return input.isEmpty() || result.isEmpty() || count < 1 || ticks < 4
                    ? null : new PressBatch(new MachineWork.Signature(input, result, count, ticks), ItemStack.parseOptional(registries, tag.getCompound("die")));
        }
    }

    private final IItemHandler port = new IItemHandler() {
        @Override public int getSlots() { return inventory.getSlots(); }
        @Override public ItemStack getStackInSlot(int slot) { return inventory.getStackInSlot(slot).copy(); }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return isItemValid(slot, stack) ? inventory.insertItem(slot, stack, simulate) : stack;
        }
        @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot == 1 || kind == MachineBlock.Kind.PRESS && slot == DIE_SLOT
                    ? inventory.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
        }
        @Override public int getSlotLimit(int slot) { return inventory.getSlotLimit(slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) {
            return kind == MachineBlock.Kind.PRESS && (slot == 0 || slot == DIE_SLOT) && inventory.isItemValid(slot,stack);
        }
    };

    MachineEntity(BlockPos pos, BlockState state) {
        super(Engineering.ENTITY.get(), pos, state);
        kind = ((MachineBlock) state.getBlock()).kind();
        inventory = new ItemStackHandler(kind == MachineBlock.Kind.PRESS ? 3 : 2) {
            @Override protected void onContentsChanged(int slot) { setChanged(); }
            @Override public int getSlotLimit(int slot) { return slot == DIE_SLOT ? 1 : super.getSlotLimit(slot); }
            @Override public boolean isItemValid(int slot,ItemStack stack) {
                if (kind != MachineBlock.Kind.PRESS || slot == 1) return true;
                return slot == DIE_SLOT ? acceptsDie(stack) : accepts(stack);
            }
        };
    }

    IItemHandler itemPort() { return kind == MachineBlock.Kind.PUMP ? null : port; }

    int outputSignal() {
        if (kind == MachineBlock.Kind.PUMP) return 15 * buffer.getFluidAmount() / buffer.getCapacity();
        var output = inventory.getStackInSlot(1);
        return output.isEmpty() ? 0 : net.minecraft.world.inventory.AbstractContainerMenu
                .getRedstoneSignalFromContainer(new net.minecraft.world.SimpleContainer(output));
    }

    static void tick(Level world, BlockPos position, BlockState state, MachineEntity machine) {
        if (!(world instanceof ServerLevel level) || !level.hasNeighborSignal(position)) return;
        if (machine.kind == MachineBlock.Kind.PRESS) {
            machine.press(level);
        } else if (level.getGameTime() % 4 == 0) {
            var facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            switch (machine.kind) {
                case PUMP -> machine.pump(level, facing);
                case COLLECTOR -> machine.unload(level, position.above());
                case CONTINUOUS_CASTING -> machine.castContinuously(level, facing);
                case PRESS -> {}
            }
        }
    }

    private void pump(ServerLevel level, Direction facing) {
        var outlet = worldPosition.relative(facing);
        var destination = FoundryTransfer.port(level, outlet, facing.getOpposite());
        if (destination == null) destination = FoundryTransfer.port(level, outlet.below(), Direction.UP);
        pumpTo(level, facing, destination);
    }

    private void castContinuously(ServerLevel level, Direction facing) {
        var table = castingTarget(level,facing);
        if (table == null || !unload(level, table)) return;
        var output = inventory.getStackInSlot(1);
        if (!output.isEmpty() && output.getCount() >= Math.min(output.getMaxStackSize(), inventory.getSlotLimit(1))) return;
        pumpTo(level, facing, FoundryTransfer.port(level, table, Direction.UP));
    }

    private BlockPos castingTarget(ServerLevel level,Direction facing) {
        var table = worldPosition.relative(facing);
        if (!MetallurgyContent.isCastingStation(level,table)) table = table.below();
        return MetallurgyContent.isCastingStation(level,table) ? table : null;
    }

    void openLoading(ServerPlayer player) {
        if (kind == MachineBlock.Kind.PRESS) {
            ProcessLoadingMenu.open(player,this,ProcessLoadingMenu.Kind.PRESS,inventory,() -> work.progress()==0,this::pressReadout);
        } else if (kind == MachineBlock.Kind.CONTINUOUS_CASTING) {
            var table = castingTarget(player.serverLevel(),getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING));
            if (table != null) MetallurgyContent.openCastingLoading(player,table);
        }
    }

    private void pumpTo(ServerLevel level, Direction facing, IFluidHandler destination) {
        if (destination == null) return;
        FoundryTransfer.pump(buffer.isEmpty() ? FoundryTransfer.port(level, worldPosition.relative(facing.getOpposite()), facing) : null,
                destination, buffer);
    }

    private boolean unload(ServerLevel level, BlockPos table) {
        return MetallurgyContent.transferCastingResult(level, table, inventory, 1);
    }

    boolean accepts(ItemStack input) {
        return level != null && PressRecipe.acceptsStock(level, input);
    }

    boolean acceptsDie(ItemStack stack) {
        return !stack.isEmpty() && level != null && level.getRecipeManager().getAllRecipesFor(Engineering.PRESSING.get()).stream()
                .anyMatch(entry -> entry.value().die().isPresent() && entry.value().matchesDie(stack));
    }

    boolean loadInput(Player player, InteractionHand hand, int slot) {
        var held = player.getItemInHand(hand);
        int accepted = held.getCount() - port.insertItem(slot, held.copy(), false).getCount();
        if (accepted <= 0) return false;
        held.consume(accepted, player);
        return true;
    }

    boolean collect(Player player) {
        var item = inventory.extractItem(1, 64, false);
        if (item.isEmpty() && player.isShiftKeyDown() && kind == MachineBlock.Kind.PRESS) item = inventory.extractItem(DIE_SLOT, 1, false);
        if (item.isEmpty() && player.isShiftKeyDown()) item = inventory.extractItem(0, 64, false);
        if (!item.isEmpty()) {
            player.getInventory().placeItemBackInInventory(item);
            return true;
        }
        if (kind == MachineBlock.Kind.PUMP) {
            player.displayClientMessage(Component.translatable("forgebound_engineering.buffer", buffer.getFluidAmount()), true);
        }
        return false;
    }

    void dropInventory() {
        for (int slot = 0; slot < inventory.getSlots(); slot++) {
            var item = inventory.extractItem(slot, 64, false);
            if (!item.isEmpty()) Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), item);
        }
    }

    boolean hasBufferedFluid() { return !buffer.isEmpty(); }

    void storeBuffer(ItemStack shell, HolderLookup.Provider registries) {
        var tag = shell.getOrDefault(DataComponents.BLOCK_ENTITY_DATA, CustomData.EMPTY).copyTag();
        tag.put("buffer", buffer.writeToNBT(registries, new CompoundTag()));
        BlockItem.setBlockEntityData(shell, getType(), tag);
    }

    @Override
    public ProcessReadout processReadout() {
        return kind == MachineBlock.Kind.PRESS ? pressReadout() : null;
    }

    private ProcessReadout pressReadout() {
        var stack=inventory.getStackInSlot(0);
        var die=inventory.getStackInSlot(DIE_SLOT);
        var output=inventory.getStackInSlot(1);
        var selection=PressRecipe.select(level,stack,die);
        var match=selection.match();
        if (match==null) {
            var phase=selection.issue()==ProcessReadout.Phase.WAITING_INPUT && !output.isEmpty()
                    ? ProcessReadout.Phase.READY : selection.issue();
            return ProcessReadout.progress(phase,stack.getCount(),selection.required());
        }
        var recipe=match.value();
        int progress=pressBatch!=null && pressBatch.matches(stack,die,recipe) ? work.progressFor(match.id()) : 0;
        var phase=ProcessReadout.Phase.PROCESSING;
        if (!level.hasNeighborSignal(worldPosition)) phase=ProcessReadout.Phase.NO_SIGNAL;
        else if (!MachineWork.fits(output,recipe.product(),inventory.getSlotLimit(1))) phase=ProcessReadout.Phase.BLOCKED_OUTPUT;
        return ProcessReadout.progress(phase,progress,recipe.ticks());
    }

    private void press(ServerLevel level) {
        press(level, 1);
    }

    @Override public boolean supportsBatchTicks() { return kind == MachineBlock.Kind.PRESS; }

    @Override public void advanceAdditionalTicks(int ticks) {
        if (!supportsBatchTicks() || !(level instanceof ServerLevel server) || !server.hasNeighborSignal(worldPosition)) return;
        while (ticks > 0) {
            int spent = press(server, ticks);
            if (spent == 0) return;
            ticks -= spent;
        }
    }

    private int press(ServerLevel level, int ticks) {
        var stack = inventory.getStackInSlot(0);
        var die = inventory.getStackInSlot(DIE_SLOT);
        var selected=PressRecipe.select(level,stack,die).match();
        var id=selected == null ? null : selected.id();
        var recipe=selected == null ? null : selected.value();
        if (work.select(id, recipe == null || pressBatch == null || pressBatch.matches(stack, die, recipe))) pressBatch = null;
        if (recipe == null) return 0;
        if (pressBatch == null) {
            pressBatch = new PressBatch(new MachineWork.Signature(stack, recipe.product(), recipe.count(), recipe.ticks()), die.copy());
            setChanged();
        }
        var plan = pressBatch.signature();
        var output = inventory.getStackInSlot(1);
        int limit = inventory.getSlotLimit(1);
        if (!MachineWork.fits(output, plan.result(), limit)) return 0;
        int spent = Math.min(ticks, Math.max(1, plan.ticks() - work.progress()));
        if (work.advance(plan.ticks(), spent)) {
            boolean completed = work.finish(plan, stack, output, limit, (remainder, product) -> {
                inventory.setStackInSlot(0, remainder);
                inventory.setStackInSlot(1, product);
            });
            if (!completed) return 0;
        }
        return spent;
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("inventory", inventory.serializeNBT(registries));
        tag.put("buffer", buffer.writeToNBT(registries, new CompoundTag()));
        work.save(tag, "progress");
        if (pressBatch != null) tag.put("press_batch", pressBatch.save(registries));
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        var stored = tag.getCompound("inventory").copy();
        stored.putInt("Size", inventory.getSlots());
        inventory.deserializeNBT(registries, stored);
        buffer.readFromNBT(registries, tag.getCompound("buffer"));
        pressBatch = PressBatch.read(registries, tag.getCompound("press_batch"));
        work.load(tag, "progress", !tag.contains("press_batch") || pressBatch != null);
    }
}
