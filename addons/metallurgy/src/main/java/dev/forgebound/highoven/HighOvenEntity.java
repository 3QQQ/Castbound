package dev.forgebound.highoven;

import dev.forgebound.processing.HeatingWork;
import dev.forgebound.processing.MachineWork;
import dev.forgebound.processing.ProcessReadout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

final class HighOvenEntity extends BaseContainerBlockEntity implements WorldlyContainer, HeatingWork, ProcessReadout.Source {
    private static final int[] INPUT = {0};
    private static final int[] FUEL = {1};
    private static final int[] OUTPUT = {2, 1};
    private NonNullList<ItemStack> inventory = NonNullList.withSize(3, ItemStack.EMPTY);
    private int fuelLeft, fuelTotal, fuelHeat, heat = 20, workTotal;
    private final MachineWork work = new MachineWork(this::setChanged);
    private Batch batch;
    private boolean cooling;

    private final ContainerData data = new ContainerData() {
        @Override public int get(int index) {
            return switch (index) {
                case 0 -> cooling ? 0 : fuelLeft;
                case 1 -> fuelTotal;
                case 2 -> work.progress();
                case 3 -> workTotal;
                default -> 0;
            };
        }
        @Override public void set(int index, int value) {}
        @Override public int getCount() { return 4; }
    };

    HighOvenEntity(BlockPos pos, BlockState state) { super(Metallurgy.OVEN_ENTITY.get(), pos, state); }

    @Override public boolean advanceHeating(int ticks) {
        if (fuelLeft <= 0 || cooling || batch == null || work.progress() == 0 || work.progress() >= workTotal-1
                || heat < batch.minimum() || heat > batch.maximum()
                || !MachineWork.fits(getItem(2),batch.signature().result(),getMaxStackSize())
                || !ItemStack.isSameItemSameComponents(getItem(0),batch.signature().input())) return false;
        work.advance(workTotal-1,ticks);
        return true;
    }

    static void tick(Level level, BlockPos pos, BlockState state, HighOvenEntity oven) {
        var input = oven.getItem(0);
        var match = HeatingRecipe.find(level, input, oven.isRefining());
        ResourceLocation next = match.map(holder -> holder.id()).orElse(null);
        var recipe = match.map(holder -> holder.value()).orElse(null);
        var result = recipe == null ? ItemStack.EMPTY : recipe.getResultItem(level.registryAccess());
        if (oven.work.select(next, oven.batch == null || oven.batch.matches(input, result, recipe))) {
            oven.batch = null;
            oven.cooling = false;
        }
        if (oven.batch == null && recipe != null) {
            if (recipe.coolingTemperature().isPresent()) oven.work.reset();
            oven.batch = Batch.from(input, result, recipe);
        }
        oven.workTotal = recipe == null ? 0 : recipe.getCookingTime();
        boolean fits = MachineWork.fits(oven.getItem(2), result, oven.getMaxStackSize());
        if (oven.cooling) {
            oven.heat = Math.max(20, oven.heat - 4);
            if (fits && oven.heat <= recipe.coolingTemperature().orElseThrow()) oven.finish();
            if (state.getValue(BlockStateProperties.LIT)) level.setBlock(pos, state.setValue(BlockStateProperties.LIT, false), 3);
            oven.setChanged();
            return;
        }
        if (oven.fuelLeft <= 0 && fits) {
            var fuel = Fuel.of(oven.getItem(1));
            if (fuel != null && fuel.temperature >= recipe.temperature()) oven.consumeFuel(fuel);
        }
        boolean lit = oven.fuelLeft > 0;
        if (lit) {
            oven.fuelLeft--;
            int target = recipe == null ? oven.fuelHeat : Math.min(oven.fuelHeat, recipe.maximumTemperature().orElse(1550));
            oven.heat += Math.clamp(target - oven.heat, -8, 24);
        } else {
            oven.heat = Math.max(20, oven.heat - 4);
        }
        if (fits && lit && recipe.acceptsTemperature(oven.heat)) {
            if (oven.work.advance(oven.workTotal)) {
                if (recipe.coolingTemperature().isPresent()) oven.cooling = true;
                else oven.finish();
            }
        }
        if (state.getValue(BlockStateProperties.LIT) != lit) level.setBlock(pos, state.setValue(BlockStateProperties.LIT, lit), 3);
        if (lit || oven.heat > 20 || oven.work.progress() > 0) oven.setChanged();
    }

