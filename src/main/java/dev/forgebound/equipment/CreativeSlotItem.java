package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class CreativeSlotItem extends Item {
    enum Kind implements StringRepresentable {
        COMMON("creative_slot"), DEFENSE("creative_defense_slot"), ABILITY("creative_ability_slot");

        static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);
        private final ResourceLocation upgrade;

        Kind(String upgrade) { this.upgrade = EquipmentContent.id(upgrade); }

        @Override
        public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    CreativeSlotItem() { super(new Properties().stacksTo(1)); }

    static boolean grants(ResourceLocation upgrade) {
        if (upgrade == null || !upgrade.getNamespace().equals("forgebound")) return false;
        return Arrays.stream(Kind.values()).anyMatch(kind -> kind.upgrade.equals(upgrade));
    }

    static Kind kind(ItemStack stack) { return stack.getOrDefault(EquipmentContent.CREATIVE_SLOT_KIND.get(),Kind.COMMON); }

    public static String variantKey(ItemStack stack) { return kind(stack).getSerializedName(); }

    public static List<ItemStack> variants() {
        return Arrays.stream(Kind.values()).map(kind -> {
            var stack = EquipmentContent.CREATIVE_SLOT.get().getDefaultInstance();
            stack.set(EquipmentContent.CREATIVE_SLOT_KIND.get(),kind);
            return stack;
        }).toList();
    }

    public static Component instructions() { return Component.translatable("tooltip.forgebound.creative_slot"); }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.forgebound.creative_slot." + kind(stack).getSerializedName());
    }

    @Override
    public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flag) {
        lines.add(instructions());
    }

    @Override
    public boolean overrideStackedOnOther(ItemStack token,Slot slot,ClickAction click,Player player) {
        var gear = slot.getItem();
        if (click != ClickAction.SECONDARY || !ToolMaintenance.canService(gear)) return false;
        if (!slot.mayPickup(player) || !slot.mayPlace(gear)) return true;
        if (player instanceof ServerPlayer server) {
            var result = change(server,kind(token),gear,true);
            if (!result.isEmpty() && slot.mayPlace(result)) slot.setByPlayer(result);
        } else CreativeSlotNetwork.send(player,slot.index,kind(token),gear,true);
        return true;
    }

    @Override
    public boolean overrideOtherStackedOnMe(ItemStack token,ItemStack gear,Slot slot,ClickAction click,Player player,SlotAccess cursor) {
        if (click != ClickAction.SECONDARY || !ToolMaintenance.canService(gear)) return false;
        if (!slot.mayPickup(player)) return true;
        if (player instanceof ServerPlayer server) {
            var result = change(server,kind(token),gear,false);
            if (!result.isEmpty()) cursor.set(result);
        } else CreativeSlotNetwork.send(player,slot.index,kind(token),gear,false);
        return true;
    }

    static ItemStack change(ServerPlayer player,Kind kind,ItemStack gear,boolean grant) {
        if (!player.isCreative()) {
            player.displayClientMessage(Component.translatable("tooltip.forgebound.creative_slot_only"),true);
            return ItemStack.EMPTY;
        }
        var level = player.serverLevel();
        var tool = ToolMaintenance.serviceDefinition(level,gear);
        if (tool == null) {
            player.displayClientMessage(WorkshopOperation.Status.INVALID_TOOL.warning(),true);
            return ItemStack.EMPTY;
        }
        var id = kind.upgrade;
        var result = grant ? TraitUpgrades.apply(level,gear,tool,id,null) : ModifierRemoval.removeCreative(level,gear,tool,id);
        if (!result.ready()) player.displayClientMessage(result.status().warning(),true);
        return result.output();
    }
}
