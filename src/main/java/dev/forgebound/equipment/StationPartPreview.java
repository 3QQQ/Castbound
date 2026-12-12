package dev.forgebound.equipment;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;
import java.util.List;

import static dev.forgebound.equipment.ToolPattern.*;

/** The order here follows the same input indices as the corresponding ToolKind. */
record StationPartPreview(ItemStack icon, boolean template) {
    static List<StationPartPreview> forKind(ToolKind kind) {
        return switch (kind) {
            case PICKAXE -> templates(PICKAXE, ROD, BINDING);
            case SHOVEL -> templates(SHOVEL, ROD);
            case HAMMER, WARHAMMER -> templates(HAMMER, TOUGH_ROD, LARGE_PLATE, LARGE_PLATE);
            case EXCAVATOR -> templates(EXCAVATOR, TOUGH_ROD, LARGE_PLATE, TOUGH_BINDING);
            case LUMBER_AXE -> templates(BROAD_AXE, TOUGH_ROD, LARGE_PLATE, TOUGH_BINDING);
            case SCYTHE -> templates(SCYTHE, TOUGH_ROD, TOUGH_BINDING, TOUGH_ROD);
            case HATCHET -> templates(HATCHET, ROD);
            case HOE -> templates(HOE, ROD);
            case MATTOCK -> templates(HATCHET, ROD, SHOVEL);
            case SHEARS -> templates(SHEAR_BLADE, SHEAR_BLADE);
            case BROADSWORD -> templates(SWORD_BLADE, ROD, WIDE_GUARD);
            case LONGSWORD -> templates(SWORD_BLADE, ROD, HAND_GUARD);
            case RAPIER -> templates(SWORD_BLADE, ROD, CROSSBAR);
            case CLEAVER -> templates(LARGE_BLADE, TOUGH_ROD, LARGE_PLATE, TOUGH_ROD);
            case BATTLEAXE -> templates(BROAD_AXE, TOUGH_ROD, BROAD_AXE, TOUGH_BINDING);
            case DAGGER -> templates(KNIFE_BLADE, ROD, CROSSBAR);
            case SPEAR -> templates(SMALL_BLADE, ROD, BOW_LIMB, BOW_GRIP);
            case SHORTBOW -> templates(CLASSIC_LIMB, BOWSTRING, CLASSIC_LIMB);
            case LONGBOW -> templates(CLASSIC_LIMB, BOWSTRING, CLASSIC_LIMB, LARGE_PLATE);
            case CROSSBOW -> templates(CROSSBOW_LIMB, CROSSBOW_BODY, BOWSTRING, TOUGH_BINDING);
            case SHURIKEN -> templates(SHURIKEN, SHURIKEN, SHURIKEN, SHURIKEN);
            case JAVELIN -> templates(ARROWHEAD, TOUGH_ROD, TOUGH_ROD);
            case ARROW -> templates(ARROWHEAD, ROD, FLETCHING);
            case BOLT -> List.of(part(ToolPartDefinition.Role.HEAD, "copper_oak_bolt_core"), template(FLETCHING));
            case PLATE_HELMET -> templates(HELMET_PLATING, MAILLE);
            case PLATE_CHESTPLATE -> templates(CHESTPLATE_PLATING, MAILLE);
            case PLATE_LEGGINGS -> templates(LEGGINGS_PLATING, MAILLE);
            case PLATE_BOOTS -> templates(BOOTS_PLATING, MAILLE);
            case TRAVELERS_SHIELD -> List.of(part(ToolPartDefinition.Role.HEAD, "oak_travelers_shield_core"),
                    part(ToolPartDefinition.Role.HANDLE, "leather_shield_face"));
            case PLATE_SHIELD -> List.of(template(SHIELD_CORE), part(ToolPartDefinition.Role.HANDLE, "copper_shield_plate"));
            case BATTLESIGN -> templates(SIGN_HEAD, ROD);
            case CUTLASS -> templates(SWORD_BLADE, ROD, FULL_GUARD);
            case FRYING_PAN -> templates(FRYING_PAN, ROD);
            case CHISEL -> templates(CHISEL, ROD);
            case THROWING_KNIFE -> templates(KNIFE_BLADE, ROD);
        };
    }

    Component tooltip() {
        return Component.translatable(template ? "container.forgebound.part_preview.template"
                : "container.forgebound.part_preview.example", icon.getHoverName());
    }

    private static List<StationPartPreview> templates(ToolPattern... patterns) {
        return Arrays.stream(patterns).map(StationPartPreview::template).toList();
    }

    private static StationPartPreview template(ToolPattern pattern) {
        return new StationPartPreview(PartStationContent.pattern(pattern).getDefaultInstance(), true);
    }

    private static StationPartPreview part(ToolPartDefinition.Role role, String id) {
        var icon = new ItemStack(EquipmentContent.partCarrier(role));
        icon.set(EquipmentContent.PART_DEFINITION.get(), EquipmentContent.id(id));
        return new StationPartPreview(icon, false);
    }
}
