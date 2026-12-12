package dev.forgebound.equipment;

import dev.forgebound.material.TraitAction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Secondary effects select nearby enemies of the wielder and pass through ordinary damage events. */
final class MaterialAreaCombat {
    private static final ResourceKey<DamageType> VIBRATION = damage("material_vibration");
    private static final ResourceKey<DamageType> PULSE = damage("material_pulse");
    private static final ResourceKey<DamageType> METEOR = damage("material_meteor");

    private MaterialAreaCombat() {}

    static boolean apply(ServerPlayer player, ItemStack gear, LivingEntity struck, TriggeredMaterialTraits.Applied action) {
        var rule = action.rule();
        var choices = targets(player,struck,action);
        if (choices.isEmpty() && rule.kind() != TraitAction.Kind.AREA_STATUS) return false;
        switch (rule.kind()) {
            case AREA_PUSH -> choices.forEach(other -> push(struck.position(),other,action.amount()));
            case SPREAD_EFFECTS -> copyHarmful(player,struck,choices,rule.duration(),false);
            case AREA_STATUS -> {
                int ticks = action.durationTicks();
                if (ticks <= 0) return false;
                rule.effect().flatMap(BuiltInRegistries.MOB_EFFECT::getHolder).ifPresent(effect -> {
                    int amplifier = action.rank() - 1;
                    if (struck.isAlive()) struck.addEffect(new MobEffectInstance(effect, ticks, amplifier), player);
                    for (var enemy : choices) enemy.addEffect(new MobEffectInstance(effect, ticks, amplifier), player);
                });
            }
            case POWER_PULSE -> {
                int cost = FluxUpgrade.pulseCost(rule,action.rank(),FluxUpgrade.efficiency(player.serverLevel(),gear));
                return FluxUpgrade.spendForEffect(gear,cost,() -> damage(player,choices,action));
            }
            default -> damage(player,choices,action);
        }
        return false;
    }

    static void retaliate(ServerPlayer player, TriggeredMaterialTraits.Applied action) {
        var choices = targets(player,player,action);
        if (choices.isEmpty()) return;
        damage(player,choices,action);
        var center = player.getBoundingBox().getCenter();
        player.serverLevel().sendParticles(ParticleTypes.EXPLOSION,center.x,center.y,center.z,1,0,0,0,0);
    }

    static void meteor(ServerPlayer player,LivingEntity target,Vec3 impact,TriggeredMaterialTraits.Applied action) {
        var level = player.serverLevel();
        var area = action.area();
        double radius = area.radius();
        var bounds = AABB.ofSize(impact,2*radius,2*radius,2*radius);
        var targets = level.getEntitiesOfClass(LivingEntity.class,bounds,candidate -> candidate != player
                && candidate.isAlive() && !candidate.isSpectator() && !candidate.isAlliedTo(player)
                && impact.distanceToSqr(candidate.getBoundingBox().getCenter()) <= radius*radius
                && (candidate == target || enemy(candidate,player))
                && level.clip(new ClipContext(impact,candidate.getBoundingBox().getCenter(),ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,player)).getType() == HitResult.Type.MISS);
        targets.sort(Comparator.comparingDouble((LivingEntity entity)->impact.distanceToSqr(entity.getBoundingBox().getCenter()))
                .thenComparingInt(Entity::getId));
        damage(player,targets.stream().limit(area.targets()).toList(),action);
        level.sendParticles(ParticleTypes.EXPLOSION,impact.x,impact.y,impact.z,1,0,0,0,0);
    }

    private static void push(Vec3 origin, LivingEntity target, double amount) {
        double x = origin.x - target.getX();
        double z = origin.z - target.getZ();
        if (x*x + z*z > 1e-6) target.knockback(amount,x,z);
    }

