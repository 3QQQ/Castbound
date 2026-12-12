package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;

import java.util.Map;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class DefenseCombat {
    private static final float TOOL_GUARD_LIMIT = 6F;
    private record Parry(ItemStack gear,net.minecraft.server.level.ServerLevel level,long expires) {}
    private static final Map<ServerPlayer,Parry> PARRIES = new WeakHashMap<>();
    private static final Map<LivingShieldBlockEvent,ItemStack> PARRY_BLOCKS = new WeakHashMap<>();

    private DefenseCombat() {}

    static float blockLimit(ToolKind kind) {
        return switch (kind) {
            case TRAVELERS_SHIELD -> 10F;
            case PLATE_SHIELD -> 100F;
            default -> 0F;
        };
    }

    static float signBlockFraction() { return 0.5F; }

    static boolean hasGuard(ItemStack stack) {
        var kind = EquipmentContent.gearKind(stack);
        return kind != null && (kind.isShield() || kind.hasSwordGuard() || MaterialUtilities.guard(stack).blocking());
    }

    static float blockLimit(ItemStack stack) {
        return blockLimit(stack, 0);
    }

    private static float blockLimit(ItemStack stack, double contextualBonus) {
        var guard = MaterialUtilities.guard(stack);
        float base = guard.blocking() ? TOOL_GUARD_LIMIT : blockLimit(EquipmentContent.gearKind(stack));
        return blockLimit(stack, guard, contextualBonus, base);
    }

    private static float blockLimit(ItemStack stack, MaterialUtilities.Guard guard, double contextualBonus, float base) {
        if (base <= 0) return 0;
        double limit = base * blockScale(stack, guard, contextualBonus) + guard.capacity();
        if (!EquipmentOverrides.has(stack,EquipmentOverrides.Stat.BLOCK_LIMIT)) return (float)limit;
        return (float)Math.clamp(EquipmentOverrides.apply(stack,EquipmentOverrides.Stat.BLOCK_LIMIT,limit),0,Float.MAX_VALUE);
    }

    static float signBlockFraction(ItemStack stack) {
        return signBlockFraction(stack, 0);
    }

    private static float signBlockFraction(ItemStack stack, double contextualBonus) {
        return (float) Math.min(1, signBlockFraction() * blockScale(stack, MaterialUtilities.guard(stack), contextualBonus));
    }

    private static double blockScale(ItemStack stack, MaterialUtilities.Guard guard, double contextualBonus) {
        return (1 + EquipmentTraitStats.get(stack).performance() + guard.scaleBonus()) * (1 + contextualBonus);
    }

    static void openParry(ServerPlayer player,ItemStack gear,int ticks) {
        if (gear != player.getMainHandItem() || !EquipmentContent.isWorkingGear(gear)) return;
        var level = player.serverLevel();
        PARRIES.put(player,new Parry(gear,level,level.getGameTime()+ticks));
    }

    private static void parry(ServerPlayer player,LivingShieldBlockEvent event) {
        var guard = PARRIES.get(player);
        if (guard == null) return;
        if (guard.level() != player.serverLevel() || guard.level().getGameTime() >= guard.expires()
                || guard.gear() != player.getMainHandItem() || !EquipmentContent.isWorkingGear(guard.gear())) {
            PARRIES.remove(player);
            return;
        }
        var source = event.getDamageSource();
        var position = source.getSourcePosition();
        if (position == null || source.is(DamageTypeTags.BYPASSES_SHIELD)
                || source.getDirectEntity() instanceof AbstractArrow arrow && arrow.getPierceLevel() > 0) return;
        var toward = position.subtract(player.position()).multiply(1,0,1).normalize();
        var face = player.getLookAngle().multiply(1,0,1).normalize();
        if (toward.dot(face) <= 0) return;
        var gear = guard.gear();
        EquipmentTraitStats.refresh(player.serverLevel(), gear);
        var contextualBonus = EquippedMaterialTraits.bonus(player, gear, TraitAction.Channel.GUARD);
        var limit = blockLimit(gear, MaterialUtilities.guard(gear), contextualBonus, TOOL_GUARD_LIMIT);
        float blocked = Math.min(limit, event.getOriginalBlockedDamage());
        if (blocked <= 0) return;
        PARRY_BLOCKS.put(event,gear);
        event.setBlocked(true);
        event.setBlockedDamage(blocked);
        event.setShieldDamage(0);
    }

    @SubscribeEvent
    public static void block(LivingShieldBlockEvent event) {
        var user = event.getEntity();
        if (!event.getBlocked() && user instanceof ServerPlayer player) {
            parry(player,event);
            return;
        }
        var stack = user.getUseItem();
        if (event.getBlocked() && user instanceof ServerPlayer player) EquipmentTraitStats.refresh(player.serverLevel(),stack);
        if (!event.getBlocked() || !blockingGear(stack)) return;
        var kind = EquipmentContent.gearKind(stack);
        double contextualBonus = user instanceof ServerPlayer player
                ? EquippedMaterialTraits.bonus(player, stack, TraitAction.Channel.GUARD) : 0;
        float limit = kind.hasSwordGuard()
                ? event.getOriginalBlockedDamage() * signBlockFraction(stack, contextualBonus) + (float)MaterialUtilities.guard(stack).capacity()
                : blockLimit(stack, contextualBonus);
        if (limit <= 0) return;
        var position = event.getDamageSource().getSourcePosition();
        if (kind == ToolKind.TRAVELERS_SHIELD && position != null && !inGuardArc(user, stack, position)) {
            event.setBlocked(false);
            return;
        }
        float blocked = Math.min(limit, event.getOriginalBlockedDamage());
        event.setBlockedDamage(blocked);
        event.setShieldDamage(0);
    }

    /** Called after NeoForge has applied all shield-event listeners and cancellations. */
    public static void finishBlock(LivingShieldBlockEvent event) {
        var user = event.getEntity();
        var parried = PARRY_BLOCKS.remove(event);
        var stack = parried == null ? user.getUseItem() : parried;
        if (parried == null && !blockingGear(stack)) {
            if (user instanceof ServerPlayer player) GuardMaterialTraits.onWornBlock(player,event);
            return;
        }
        if (parried != null && (stack != user.getMainHandItem() || !EquipmentContent.isWorkingGear(stack))) {
            event.setBlocked(false);
            return;
        }
        if (event.isCanceled()) event.setBlocked(false);
        if (!event.getBlocked() || event.getBlockedDamage() <= 0) return;
        float blocked = event.getBlockedDamage();
        event.setShieldDamage(0);
        if (user instanceof ServerPlayer player) {
            dev.forgebound.api.v1.CoreApi.shieldBlocked(player, stack, blocked, event.getDamageSource());
            GuardMaterialTraits.onBlock(player,stack,event);
            GuardMaterialTraits.onWornBlock(player,event);
            if (parried == null) queueReflection(player,stack,event);
        }
        if (parried != null || EquipmentContent.gearKind(stack).isShield() || MaterialUtilities.guard(stack).blocking()) {
            EquipmentWear.apply(stack, user, (int)Math.ceil(blocked));
        }
    }

    private static void queueReflection(ServerPlayer player, ItemStack stack, LivingShieldBlockEvent event) {
        int window = MaterialUtilities.guard(stack).reflectTicks();
        if (window == 0 || player.getTicksUsingItem() > window || event.getBlockedDamage() < event.getOriginalBlockedDamage()
                || !(event.getDamageSource().getDirectEntity() instanceof AbstractArrow arrow) || arrow.isRemoved()) return;
        double speed = arrow.getDeltaMovement().length();
        if (speed > .1) ProjectileRebounds.redirectAfterImpact(arrow,player,player.getLookAngle().scale(speed));
    }

    private static boolean blockingGear(ItemStack stack) {
        return EquipmentContent.isWorkingGear(stack) && hasGuard(stack);
    }

    static boolean inGuardArc(LivingEntity user, ItemStack gear, Vec3 source) {
        var toward = source.subtract(user.position()).multiply(1, 0, 1).normalize();
        var facing = user.getLookAngle().multiply(1, 0, 1).normalize();
        double alignment = toward.dot(facing);
        return EquipmentContent.gearKind(gear) == ToolKind.TRAVELERS_SHIELD
                ? alignment >= Math.sqrt(0.5) : alignment > 0;
    }

    public static int shieldDisableCooldown(Player user, int baseTicks) {
        if (!(user instanceof ServerPlayer player) || baseTicks <= 0 || !blockingGear(player.getUseItem())) return baseTicks;
        double recovery = TriggeredMaterialTraits.select(player, player.getUseItem(), TraitAction.Trigger.DEFENSE).stream()
                .filter(action -> action.rule().kind() == TraitAction.Kind.SHIELD_RECOVERY)
                .mapToDouble(TriggeredMaterialTraits.Applied::amount).max().orElse(0);
        return baseTicks - (int) Math.floor(baseTicks * Math.min(TraitAction.MAX_SHIELD_RECOVERY, recovery));
    }

    /** Reject the remaining arrow hit after shield and hurt cooldown checks. */
    public static boolean deflectSignArrow(LivingEntity target, DamageSource source, float damage) {
        if (!(target instanceof ServerPlayer player) || damage <= 0
                || !(source.getDirectEntity() instanceof AbstractArrow arrow)
                || !source.is(DamageTypeTags.IS_PROJECTILE) || !classicCounterSource(source)) return false;
        var stack = player.getMainHandItem();
        if (!workingBattleSign(stack)) return false;
        var velocity = arrow.getDeltaMovement();
        var aim = player.getLookAngle();
        double strength = -aim.dot(velocity.normalize());
        if (strength < 0.1) return false;

        // A rejected native arrow hit reverses velocity and keeps one tenth of its magnitude.
        arrow.setDeltaMovement(aim.scale(-10 * (velocity.length() + 2) * strength));
        arrow.setOwner(player);
        arrow.hurtMarked = true;
        EquipmentWear.apply(stack, player, (int) Math.ceil(damage / 2F));
        return true;
    }

    @SubscribeEvent
    public static void retaliate(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getNewDamage() <= 0) return;
        var source = event.getSource();
        if (!(source.getDirectEntity() instanceof LivingEntity attacker) || attacker != source.getEntity()
                || !classicCounterSource(source) || !EquipmentActions.canAffect(player, attacker)) return;
        var stack = player.getMainHandItem();
        if (!workingBattleSign(stack)) return;

        // Keep classic counterattack damage and wear based on the hit before armor and guard reductions.
        float damage = event.getOriginalDamage();
        attacker.hurt(player.damageSources().thorns(player), damage);
        EquipmentWear.apply(stack, player, (int) Math.ceil(damage / 2F));
    }

    private static boolean workingBattleSign(ItemStack stack) {
        return EquipmentContent.gearKind(stack) == ToolKind.BATTLESIGN && EquipmentActions.meleeTool(stack);
    }

    private static boolean classicCounterSource(DamageSource source) {
        return !source.is(DamageTypeTags.BYPASSES_ARMOR) && !source.is(DamageTypeTags.BYPASSES_SHIELD)
                && !source.is(DamageTypeTags.IS_EXPLOSION) && !source.is(DamageTypes.MAGIC)
                && !source.is(DamageTypes.INDIRECT_MAGIC) && !source.is(DamageTypes.THORNS);
    }
}
