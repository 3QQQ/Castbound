package dev.forgebound.compat.recipes;

import dev.forgebound.equipment.AssemblyMenu;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

public final class BrowserLayout {
    public static final int WIDTH = 164;
    public static final int ARROW_X = 112;
    public static final int ARROW_Y = 19;
    public static final int OUTPUT_X = 141;
    static final int STATION_Y = 61;
    static final int NOTES_Y = 59;

    private BrowserLayout() {}

    public static int inputX(BrowserRecipe recipe,int index) {
        if (modifierGrid(recipe)) return modifierX(AssemblyMenu.modifierMaterialCell(index));
        if (recipe.station().category == BrowserRecipe.Category.MAINTENANCE) return index == 0 ? 28 : 68;
        var kind = recipe.assemblyKind();
        return kind == null ? 2+index%6*18 : AssemblyMenu.recipeAssemblyLayout(kind).get(index).x()-10;
    }
    public static int inputY(BrowserRecipe recipe,int index) {
        if (modifierGrid(recipe)) return modifierY(AssemblyMenu.modifierMaterialCell(index));
        if (recipe.station().category == BrowserRecipe.Category.MAINTENANCE) return 19;
        var kind = recipe.assemblyKind();
        return kind == null ? 2+index/6*18 : AssemblyMenu.recipeAssemblyLayout(kind).get(index).y()-14;
    }

    public static boolean modifierGrid(BrowserRecipe recipe) {
        return recipe.station().category == BrowserRecipe.Category.MODIFIERS;
    }

    public static int modifierEquipmentX() { return modifierX(AssemblyMenu.MODIFIER_EQUIPMENT_CELL); }
    public static int modifierEquipmentY() { return modifierY(AssemblyMenu.MODIFIER_EQUIPMENT_CELL); }
    private static int modifierX(int cell) { return 21 + cell % 3 * 18; }
    private static int modifierY(int cell) { return 2 + cell / 3 * 18; }
    public static int outputY(BrowserRecipe recipe,int index) { return recipe.assemblyKind() == null ? 7+index*19 : 19; }
    static int height(BrowserRecipe.Category category) {
        return switch (category) {
            case HEATING, PRESSING, CASTING, STENCIL, TOOL_BUILDING, MAINTENANCE, DECORATION -> 108;
            case MODIFIERS -> 156;
            case FOUNDRY_FEED -> 140;
            default -> 80;
        };
    }

    static int stationY(BrowserRecipe recipe) {
        return switch (recipe.station().category) {
            case MODIFIERS -> 2;
            case HEATING, PRESSING -> 30;
            case TOOL_BUILDING -> 46;
            default -> STATION_Y;
        };
    }

    static int notesY(BrowserRecipe recipe) {
        return switch (recipe.station().category) {
            case MODIFIERS -> Math.max(modifierEquipmentY(), inputY(recipe,Math.max(0,recipe.inputs().size()-1))) + 20;
            case TOOL_BUILDING, MAINTENANCE -> 70;
            case FOUNDRY_FEED -> Math.max(NOTES_Y,inputY(recipe,recipe.inputs().size()-1)+19);
            default -> NOTES_Y;
        };
    }

    static List<FormattedCharSequence> noteLines(BrowserRecipe recipe, Font font) {
        if (recipe.station().category == BrowserRecipe.Category.MODIFIERS || recipe.station().category == BrowserRecipe.Category.HEATING
                || recipe.station().category == BrowserRecipe.Category.PRESSING || recipe.station().category == BrowserRecipe.Category.TOOL_BUILDING
                || recipe.station().category == BrowserRecipe.Category.MAINTENANCE || recipe.station().category == BrowserRecipe.Category.CASTING
                || recipe.station().category == BrowserRecipe.Category.DECORATION
                || recipe.station().category==BrowserRecipe.Category.FOUNDRY_FEED || recipe.station()==BrowserRecipe.Station.SMELTERY) {
            return notes(recipe).stream().flatMap(note -> font.split(note, WIDTH - 4).stream()).toList();
        }
        return notes(recipe).stream().map(Component::getVisualOrderText).toList();
    }

    static List<Component> notes(BrowserRecipe recipe) {
        var notes = new ArrayList<Component>(2);
        if (recipe.temperature() > 0) notes.add(Component.translatable("recipe.forgebound.temperature", recipe.temperature()));
        if (recipe.station()==BrowserRecipe.Station.MELTER && !MetallurgyContent.canHeatInFoundry(recipe.temperature())) {
            notes.add(Component.translatable("recipe.forgebound.foundry_heat_limit",MetallurgyContent.foundryHeatLimit()));
        }
        if (recipe.coolingTicks() > 0) notes.add(Component.translatable("recipe.forgebound.cooling", recipe.coolingTicks()));
        if (recipe.maximumYield()) notes.add(Component.translatable("recipe.forgebound.max_recycling"));
        notes.addAll(recipe.details());
        return notes;
    }

    static List<ItemStack> displayParts(List<BrowserRecipe> recipes) {
        var parts = new LinkedHashMap<Object, ItemStack>();
        for (var recipe : recipes) {
            for (var output : recipe.outputs()) {
                for (var stack : output.items()) {
                    var key = BrowserPartIdentity.of(stack);
                    if (key != null && (EquipmentContent.partId(stack) != null || key.fluid() != null)) {
                        parts.putIfAbsent(key, stack.copyWithCount(1));
                    }
                    var shield = BrowserPartIdentity.shield(stack);
                    if (shield != null) parts.putIfAbsent(shield,stack.copyWithCount(1));
                }
            }
        }
        return List.copyOf(parts.values());
    }
}
