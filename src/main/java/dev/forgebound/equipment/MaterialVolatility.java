package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.Collections;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MaterialVolatility {
    private static final Set<ServerPlayer> WARNED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final EnumMap<ToolKind,List<TraitAction.Channel>> CHANNELS = new EnumMap<>(ToolKind.class);

    static {
        for (var kind : ToolKind.values()) CHANNELS.put(kind,Arrays.stream(TraitAction.Channel.values())
                .filter(channel -> channel != TraitAction.Channel.GUARD) // Keep the existing randomized stat distribution.
                .filter(channel->EquipmentActions.supportsChannel(kind,channel)).toList());
    }

    private MaterialVolatility() {}

    static double value(ServerPlayer player, ToolKind kind, TraitAction.Channel channel, TriggeredMaterialTraits.Applied action) {
        var channels = CHANNELS.get(kind);
        if (!channels.contains(channel)) return 0;
        var rule = action.rule();
        long window = Math.floorDiv(player.serverLevel().getGameTime(),rule.interval());
        long seed = player.getUUID().getLeastSignificantBits() ^ player.getUUID().getMostSignificantBits()
                ^ (window*0x9e3779b97f4a7c15L) ^ action.id().orElseThrow().hashCode();
        double magnitude = rule.equippedAmount(action.rank());
        if (rule.kind() == TraitAction.Kind.STAT_SHIFT) {
            return channels.get(RandomSource.create(seed).nextInt(channels.size())) == channel ? magnitude : 0;
        }
        var random = RandomSource.create(seed ^ (channel.ordinal()*0xc2b2ae3d27d4eb4fL));
        return (2*random.nextDouble()-1)*magnitude;
    }

    static double fluctuation(ServerPlayer player, ItemStack stack, TraitAction.Channel channel) {
        return fluctuation(player,stack,channel,TriggeredMaterialTraits.select(player,stack,TraitAction.Trigger.EQUIPPED));
    }

    static double fluctuation(ServerPlayer player, ItemStack stack, TraitAction.Channel channel,
                              List<TriggeredMaterialTraits.Applied> actions) {
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null) return 0;
        return actions.stream()
                .filter(action->action.rule().kind() == TraitAction.Kind.STAT_FLUCTUATION)
                .mapToDouble(action->value(player,kind,channel,action)).sum();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void critical(CriticalHitEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.hasInfiniteMaterials() || !event.isCriticalHit()) return;
        double wornBonus = EquippedMaterialTraits.strongestWorn(player,TraitAction.Kind.CRITICAL_DAMAGE);
        if (wornBonus > 0) event.setDamageMultiplier((float)(event.getDamageMultiplier() + wornBonus));
        var stack = player.getMainHandItem();
        if (!EquipmentActions.meleeTool(stack)) return;
        var channel = TraitAction.Channel.ATTACK;
        double shift = fluctuation(player,stack,channel);
        if (shift == 0) return;
        double base = EquippedMaterialTraits.bonus(player,stack,channel);
        double critical = Math.clamp(base+shift,-.75,2);
        event.setDamageMultiplier((float)(event.getDamageMultiplier()*(1+critical)/(1+base)));
    }

    static void warn(ServerPlayer player) {
        boolean ready = EquipmentActions.meleeTool(player.getMainHandItem()) && player.getAttackStrengthScale(.5F) > .9F
                && player.fallDistance > 0 && !player.onGround() && !player.onClimbable() && !player.isInWater()
                && !player.hasEffect(MobEffects.BLINDNESS) && !player.isPassenger() && !player.isSprinting()
                && EquippedMaterialTraits.has(player,TraitAction.Kind.CRIT_WARNING);
        if (ready && WARNED.add(player)) {
            player.displayClientMessage(Component.translatable("message.forgebound.critical_ready"),true);
        } else if (!ready && WARNED.remove(player)) {
            player.displayClientMessage(Component.empty(),true);
        }
    }
}
