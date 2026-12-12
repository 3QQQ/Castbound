package dev.forgebound.equipment;

import dev.forgebound.compat.mixin.MaterialEffectDurationAccess;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/** Keep duration adjustment at the vanilla application boundary so effect merges and HUD timing agree. */
public final class MaterialStatusTraits {
    private record Consumption(ServerPlayer player, double bonus) {}
    private static final ThreadLocal<Consumption> CONSUMPTION = new ThreadLocal<>();
    private static final Map<ServerPlayer,List<ItemStack>> REPLICAS = new WeakHashMap<>();

    private MaterialStatusTraits() {}

    public static ItemStack finishConsuming(ItemStack source, LivingEntity consumer, Supplier<ItemStack> original) {
        if (!(consumer instanceof ServerPlayer player) || player.hasInfiniteMaterials()
                || (!source.has(DataComponents.FOOD) && !(source.getItem() instanceof PotionItem))) {
            return original.get();
        }
        var previous = CONSUMPTION.get();
        if (previous != null && previous.player() == player) return original.get();
        double bonus = EquippedMaterialTraits.strongest(player,TraitAction.Kind.CONSUMED_DURATION);
        double replication = replicationChance(player);
        int count = source.getCount();
        var sample = replication > 0 && MaterialRewardTraits.canCopy(source) ? source.copyWithCount(1) : ItemStack.EMPTY;
        CONSUMPTION.set(new Consumption(player,bonus));
        try {
            var result = original.get();
            if (!sample.isEmpty() && (source.getCount() < count || result.getItem() != sample.getItem() || result.getCount() < count)
                    && MaterialLuck.roll(player,replication)) {
                // The caller may still replace the consumed stack with a bottle in the same slot.
                REPLICAS.computeIfAbsent(player,ignored -> new ArrayList<>()).add(sample);
            }
            return result;
        } finally {
            if (previous == null) CONSUMPTION.remove();
            else CONSUMPTION.set(previous);
        }
    }

    static void deliverReplicas(ServerPlayer player) {
        var replicas = REPLICAS.remove(player);
        if (replicas == null) return;
        for (var replica : replicas) {
            player.getInventory().add(replica);
            if (!replica.isEmpty()) player.drop(replica,false);
        }
    }

    private static double replicationChance(ServerPlayer player) {
        double chance = 0;
        for (var stack : player.getAllSlots()) {
            for (var action : TriggeredMaterialTraits.select(player,stack,TraitAction.Trigger.EQUIPPED)) {
                if (action.rule().kind() == TraitAction.Kind.CONSUMPTION_COPY) chance = Math.max(chance,action.rule().chance());
            }
        }
        return chance;
    }

    public static MobEffectInstance adjust(LivingEntity wearer, MobEffectInstance incoming) {
        if (!(wearer instanceof ServerPlayer player) || player.hasInfiniteMaterials() || incoming.getDuration() <= 0
                || incoming.getEffect().value().isInstantenous()) return incoming;
        var consuming = CONSUMPTION.get();
        double factor = consuming != null && consuming.player() == player ? 1+consuming.bonus() : 1;
        if (incoming.getEffect().value().getCategory() == MobEffectCategory.HARMFUL)
            factor *= 1 - EquippedMaterialTraits.strongest(player,TraitAction.Kind.SHORTEN_HARMFUL);
        return factor == 1 ? incoming : copyScaled(incoming,factor);
    }

    private static MobEffectInstance copyScaled(MobEffectInstance original, double factor) {
        var copy = new MobEffectInstance(original);
        var fields = (MaterialEffectDurationAccess)copy;
        if (original.getDuration() > 0) fields.forgebound$setDuration(Math.clamp(Math.round(original.getDuration()*factor),1,Integer.MAX_VALUE));
        var hidden = ((MaterialEffectDurationAccess)original).forgebound$getHiddenEffect();
        if (hidden != null) fields.forgebound$setHiddenEffect(copyScaled(hidden,factor));
        return copy;
    }
}
