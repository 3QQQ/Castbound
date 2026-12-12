package dev.forgebound.metallurgy;

import net.minecraft.world.inventory.Slot;

public interface FoundryInputMenu {
    FoundrySlotStatus inputStatus(Slot slot);
}
