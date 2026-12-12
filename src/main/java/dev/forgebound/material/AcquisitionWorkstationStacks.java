package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.List;

final class AcquisitionWorkstationStacks {
    private AcquisitionWorkstationStacks() {}

    static AcquisitionResource state(ResourceLocation carrier, ItemStack stack) {
        if (carrier.getNamespace().equals("mariculture")) return AcquisitionMariculture.stackState(stack);
        return BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("apothic_enchanting:apothic_enchanting_table"))
                ? AcquisitionInfusion.charm(stack) : null;
    }

    static List<AcquisitionResource> ingredients(ResourceLocation carrier, Ingredient predicate) {
        if (carrier.getNamespace().equals("mariculture")) return AcquisitionMariculture.jewelryChoices(carrier, predicate);
        if (!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("apothic_enchanting:apothic_enchanting_table"))) return List.of();
        return AcquisitionInfusion.charmChoices(predicate);
    }
}
