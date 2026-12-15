package dev.forgebound.integration;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.function.Supplier;

/** Native crafting needs paid receipts. Equipment effects use the active catalog. */
public final class IronUpgradeViews {
    private static final ThreadLocal<Boolean> READING_RECEIPTS = new ThreadLocal<>();

    private IronUpgradeViews() {}

    static boolean visible(ItemStack stack, ResourceLocation trait) {
        return visible(stack,trait,false);
    }

    static int attributeRank(ItemStack stack, ResourceLocation upgrade) {
        if (!visible(stack,upgrade,true)) return 0;
        if (Boolean.TRUE.equals(READING_RECEIPTS.get())) return Math.max(1,EquipmentContent.installedTraitUpgrade(stack,upgrade));
        if (EquipmentContent.hasSynchronizedTraitSummary(stack)) return EquipmentContent.synchronizedActiveUpgradeLevel(stack,upgrade);
        var level = Integration.nativeCraftingLevel();
        return level == null ? 0 : EquipmentContent.activeTraitUpgrade(level,stack,upgrade);
    }

    private static boolean visible(ItemStack stack, ResourceLocation trait, boolean useEquipmentSnapshot) {
        if (Boolean.TRUE.equals(READING_RECEIPTS.get())) return true;
        if (!EquipmentContent.isWorkingGear(stack)) return false;
        // Vanilla reads the previous equipped stack when removing its attribute modifiers.
        if (useEquipmentSnapshot && EquipmentContent.hasSynchronizedTraitSummary(stack))
            return EquipmentContent.hasSynchronizedTrait(stack,trait);
        var level = Integration.nativeCraftingLevel();
        return level == null ? EquipmentContent.hasSynchronizedTrait(stack, trait)
                : ForgeboundApi.traitLevels(level, stack).containsKey(trait);
    }

    public static <T> T withReceipts(Supplier<T> operation) {
        if (Boolean.TRUE.equals(READING_RECEIPTS.get())) return operation.get();
        READING_RECEIPTS.set(true);
        try {
            return operation.get();
        } finally {
            READING_RECEIPTS.remove();
        }
    }
}
