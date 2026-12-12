package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

import java.util.List;

public final class HarvestTiers {
    record DualHead(int primary, int secondary) {
        static final Codec<DualHead> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(-1, MAX_LEVEL).fieldOf("primary").forGetter(DualHead::primary),
                Codec.intRange(-1, MAX_LEVEL).fieldOf("secondary").forGetter(DualHead::secondary)
        ).apply(fields, DualHead::new));
    }

    private static final List<TagKey<Block>> LEVELS = List.of(BlockTags.INCORRECT_FOR_WOODEN_TOOL,
            BlockTags.INCORRECT_FOR_STONE_TOOL, BlockTags.INCORRECT_FOR_IRON_TOOL,
            BlockTags.INCORRECT_FOR_DIAMOND_TOOL, BlockTags.INCORRECT_FOR_NETHERITE_TOOL,
            TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "incorrect_for_manyullyn_tool")));
    public static final int MAX_LEVEL = LEVELS.size() - 1;

    private HarvestTiers() {}

    public static TagKey<Block> tag(int level) {
        return LEVELS.get(Math.clamp(level, 0, MAX_LEVEL));
    }

    public static int level(TagKey<Block> tag) {
        return BlockTags.INCORRECT_FOR_GOLD_TOOL.equals(tag) ? 0 : LEVELS.indexOf(tag);
    }

    static TagKey<Block> raise(TagKey<Block> tag, int minimum) {
        int current = level(tag);
        return current >= 0 && current < minimum ? tag(minimum) : tag;
    }

    static boolean workshopDefault(ToolKind kind, TagKey<Block> fallback) {
        return LEVELS.contains(fallback) && switch (kind) {
            case PICKAXE, SHOVEL, HATCHET, MATTOCK, HAMMER, EXCAVATOR, LUMBER_AXE, SCYTHE, HOE, BATTLEAXE -> true;
            default -> false;
        };
    }
}
