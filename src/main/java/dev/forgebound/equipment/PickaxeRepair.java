package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.Tags;

import java.util.List;
import java.util.Map;

final class PickaxeRepair {
    static final String REPAIR_TAG_PREFIX = "repair_materials/";
    private static final ResourceLocation ANNEALED_COPPER =
            ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "c11000_annealed");
    private static final ResourceLocation HALF_HARD_COPPER =
            ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "c11000_half_hard");
    private static final ResourceLocation WHITE_OAK =
            ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "oak_white_12pct");
    private static final ResourceLocation IRON =
            ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "iron_element_reference");
    private static final Map<String, ResourceLocation> CLASSIC_REPAIR = Map.ofEntries(
            Map.entry("stone", ResourceLocation.withDefaultNamespace("cobblestone")),
            Map.entry("flint", ResourceLocation.withDefaultNamespace("flint")),
            Map.entry("bone", ResourceLocation.withDefaultNamespace("bone")),
            Map.entry("cactus", ResourceLocation.withDefaultNamespace("cactus")),
            Map.entry("netherrack", ResourceLocation.withDefaultNamespace("netherrack")),
            Map.entry("obsidian_chaiten", ResourceLocation.withDefaultNamespace("obsidian")),
            Map.entry("paper", modId("paper_stack")),
            Map.entry("slime_crystal", modId("slime_crystal")),
            Map.entry("bronze", modId("bronze_ingot")),
            Map.entry("cobalt_element_reference", modId("cobalt_ingot")),
            Map.entry("ardite", modId("ardite_ingot")),
            Map.entry("manyullyn", modId("manyullyn_ingot")),
            Map.entry("alumite", modId("alumite_ingot")),
            Map.entry("pig_iron", modId("pig_iron_ingot")));
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> STEEL =
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, ResourceLocation.parse("c:ingots/steel"));
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> BLUE_SLIME =
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, modId("materials/blue_slime_crystals"));

    private PickaxeRepair() {}

    private static ResourceLocation modId(String path) {
        return ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, path);
    }

    static boolean hasCopperHead(ToolPart head) {
        return head.material().equals(ANNEALED_COPPER) || head.material().equals(HALF_HARD_COPPER);
    }

    static int copperValue(ItemStack input) {
        if (input.is(Tags.Items.INGOTS_COPPER)) {
            return 2;
        }
        return input.is(Tags.Items.STORAGE_BLOCKS_COPPER) ? 18 : 0;
    }

    private static int oakValue(ItemStack input) {
        if (input.is(Items.OAK_PLANKS)) return 2;
        return input.is(Items.STICK) ? 1 : 0;
    }

    static boolean isRepairMaterial(ItemStack input) {
        return copperValue(input) > 0 || oakValue(input) > 0 || ironValue(input) > 0 || input.is(Items.LEATHER)
                || input.is(STEEL) || input.is(BLUE_SLIME) || CLASSIC_REPAIR.containsValue(BuiltInRegistries.ITEM.getKey(input.getItem()))
                || input.getTags().anyMatch(tag -> tag.location().getPath().startsWith(REPAIR_TAG_PREFIX));
    }

    static int materialValue(ServerPlayer user, ToolPart head, ItemStack input) {
        return materialValue(user.serverLevel(),head,input);
    }

    static int materialValue(ServerLevel level,ToolPart head,ItemStack input) {
        var resources = level.getServer().getResourceManager();
        var matches = MaterialReload.inputMatches(resources, input);
        boolean custom = matches.stream().anyMatch(dev.forgebound.material.MaterialInput::custom);
        if (custom && !MaterialReload.selectedInputs(matches, input).stream()
                .map(dev.forgebound.material.MaterialInput::material).distinct().toList().equals(List.of(head.material()))) {
            return 0;
        }
        var repairTag = TagKey.create(Registries.ITEM, head.material().withPrefix(REPAIR_TAG_PREFIX));
        int classic = classicMaterialValue(head, input);
        if (classic > 0) return classic;
        if (input.is(repairTag)) return 2;
        if (!custom && !ForgeboundApi.identify(level, input).equals(List.of(head.material()))) return 0;
        var plan = MaterialReload.workshop(resources).get(head.id());
        return plan == null ? 2 : plan.inputUnits();
    }

    private static int classicMaterialValue(ToolPart head, ItemStack input) {
        if (hasCopperHead(head)) return copperValue(input);
        if (head.material().equals(IRON)) return ironValue(input);
        if (head.material().equals(modId("leather"))) return input.is(Items.LEATHER) ? 2 : 0;
        if (head.material().equals(modId("steel"))) return input.is(STEEL) ? 2 : 0;
        if (head.material().equals(modId("blue_slime_crystal"))) return input.is(BLUE_SLIME) ? 2 : 0;
        if (head.material().getNamespace().equals(Forgebound.MOD_ID)
                && BuiltInRegistries.ITEM.getKey(input.getItem()).equals(CLASSIC_REPAIR.get(head.material().getPath()))) return 2;
        if (head.material().equals(WHITE_OAK)) return oakValue(input);
        return 0;
    }

    private static int ironValue(ItemStack input) {
        if (input.is(Tags.Items.INGOTS_IRON)) return 2;
        return input.is(Tags.Items.STORAGE_BLOCKS_IRON) ? 18 : 0;
    }

    // Tinkers' Construct 1 ModToolRepair uses base durability, material units,
    // filled slots and past repairs. A standard unmodified pickaxe has repair cost 1.
    static int restoration(int baseDurability, int materialUnits, int inputCount, int repairCount) {
        return restoration(baseDurability, materialUnits, inputCount, repairCount, 1.0);
    }

    static int restoration(int baseDurability, int materialUnits, int inputCount, int repairCount, double cost) {
        return restoration(baseDurability, materialUnits, inputCount, repairCount, cost, 3);
    }

    static int restoration(int baseDurability, int materialUnits, int inputCount, int repairCount, double cost,
                           int remainingSlots) {
        long increase = (long) (50L * inputCount + baseDurability * 0.4F * materialUnits);
        increase *= slotFactor(remainingSlots);
        increase *= historyFactor(repairCount);
        return (int) (increase / (float) cost);
    }

    static int restock(double baseReserve, int materialUnits, int inputCount, int repairCount, double cost, int remainingSlots) {
        float amount = 5F * inputCount + (float) baseReserve * 0.4F * materialUnits / 2F;
        return (int) (amount * slotFactor(remainingSlots) * historyFactor(repairCount) / (float) cost);
    }

    private static float slotFactor(int remainingSlots) {
        return switch (remainingSlots) {
            case 0 -> 0.7F;
            case 1 -> 0.8F;
            case 2 -> 0.9F;
            default -> 1.0F;
        };
    }

    private static float historyFactor(int repairCount) {
        return Math.max(0.5F, (100 - repairCount) / 100.0F);
    }

    static boolean acceptsAllInputs(int wear, int restoration, int inputCount) {
        return inputCount == 1 || wear >= restoration - restoration / inputCount;
    }
}
