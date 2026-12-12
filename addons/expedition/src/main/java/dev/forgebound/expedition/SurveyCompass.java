package dev.forgebound.expedition;

import java.util.List;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

final class SurveyCompass extends Item {
    SurveyCompass(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide) {
            if (player.isShiftKeyDown()) {
                var point = GlobalPos.of(level.dimension(), player.blockPosition());
                stack.set(Expedition.WAYPOINT.get(), point);
                player.displayClientMessage(Component.translatable(Expedition.ID + ".waypoint.saved", coordinates(point)), true);
            } else {
                var point = stack.get(Expedition.WAYPOINT.get());
                Component message;
                if (point == null) {
                    message = Component.translatable(Expedition.ID + ".waypoint.empty");
                } else if (!point.dimension().equals(level.dimension())) {
                    message = coordinates(point);
                } else {
                    var current = player.blockPosition();
                    long distance = Math.round(Math.hypot(point.pos().getX() - current.getX(), point.pos().getZ() - current.getZ()));
                    message = Component.translatable(Expedition.ID + ".waypoint.distance", coordinates(point), distance);
                }
                player.displayClientMessage(message, true);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        var point = stack.get(Expedition.WAYPOINT.get());
        tooltip.add(point == null ? Component.translatable(Expedition.ID + ".waypoint.empty") : coordinates(point));
    }

    private static Component coordinates(GlobalPos point) {
        var pos = point.pos();
        return Component.translatable(Expedition.ID + ".waypoint.coordinates", point.dimension().location().toString(),
                pos.getX(), pos.getY(), pos.getZ());
    }
}
