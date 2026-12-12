package dev.forgebound.equipment;

import dev.forgebound.material.TraitAction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;

import java.util.List;

/** Resolves material and installed effects after the actual blocked damage is known. */
final class GuardMaterialTraits {
    static final int ARROW_CAPACITY = 64;

    private GuardMaterialTraits() {}

    static void onWornBlock(ServerPlayer player, LivingShieldBlockEvent event) {
        if (player.hasInfiniteMaterials() || event.isCanceled() || !event.getBlocked() || event.getBlockedDamage() <= 0) return;
        var source = event.getDamageSource();
        if (!(source.getDirectEntity() instanceof LivingEntity attacker) || attacker != source.getEntity()
                || attacker == player || source.is(DamageTypes.THORNS)) return;
        EquipmentActions.armor(player).flatMap(piece -> TriggeredMaterialTraits.select(player,piece,TraitAction.Trigger.DEFENSE).stream())
                .filter(action -> action.rule().kind() == TraitAction.Kind.HURT_STATUS && action.rule().when() == TraitAction.When.BLOCK)
                .forEach(action -> WearerMaterialTraits.status(player,action));
    }

    static void onBlock(ServerPlayer player, ItemStack stack, LivingShieldBlockEvent event) {
        var actions = TriggeredMaterialTraits.select(player, stack, TraitAction.Trigger.DEFENSE).stream()
                .filter(action -> action.rule().when() == TraitAction.When.BLOCK).toList();
        if (actions.isEmpty()) return;
        var source = event.getDamageSource();
        if (source.is(DamageTypes.THORNS)) return;

        for (var action : actions) {
            switch (action.rule().kind()) {
                case HURT_STATUS -> WearerMaterialTraits.status(player, action);
                case BLOCK_ARROW_REPAIR -> catchArrow(player, stack, event, action);
                default -> { }
            }
        }

        if (source.getDirectEntity() instanceof LivingEntity attacker && attacker == source.getEntity()
                && EquipmentActions.canAffect(player, attacker)) {
            counter(player, attacker, stack, event.getBlockedDamage(), actions);
        }
    }

    private static void counter(ServerPlayer player, LivingEntity attacker, ItemStack stack, float blocked,
                                List<TriggeredMaterialTraits.Applied> actions) {
        double reflected = 0;
        double drain = 0;
        double push = 0;
        double displacement = 0;
        for (var action : actions) {
            var rule = action.rule();
            if (rule.kind() == TraitAction.Kind.ATTACKER_FREEZE) {
                MaterialFreezing.counter(player, attacker, stack, action);
                continue;
            }
            if (!action.rolls(player)) continue;
            switch (rule.kind()) {
                case REFLECT_DAMAGE -> reflected += action.amount();
                case BLOCK_DRAIN -> drain = Math.max(drain, action.amount());
                case BLOCK_IGNITE -> {
                    int duration = action.durationTicks();
                    if (duration > 0 && !attacker.fireImmune() && TriggeredMaterialTraits.targetMatches(rule, attacker)) {
                        attacker.igniteForTicks(duration);
                    }
                }
                case REFLECT_KNOCKBACK -> push = Math.max(push, action.amount());
                case ATTACKER_DISPLACE -> displacement = Math.max(displacement, action.amount());
                default -> { }
            }
        }
        counterDamage(player, attacker, blocked * Math.min(1, reflected), Math.min(8, drain));
        if (!attacker.isAlive()) return;
        if (push > 0) attacker.knockback(Math.min(1, push), player.getX() - attacker.getX(), player.getZ() - attacker.getZ());
        if (displacement > 0) MaterialBlink.displace(player, attacker, Math.min(12, displacement));
    }

    private static void counterDamage(ServerPlayer player, LivingEntity attacker, double reflected, double drain) {
        double damage = reflected + drain;
        if (damage <= 0) return;
        float before = attacker.getHealth();
        if (attacker.hurt(player.damageSources().thorns(player), (float) damage) && drain > 0) {
            float dealt = Math.max(0, before - attacker.getHealth());
            if (dealt > 0) player.heal((float) Math.min(drain, dealt * drain / damage));
        }
    }

    private static void catchArrow(ServerPlayer player, ItemStack stack, LivingShieldBlockEvent event,
                                   TriggeredMaterialTraits.Applied action) {
        if (player.hasInfiniteMaterials() || !EquipmentContent.gearKind(stack).isShield()
                || event.getBlockedDamage() < event.getOriginalBlockedDamage()) return;
        var arrow = event.getDamageSource().getDirectEntity();
        if (!(arrow instanceof AbstractArrow) || arrow.isRemoved() || !arrow.getType().is(EntityTypeTags.ARROWS)
                || arrow instanceof ModularProjectile modular && modular.carriesEquipment()) return;
        var component = EquipmentContent.CAUGHT_ARROWS.get();
        int count = stack.getOrDefault(component, 0);
        if (count >= ARROW_CAPACITY || !action.rolls(player)) return;
        stack.set(component, count + 1);
        arrow.discard();
    }

    static void repairFromArrow(ServerPlayer player, ItemStack stack) {
        var component = EquipmentContent.CAUGHT_ARROWS.get();
        int count = stack.getOrDefault(component, 0);
        int wear = stack.getDamageValue();
        if (count == 0 || wear == 0 || player.hasInfiniteMaterials() || !EquipmentContent.isWorkingGear(stack)) return;
        int repair = TriggeredMaterialTraits.select(player, stack, TraitAction.Trigger.DEFENSE).stream()
                .filter(action -> action.rule().kind() == TraitAction.Kind.BLOCK_ARROW_REPAIR)
                .mapToInt(action -> (int) action.amount()).max().orElse(0);
        if (repair == 0) return;
        stack.setDamageValue(Math.max(0, wear - Math.min(16, repair)));
        if (count == 1) stack.remove(component);
        else stack.set(component, count - 1);
    }
}
