package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;

/** Indices and half-unit costs from the original stencil registration and Pattern table. */
enum ToolPattern implements StringRepresentable {
    ROD("rod", 0, 0, 3, 1, ToolPartDefinition.Role.HANDLE),
    BINDING("binding", 1, 1, 3, 1, ToolPartDefinition.Role.BINDING),
    TOUGH_ROD("tough_rod", 2, 8, 3, 6, ToolPartDefinition.Role.TOUGH_HANDLE),
    TOUGH_BINDING("tough_binding", 3, 9, 3, 6, ToolPartDefinition.Role.TOUGH_BINDING),
    PICKAXE("pickaxe", 4, 0, 2, 2, ToolPartDefinition.Role.HEAD),
    SHOVEL("shovel", 5, 3, 2, 2, ToolPartDefinition.Role.HEAD),
    SCYTHE("scythe", 7, 8, 2, 16, ToolPartDefinition.Role.HEAD),
    HAMMER("hammer", 8, 11, 2, 16, ToolPartDefinition.Role.HEAD),
    EXCAVATOR("excavator", 9, 10, 2, 16, ToolPartDefinition.Role.HEAD),
    BROAD_AXE("broad_axe", 10, 6, 2, 16, ToolPartDefinition.Role.HEAD),
    LARGE_PLATE("large_plate", 11, 9, 2, 16, ToolPartDefinition.Role.PLATE),
    HATCHET("hatchet", 6, 2, 2, 2, ToolPartDefinition.Role.HEAD),
    HOE("hoe", -1, -1, -1, 4, ToolPartDefinition.Role.HEAD),
    SHEAR_BLADE("shear_blade", -2, -1, -1, 2, ToolPartDefinition.Role.HEAD),
    KNIFE_BLADE("knife_blade", 17, 7, 2, 1, ToolPartDefinition.Role.HEAD),
    SWORD_BLADE("sword_blade", 18, 1, 2, 2, ToolPartDefinition.Role.HEAD),
    LARGE_BLADE("large_blade", 19, 6, 3, 16, ToolPartDefinition.Role.HEAD),
    CROSSBAR("crossbar", 21, 4, 3, 1, ToolPartDefinition.Role.BINDING),
    HAND_GUARD("hand_guard", 22, 3, 3, 1, ToolPartDefinition.Role.BINDING),
    WIDE_GUARD("wide_guard", 23, 2, 3, 1, ToolPartDefinition.Role.BINDING),
    SMALL_BLADE("small_blade", -3, -1, -1, 4, ToolPartDefinition.Role.HEAD),
    BOW_LIMB("bow_limb", -4, -1, -1, 4, ToolPartDefinition.Role.LIMB),
    BOW_GRIP("bow_grip", -5, -1, -1, 4, ToolPartDefinition.Role.GRIP),
    ARROWHEAD("arrowhead", -6, 11, 3, 2, ToolPartDefinition.Role.HEAD),
    FLETCHING("fletching", -7, 12, 3, 2, ToolPartDefinition.Role.FLETCHING),
    BOWSTRING("bowstring", -8, 10, 3, 6, ToolPartDefinition.Role.STRING),
    CLASSIC_LIMB("classic_bow_limb", -9, 3, 4, 3, ToolPartDefinition.Role.HEAD),
    CROSSBOW_LIMB("crossbow_limb", -10, 1, 4, 8, ToolPartDefinition.Role.HEAD),
    CROSSBOW_BODY("crossbow_body", -11, 2, 4, 10, ToolPartDefinition.Role.HANDLE),
    SHURIKEN("shuriken", -12, 0, 4, 1, ToolPartDefinition.Role.HEAD),
    SIGN_HEAD("sign_head", -13, 5, 2, 2, ToolPartDefinition.Role.HEAD),
    HELMET_PLATING("helmet_plating", -14, -1, -1, 6, ToolPartDefinition.Role.HEAD),
    CHESTPLATE_PLATING("chestplate_plating", -15, -1, -1, 12, ToolPartDefinition.Role.HEAD),
    LEGGINGS_PLATING("leggings_plating", -16, -1, -1, 10, ToolPartDefinition.Role.HEAD),
    BOOTS_PLATING("boots_plating", -17, -1, -1, 4, ToolPartDefinition.Role.HEAD),
    MAILLE("maille", -18, -1, -1, 4, ToolPartDefinition.Role.HANDLE),
    SHIELD_CORE("shield_core", -19, -1, -1, 8, ToolPartDefinition.Role.HEAD),
    FRYING_PAN("frying_pan", 12, -1, -1, 2, ToolPartDefinition.Role.HEAD),
    CHISEL("chisel", 14, -1, -1, 1, ToolPartDefinition.Role.HEAD),
    FULL_GUARD("full_guard", -20, -1, -1, 6, ToolPartDefinition.Role.BINDING);

    private final String id;
    final int originalIndex;
    final int iconX;
    final int iconY;
    final int units;
    final ToolPartDefinition.Role role;

    ToolPattern(String id, int originalIndex, int iconX, int iconY, int units, ToolPartDefinition.Role role) {
        this.id = id;
        this.originalIndex = originalIndex;
        this.iconX = iconX;
        this.iconY = iconY;
        this.units = units;
        this.role = role;
    }

    @Override public String getSerializedName() { return id; }

    boolean cutAtStencilTable() { return this != FULL_GUARD; }

    static ToolPattern of(ItemStack stack) {
        if (stack.isEmpty()) return null;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!id.getNamespace().equals(Forgebound.MOD_ID) || !id.getPath().endsWith("_pattern")) return null;
        for (var pattern : values()) {
            if (stack.is(PartStationContent.pattern(pattern))) return pattern;
        }
        return null;
    }
}
