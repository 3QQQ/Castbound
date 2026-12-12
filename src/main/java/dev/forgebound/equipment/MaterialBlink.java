package dev.forgebound.equipment;

import dev.forgebound.material.TraitAction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;

import java.util.Comparator;
import java.util.function.Predicate;

public final class MaterialBlink {
    private static final String READY = "forgebound:material_blink_ready";
    private static final int[] LANDING_HEIGHTS = {0,1,-1,-2};
    private static final int[] DISPLACEMENT_ANGLES = {0,45,-45,90,-90,180};
    private MaterialBlink() {}

    public static InteractionResult use(Player user, InteractionHand hand) {
        if (!user.isAlive() || user.isSpectator() || user.hasInfiniteMaterials() || !user.isShiftKeyDown()
                || user.isPassenger() || user.isVehicle() || user.isUsingItem()) return InteractionResult.PASS;
        var item = user.getItemInHand(hand);
        if (item.isEmpty() || MaterialUtilities.prioritizesCharge(item)) return InteractionResult.PASS;
        if (!(user instanceof ServerPlayer player)) {
            // The vanilla use packet is still sent, while the server decides whether the landing is valid.
            return user.level().isClientSide && MaterialUtilities.canBlink(item) ? InteractionResult.CONSUME : InteractionResult.PASS;
        }
        var blink = TriggeredMaterialTraits.select(player,item,TraitAction.Trigger.USE).stream()
                .filter(action->action.rule().kind() == TraitAction.Kind.TELEPORT)
                .max(Comparator.comparingDouble(TriggeredMaterialTraits.Applied::amount)).orElse(null);
        if (blink == null) return InteractionResult.PASS;

        var level = player.serverLevel();
        long tick = level.getGameTime();
        var saved = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        long ready = saved.getLong(READY);
        if (ready > tick && ready-tick <= 72000) return InteractionResult.FAIL;

        double range = Math.min(12,blink.amount());
        var destination = destination(player,range);
        if (destination == null || !move(level,player,destination,range)) return InteractionResult.FAIL;
        saved.putLong(READY,tick+blink.rule().interval());
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG,saved);
        return InteractionResult.SUCCESS;
    }

    static boolean warp(ServerPlayer player,double range) {
        var level = player.serverLevel();
        var origin = player.position();
        var look = player.getLookAngle();
        Vec3 landing = null;
        for (double step = .5; step <= range; step += .5) {
            var projected = origin.add(look.scale(step));
            if (!warpCanPass(level,player,projected)) break;
            if (step < 1.5) continue;
            var candidate = landing(level,player,projected,range);
            if (candidate != null && warpPath(level,player,origin,candidate)) landing = candidate;
        }
        return landing != null && move(level,player,landing,range,after -> warpPath(level,player,origin,after));
    }

    private static Vec3 destination(ServerPlayer player,double range) {
        var eye = player.getEyePosition();
        var look = player.getLookAngle();
        var level = player.serverLevel();
        var intended = eye.add(look.scale(range));
        if (!level.hasChunkAt(BlockPos.containing(intended))) return null;
        var hit = level.clip(new ClipContext(eye,intended,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        double distance = hit.getType() == HitResult.Type.MISS ? range : Math.max(0,eye.distanceTo(hit.getLocation())-.4);
        for (double step = distance; step >= 1.5; step -= .5) {
            var candidate = landing(level,player,player.position().add(look.scale(step)),range);
            if (candidate != null) return candidate;
        }
        return null;
    }

    private static Vec3 landing(ServerLevel level,ServerPlayer player,Vec3 projected,double range) {
        int height = BlockPos.containing(projected).getY();
        for (int offset : LANDING_HEIGHTS) {
            var candidate = new Vec3(projected.x,height+offset,projected.z);
            double distance = player.position().distanceToSqr(candidate);
            if (distance >= 2.25 && distance <= range*range && safe(level,player,candidate)) return candidate;
        }
        return null;
    }

    private static boolean warpPath(ServerLevel level,ServerPlayer player,Vec3 origin,Vec3 destination) {
        int steps = Math.max(1,(int)Math.ceil(origin.distanceTo(destination)*2));
        for (int step = 1; step <= steps; step++)
            if (!warpCanPass(level,player,origin.lerp(destination,(double)step/steps))) return false;
        return true;
    }

    private static boolean warpCanPass(ServerLevel level,ServerPlayer player,Vec3 feet) {
        var box = player.getBoundingBox().move(feet.subtract(player.position())).deflate(.001);
        if (!level.getWorldBorder().isWithinBounds(box)) return false;
        var min = BlockPos.containing(box.minX,box.minY,box.minZ);
        var max = BlockPos.containing(box.maxX,box.maxY,box.maxZ);
        for (var pos : BlockPos.betweenClosed(min,max)) {
            if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos) || level.getBlockState(pos).getDestroySpeed(level,pos) < 0)
                return false;
        }
        return true;
    }

    static void displace(ServerPlayer attacker, LivingEntity target, double range) {
        var level = attacker.serverLevel();
        if (target.level() != level || target.isPassenger() || target.isVehicle() || target.isSpectator()) return;
        var origin = target.position();
        var away = origin.subtract(attacker.position()).multiply(1,0,1).normalize();
        if (away.lengthSqr() < 1e-6) away = Vec3.directionFromRotation(0,attacker.getYRot());
        for (double distance = range; distance > range * .5; distance -= 1) {
            for (int angle : DISPLACEMENT_ANGLES) {
                var feet = origin.add(away.yRot((float)Math.toRadians(angle)).scale(distance));
                int height = BlockPos.containing(feet).getY();
                for (int offset : LANDING_HEIGHTS) {
                    var candidate = new Vec3(feet.x,height+offset,feet.z);
                    if (origin.distanceToSqr(candidate) <= range*range+1e-6 && safe(level,target,candidate)) {
                        move(level,target,candidate,range);
                        return;
                    }
                }
            }
        }
    }

    private static boolean move(ServerLevel level, LivingEntity target, Vec3 destination, double range) {
        return move(level,target,destination,range,after -> true);
    }

    private static boolean move(ServerLevel level, LivingEntity target, Vec3 destination, double range, Predicate<Vec3> route) {
        if (!canMove(level,target)) return false;
        var transfer = new EntityTeleportEvent(target,destination.x,destination.y,destination.z);
        var from = target.position();
        if (NeoForge.EVENT_BUS.post(transfer).isCanceled() || !canMove(level,target) || target.position().distanceToSqr(from) > 1e-6) return false;
        var after = transfer.getTarget();
        if (from.distanceToSqr(after) > range*range+1e-6 || !safe(level,target,after) || !route.test(after)) return false;
        target.teleportTo(after.x,after.y,after.z);
        if (target.position().distanceToSqr(after) > 1e-6) return false;
        target.resetFallDistance();
        level.playSound(null,from.x,from.y,from.z,SoundEvents.ENDERMAN_TELEPORT,SoundSource.PLAYERS,.7F,1.2F);
        level.playSound(null,after.x,after.y,after.z,SoundEvents.ENDERMAN_TELEPORT,SoundSource.PLAYERS,.7F,1.2F);
        return true;
    }

    private static boolean canMove(ServerLevel level, LivingEntity target) {
        return target.level() == level && target.isAlive() && !target.isSpectator() && !target.isPassenger() && !target.isVehicle();
    }

    private static boolean safe(ServerLevel level, LivingEntity target, Vec3 feet) {
        if (!Double.isFinite(feet.x) || !Double.isFinite(feet.y) || !Double.isFinite(feet.z)) return false;
        var pos = BlockPos.containing(feet);
        var floor = pos.below();
        var box = target.getBoundingBox().move(feet.subtract(target.position()));
        return !level.isOutsideBuildHeight(pos) && !level.isOutsideBuildHeight(pos.above()) && level.hasChunkAt(floor)
                && level.getWorldBorder().isWithinBounds(box) && level.getBlockState(floor).isFaceSturdy(level,floor,Direction.UP)
                && level.noCollision(target,box) && !level.containsAnyLiquid(box);
    }
}
