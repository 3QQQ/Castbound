package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Tracks reversible equipment buffs independently of potions and other sources. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class EquipmentStatusEffects {
    private static final String GOGGLES = "forgebound:goggles_active";
    private static final Map<ServerPlayer,Map<Holder<MobEffect>,MobEffectInstance>> OWNED = new WeakHashMap<>();
    private static final ThreadLocal<MobEffectInstance> APPLYING = new ThreadLocal<>();

    private EquipmentStatusEffects() {}

    static void refresh(ServerPlayer player,List<TriggeredMaterialTraits.Applied> worn) {
        var selected = new HashMap<Holder<MobEffect>,TriggeredMaterialTraits.Applied>();
        if (player.isAlive() && !player.isSpectator()) {
            if (!player.hasInfiniteMaterials()) {
                for (var stack : player.getHandSlots()) {
                    for (var action : TriggeredMaterialTraits.select(player,stack,TraitAction.Trigger.EQUIPPED)) {
                        if (action.rule().when() != TraitAction.When.MAIN_HAND || stack == player.getMainHandItem())
                            collect(player,action,TraitAction.Kind.HELD_STATUS,selected);
                    }
                }
            }
            for (var action : worn) collect(player,action,TraitAction.Kind.WORN_STATUS,selected);
        }
        releaseInactive(player, selected);
        selected.forEach((effect,action) -> refresh(player,effect,action));
    }

    private static void collect(ServerPlayer player,TriggeredMaterialTraits.Applied action,TraitAction.Kind kind,
                                Map<Holder<MobEffect>,TriggeredMaterialTraits.Applied> selected) {
        var rule = action.rule();
        if (rule.kind() != kind) return;
        boolean enabled = switch (rule.when()) {
            case HELMET_TOGGLE -> player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getBoolean(GOGGLES);
            case SNEAKING -> player.isShiftKeyDown();
            case EYES_IN_WATER -> player.isEyeInFluid(FluidTags.WATER);
            default -> true;
        };
        if (enabled) rule.effect().flatMap(BuiltInRegistries.MOB_EFFECT::getHolder)
                .ifPresent(effect -> selected.merge(effect,action,EquipmentStatusEffects::stronger));
    }

    static boolean toggleGoggles(ServerPlayer player) {
        if (!GearStorage.canInteract(player)) return false;
        var helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        EquipmentTraitStats.refresh(player.serverLevel(),helmet);
        var equipped = TriggeredMaterialTraits.select(player,helmet,TraitAction.Trigger.EQUIPPED);
        if (equipped.stream().noneMatch(action -> action.rule().kind() == TraitAction.Kind.WORN_STATUS
                && action.rule().when() == TraitAction.When.HELMET_TOGGLE)) return false;
        var profile = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        boolean enabled = !profile.getBoolean(GOGGLES);
        profile.putBoolean(GOGGLES,enabled);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG,profile);
        refresh(player,EquippedMaterialTraits.armorActions(player).toList());
        player.displayClientMessage(Component.translatable(enabled ? "tooltip.forgebound.goggles_on" : "tooltip.forgebound.goggles_off"),true);
        return true;
    }

    private static void releaseInactive(ServerPlayer player, Map<Holder<MobEffect>,TriggeredMaterialTraits.Applied> selected) {
        var tracked = OWNED.get(player);
        if (tracked == null) return;
        var expired = new HashMap<Holder<MobEffect>,MobEffectInstance>();
        tracked.entrySet().removeIf(entry -> {
            boolean stillOwned = player.getEffect(entry.getKey()) == entry.getValue();
            if (stillOwned && selected.containsKey(entry.getKey())) return false;
            if (stillOwned) expired.put(entry.getKey(),entry.getValue());
            return true;
        });
        if (tracked.isEmpty()) OWNED.remove(player);
        expired.forEach((effect,instance) -> {
            if (player.getEffect(effect) == instance) player.removeEffect(effect);
        });
    }

    private static TriggeredMaterialTraits.Applied stronger(TriggeredMaterialTraits.Applied first, TriggeredMaterialTraits.Applied second) {
        if (first.rank() != second.rank()) return first.rank() > second.rank() ? first : second;
        return first.rule().duration() >= second.rule().duration() ? first : second;
    }

    private static void refresh(ServerPlayer player, Holder<MobEffect> effect, TriggeredMaterialTraits.Applied action) {
        var current = player.getEffect(effect);
        var owned = OWNED.getOrDefault(player,Map.of()).get(effect);
        if (current != null && current != owned) return;
        var rule = action.rule();
        int amplifier = action.rank() - 1;
        if (current != null && current.getAmplifier() != amplifier) {
            OWNED.get(player).remove(effect);
            if (!player.removeEffect(effect)) return;
        } else if (current != null && player.level().getGameTime() % rule.interval() != 0) return;
        var applied = new MobEffectInstance(effect,rule.duration(),amplifier,true,false,false);
        APPLYING.set(applied);
        try {
            if (player.addEffect(applied,player) && player.getEffect(effect) != null) {
                OWNED.computeIfAbsent(player, ignored -> new HashMap<>()).put(effect,player.getEffect(effect));
            }
        } finally {
            APPLYING.remove();
        }
    }

    @SubscribeEvent
    public static void externalApplication(MobEffectEvent.Added event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getEffectInstance() == APPLYING.get()) return;
        var tracked = OWNED.get(player);
        if (tracked != null) tracked.remove(event.getEffectInstance().getEffect());
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) releaseInactive(player,Map.of());
    }
}
