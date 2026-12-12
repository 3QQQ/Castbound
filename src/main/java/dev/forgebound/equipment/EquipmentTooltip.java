package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** The same sections serve inventory tooltips and the workshop preview. */
final class EquipmentTooltip {
    private EquipmentTooltip() {}

    enum View { OVERVIEW, STATS, PARTS }

    static View view(boolean shift,boolean control) {
        if (shift) return View.STATS;
        return control ? View.PARTS : View.OVERVIEW;
    }

    static List<Component> parts(ItemStack stack) {
        var fitted = EquippedToolParts.get(stack);
        if (fitted == null) return List.of();
        var used = EquipmentContent.traitParts(stack);
        return fitted.ids().stream().<Component>map(id->{
            var name = ToolPart.name(stack,id).copy().withStyle(ChatFormatting.UNDERLINE);
            var color = used.stream().filter(part->part.id().equals(id)).map(ForgeboundApi.Part::material)
                    .findFirst().map(TraitColors::material).orElse(null);
            return color == null ? name : name.withColor(color);
        }).toList();
    }

    static List<Component> parts(ItemStack stack,WorkshopInspection.Card inspection) {
        if (inspection.fittedParts().isEmpty()) return parts(stack);
        var lines = new ArrayList<Component>();
        for (var part : inspection.fittedParts()) {
            if (!lines.isEmpty()) lines.add(Component.empty());
            lines.add(part.heading());
            lines.addAll(part.stats());
            lines.addAll(part.traits());
        }
        return lines;
    }

    static List<Component> details(ItemStack stack, WorkshopInspection.Card inspection) {
        var lines = new ArrayList<Component>();
        EquipmentStats.appendStats(stack,lines,false);
        appendTraits(lines,stack,inspection,true);
        EquipmentStats.appendModifiers(stack,lines,true);
        lines.addAll(ForgeboundApi.equipmentInformation(stack));
        return lines;
    }

    static List<Component> panel(ItemStack stack, WorkshopInspection.Card inspection, boolean expanded) {
        var lines = EquipmentStats.preview(stack);
        appendTraits(lines,stack,inspection,expanded);
        EquipmentStats.appendModifiers(stack,lines,expanded);
        if (expanded) lines.addAll(ForgeboundApi.equipmentInformation(stack));
        return lines;
    }

    static void appendAttachments(ItemStack stack,HolderLookup.Provider registries,List<Component> lines) {
        var upgrades = AttachedUpgradeItems.upgrades(stack);
        if (upgrades.isEmpty()) return;
        for (var upgrade : upgrades.stream().sorted().toList()) {
            if (TraitUpgrades.level(stack,upgrade) <= 0) continue;
            var item = AttachedUpgradeItems.get(registries,stack,upgrade);
            if (item.isEmpty()) continue;
            boolean paused = EquipmentContent.hasSynchronizedTraitSummary(stack) && !AttachedUpgradeItems.synchronizedActive(stack,upgrade);
            var key = paused ? "tooltip.forgebound.installed_attachment.paused" : "tooltip.forgebound.installed_attachment";
            lines.add(Component.translatable(key,ClassicModifierRecipe.modifierName(upgrade.toString()),item.getHoverName()).withStyle(ChatFormatting.GRAY));
        }
    }

    private static void appendTraits(List<Component> lines,ItemStack stack,WorkshopInspection.Card inspection,boolean expanded) {
        lines.addAll(inspection.facts());
        var traits = expanded ? inspection.effects() : inspection.names();
        if (traits.isEmpty()) traits = EquipmentTraitSummary.names(stack);
        if (!traits.isEmpty()) {
            if (!lines.isEmpty()) lines.add(Component.empty());
            lines.addAll(traits);
        }
    }
}