    private void finish() {
        if (work.finish(batch.signature(), getItem(0), getItem(2), getMaxStackSize(), (remainder, product) -> {
            setItem(0, remainder);
            setItem(2, product);
        })) {
            cooling = false;
            setChanged();
        }
    }

    private record Batch(MachineWork.Signature signature, int minimum, int maximum, int target) {
        static Batch from(ItemStack input, ItemStack result, HeatingRecipe recipe) {
            return new Batch(new MachineWork.Signature(input, result, 1, recipe.getCookingTime()), recipe.temperature(),
                    recipe.maximumTemperature().orElse(1550), recipe.coolingTemperature().orElse(0));
        }

        boolean matches(ItemStack input, ItemStack result, HeatingRecipe recipe) {
            return recipe != null && signature.matches(input, result, 1, recipe.getCookingTime())
                    && minimum == recipe.temperature() && maximum == recipe.maximumTemperature().orElse(1550)
                    && target == recipe.coolingTemperature().orElse(0);
        }

        CompoundTag save(HolderLookup.Provider registries) {
            var tag = new CompoundTag();
            tag.put("input", signature.input().saveOptional(registries));
            tag.put("output", signature.result().saveOptional(registries));
            tag.putIntArray("schedule", new int[]{minimum, maximum, target, signature.ticks()});
            return tag;
        }

        static Batch load(CompoundTag tag, HolderLookup.Provider registries) {
            var schedule = tag.getIntArray("schedule");
            if (schedule.length != 4) return null;
            return new Batch(new MachineWork.Signature(ItemStack.parseOptional(registries, tag.getCompound("input")),
                    ItemStack.parseOptional(registries, tag.getCompound("output")), 1, schedule[3]), schedule[0], schedule[1], schedule[2]);
        }
    }

    private void consumeFuel(Fuel fuel) {
        var held = getItem(1);
        var remaining = held.getCraftingRemainingItem();
        held.shrink(1);
        if (held.isEmpty()) setItem(1, remaining);
        fuelLeft = fuelTotal = fuel.ticks;
        fuelHeat = fuel.temperature;
    }

    record Fuel(int temperature, int ticks) {
        static Fuel of(ItemStack item) {
            if (item.is(Items.CHARCOAL) || item.is(Items.COAL)) return new Fuel(950, 1600);
            if (item.is(Items.COAL_BLOCK)) return new Fuel(1250, 16000);
            return item.is(Items.LAVA_BUCKET) ? new Fuel(1550, 20000) : null;
        }
    }

    private boolean isRefining() { return getBlockState().is(Metallurgy.REFINING_FURNACE.get()); }

    @Override protected Component getDefaultName() { return getBlockState().getBlock().getName(); }
    @Override protected AbstractContainerMenu createMenu(int id, Inventory items) {
        return new HighOvenMenu(id,items,this,data,isRefining(),this::processReadout);
    }

