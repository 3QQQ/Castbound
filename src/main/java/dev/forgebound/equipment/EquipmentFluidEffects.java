package dev.forgebound.equipment;

import dev.forgebound.material.FluidUse;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

final class EquipmentFluidEffects {
    private static final ThreadLocal<Set<LivingEntity>> ACTIVE_POTIONS =
            ThreadLocal.withInitial(() -> Collections.newSetFromMap(new IdentityHashMap<>()));

    private EquipmentFluidEffects() {}

    static boolean helmetInteraction(ServerPlayer player) {
        if (!GearStorage.canInteract(player) || player.hasInfiniteMaterials()) return false;
        var helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        if (EquipmentContent.gearKind(helmet) != ToolKind.PLATE_HELMET
                || player.getCooldowns().isOnCooldown(helmet.getItem())) return false;
        var equipped = TriggeredMaterialTraits.select(player,helmet,TraitAction.Trigger.EQUIPPED);
        var breath = equipped.stream().filter(action -> action.rule().kind() == TraitAction.Kind.FIREBREATH).findFirst();
        boolean canDrink = equipped.stream().anyMatch(action -> action.rule().kind() == TraitAction.Kind.SLURPING);
        if (breath.isPresent() && (player.isShiftKeyDown() || !canDrink)) {
            if (!breatheFire(player,helmet,breath.orElseThrow())) return false;
            player.getCooldowns().addCooldown(helmet.getItem(),20);
            return true;
        }
        if (!trigger(player,player,helmet,TraitAction.Kind.SLURPING)) return false;
        player.getCooldowns().addCooldown(helmet.getItem(),20);
        player.serverLevel().playSound(null,player.blockPosition(),SoundEvents.GENERIC_DRINK,SoundSource.PLAYERS,.65f,1);
        return true;
    }

    static void afterHurt(ServerPlayer player) {
        EquipmentActions.armor(player).anyMatch(armor -> trigger(player,player,armor,TraitAction.Kind.WETTING));
    }

    static void retaliate(ServerPlayer player,LivingEntity attacker) {
        if (!reachable(player,attacker,6)) return;
        EquipmentActions.armor(player).anyMatch(armor -> trigger(player,attacker,armor,TraitAction.Kind.BURSTING));
    }

    static boolean splash(ServerPlayer player,ItemStack gear,LivingEntity target) {
        return EquipmentTank.hasFluid(gear) && reachable(player,target,player.entityInteractionRange())
                && trigger(player,target,gear,TraitAction.Kind.SPLASHING);
    }

    static boolean splash(ServerPlayer player,UseOnContext context) {
        var gear = context.getItemInHand();
        if (!EquipmentTank.hasFluid(gear)) return false;
        for (var action : TriggeredMaterialTraits.select(player,gear,TraitAction.Trigger.USE)) {
            if (action.rule().kind() == TraitAction.Kind.SPLASHING
                    && spend(player,gear,action,dose -> EquipmentBlockEffects.splash(player,context,dose.outcome().outcome()))) return true;
        }
        return false;
    }

    static boolean canSpit(ServerPlayer player,ItemStack gear,TriggeredMaterialTraits.Applied action) {
        return !player.getCooldowns().isOnCooldown(gear.getItem()) && draw(player,gear,action,FluidAction.SIMULATE) != null;
    }

    static boolean spit(ServerPlayer player,ItemStack gear,TriggeredMaterialTraits.Applied action,TraitAction.UseCharge charge) {
        boolean consumesFluid = !player.hasInfiniteMaterials();
        var world = player.serverLevel();
        int shots = Math.min(3,action.rank());
        int launched = 0;
        for (int index = 0; index < shots; index++) {
            var before = gear.get(EquipmentContent.TANK_FLUID.get());
            var dose = draw(player,gear,action);
            if (dose == null) break;
            boolean added = false;
            try {
                var projectile = SlimeProjectile.fluidShot(world,player,dose,charge.travelTicks());
                float yaw = player.getYRot() + (float)(index-(shots-1)*.5)*7;
                projectile.shootFromRotation(player,player.getXRot(),yaw,0,(float)charge.forward(),0.35F);
                added = world.addFreshEntity(projectile);
                if (!added) break;
                launched++;
            } finally {
                if (!added || !consumesFluid) restore(gear,before);
            }
        }
        if (launched == 0) return false;
        EquipmentWear.apply(gear,player,1);
        player.getCooldowns().addCooldown(gear.getItem(),8);
        player.getInventory().setChanged();
        world.playSound(null,player.blockPosition(),SoundEvents.LLAMA_SPIT,SoundSource.PLAYERS,.65F,1.1F);
        return true;
    }

    private static boolean breatheFire(ServerPlayer player,ItemStack helmet,TriggeredMaterialTraits.Applied action) {
        var rule = action.rule();
        var level = player.serverLevel();
        var eyes = player.getEyePosition();
        var facing = player.getLookAngle();
        var radius = rule.combat().radius();
        var targets = level.getEntitiesOfClass(LivingEntity.class,player.getBoundingBox().inflate(radius),target -> {
            var direction = target.getBoundingBox().getCenter().subtract(eyes);
            return direction.normalize().dot(facing) >= .75 && reachable(player,target,radius);
        });
        if (targets.isEmpty()) return false;
        targets.sort(Comparator.comparingDouble((LivingEntity target) -> player.distanceToSqr(target)).thenComparingInt(LivingEntity::getId));
        var affected = spend(player,helmet,action,dose -> {
            boolean any = false;
            for (var target : targets.stream().limit(rule.combat().targets()).toList()) any |= apply(dose,player,player,target);
            return any;
        });
        if (affected) {
            var center = eyes.add(facing.scale(Math.min(2.5,radius)));
            level.sendParticles(ParticleTypes.FLAME,center.x,center.y,center.z,12,.4,.35,.4,.02);
        }
        return affected;
    }

