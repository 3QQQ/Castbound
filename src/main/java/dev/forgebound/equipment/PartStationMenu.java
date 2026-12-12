package dev.forgebound.equipment;

import dev.forgebound.compat.recipes.BrowserRecipe;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public final class PartStationMenu extends WorkshopInventoryMenu {
    static final int SIDE_WIDTH = 116;
    private static final int PART_BUTTON = 200;
    private static final ToolPattern[] PATTERNS = ToolPattern.values();
    private static final int WORD_SIZE = 16;
    private final boolean stencil;
    private final Player player;
    private final PartStationBlockEntity station;
    private final ContainerLevelAccess access;
    private final int inputs;
    private final int stationSlots;
    private final WorkshopLinks.LinkedInventory patterns;
    private final WorkshopLinks links;
    private final DataSlot selected;
    private final DataSlot[] casting = new DataSlot[2];
    private final DataSlot[] requiredStock = new DataSlot[2];
    private final DataSlot[] partPatterns = new DataSlot[2];
    private final DataSlot[] unlockWords = new DataSlot[(PATTERNS.length + WORD_SIZE - 1) / WORD_SIZE];
    private final EnumSet<ToolPattern> unlocked = EnumSet.noneOf(ToolPattern.class);
    private final DataSlot pendingLanes;
    private boolean showLinkedPatterns = true;
    private long knownAt = Long.MIN_VALUE;

    private enum LaneStatus { AVAILABLE, INCOMPATIBLE, PENDING, DIFFERENT_RECIPE }

    PartStationMenu(int id, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(id, inventory, data.readBoolean(), null,
                data.readBoolean() ? WorkshopLinks.LinkedInventory.client(new SimpleContainer(WorkshopStations.PATTERN_SLOTS)) : null);
    }

    PartStationMenu(int id, Inventory inv, boolean stencil, PartStationBlockEntity station) {
        this(id, inv, stencil, station, stencil || station == null ? null
                : WorkshopLinks.nearbyPatterns(inv.player.level(), station.getBlockPos(), inv.player));
    }

    private PartStationMenu(int id, Inventory inv, boolean stencil, PartStationBlockEntity station, WorkshopLinks.LinkedInventory patterns) {
        super(PartStationContent.MENU.get(), id);
        this.stencil = stencil;
        player = inv.player;
        this.station = station;
        inputs = stencil ? 1 : 4;
        stationSlots = stencil ? 2 : 8;
        this.patterns = patterns;
        access = station == null ? ContainerLevelAccess.NULL : ContainerLevelAccess.create(inv.player.level(), station.getBlockPos());
        selected = addDataSlot(station == null ? DataSlot.standalone() : new DataSlot() {
            @Override public int get() { return station.selection(); }
            @Override public void set(int value) {}
        });
        links = new WorkshopLinks(inv.player, access);
        addDataSlot(links.mask());
        if (!stencil) {
            if (player instanceof ServerPlayer server) unlocked.addAll(WorkshopPatterns.read(server));
            for (int i = 0; i < unlockWords.length; i++) {
                int word = i;
                unlockWords[i] = addDataSlot(station == null ? DataSlot.standalone() : new DataSlot() {
                    @Override public int get() {
                        refreshPatterns(false);
                        return unlockedWord(word);
                    }
                    @Override public void set(int value) {}
                });
            }
            for (int i = 0; i < casting.length; i++) {
                int lane = i;
                partPatterns[i] = addDataSlot(DataSlot.standalone());
                partPatterns[i].set(-1);
                casting[i] = addDataSlot(station == null ? DataSlot.standalone() : new DataSlot() {
                    @Override public int get() { return station.needsCasting(lane, activePattern(lane)) ? 1 : 0; }
                    @Override public void set(int value) {}
                });
                requiredStock[i] = addDataSlot(station == null ? DataSlot.standalone() : new DataSlot() {
                    @Override public int get() { return station.plannedCount(lane, activePattern(lane)); }
                    @Override public void set(int value) {}
                });
            }
        }
        pendingLanes = addDataSlot(station == null ? DataSlot.standalone() : new DataSlot() {
            @Override public int get() {
                if (stencil) return 0;
                return (station.committed(0) ? 1 : 0) | (station.committed(1) ? 2 : 0);
            }
            @Override public void set(int value) {}
        });
        var raw = station == null ? new SimpleContainer(stationSlots) : station.items;
        var resultView = new SimpleContainer(stationSlots);
        if (stencil) {
            addSlot(new InputSlot(raw, 0, 48, 35, stack -> stack.is(PartStationContent.BLANK.get())));
            addSlot(new ResultSlot(resultView, 1, 106, 35));
        } else {
            for (int lane = 0; lane < 2; lane++) {
                int legacy = lane;
                addSlot(new InputSlot(raw, lane, 40, 27 + lane * 18, stack -> false,
                        () -> !raw.getItem(legacy).isEmpty()));
            }
            for (int lane = 0; lane < 2; lane++) {
                addSlot(new InputSlot(raw, 2 + lane, 58, 27 + lane * 18, stack -> !WorkshopStations.isPattern(stack)));
            }
            for (int lane = 0; lane < 2; lane++) {
                addSlot(new ResultSlot(resultView, 4 + lane * 2, 102, 27 + lane * 18));
                addSlot(new ResultSlot(resultView, 5 + lane * 2, 120, 27 + lane * 18));
            }
        }
        addPlayerSlots(inv, 8, 84, 142);
        if (patterns != null) {
            var inventory = patterns.inventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                addSlot(new InputSlot(inventory, i, 8 - SIDE_WIDTH + i % 6 * 18, 19 + i / 6 * 18,
                        WorkshopStations::isPattern, () -> showLinkedPatterns));
            }
        }
        refreshPatterns(true);
    }

    boolean stencil() { return stencil; }
    int selection() { return selected.get(); }
    boolean hasPatternChest() { return patterns != null; }
    void showLinkedPatterns(boolean shown) { showLinkedPatterns = shown; }
    boolean needsCasting(int lane) { return !stencil && casting[lane].get() != 0; }
    WorkshopLinks links() { return links; }

    public static net.minecraft.world.inventory.MenuType<PartStationMenu> registeredType() { return PartStationContent.MENU.get(); }

    public List<Slot> stencilRecipeSlots(ItemStack pattern) {
        var wanted = ToolPattern.of(pattern);
        return stillValid(player) && stencil && wanted != null && wanted.cutAtStencilTable() && selection()==wanted.ordinal()
                ? List.of(getSlot(0)) : List.of();
    }

    public Slot stencilRecipeOutput() { return stencil ? getSlot(1) : null; }

    boolean knows(ToolPattern pattern) {
        int index = pattern.ordinal();
        return station == null ? (unlockWords[index / WORD_SIZE].get() & (1 << (index % WORD_SIZE))) != 0
                : unlocked.contains(pattern);
    }

    ToolPattern activePattern(int lane) {
        if (stencil) return null;
        var legacy = ToolPattern.of(getSlot(lane).getItem());
        if (legacy != null) return legacy;
        int index = partPatterns[lane].get();
        return index >= 0 && index < PATTERNS.length && knows(PATTERNS[index]) ? PATTERNS[index] : null;
    }

    static int partButton(int lane, ToolPattern pattern) { return PART_BUTTON + lane * PATTERNS.length + pattern.ordinal(); }

    public int partRecipeButton(BrowserRecipe recipe, Slot target) {
        if (!canLoad(recipe) || target.index < 2 || target.index > 3) return -1;
        var pattern = recipePattern(recipe);
        int lane = target.index - 2;
        return pattern == null || activePattern(lane) == pattern ? -1 : partButton(lane, pattern);
    }

    private int unlockedWord(int word) {
        int bits = 0;
        for (var pattern : unlocked) {
            if (pattern.ordinal() / WORD_SIZE == word) bits |= 1 << (pattern.ordinal() % WORD_SIZE);
        }
        return bits;
    }

    private void refreshPatterns(boolean force) {
        if (stencil || station == null || !(player instanceof ServerPlayer server)) return;
        long now = server.level().getGameTime();
        if (!force && now == knownAt) return;
        knownAt = now;
        int before = unlocked.size();
        WorkshopPatterns.learnFrom(unlocked, player.getInventory(), player.getInventory().getContainerSize());
        WorkshopPatterns.learnFrom(unlocked, station.items, 2);
        if (patterns != null && patterns.stillValid(player)) {
            var inventory = patterns.inventory();
            WorkshopPatterns.learnFrom(unlocked, inventory, inventory.getContainerSize());
        }
        if (unlocked.size() != before) WorkshopPatterns.remember(server, unlocked);
    }

    public List<Slot> partRecipeSlots(BrowserRecipe recipe) {
        if (!canLoad(recipe)) return List.of();
        refreshPatterns(false);
        var wanted = recipePattern(recipe);
        if (wanted == null || !knows(wanted)) return List.of();
        int selected = -1;
        int best = -1;
        for (int lane = 0; lane < 2; lane++) {
            var material = slots.get(2 + lane);
            if (laneStatus(lane, recipe, wanted) != LaneStatus.AVAILABLE) continue;
            int reuse = (activePattern(lane) == wanted ? 2 : 0) + (material.hasItem() ? 1 : 0);
            if (reuse > best) {
                best = reuse;
                selected = lane;
            }
        }
        return selected < 0 ? List.of() : List.of(slots.get(2 + selected));
    }

    public Optional<Component> partRecipeWarning(BrowserRecipe recipe) {
        if (!canLoad(recipe) || !partRecipeSlots(recipe).isEmpty()) return Optional.empty();
        var wanted = recipePattern(recipe);
        if (wanted == null) return Optional.empty();
        if (!knows(wanted)) return Optional.of(Component.translatable("recipe.forgebound.transfer.part_locked"));
        for (int lane = 0; lane < 2; lane++) {
            var status = laneStatus(lane, recipe, wanted);
            if (status == LaneStatus.PENDING) return Optional.of(Component.translatable("recipe.forgebound.transfer.part_pending"));
            if (status == LaneStatus.DIFFERENT_RECIPE) return Optional.of(Component.translatable("recipe.forgebound.transfer.part_other_recipe"));
        }
        return Optional.empty();
    }

    private boolean canLoad(BrowserRecipe recipe) {
        return stillValid(player) && !stencil && recipe.station() == BrowserRecipe.Station.PART_BUILDER && recipe.inputs().size() == 2
                && recipe.inputs().stream().noneMatch(input -> input.items().isEmpty()) && !recipe.outputs().isEmpty()
                && recipe.outputs().stream().noneMatch(output -> output.items().isEmpty());
    }

    private static ToolPattern recipePattern(BrowserRecipe recipe) {
        return ToolPattern.of(recipe.inputs().getFirst().items().getFirst());
    }

    private LaneStatus laneStatus(int lane, BrowserRecipe recipe, ToolPattern wanted) {
        var pattern = activePattern(lane);
        var material = slots.get(2 + lane);
        var options = recipe.inputs().get(1).items();
        if (!compatible(material, options) || getSlot(lane).hasItem() && pattern != wanted) return LaneStatus.INCOMPATIBLE;
        if (pending(lane)) return LaneStatus.PENDING;
        if (pattern != null && pattern != wanted && material.hasItem()) return LaneStatus.DIFFERENT_RECIPE;
        int count = options.getFirst().getCount();
        int loaded = material.getItem().getCount();
        if (loaded < count) return LaneStatus.AVAILABLE;
        if (pattern != wanted) return loaded == count ? LaneStatus.AVAILABLE : LaneStatus.DIFFERENT_RECIPE;

        var result = recipe.outputs().getFirst().items().getFirst();
        var byproduct = recipe.outputs().size() > 1 ? recipe.outputs().get(1).items().getFirst() : ItemStack.EMPTY;
        return requiredStock[lane].get() == count && ItemStack.matches(result, getSlot(4 + lane * 2).getItem())
                && ItemStack.matches(byproduct, getSlot(5 + lane * 2).getItem()) ? LaneStatus.AVAILABLE : LaneStatus.DIFFERENT_RECIPE;
    }

    private boolean pending(int lane) { return (pendingLanes.get() & (1 << lane)) != 0; }

    private static boolean compatible(Slot slot, List<ItemStack> choices) {
        return slot.getItem().isEmpty() || choices.stream().anyMatch(choice -> ItemStack.isSameItemSameComponents(slot.getItem(),choice));
    }

    public List<Slot> recipeSupplySlots() { return stillValid(player) ? slots.subList(stationSlots,slots.size()) : List.of(); }

    @Override public boolean stillValid(Player user) {
        return user == player && canUseOwner(user, station, 4)
                && (patterns == null || patterns.stillValid(user));
    }

    @Override public boolean clickMenuButton(Player player, int index) {
        if (station == null || !stillValid(player)) return false;
        if (WorkshopLinks.isNavigation(index)) return links.open(player, index);
        if (!stencil) {
            int choice = index - PART_BUTTON;
            if (choice < 0 || choice >= 2 * PATTERNS.length) return false;
            int lane = choice / PATTERNS.length;
            var pattern = PATTERNS[choice % PATTERNS.length];
            refreshPatterns(true);
            if (!knows(pattern) || getSlot(lane).hasItem() || pending(lane)) return false;
            partPatterns[lane].set(pattern.ordinal());
            broadcastChanges();
            return true;
        }
        if (!station.select(index)) return false;
        broadcastChanges();
        return true;
    }

    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return !(slot instanceof ResultSlot) && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!stillValid(player)) return ItemStack.EMPTY;
        int playerEnd = stationSlots + 36;
        if (index >= inputs && index < stationSlots) return shiftPreparedOutput(player, index, stationSlots, playerEnd);
        return shiftStack(player, index, stack -> {
            if (index < stationSlots || index >= playerEnd) return moveItemStackTo(stack, stationSlots, playerEnd, true);
            if (stencil) return moveItemStackTo(stack, 0, inputs, false);
            return WorkshopStations.isPattern(stack) ? patterns != null && moveItemStackTo(stack, playerEnd, slots.size(), false)
                    : moveItemStackTo(stack, 2, inputs, false);
        });
    }

    private final class InputSlot extends Slot {
        private final Predicate<ItemStack> allowed;
        private final BooleanSupplier visible;

        InputSlot(Container container, int index, int x, int y, Predicate<ItemStack> allowed) {
            this(container, index, x, y, allowed, () -> true);
        }

        InputSlot(Container container, int index, int x, int y, Predicate<ItemStack> allowed, BooleanSupplier visible) {
            super(container, index, x, y);
            this.allowed = allowed;
            this.visible = visible;
        }

        @Override public boolean isActive() { return visible.getAsBoolean(); }
        @Override public boolean mayPlace(ItemStack stack) { return stillValid(player) && allowed.test(stack); }
        @Override public boolean mayPickup(Player actor) { return stillValid(actor); }
    }

    private final class ResultSlot extends Slot {
        ResultSlot(SimpleContainer container, int index, int x, int y) { super(container, index, x, y); }
        @Override public boolean mayPlace(ItemStack stack) { return false; }
        @Override public boolean mayPickup(Player actor) { return stillValid(actor); }
        @Override public ItemStack getItem() {
            return station == null ? super.getItem() : station.preview(getContainerSlot(), activePattern((getContainerSlot() - 4) / 2));
        }
        @Override public ItemStack remove(int amount) {
            if (station == null) return super.remove(amount);
            if (!stillValid(player)) return ItemStack.EMPTY;
            var result = station.take(getContainerSlot(), amount, activePattern((getContainerSlot() - 4) / 2));
            if (stencil && player instanceof ServerPlayer server) {
                var pattern = ToolPattern.of(result);
                if (pattern != null) WorkshopPatterns.remember(server, EnumSet.of(pattern));
            }
            return result;
        }
        @Override protected void onSwapCraft(int amount) {
            if (station != null) remove(amount);
        }
    }
}
