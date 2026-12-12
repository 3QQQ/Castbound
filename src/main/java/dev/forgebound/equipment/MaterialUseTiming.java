package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Uses the synced gear bonus on both sides of the normal use timer. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MaterialUseTiming {
    private static final Map<Player,Double> EXTRA_TICKS = Collections.synchronizedMap(new WeakHashMap<>());

    private MaterialUseTiming() {}

    @SubscribeEvent
    public static void start(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof Player player) EXTRA_TICKS.remove(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void use(LivingEntityUseItemEvent.Tick event) {
        if (!(event.getEntity() instanceof Player player) || player.hasInfiniteMaterials() || event.getDuration() <= 1) return;
        double worn = EquipmentActions.armor(player).mapToDouble(MaterialUtilities::itemUseSpeed).max().orElse(0);
        double held = Math.max(shieldSpeed(player.getMainHandItem()),shieldSpeed(player.getOffhandItem()));
        double speed = Math.max(worn,held);
        if (speed <= 0) {
            EXTRA_TICKS.remove(player);
            return;
        }
        double accumulated = speed + EXTRA_TICKS.getOrDefault(player,0d);
        int extra = (int)(accumulated + 1e-9);
        EXTRA_TICKS.put(player,Math.max(0,accumulated-extra));
        if (extra != 0) event.setDuration(Math.max(1,event.getDuration()-extra));
    }

    private static double shieldSpeed(ItemStack stack) {
        var kind = EquipmentContent.gearKind(stack);
        return kind != null && kind.isShield() ? MaterialUtilities.itemUseSpeed(stack) : 0;
    }
}
