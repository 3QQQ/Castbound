package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.Map;
import java.util.WeakHashMap;

import static net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MaterialHitVariants {
    private static final ResourceKey<DamageType> FIRE = damage("material_fire");
    private static final ResourceKey<DamageType> FROST = damage("material_frost");
    private static final ResourceKey<DamageType> ELECTRIC = damage("material_electric");
    private static final ResourceKey<DamageType> FRAGMENT = damage("material_fragment");
    private static final Map<LivingEntity,Double> PULLS = new WeakHashMap<>();

    private MaterialHitVariants() {}

    static void apply(ServerPlayer player, LivingEntity target, TriggeredMaterialTraits.Applied action, double luck) {
        var rule = action.rule();
        if (rule.kind() == TraitAction.Kind.STATUS_BUNDLE) {
            for (var variant : rule.variants()) applyVariant(player, target, variant, action.rank());
        } else {
            applyVariant(player, target, choose(player, rule.variants(), luck), action.rank());
        }
    }

    private static void applyVariant(ServerPlayer player, LivingEntity target, TraitAction.HitVariant variant, int rank) {
        float amount = (float)Math.min(32,variant.amount()*rank);
        switch (variant.impact()) {
            case HEAL -> player.heal(amount);
            case BACKLASH -> player.setHealth(Math.max(1,player.getHealth()-amount));
            case STATUS -> {
                if (target.isAlive()) variant.effect().flatMap(MOB_EFFECT::getHolder).ifPresent(effect ->
                        target.addEffect(new MobEffectInstance(effect,variant.duration(),rank-1),player));
            }
            default -> damage(player,target,variant,amount);
        }
    }

    private static TraitAction.HitVariant choose(ServerPlayer player, java.util.List<TraitAction.HitVariant> list, double luck) {
        var random = player.getRandom();
        if (luck <= 0) return list.get(random.nextInt(list.size()));
        double total = list.stream().mapToDouble(value->weight(value,luck)).sum();
        if (total <= 0) return list.get(random.nextInt(list.size()));
        double roll = random.nextDouble()*total;
        for (var variant : list) {
            roll -= weight(variant,luck);
            if (roll < 0) return variant;
        }
        return list.getLast();
    }

    private static double weight(TraitAction.HitVariant outcome,double luck) {
        return outcome.impact() == TraitAction.Impact.BACKLASH ? 1-luck : 1;
    }

    static void pullDown(LivingEntity target, double amount) {
        PULLS.merge(target,Math.min(1,amount),Math::max);
    }

    @SubscribeEvent public static void afterMovement(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity target) || target.level().isClientSide() || PULLS.isEmpty()) return;
        var pull = PULLS.remove(target);
        if (pull == null || !target.isAlive()) return;
        var motion = target.getDeltaMovement();
        target.setDeltaMovement(motion.x,Math.min(motion.y,-pull),motion.z);
        target.hurtMarked = true;
    }

    private static void damage(ServerPlayer owner, LivingEntity target, TraitAction.HitVariant variant, float amount) {
        if (!target.isAlive()) return;
        var key = switch (variant.impact()) {
            case FIRE -> FIRE;
            case FROST -> FROST;
            case ELECTRIC, LIGHTNING -> ELECTRIC;
            case FRAGMENT -> FRAGMENT;
            default -> throw new IllegalArgumentException("The hit variant does not deal elemental damage");
        };
        var level = owner.serverLevel();
        // A secondary elemental hit credits the wielder without reusing the original weapon or projectile.
        var type = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(key);
        if (!target.hurt(new DamageSource(type,null,owner),amount)) return;
        var particle = switch (variant.impact()) {
            case FIRE -> ParticleTypes.FLAME;
            case FROST -> ParticleTypes.SNOWFLAKE;
            case FRAGMENT -> new BlockParticleOption(ParticleTypes.BLOCK,Blocks.AMETHYST_BLOCK.defaultBlockState());
            default -> ParticleTypes.ELECTRIC_SPARK;
        };
        var center = target.getBoundingBox().getCenter();
        level.sendParticles(particle,center.x,center.y,center.z,6,.2,.2,.2,.03);
        if (variant.impact() == TraitAction.Impact.FIRE && variant.duration() > 0) {
            target.igniteForTicks(variant.duration());
        } else if (variant.impact() == TraitAction.Impact.FROST && variant.duration() > 0 && target.canFreeze()) {
            target.setTicksFrozen(Math.max(target.getTicksFrozen(),Math.min(variant.duration(),target.getTicksRequiredToFreeze())));
        } else if (variant.impact() == TraitAction.Impact.LIGHTNING) {
            var bolt = EntityType.LIGHTNING_BOLT.create(level);
            if (bolt != null) {
                bolt.moveTo(target.position());
                bolt.setVisualOnly(true);
                level.addFreshEntity(bolt);
            }
        }
    }

    private static ResourceKey<DamageType> damage(String name) {
        return ResourceKey.create(Registries.DAMAGE_TYPE,EquipmentContent.id(name));
    }
}
