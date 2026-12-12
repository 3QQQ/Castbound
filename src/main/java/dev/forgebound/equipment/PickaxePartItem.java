package dev.forgebound.equipment;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

final class PickaxePartItem extends Item {
    private final ToolPartDefinition definition;

    PickaxePartItem(ToolPartDefinition.Role role, ResourceLocation material, ResourceLocation model) {
        super(new Item.Properties());
        this.definition = new ToolPartDefinition(role, material, model);
    }

    ToolPartDefinition.Role role() {
        return definition.role();
    }

    ToolPartDefinition definition() {
        return definition;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.forgebound.material", ToolPart.materialName(definition.material())));
        EquipmentContent.appendCastTooltip(stack, lines);
    }
}
