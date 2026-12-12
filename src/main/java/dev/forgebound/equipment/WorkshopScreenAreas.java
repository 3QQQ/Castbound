package dev.forgebound.equipment;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;

import java.util.List;

public interface WorkshopScreenAreas {
    List<Rect2i> extraAreas();

    static List<Class<? extends AbstractContainerScreen<?>>> screens() {
        return List.of(AssemblyScreen.class, WorkshopCraftingScreen.class, PartStationScreen.class, PatternChestScreen.class);
    }
}
