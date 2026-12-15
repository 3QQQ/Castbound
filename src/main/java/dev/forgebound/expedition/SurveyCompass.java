package dev.forgebound.expedition;

import java.util.List;
import net.minecraft.core.BlockPos;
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
                    message = directions(point, player.blockPosition());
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

    private static final List<String> BEARINGS = List.of("north", "north_east", "east", "south_east",
            "south", "south_west", "west", "north_west");

    static Component directions(GlobalPos point, BlockPos current) {
        var target = point.pos();
        long dx = (long) target.getX() - current.getX();
        long dz = (long) target.getZ() - current.getZ();
        long dy = (long) target.getY() - current.getY();
        String prefix = Expedition.ID + ".waypoint.";
        if (dx == 0 && dz == 0 && dy == 0) return Component.translatable(prefix + "arrived", coordinates(point));
        int octant = Math.floorMod(Math.round(Math.atan2(dx, -dz) * 4 / Math.PI), BEARINGS.size());
        String direction = dx == 0 && dz == 0 ? "vertical" : BEARINGS.get(octant);
        var altitude = dy == 0 ? Component.translatable(prefix + "level")
                : Component.translatable(prefix + (dy > 0 ? "up" : "down"), Math.abs(dy));
        return Component.translatable(prefix + "route", coordinates(point), Component.translatable(prefix + direction),
                Math.round(Math.hypot(dx, dz)), altitude);
    }

    private static Component coordinates(GlobalPos point) {
        var pos = point.pos();
        return Component.translatable(Expedition.ID + ".waypoint.coordinates", point.dimension().location().toString(),
                pos.getX(), pos.getY(), pos.getZ());
    }
}
