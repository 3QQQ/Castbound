package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class ProjectileRebounds {
    private static final String REMAINING = "ForgeboundBlockBounces";
    private static final Map<AbstractArrow,Motion> PENDING = new WeakHashMap<>();

    private record Motion(@Nullable Vec3 position,Vec3 velocity,@Nullable ServerPlayer owner) {
        void apply(Projectile projectile) {
            if (owner != null) projectile.setOwner(owner);
            if (position != null) projectile.setPos(position);
            projectile.setDeltaMovement(velocity);
            projectile.hurtMarked = true;
        }
    }

    private ProjectileRebounds() {}

    public static boolean retainSuccessfulImpact(AbstractArrow arrow) {
        return arrow instanceof ModularProjectile modular && modular.retainSuccessfulImpact();
    }

    static void capture(Projectile projectile,int count) {
        if (count > 0 && projectile instanceof AbstractArrow)
            projectile.getPersistentData().putInt(REMAINING,count);
    }

    static void redirectAfterImpact(AbstractArrow arrow,ServerPlayer owner,Vec3 velocity) {
        PENDING.put(arrow,new Motion(null,velocity,owner));
    }

    static void bounceNow(Projectile projectile,BlockHitResult hit) {
        blockRebound(projectile,hit).apply(projectile);
        playSound(projectile,hit);
    }

    private static Motion blockRebound(Projectile projectile,BlockHitResult hit) {
        var normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
        var incoming = projectile.getDeltaMovement();
        var velocity = incoming.subtract(normal.scale(2*incoming.dot(normal))).scale(.72);
        return new Motion(hit.getLocation().add(normal.scale(.06)),velocity,null);
    }

    private static void playSound(Projectile projectile,BlockHitResult hit) {
        projectile.level().playSound(null,hit.getBlockPos(),SoundEvents.SLIME_JUMP,SoundSource.NEUTRAL,.6f,1);
    }

    /** Apply the equipped or fitted reaction to an impact NeoForge did not veto. */
    public static boolean onAcceptedImpact(Projectile projectile, HitResult hit) {
        if (projectile.level().isClientSide || projectile.isRemoved()) return false;
        if (hit instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof ServerPlayer player) {
            return reflectShieldImpact(projectile, player);
        }
        return projectile instanceof AbstractArrow arrow && hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK
                && hitBlock(arrow, blockHit);
    }

    private static boolean reflectShieldImpact(Projectile projectile, ServerPlayer player) {
        if (projectile.getOwner() == player || !player.isBlocking()) return false;
        var shield = player.getUseItem();
        var kind = EquipmentContent.gearKind(shield);
        if (kind == null || !kind.isShield() || !EquipmentContent.isWorkingGear(shield)
                || !DefenseCombat.inGuardArc(player, shield, projectile.position())) return false;
        int wear = TriggeredMaterialTraits.select(player, shield, TraitAction.Trigger.DEFENSE).stream()
                .filter(action -> action.rule().kind() == TraitAction.Kind.BLOCK_PROJECTILE_REFLECT
                        && action.amount() > 0
                        && projectile.getType().is(TagKey.create(Registries.ENTITY_TYPE, action.rule().combat().targetTag().orElseThrow()))
                        && action.rolls(player))
                .mapToInt(action -> (int) action.amount()).max().orElse(0);
        if (wear == 0 || !projectile.deflect(ProjectileDeflection.AIM_DEFLECT, player, player, true)) return false;
        EquipmentWear.apply(shield, player, Math.min(TraitAction.MAX_REFLECTION_WEAR, wear));
        return true;
    }

    private static boolean hitBlock(AbstractArrow arrow, BlockHitResult hit) {
        if (hit.isInside()) return false;
        var data = arrow.getPersistentData();
        int remaining = Math.min(TraitAction.MAX_PROJECTILE_BOUNCES,data.getInt(REMAINING));
        if (remaining <= 0 || arrow.getDeltaMovement().lengthSqr() < .01) return false;
        var normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
        if (arrow.getDeltaMovement().dot(normal) >= 0) return false;

        if (remaining == 1) data.remove(REMAINING);
        else data.putInt(REMAINING,remaining-1);
        PENDING.put(arrow,blockRebound(arrow,hit));
        arrow.setDeltaMovement(Vec3.ZERO);
        var level = arrow.level();
        var state = level.getBlockState(hit.getBlockPos());
        state.onProjectileHit(level,state,hit,arrow);
        playSound(arrow,hit);
        return true;
    }

    @SubscribeEvent
    public static void afterTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof AbstractArrow arrow) || PENDING.isEmpty()) return;
        var motion = PENDING.remove(arrow);
        if (motion == null || arrow.isRemoved() || motion.owner() != null && motion.owner().level() != arrow.level()) return;
        // Restore movement after the current collision tick has finished.
        motion.apply(arrow);
    }
}
