package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Observes items accepted by the world during one native gathering action. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class NativeHarvestDrops {
    private static final ThreadLocal<Active> ACTIVE = new ThreadLocal<>();

    private record Active(ServerLevel level, Predicate<ItemEntity> matches, List<ItemEntity> drops) {}

    record Result<T>(T value, List<ItemEntity> drops) {
        void reward(ServerPlayer player, ItemStack tool, MaterialRewardTraits.Source source, Consumer<ItemStack> emit) {
            if (drops.isEmpty()) return;
            var originals = drops.stream().map(ItemEntity::getItem).toList();
            var adjusted = new ArrayList<>(originals.stream().map(ItemStack::copy).toList());
            MaterialRewardTraits.gathered(player, tool, adjusted, source);
            var previous = ACTIVE.get();
            ACTIVE.remove();
            try {
                for (int index = 0; index < adjusted.size(); index++) {
                    var stack = adjusted.get(index);
                    int original = index < originals.size() ? originals.get(index).getCount() : 0;
                    int extra = stack.getCount() - original;
                    if (extra > 0) emit.accept(stack.copyWithCount(extra));
                }
            } finally {
                restore(previous);
            }
        }
    }

    private NativeHarvestDrops() {}

    static <T> Result<T> collect(ServerLevel level, Predicate<ItemEntity> matches, Supplier<T> produce) {
        var previous = ACTIVE.get();
        var active = new Active(level, matches, new ArrayList<>());
        ACTIVE.set(active);
        T result;
        try {
            result = produce.get();
        } finally {
            restore(previous);
        }
        // Check world membership after listeners have had a chance to veto the spawn.
        var accepted = active.drops().stream().filter(item -> level.getEntity(item.getId()) == item
                && !item.getItem().isEmpty()).distinct().toList();
        return new Result<>(result, accepted);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void observe(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof ItemEntity item) || event.loadedFromDisk()) return;
        var active = ACTIVE.get();
        if (active != null && event.getLevel() == active.level() && active.matches().test(item)) active.drops().add(item);
    }

    private static void restore(Active previous) {
        if (previous == null) ACTIVE.remove();
        else ACTIVE.set(previous);
    }
}
