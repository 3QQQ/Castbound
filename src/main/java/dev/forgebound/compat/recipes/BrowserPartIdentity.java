package dev.forgebound.compat.recipes;

import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashSet;
import java.util.List;

record BrowserPartIdentity(ResourceLocation part, ResourceLocation fluid, ResourceLocation coreFluid) {
    record Shield(ResourceLocation definition,List<ResourceLocation> parts) {
        String legacyKey() { return definition+"|"+parts.getFirst()+"|"+parts.getLast(); }
    }

    static BrowserPartIdentity of(ItemStack stack) {
        var part = EquipmentContent.castPartId(stack);
        if (part == null) return null;
        var charge = EquipmentContent.castCharge(stack);
        return charge == null ? new BrowserPartIdentity(part, null, null)
                : new BrowserPartIdentity(part, charge.fluid(), charge.core().map(core -> core.fluid()).orElse(null));
    }

    String legacyKey() {
        if (fluid == null) return part.toString();
        return part + "|" + fluid + (coreFluid == null ? "" : "|" + coreFluid);
    }

    static Shield shield(ItemStack stack) {
        if (EquipmentContent.gearKind(stack)!=ToolKind.PLATE_SHIELD) return null;
        var definition = EquipmentContent.gearDefinition(stack);
        var parts = EquipmentContent.gearPartIds(stack);
        return definition!=null && parts.size()==2 ? new Shield(definition,parts) : null;
    }

    static Object equipment(ItemStack stack) {
        var shield = shield(stack);
        return shield == null ? EquipmentContent.gearDefinition(stack) : shield;
    }

    static String equipmentLegacy(ItemStack stack) {
        var value = equipment(stack);
        return value instanceof Shield shield ? shield.legacyKey() : value == null ? "" : value.toString();
    }

    static List<Item> registeredItems() {
        var items = new LinkedHashSet<>(EquipmentContent.dataPartItems());
        EquipmentContent.nativeParts().keySet().forEach(id -> BuiltInRegistries.ITEM.getOptional(id).ifPresent(items::add));
        return List.copyOf(items);
    }

    static List<Item> equipmentItems() {
        return BuiltInRegistries.ITEM.stream().filter(item->EquipmentContent.gearKind(item.getDefaultInstance()) != null).toList();
    }
}
