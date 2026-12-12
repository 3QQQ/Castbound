package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MaterialBursts {
    private record Meteor(ServerPlayer owner, LivingEntity target, ServerLevel level, Vec3 start, Vec3 end,
                          long arrival, TriggeredMaterialTraits.Applied action) {}
    private static final Map<MinecraftServer,List<Meteor>> METEORS = new WeakHashMap<>();
    private static final Map<ServerPlayer,Stride> STEPS = new WeakHashMap<>();
    private static final String MOMENTUM_READY = "forgebound:material_momentum_ready";

    private record Stride(ServerLevel level, Vec3 at, TraitAction rule, double distance, int resting, long ready) {}

    private MaterialBursts() {}

    static void fall(ServerPlayer player,LivingEntity target,TriggeredMaterialTraits.Applied action) {
        if (!target.isAlive()) return;
        var level = player.serverLevel();
        var end = target.getBoundingBox().getCenter();
        var sky = end.add(0,5,0);
        var ceiling = level.clip(new ClipContext(end,sky,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        var start = ceiling.getType() == HitResult.Type.MISS ? sky : ceiling.getLocation().add(0,-.1,0);
        var scheduled = METEORS.computeIfAbsent(player.server,ignored->new ArrayList<>());
        if (scheduled.size() < 256) scheduled.add(new Meteor(player,target,level,start,end,level.getGameTime()+action.rule().duration(),action));
    }

    @SubscribeEvent public static void meteors(ServerTickEvent.Post event) {
        var pending = METEORS.get(event.getServer());
        if (pending == null) return;
        var impacts = new ArrayList<Meteor>();
        for (var it = pending.iterator(); it.hasNext();) {
            var meteor = it.next();
            var world = meteor.level();
            if (!meteor.owner().isAlive() || meteor.owner().serverLevel() != world || !world.hasChunkAt(BlockPos.containing(meteor.end()))) {
                it.remove();
                continue;
            }
            long remaining = meteor.arrival()-world.getGameTime();
            if (remaining <= 0) {
                it.remove();
                impacts.add(meteor);
            } else {
                var position = meteor.start().lerp(meteor.end(),1-(double)remaining/meteor.action().rule().duration());
                world.sendParticles(ParticleTypes.FLAME,position.x,position.y,position.z,3,.06,.06,.06,.007);
            }
        }
        if (pending.isEmpty()) METEORS.remove(event.getServer());
        for (var meteor : impacts) MaterialAreaCombat.meteor(meteor.owner(),meteor.target(),meteor.end(),meteor.action());
    }

    @SubscribeEvent public static void momentum(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var action = EquippedMaterialTraits.active(player,TraitAction.Kind.MOMENTUM)
                .max(Comparator.comparingDouble(TriggeredMaterialTraits.Applied::amount)
                        .thenComparing(TriggeredMaterialTraits.AREA_ORDER)).orElse(null);
        if (action == null || player.isPassenger() || player.isFallFlying()) { STEPS.remove(player); return; }
        var prior = STEPS.get(player);
        long time = player.serverLevel().getGameTime();
        var world = player.serverLevel();
        var rule = action.rule();
        var position = player.position();
        if (prior == null || prior.level() != world || !prior.rule().equals(rule) || prior.at().distanceToSqr(position) > 9) {
            long ready = prior == null ? player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getLong(MOMENTUM_READY) : prior.ready();
            STEPS.put(player,new Stride(world,position,rule,0,0,ready));
            return;
        }
        if (prior.ready() > time) { STEPS.put(player,new Stride(world,position,rule,0,0,prior.ready())); return; }
        var expected = rule.movement().orElseThrow();
        double distance = position.subtract(prior.at()).horizontalDistance();
        if (distance >= .025) {
            STEPS.put(player,new Stride(world,position,rule,Math.min(expected.distance(),prior.distance()+distance),0,time));
        } else if (prior.resting()+1 < expected.settleTicks()) {
            STEPS.put(player,new Stride(world,position,rule,prior.distance(),prior.resting()+1,time));
        } else {
            boolean charged = prior.distance() >= expected.distance();
            long ready = charged ? time+action.intervalTicks() : time;
            STEPS.put(player,new Stride(world,position,rule,0,0,ready));
            if (charged) {
                var saved = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
                saved.putLong(MOMENTUM_READY,ready);
                player.getPersistentData().put(Player.PERSISTED_NBT_TAG,saved);
                MaterialAreaCombat.retaliate(player,action);
            }
        }
    }
}