    static void copyHarmful(ServerPlayer player, LivingEntity source, List<LivingEntity> choices, int duration, boolean curableOnly) {
        var harmful = source.getActiveEffects().stream()
                .filter(effect -> curableOnly ? !effect.getEffect().value().isBeneficial() && !effect.getCures().isEmpty()
                        : effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL)
                .filter(effect -> effect.isInfiniteDuration() || effect.getDuration() > 0).toList();
        for (var target : choices) {
            for (var effect : harmful) {
                if (duration == 0) {
                    target.addEffect(new MobEffectInstance(effect),player);
                    continue;
                }
                int time = effect.isInfiniteDuration() ? duration : Math.min(effect.getDuration(),duration);
                var copy = new MobEffectInstance(effect.getEffect(),time,effect.getAmplifier(),effect.isAmbient(),effect.isVisible(),effect.showIcon());
                copy.getCures().clear();
                copy.getCures().addAll(effect.getCures());
                target.addEffect(copy,player);
            }
        }
    }

    private static List<LivingEntity> targets(ServerPlayer player, LivingEntity struck, TriggeredMaterialTraits.Applied action) {
        if (!(struck.level() instanceof ServerLevel level)) return List.of();
        var area = action.area();
        var kind = action.rule().kind();
        var visited = new HashSet<LivingEntity>();
        visited.add(struck);
        if (kind != TraitAction.Kind.CHAIN_DAMAGE && kind != TraitAction.Kind.CHARGE_ARC)
            return nearby(level,player,struck,area.radius(),visited).stream().limit(area.targets()).toList();
        var result = new ArrayList<LivingEntity>();
        var source = struck;
        for (int hop=0; hop<area.targets(); hop++) {
            var next = nearby(level,player,source,area.radius(),visited).stream().findFirst();
            if (next.isEmpty()) break;
            source = next.orElseThrow();
            result.add(source);
            visited.add(source);
        }
        return result;
    }

    private static List<LivingEntity> nearby(ServerLevel level, ServerPlayer player, LivingEntity center,
                                              double radius, Set<LivingEntity> visited) {
        var found = level.getEntitiesOfClass(LivingEntity.class,center.getBoundingBox().inflate(radius),candidate ->
                candidate.isAlive() && !candidate.isSpectator() && !visited.contains(candidate) && enemy(candidate,player)
                && center.distanceToSqr(candidate) <= radius * radius && center.hasLineOfSight(candidate));
        found.sort(Comparator.comparingDouble((LivingEntity enemy) -> center.distanceToSqr(enemy)).thenComparingInt(Entity::getId));
        return found;
    }

    static boolean enemy(LivingEntity candidate,ServerPlayer player) {
        return candidate instanceof Mob mob && EquipmentActions.canAffect(player,candidate)
                && (mob.getType().getCategory() == MobCategory.MONSTER || mob.getTarget() == player);
    }

    private static boolean damage(ServerPlayer player, List<LivingEntity> choices, TriggeredMaterialTraits.Applied action) {
        var element = action.rule().combat().element();
        var type = action.rule().kind() == TraitAction.Kind.METEOR ? METEOR : switch (element) {
            case ELECTRIC -> DamageTypes.LIGHTNING_BOLT;
            case SONIC -> DamageTypes.SONIC_BOOM;
            case VIBRATION -> VIBRATION;
            case PULSE -> PULSE;
        };
        var damageType = player.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(type);
        // Retain credit for the attack. With no direct weapon carrier this effect cannot trigger itself.
        var source = new DamageSource(damageType,null,player);
        boolean applied = false;
        for (var enemy : choices) {
            if (!(enemy.level() instanceof ServerLevel level) || !enemy.hurt(source,(float)action.amount())) continue;
            applied = true;
            var position = enemy.getBoundingBox().getCenter();
            var particle = switch (element) {
                case ELECTRIC -> ParticleTypes.ELECTRIC_SPARK;
                case SONIC -> ParticleTypes.SONIC_BOOM;
                case VIBRATION, PULSE -> ParticleTypes.ENCHANTED_HIT;
            };
            level.sendParticles(particle,position.x,position.y,position.z,6,0.25,0.2,0.25,0.02);
        }
        return applied;
    }

    private static ResourceKey<DamageType> damage(String id) {
        return ResourceKey.create(Registries.DAMAGE_TYPE,EquipmentContent.id(id));
    }
}
