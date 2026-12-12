package dev.forgebound.equipment;

import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialReload;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WorkshopCraftingMenu extends WorkshopInventoryMenu {
    public static final int RESULT_SLOT = 0;
    static final int SIDE_WIDTH = 116;
    private static final int GRID_END = 10;
    private static final int HOTBAR_START = 37;
    private static final int PLAYER_END = 46;
    private static final int CENTER_CELL = 4;
    static final List<String> INSPECTED_PART_STATS = List.of("durability", "handle_multiplier", "mining_speed",
            "harvest_level", "attack", "attack_speed_multiplier", "armor", "armor_toughness");
    private final WorkshopStorage station;
    private final WorkshopLinks.LinkedInventory chest;
    private final WorkshopLinks links;
    private final Player player;
    private final TransientCraftingContainer matrix;
    private final ResultContainer result = new ResultContainer();
    private final SimpleContainerData inspection = new SimpleContainerData(INSPECTED_PART_STATS.size() + 1);
    private final WorkshopResultSync resultSync = new WorkshopResultSync(RESULT_SLOT);
    private WorkshopCraftingRecipes lastRecipes;
    private UUID lastRevision;
    private int lastVersion;
    private boolean lastShowsToolStats;

    WorkshopCraftingMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(id, inventory, null, clientChest(buffer.readVarInt()));
    }

    WorkshopCraftingMenu(int id, Inventory inventory, WorkshopStorage station) {
        this(id, inventory, station, WorkshopLinks.nearbyChest(inventory.player.level(), station.getBlockPos(), inventory.player));
    }

    private WorkshopCraftingMenu(int id, Inventory inventory, WorkshopStorage station, WorkshopLinks.LinkedInventory chest) {
        super(WorkshopStations.CRAFTING_MENU.get(), id);
        this.player = inventory.player;
        this.station = station;
        this.chest = chest;
        this.links = new WorkshopLinks(player, station == null ? ContainerLevelAccess.NULL
                : ContainerLevelAccess.create(player.level(), station.getBlockPos()));
        addDataSlot(links.mask());
        addDataSlots(inspection);
        matrix = station == null ? new TransientCraftingContainer(this, 3, 3)
                : new TransientCraftingContainer(this, 3, 3, station.getItems()) {
                    @Override public void setChanged() { slotsChanged(this); }
                };
        addSlot(new ResultSlot(player, matrix, result, 0, 124, 35));
        for (int i = 0; i < 9; i++) addSlot(new Slot(matrix, i, 30 + i % 3 * 18, 17 + i / 3 * 18));
        addPlayerSlots(inventory, 8, 84, 142);
        for (int i = 0; i < chestSize(); i++) addSlot(new Slot(chest.inventory(), i, 8 - SIDE_WIDTH + i % 6 * 18, 19 + i / 6 * 18));
        refreshResult();
    }

    private static WorkshopLinks.LinkedInventory clientChest(int slots) {
        return switch (slots) {
            case 0 -> null;
            case 27, 54 -> WorkshopLinks.LinkedInventory.client(new SimpleContainer(slots));
            default -> throw new IllegalArgumentException("Invalid linked chest size");
        };
    }

    WorkshopLinks links() { return links; }
    int chestSize() { return chest == null ? 0 : chest.inventory().getContainerSize(); }

    public static net.minecraft.world.inventory.MenuType<WorkshopCraftingMenu> registeredType() { return WorkshopStations.CRAFTING_MENU.get(); }
    public List<Slot> recipeGridSlots() { return stillValid(player) ? slots.subList(1, GRID_END) : List.of(); }
    public List<Slot> recipeSupplySlots() { return stillValid(player) ? slots.subList(GRID_END, slots.size()) : List.of(); }

    boolean showsToolStats() {
        return links.contains(WorkshopLinks.Station.ASSEMBLY) || links.contains(WorkshopLinks.Station.FORGE);
    }

    ItemStack inspectedStack() {
        if (!showsToolStats()) return ItemStack.EMPTY;
        var output = result.getItem(0);
        if (!output.isEmpty()) return output;
        for (int i = 0; i < matrix.getContainerSize(); i++) {
            if (i != CENTER_CELL && !matrix.getItem(i).isEmpty()) return ItemStack.EMPTY;
        }
        return matrix.getItem(CENTER_CELL);
    }

    float inspectedPartStat(int index) { return Float.intBitsToFloat(inspection.get(index + 1)); }
    int inspectedFreeSlots() { return inspection.get(0); }

    private void refreshInspection(ServerLevel level) {
        var stack = inspectedStack();
        var resources = level.getServer().getResourceManager();
        inspection.set(0, EquipmentStats.availableSlots(level, stack));
        var part = ToolPart.fromInput(resources, stack);
        var stats = part == null ? Map.<String, MaterialCatalog.Calculation>of()
                : PartInformation.evaluate(MaterialReload.get(resources), part.material(), part.model()).stats();
        for (int i = 0; i < INSPECTED_PART_STATS.size(); i++) {
            var stat = stats.get(INSPECTED_PART_STATS.get(i));
            inspection.set(i + 1, Float.floatToIntBits(stat == null ? Float.NaN : (float) stat.result()));
        }
    }

    @Override public boolean stillValid(Player user) {
        return user == player && (station == null || station.stillValid(user) && (chest == null || chest.stillValid(user)));
    }

    @Override public boolean clickMenuButton(Player user, int id) {
        return user == player && stillValid(user) && WorkshopLinks.isNavigation(id) && links.open(user, id);
    }

    @Override public void slotsChanged(Container changed) {
        if (changed == matrix && station != null) {
            station.setChanged();
            refreshResult();
        }
    }

    @Override public void broadcastChanges() {
        refreshResult();
        int before = resultSync.beforeBroadcast(this);
        super.broadcastChanges();
        resultSync.afterBroadcast(this, before);
    }

    @Override public void sendAllDataToRemote() {
        resultSync.published();
        super.sendAllDataToRemote();
    }

    @Override public void clicked(int slot, int button, ClickType click, Player user) {
        if (user != player || !stillValid(user)) return;
        if (refreshResult() && slot == RESULT_SLOT) return;
        super.clicked(slot, button, click, user);
    }

    public boolean acceptsResultClick(int clientState) {
        boolean refreshed = refreshResult();
        if (!refreshed && resultSync.isCurrent(this, clientState)) return true;
        broadcastFullState();
        return false;
    }

    /** Refresh the result and track changes to the inputs or effective crafting recipe. */
    private boolean refreshResult() {
        if (station == null || !(player instanceof ServerPlayer serverPlayer)) return false;
        var level = serverPlayer.serverLevel();
        var recipes = WorkshopCraftingRecipes.current(level.getRecipeManager());
        var revision = MaterialReload.revision(level.getServer().getResourceManager());
        boolean showStats = showsToolStats();
        if (lastRecipes == recipes && revision.equals(lastRevision) && lastVersion == station.changeVersion()) {
            if (lastShowsToolStats != showStats) refreshInspection(level);
            lastShowsToolStats = showStats;
            return false;
        }
        lastRecipes = recipes;
        lastRevision = revision;
        lastVersion = station.changeVersion();
        lastShowsToolStats = showStats;
        result.setRecipeUsed(null);
        var input = matrix.asCraftInput();
        var recipe = recipes.find(input, level);
        ItemStack output = ItemStack.EMPTY;
        if (recipe.isPresent() && result.setRecipeUsed(level, serverPlayer, recipe.get())) {
            var candidate = recipe.get().value().assemble(input, level.registryAccess());
            if (candidate.isItemEnabled(level.enabledFeatures())) output = candidate;
        }
        if (!output.isEmpty()) resultSync.changed();
        result.setItem(0, output);
        refreshInspection(level);
        return true;
    }

    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.container != result && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public ItemStack quickMoveStack(Player user, int index) {
        if (user != player || !stillValid(user)) return ItemStack.EMPTY;
        if (refreshResult() && index == RESULT_SLOT) return ItemStack.EMPTY;
        if (index != RESULT_SLOT) {
            return shiftStack(user, index, stack -> {
                if (index < GRID_END || index >= PLAYER_END) return moveItemStackTo(stack, GRID_END, PLAYER_END, false);
                return index < HOTBAR_START ? moveItemStackTo(stack, HOTBAR_START, PLAYER_END, false)
                        : moveItemStackTo(stack, GRID_END, HOTBAR_START, false);
            });
        }
        var slot = transferSource(user, index);
        if (slot == null || slot.getItem().isEmpty()) return ItemStack.EMPTY;
        var stack = slot.getItem();
        var original = stack.copy();
        if (!moveItemStackTo(stack, GRID_END, PLAYER_END, true)) return ItemStack.EMPTY;
        slot.onQuickCraft(stack, original);
        finishSlot(slot, stack);
        if (stack.getCount() == original.getCount()) return ItemStack.EMPTY;
        slot.onTake(user, stack);
        if (!stack.isEmpty()) user.drop(stack, false);
        return original;
    }
}
