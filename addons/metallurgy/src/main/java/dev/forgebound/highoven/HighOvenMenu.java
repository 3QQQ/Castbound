package dev.forgebound.highoven;

import dev.forgebound.processing.ProcessReadout;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.function.Supplier;

final class HighOvenMenu extends AbstractFurnaceMenu {
    private final ProcessReadout.Data readout;
    private final Level level;
    private final boolean refining;

    HighOvenMenu(int id, Inventory inventory) {
        this(id, inventory, false);
    }

    static HighOvenMenu refiningClient(int id, Inventory inventory) { return new HighOvenMenu(id, inventory, true); }

    private HighOvenMenu(int id, Inventory inventory, boolean refining) {
        this(id,inventory,new SimpleContainer(3),new SimpleContainerData(4),refining,null);
    }

    HighOvenMenu(int id,Inventory inventory,Container container,ContainerData data,boolean refining,Supplier<ProcessReadout> status) {
        super(refining ? Metallurgy.REFINING_MENU.get() : Metallurgy.OVEN_MENU.get(), Metallurgy.HEATING.get(),
                RecipeBookType.BLAST_FURNACE, id, inventory, container, data);
        this.refining = refining;
        this.level = inventory.player.level();
        readout=new ProcessReadout.Data(status);
        addDataSlots(readout);
    }

    @Override protected boolean isFuel(ItemStack stack) { return HighOvenEntity.Fuel.of(stack) != null; }
    @Override protected boolean canSmelt(ItemStack stack) {
        return HeatingRecipe.find(level, stack, refining).isPresent();
    }
    ProcessReadout status() { return readout.read(); }

    @Override public void broadcastChanges() {
        readout.refresh();
        super.broadcastChanges();
    }
}
