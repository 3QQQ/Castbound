package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MiningModes {
    private MiningModes() {}

    static boolean precision(ItemStack stack, MaterialUtilities.Mining mining) {
        return mining.switchMode() && stack.getOrDefault(EquipmentContent.PRECISION_MINING.get(), false);
    }

    static Component label(boolean precision) {
        return Component.translatable(precision ? "tooltip.forgebound.mining_mode.precision" : "tooltip.forgebound.mining_mode.area");
    }

    @SubscribeEvent
    public static void switchMode(LivingSwapItemsEvent.Hands event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isShiftKeyDown() || player.isUsingItem()) return;
        var stack = player.getMainHandItem();
        var mining = MaterialUtilities.mining(stack);
        if (!mining.switchMode() || !EquipmentContent.isWorkingGear(stack)) return;
        event.setCanceled(true);
        boolean precision = !precision(stack, mining);
        if (precision) stack.set(EquipmentContent.PRECISION_MINING.get(), true);
        else stack.remove(EquipmentContent.PRECISION_MINING.get());
        player.getInventory().setChanged();
        player.displayClientMessage(label(precision), true);
    }
}
