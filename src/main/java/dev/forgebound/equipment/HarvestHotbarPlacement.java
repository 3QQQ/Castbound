package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.UseItemOnBlockEvent;

/** The classic harvest tools can place blocks from the next hotbar slot. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class HarvestHotbarPlacement {
    private HarvestHotbarPlacement() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void place(UseItemOnBlockEvent event) {
        if (event.getUsePhase() != UseItemOnBlockEvent.UsePhase.ITEM_AFTER_BLOCK || event.getHand() != InteractionHand.MAIN_HAND) return;
        var player = event.getPlayer();
        if (player == null || player.isSpectator() || !player.getOffhandItem().isEmpty()) return;
        var tool = event.getItemStack();
        if (player.getMainHandItem() != tool || !EquipmentContent.isWorkingGear(tool) || !canPlace(EquipmentContent.gearKind(tool))) return;

        var inventory = player.getInventory();
        int selected = inventory.selected;
        int next = selected + 1;
        if (next >= Inventory.getSelectionSize()) return;
        var stock = inventory.getItem(next);
        if (!(stock.getItem() instanceof BlockItem) || player.getCooldowns().isOnCooldown(stock.getItem())) return;
        var context = event.getUseOnContext();
        if (context.getLevel().captureBlockSnapshots) return;
        if (context.getLevel() instanceof net.minecraft.server.level.ServerLevel server) EquipmentTraitStats.refresh(server,tool);
        if (!ToolInteractionEffects.permitsUse(tool,player,event.getHand()) || ToolInteractionEffects.handlesBlock(context)) return;

        var hit = new BlockHitResult(context.getClickLocation(), context.getClickedFace(), context.getClickedPos(), context.isInside());
        InteractionResult result;
        int count = stock.getCount();
        try {
            inventory.selected = next;
            result = stock.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        } finally {
            inventory.selected = selected;
            if (player.hasInfiniteMaterials()) stock.setCount(count);
        }
        switch (result) {
            case SUCCESS, SUCCESS_NO_ITEM_USED -> event.cancelWithResult(ItemInteractionResult.SUCCESS);
            case CONSUME -> event.cancelWithResult(ItemInteractionResult.CONSUME);
            case CONSUME_PARTIAL -> event.cancelWithResult(ItemInteractionResult.CONSUME_PARTIAL);
            case FAIL -> event.cancelWithResult(ItemInteractionResult.FAIL);
            case PASS -> { }
        }
    }

    private static boolean canPlace(ToolKind kind) {
        return switch (kind) {
            case PICKAXE, SHOVEL, HATCHET, HAMMER, EXCAVATOR, LUMBER_AXE -> true;
            default -> false;
        };
    }
}
