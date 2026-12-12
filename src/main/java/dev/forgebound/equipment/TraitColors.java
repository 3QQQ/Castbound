package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialTraits;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Classic material styles take precedence. Shared named traits use the later original color table. */
final class TraitColors {
    private static final Map<String,Integer> SHARED = Map.ofEntries(
            Map.entry("stonebound",0x999999),Map.entry("jagged",0x696969),Map.entry("sharp",0xeae5de),
            Map.entry("ductile",0x67718c),Map.entry("dense",0xbed3cd),Map.entry("lightweight",0x2882d4),
            Map.entry("blast_protection",0x9277b2),Map.entry("conductive",0xdbcc0b),Map.entry("enderference",0x8f648f),
            Map.entry("holy",0xd3dfe8),Map.entry("soulbound",0x009295),Map.entry("bouncy",0x27c6c6),
            Map.entry("necrotic",0x4d4d4d),Map.entry("magnetic",0x720000),Map.entry("luck",0x345ec3));

    private TraitColors() {}

    static Integer material(ResourceLocation id) {
        if (!id.getNamespace().equals("forgebound")) return null;
        ChatFormatting formatting = switch (id.getPath().replaceFirst("^stock/", "")) {
            case "wood", "oak_white_12pct", "bone" -> ChatFormatting.YELLOW;
            case "stone", "steel" -> ChatFormatting.GRAY;
            case "iron", "iron_element_reference", "paper" -> ChatFormatting.WHITE;
            case "flint" -> ChatFormatting.DARK_GRAY;
            case "cactus" -> ChatFormatting.DARK_GREEN;
            case "obsidian", "alumite" -> ChatFormatting.LIGHT_PURPLE;
            case "netherrack", "ardite" -> ChatFormatting.DARK_RED;
            case "slime", "green_slime_crystal" -> ChatFormatting.GREEN;
            case "blue_slime_crystal" -> ChatFormatting.AQUA;
            case "cobalt", "cobalt_element_reference" -> ChatFormatting.DARK_AQUA;
            case "manyullyn" -> ChatFormatting.DARK_PURPLE;
            case "copper", "copper_c11000", "copper_element_reference", "c11000_annealed", "c11000_quarter_hard", "c11000_half_hard", "pig_iron" -> ChatFormatting.RED;
            case "bronze" -> ChatFormatting.GOLD;
            default -> null;
        };
        return formatting == null ? null : formatting.getColor();
    }

    static Style style(ResourceLocation trait,Integer material) {
        if (material != null) return Style.EMPTY.withColor(material);
        Integer original = trait.getNamespace().equals("forgebound") ? SHARED.get(trait.getPath()) : null;
        return original == null ? Style.EMPTY.withColor(ChatFormatting.GRAY) : Style.EMPTY.withColor(original);
    }

    static Map<ResourceLocation,Integer> contributors(MaterialTraits rules,List<ForgeboundApi.Part> parts,Set<ResourceLocation> visible) {
        if (visible.isEmpty()) return Map.of();
        var colors = new HashMap<ResourceLocation,Integer>();
        for (int slot=0; slot<parts.size(); slot++) {
            var part = parts.get(slot);
            var color = material(part.material());
            if (color == null) continue;
            for (var trait : rules.preview(part,Set.of(slot),Optional.empty()).keySet()) {
                if (visible.contains(trait)) colors.putIfAbsent(trait,color);
            }
        }
        return Map.copyOf(colors);
    }
}
