package dev.forgebound.equipment;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

final class DataToolPartItem extends Item {
    private final ToolPartDefinition.Role role;

    DataToolPartItem(ToolPartDefinition.Role role) {
        super(new Properties());
        this.role = role;
    }

    ToolPartDefinition.Role role() {
        return role;
    }

    @Override
    public Component getName(ItemStack stack) {
        var id = stack.get(EquipmentContent.PART_DEFINITION.get());
        return id == null ? super.getName(stack) : ToolPart.dataName(id);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        EquipmentContent.appendCastTooltip(stack, lines);
    }
}