    @Override
    public ProcessReadout processReadout() {
        var input=getItem(0);
        var output=getItem(2);
        var selected=HeatingRecipe.find(level,input,isRefining()).orElse(null);
        if (selected==null) {
            var phase=input.isEmpty() ? (output.isEmpty() ? ProcessReadout.Phase.WAITING_INPUT : ProcessReadout.Phase.READY)
                    : ProcessReadout.Phase.NO_RECIPE;
            return new ProcessReadout(phase,0,0,heat,0,0,0,0);
        }
        var recipe=selected.value();
        var result=recipe.getResultItem(level.registryAccess());
        boolean matching=batch!=null && batch.matches(input,result,recipe);
        int progress=matching ? work.progressFor(selected.id()) : 0;
        int minimum=recipe.temperature();
        int maximum=recipe.maximumTemperature().orElse(1550);
        int coolTo=recipe.coolingTemperature().orElse(0);
        boolean outputFits=MachineWork.fits(output,result,getMaxStackSize());
        if (cooling && matching && progress>=recipe.getCookingTime()) {
            var phase=!outputFits && heat<=coolTo ? ProcessReadout.Phase.BLOCKED_OUTPUT : ProcessReadout.Phase.OVEN_COOLING;
            return new ProcessReadout(phase,progress,recipe.getCookingTime(),heat,minimum,maximum,coolTo,0);
        }
        var fuel=Fuel.of(getItem(1));
        int suppliedHeat=fuelLeft>0 ? fuelHeat : fuel==null ? 0 : fuel.temperature();
        ProcessReadout.Phase phase;
        if (!outputFits) phase=ProcessReadout.Phase.BLOCKED_OUTPUT;
        else if (suppliedHeat==0) phase=ProcessReadout.Phase.NEEDS_FUEL;
        else if (fuelLeft<=0 && suppliedHeat<minimum) phase=ProcessReadout.Phase.COLD_FUEL;
        else if (heat>maximum) phase=ProcessReadout.Phase.OVERHEATED;
        else if (heat<minimum) phase=suppliedHeat<minimum ? ProcessReadout.Phase.COLD_FUEL : ProcessReadout.Phase.WARMING;
        else phase=ProcessReadout.Phase.PROCESSING;
        return new ProcessReadout(phase,progress,recipe.getCookingTime(),heat,minimum,maximum,coolTo,suppliedHeat);
    }
    @Override protected NonNullList<ItemStack> getItems() { return inventory; }
    @Override protected void setItems(NonNullList<ItemStack> items) { inventory = items; }
    @Override public int getContainerSize() { return inventory.size(); }
    @Override public boolean stillValid(Player player) { return Container.stillValidBlockEntity(this, player); }
    @Override public int[] getSlotsForFace(Direction side) {
        return side == Direction.DOWN ? OUTPUT : side == Direction.UP ? INPUT : FUEL;
    }
    @Override public boolean canPlaceItemThroughFace(int slot, ItemStack item, Direction direction) {
        return slot == 0 && (!isRefining() || level != null && HeatingRecipe.find(level, item, true).isPresent())
                || slot == 1 && Fuel.of(item) != null;
    }
    @Override public boolean canTakeItemThroughFace(int slot, ItemStack item, Direction direction) {
        return slot == 2 || slot == 1 && direction == Direction.DOWN && item.is(Items.BUCKET);
    }

    @Override protected void saveAdditional(CompoundTag data, HolderLookup.Provider registries) {
        super.saveAdditional(data, registries);
        ContainerHelper.saveAllItems(data, inventory, registries);
        data.putInt("fuel_left", fuelLeft);
        data.putInt("fuel_total", fuelTotal);
        data.putInt("fuel_heat", fuelHeat);
        data.putInt("heat", heat);
        work.save(data, "work");
        data.putBoolean("cooling", cooling);
        if (batch != null) data.put("batch", batch.save(registries));
    }

    @Override protected void loadAdditional(CompoundTag data, HolderLookup.Provider registries) {
        super.loadAdditional(data, registries);
        inventory = NonNullList.withSize(3, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(data, inventory, registries);
        fuelLeft = Math.clamp(data.getInt("fuel_left"), 0, 20000);
        fuelTotal = Math.clamp(data.getInt("fuel_total"), 0, 20000);
        fuelHeat = Math.clamp(data.getInt("fuel_heat"), 20, 1550);
        heat = Math.clamp(data.getInt("heat"), 20, 1550);
        batch = Batch.load(data.getCompound("batch"), registries);
        work.load(data, "work", !data.contains("batch") || batch != null);
        cooling = batch != null && batch.target > 0 && batch.signature().ticks() > 0 && work.progress() >= batch.signature().ticks() && data.getBoolean("cooling");
    }
}
