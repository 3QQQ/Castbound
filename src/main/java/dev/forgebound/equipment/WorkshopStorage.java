package dev.forgebound.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import net.minecraft.world.level.block.state.BlockState;

import java.util.stream.IntStream;

final class WorkshopStorage extends RandomizableContainerBlockEntity implements WorldlyContainer {
    private static final int[] NO_AUTOMATION = {};
    private static final int[] PATTERN_SLOTS = IntStream.range(0, WorkshopStations.PATTERN_SLOTS).toArray();
    private final NonNullList<ItemStack> items;
    private int changeVersion;

    WorkshopStorage(BlockPos pos, BlockState state) {
        super(WorkshopStations.STORAGE.get(), pos, state);
        items = NonNullList.withSize(isPatternChest() ? WorkshopStations.PATTERN_SLOTS : 9, ItemStack.EMPTY);
    }

    boolean isPatternChest() { return getBlockState().is(WorkshopStations.PATTERN_CHEST.get()); }
    int changeVersion() { return changeVersion; }
    @Override public int getContainerSize() { return items.size(); }
    @Override protected NonNullList<ItemStack> getItems() { return items; }
    @Override protected void setItems(NonNullList<ItemStack> stacks) {
        for (int slot = 0; slot < items.size(); slot++) {
            items.set(slot, slot < stacks.size() ? stacks.get(slot) : ItemStack.EMPTY);
        }
        changeVersion++;
    }

    @Override public void clearContent() {
        super.clearContent();
        setChanged();
    }
    @Override protected Component getDefaultName() { return getBlockState().getBlock().getName(); }

    @Override public boolean canPlaceItem(int slot, ItemStack stack) {
        return !isPatternChest() || WorkshopStations.isPattern(stack);
    }

    @Override public int[] getSlotsForFace(Direction side) {
        return isPatternChest() ? PATTERN_SLOTS : NO_AUTOMATION;
    }

    @Override public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction side) {
        return isPatternChest() && WorkshopStations.isPattern(stack);
    }

    @Override public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
        return isPatternChest();
    }

    @Override public void setChanged() {
        changeVersion++;
        super.setChanged();
    }

    @Override
    protected AbstractContainerMenu createMenu(int id, Inventory inventory) {
        return isPatternChest() ? new PatternChestMenu(id, inventory, this)
                : new WorkshopCraftingMenu(id, inventory, this);
    }

    @Override
    public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
        if (menu instanceof WorkshopCraftingMenu crafting) buffer.writeVarInt(crafting.chestSize());
    }

    @Override
    public void unpackLootTable(@Nullable Player player) {
        var table = getLootTable();
        if (table == null) return;
        if (!VillageWorkshop.classicLoot(table.location())) {
            super.unpackLootTable(player);
            return;
        }
        if (!(level instanceof ServerLevel server)) return;
        var params = new LootParams.Builder(server).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(worldPosition));
        if (player != null) params.withLuck(player.getLuck()).withParameter(LootContextParams.THIS_ENTITY, player);
        if (player instanceof ServerPlayer user) net.minecraft.advancements.CriteriaTriggers.GENERATE_LOOT.trigger(user,table);
        var loot = server.getServer().reloadableRegistries().getLootTable(table);
        long seed = getLootTableSeed() == 0 ? server.random.nextLong() : getLootTableSeed();
        var stacks = loot.getRandomItems(params.create(LootContextParamSets.CHEST), seed);
        setLootTable(null);
        // The original nine-slot workbench and pattern chest write each draw into a random slot, with replacement.
        var random = net.minecraft.util.RandomSource.create(seed);
        for (var stack : stacks) setItem(random.nextInt(getContainerSize()), stack);
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!trySaveLootTable(tag)) ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        var loaded = NonNullList.withSize(getContainerSize(), ItemStack.EMPTY);
        setLootTable(null);
        setLootTableSeed(0);
        if (!tryLoadLootTable(tag)) ContainerHelper.loadAllItems(tag, loaded, registries);
        setItems(loaded);
    }
}
