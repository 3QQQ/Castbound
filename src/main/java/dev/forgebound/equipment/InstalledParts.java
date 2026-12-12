package dev.forgebound.equipment;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Resolves an ordered view of every fitted slot, including unknown parts and paid charges. */
record InstalledParts(ToolKind kind, List<Slot> slots) {
    record Slot(int index, ResourceLocation id, ToolPartDefinition.Role role, @Nullable ToolPart part) {}

    @Nullable
    static InstalledParts read(ItemStack stack) {
        var fitted = EquippedToolParts.get(stack);
        var kind = EquipmentContent.gearKind(stack);
        if (fitted == null || kind == null) return null;
        var ids = fitted.ids();
        var roles = kind.roles();
        if (ids.size() > roles.size()) return null;
        var slots = new ArrayList<Slot>(ids.size());
        for (int index = 0; index < ids.size(); index++) {
            var id = ids.get(index);
            var role = roles.get(index);
            slots.add(new Slot(index, id, role, ToolPart.installedForService(stack, id, role, index)));
        }
        return new InstalledParts(kind, List.copyOf(slots));
    }

    @Nullable
    ToolPart part(int index) { return index >= 0 && index < slots.size() ? slots.get(index).part() : null; }
}
