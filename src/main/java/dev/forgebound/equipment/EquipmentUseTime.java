package dev.forgebound.equipment;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Reads the accepted initial duration of a native equipment use. */
public final class EquipmentUseTime {
    public record Started(ItemStack stack, int duration) {}

    public interface Access {
        @Nullable Started forgebound$currentUse();
    }

    private EquipmentUseTime() {}

    @Nullable
    static Started current(LivingEntity user) { return ((Access) user).forgebound$currentUse(); }

    static boolean start(Player player, InteractionHand hand, ItemStack gear) {
        if (player.isUsingItem()) return false;
        player.startUsingItem(hand);
        var started = current(player);
        if (started != null && started.stack() == gear && player.getItemInHand(hand) == gear) return true;
        if (player.getUseItem() == gear) player.stopUsingItem();
        return false;
    }

    static int elapsed(LivingEntity user, ItemStack gear, int remaining) {
        var started = current(user);
        if (started == null || started.stack() != gear || user.getUseItem() != gear || !user.isUsingItem()) return -1;
        return (int) Math.clamp((long) started.duration() - remaining, 0, Integer.MAX_VALUE);
    }
}
