package dev.forgebound.equipment;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** The portable two-by-two grid uses the ordinary crafting ingredients and result slot. */
public final class PortableWorkbenchMenu extends WorkshopInventoryMenu {
    private static final int PLAYER_START = 5;
    private final Player owner;
    private final TransientCraftingContainer grid = new TransientCraftingContainer(this,2,2);
    private final ResultContainer result = new ResultContainer();
    @Nullable private final PortableCrafting.Access access;
    @Nullable private RecipeManager lastRecipes;

    PortableWorkbenchMenu(int id,Inventory inventory) { this(id,inventory,null); }

    PortableWorkbenchMenu(int id,Inventory inventory,@Nullable PortableCrafting.Access access) {
        super(registeredType(),id);
        owner = inventory.player;
        this.access = access;
        addSlot(new ResultSlot(owner,grid,result,0,124,35) {
            @Override public boolean mayPickup(Player player) { return stillValid(player) && super.mayPickup(player); }
        });
        for (int cell = 0; cell < 4; cell++)
            addSlot(new Slot(grid,cell,39 + cell%2*18,26 + cell/2*18));
        addPlayerSlots(inventory,8,84,142,stack -> !anchor(stack));
    }

    public static MenuType<PortableWorkbenchMenu> registeredType() { return EquipmentContent.PORTABLE_WORKBENCH.get(); }

    public List<Slot> recipeGridSlots() { return stillValid(owner) ? slots.subList(1,PLAYER_START) : List.of(); }

    public List<Slot> recipeSupplySlots() {
        return stillValid(owner) ? slots.subList(PLAYER_START,slots.size()).stream().filter(slot -> !anchor(slot.getItem())).toList() : List.of();
    }

    public boolean fits(@Nullable ResourceLocation id) {
        return id != null && owner.level().getRecipeManager().byKey(id)
                .filter(recipe -> recipe.value() instanceof CraftingRecipe crafting && crafting.canCraftInDimensions(2,2))
                .isPresent();
    }

    @Override public boolean stillValid(Player player) {
        return player == owner && (access == null || access.valid(player));
    }

    @Override public void slotsChanged(Container changed) {
        if (!(owner instanceof ServerPlayer player) || changed != grid || !stillValid(owner)) return;
        var world = player.serverLevel();
        lastRecipes = world.getRecipeManager();
        var input = grid.asCraftInput();
        var recipe = lastRecipes.getRecipeFor(RecipeType.CRAFTING,input,world);
        result.setRecipeUsed(null);
        var output = ItemStack.EMPTY;
        if (recipe.isPresent() && result.setRecipeUsed(world,player,recipe.orElseThrow())) {
            var candidate = recipe.orElseThrow().value().assemble(input,world.registryAccess());
            if (candidate.isItemEnabled(world.enabledFeatures())) output = candidate;
        }
        result.setItem(0,output);
    }

    @Override public void broadcastChanges() {
        if (owner instanceof ServerPlayer player && lastRecipes != player.serverLevel().getRecipeManager()) slotsChanged(grid);
        super.broadcastChanges();
    }

    @Override public void clicked(int slot,int button,ClickType click,Player player) {
        if (stillValid(player) && (access == null || !access.blocks(this,slot,button,click))) super.clicked(slot,button,click,player);
    }

    @Override public ItemStack quickMoveStack(Player player,int index) {
        var slot = transferSource(player,index);
        if (slot == null || anchor(slot.getItem())) return ItemStack.EMPTY;
        if (index == 0) {
            var output = slot.getItem();
            int room = recipeSupplySlots().stream().mapToInt(target -> {
                var stack = target.getItem();
                if (stack.isEmpty()) return target.getMaxStackSize(output);
                return ItemStack.isSameItemSameComponents(stack,output) ? target.getMaxStackSize(output)-stack.getCount() : 0;
            }).sum();
            return room >= output.getCount() ? shiftPreparedOutput(player,index,PLAYER_START,slots.size()) : ItemStack.EMPTY;
        }
        return shiftStack(player,index,stack -> index < PLAYER_START
                ? moveItemStackTo(stack,PLAYER_START,slots.size(),true) : moveItemStackTo(stack,1,PLAYER_START,false));
    }

    @Override public boolean canTakeItemForPickAll(ItemStack stack,Slot slot) {
        return !anchor(slot.getItem()) && super.canTakeItemForPickAll(stack,slot);
    }

    @Override public void removed(Player player) {
        EquipmentDelivery.returnCursor(this,player);
        super.removed(player);
        if (player instanceof ServerPlayer server) EquipmentDelivery.returnContents(server,grid);
    }

    private boolean anchor(ItemStack stack) {
        return !stack.isEmpty() && stack == (access == null ? owner.getMainHandItem() : access.carrier());
    }
}