    private static boolean reachable(ServerPlayer player,LivingEntity target,double range) {
        return EquipmentActions.canAffect(player,target) && player.distanceToSqr(target) <= range * range && player.hasLineOfSight(target);
    }

    private static boolean trigger(ServerPlayer player,LivingEntity target,ItemStack gear,TraitAction.Kind kind) {
        for (var action : TriggeredMaterialTraits.select(player,gear,kind.trigger())) {
            if (action.rule().kind() == kind && action.rolls(player)
                    && spend(player,player,target,gear,action)) return true;
        }
        return false;
    }

    static boolean spend(ServerPlayer source,Entity direct,LivingEntity target,ItemStack gear,TriggeredMaterialTraits.Applied action) {
        return spend(source,gear,action,dose -> apply(dose,direct,source,target));
    }

    private static boolean spend(ServerPlayer source,ItemStack gear,TriggeredMaterialTraits.Applied action,Predicate<FluidDose> applyEffect) {
        var before = gear.get(EquipmentContent.TANK_FLUID.get());
        var dose = draw(source,gear,action);
        if (dose == null) return false;
        boolean applied = false;
        try {
            applied = applyEffect.test(dose);
            if (applied) source.getInventory().setChanged();
            return applied;
        } finally {
            if (!applied) restore(gear,before);
        }
    }

    @Nullable
    static FluidDose draw(ServerPlayer source,ItemStack gear,TriggeredMaterialTraits.Applied action) {
        return draw(source,gear,action,FluidAction.EXECUTE);
    }

    @Nullable
    private static FluidDose draw(ServerPlayer source,ItemStack gear,TriggeredMaterialTraits.Applied action,FluidAction operation) {
        var tank = EquipmentTank.handler(gear);
        if (tank == null) return null;
        var use = action.rule().reserve().fluidUse().orElseThrow();
        int amount = use.dose();
        if (use.doseStat().isPresent() && action.id().isPresent()) {
            var rules = MaterialReload.traitRules(source.server.getResourceManager());
            amount = use.fittedDose(EquipmentActions.actionStat(rules,gear,EquipmentContent.traitParts(gear),
                    action.id().orElseThrow(),use.doseStat()));
        }
        var sample = tank.drain(amount,FluidAction.SIMULATE);
        if (sample.getAmount() != amount) return null;
        var rule = use.effects().stream().filter(effect -> effect.matches(sample)).findFirst().orElse(null);
        if (rule == null) return null;
        int returnLimit = Math.max(tank.getTankCapacity(0),tank.getFluidInTank(0).getAmount());
        if (operation == FluidAction.SIMULATE) return new FluidDose(SimpleFluidContent.copyOf(sample),rule,returnLimit);
        var before = gear.get(EquipmentContent.TANK_FLUID.get());
        var drained = tank.drain(sample,FluidAction.EXECUTE);
        if (drained.getAmount() != amount) {
            restore(gear,before);
            return null;
        }
        return new FluidDose(SimpleFluidContent.copyOf(drained),rule,returnLimit);
    }

    static void restore(ItemStack gear,@Nullable SimpleFluidContent contents) {
        var component = EquipmentContent.TANK_FLUID.get();
        if (contents == null) gear.remove(component);
        else gear.set(component,contents);
    }

    static boolean apply(FluidDose dose,Entity direct,ServerPlayer source,LivingEntity target) {
        var rule = dose.outcome();
        return switch (rule.outcome()) {
            case HEAL -> {
                float before = target.getHealth();
                target.heal(rule.health());
                yield target.getHealth() > before;
            }
            case EXTINGUISH -> {
                if (!target.isOnFire()) yield false;
                target.clearFire();
                yield true;
            }
            case IGNITE -> {
                if (target.fireImmune() || target.getRemainingFireTicks() >= rule.duration()) yield false;
                target.igniteForTicks(rule.duration());
                yield target.isOnFire();
            }
            case STATUS -> rule.effect().flatMap(BuiltInRegistries.MOB_EFFECT::getHolder)
                    .filter(effect -> target.addEffect(new MobEffectInstance(effect,rule.duration(),rule.amplifier()),source))
                    .isPresent();
            case CLEANSE -> {
                boolean removed = false;
                for (var effect : List.copyOf(target.getActiveEffects())) {
                    if (effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                        removed |= target.removeEffect(effect.getEffect());
                    }
                }
                yield removed;
            }
            case POTION -> applyPotion(dose,direct,source,target);
        };
    }

    private static boolean applyPotion(FluidDose dose,Entity direct,ServerPlayer source,LivingEntity target) {
        var potion = dose.contents().get(DataComponents.POTION_CONTENTS);
        if (potion == null || !target.isAlive()) return false;
        var active = ACTIVE_POTIONS.get();
        if (!active.add(target)) return false;
        try {
            boolean applied = false;
            for (var effect : potion.getAllEffects()) {
                if (!target.isAlive()) break;
                var type = effect.getEffect();
                if (!type.value().isInstantenous()) {
                    applied |= target.addEffect(new MobEffectInstance(effect),source);
                    continue;
                }
                float health = target.getHealth();
                float absorption = target.getAbsorptionAmount();
                type.value().applyInstantenousEffect(direct,source,target,effect.getAmplifier(),1.0);
                // Instant mod effects may change state other than health and absorption.
                applied |= !type.equals(MobEffects.HEAL) && !type.equals(MobEffects.HARM)
                        || health != target.getHealth() || absorption != target.getAbsorptionAmount();
            }
            return applied;
        } finally {
            active.remove(target);
            if (active.isEmpty()) ACTIVE_POTIONS.remove();
        }
    }
}
