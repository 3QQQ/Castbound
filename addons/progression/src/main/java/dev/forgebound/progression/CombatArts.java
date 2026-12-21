package dev.forgebound.progression;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.UUID;
import java.util.WeakHashMap;

import static dev.forgebound.progression.Progression.*;

/** Only transient, server-owned combat timing. A new selection or dimension invalidates the old window. */
@EventBusSubscriber(modid=ID)
public final class CombatArts {
    private CombatArts() {}

    private record Window(UUID study, ResourceLocation dimension, UUID target, long tick, boolean linked) {}
    private static final WeakHashMap<ServerPlayer,EnumMap<Technique,Window>> WINDOWS=new WeakHashMap<>();

    private record BoltMemory(UUID identity,ResourceLocation dimension,long expires,
                              java.util.List<ResourceLocation> materials) {}
    private static final WeakHashMap<ServerPlayer,BoltMemory> BOLTS=new WeakHashMap<>();

    static void rememberLoadout(ServerPlayer player,ItemStack launcher,ItemStack ammunition,boolean linked) {
        if(!eligible(player) || stage(launcher)<1 || EquipmentContent.gearKind(ammunition)!=dev.forgebound.equipment.ToolKind.BOLT)return;
        var level=player.serverLevel();
        int tier=stage(launcher);
        var materials=EquipmentContent.gearMaterials(ammunition);
        if(!materials.isEmpty())BOLTS.put(player,new BoltMemory(study(launcher).identity(),level.dimension().location(),
                level.getGameTime()+200L*tier+(linked?200:0),java.util.List.copyOf(materials)));
    }
    static java.util.List<ResourceLocation> loadout(ServerPlayer player,ItemStack launcher) {
        if(Technique.active(player.serverLevel(),launcher)!=Technique.LOADOUT || stage(launcher)<1)return null;
        var memory=BOLTS.get(player);
        return memory!=null && memory.identity.equals(study(launcher).identity())
                && memory.dimension.equals(player.serverLevel().dimension().location())
                && memory.expires>=player.serverLevel().getGameTime()?memory.materials:null;
    }

    private static Window last(ServerPlayer p,ItemStack gear,Technique path,int timeout) {
        var table=WINDOWS.get(p);
        var entry=table==null?null:table.get(path);
        if(entry==null || study(gear)==null || !study(gear).identity().equals(entry.study)
                || !entry.dimension.equals(p.serverLevel().dimension().location()))return null;
        long elapsed=p.serverLevel().getGameTime()-entry.tick;
        return elapsed>=0 && elapsed<=timeout?entry:null;
    }

    private static void remember(ServerPlayer player,ItemStack gear,Technique path,LivingEntity target) {
        remember(player,gear,path,target,false);
    }

    private static void remember(ServerPlayer player,ItemStack gear,Technique path,LivingEntity target,boolean linked) {
        var level=player.serverLevel();
        WINDOWS.computeIfAbsent(player,key->new EnumMap<>(Technique.class)).put(path,
                new Window(study(gear).identity(),level.dimension().location(),target.getUUID(),level.getGameTime(),linked));
    }

    private static void brake(ServerPlayer p,double fraction) {
        var velocity=p.getDeltaMovement();
        p.setDeltaMovement(velocity.multiply(1-fraction,1,1-fraction));
        p.hurtMarked=true;
    }

    private static void slow(LivingEntity victim,int ticks,int amplifier) {
        victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,ticks,amplifier));
    }

    private static void speed(ServerPlayer p,int ticks) {
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,ticks,0));
    }

    private static boolean eligible(ServerPlayer p) {
        return !p.hasInfiniteMaterials() && !p.isSpectator() && p.isAlive()
                && !(p instanceof net.neoforged.neoforge.common.util.FakePlayer);
    }

    private static boolean chain(ServerPlayer p,ItemStack gear,Technique path,LivingEntity target,int ticks,boolean same) {
        var previous=last(p,gear,path,ticks);
        if(previous!=null && previous.tick==p.serverLevel().getGameTime())return false;
        remember(p,gear,path,target);
        return previous!=null && same==previous.target.equals(target.getUUID());
    }

    static boolean hit(ForgeboundApi.Melee action,Technique path,int tier) {
        if(tier==0 || !eligible(action.player()))return false;
        if(!action.target().isAlive() && path!=Technique.SWEEP && path!=Technique.LUNGE && path!=Technique.RETREAT)return false;
        var p=action.player();
        var gear=action.tool();
        var enemy=action.target();
        var level=p.serverLevel();
        if(path==Technique.DRAWKNIFE){
            var mark=last(p,gear,path,60+tier*5+(path.linked(level,gear)?20:0));
            if(mark==null || !mark.target.equals(enemy.getUUID()))return false;
            WINDOWS.get(p).remove(path);
            slow(enemy,8*tier,tier==4?1:0);
            if(tier>=3)enemy.setSprinting(false);
            return true;
        }
        if(!switch(path){
            case SWEEP,LUNGE,RETREAT,INTERCEPT,DUEL,DRIVE -> true;
            default -> false;
        })return false;
        int link=path.linked(level,gear)?1:0;
        int cooldown=20-tier*2-link*2;
        if(path==Technique.RETREAT || path==Technique.DUEL) {
            if(!chain(p,gear,path,enemy,20+tier*5+10*link,true))return false;
            if(path==Technique.RETREAT){
                if(!p.isShiftKeyDown() || !p.onGround())return false;
                var back=p.getLookAngle().multiply(-1,0,-1).normalize().scale(.17+.075*tier);
                p.setDeltaMovement(back.x,p.getDeltaMovement().y,back.z);
                p.hurtMarked=true;
                if(tier==4)p.setSprinting(false);
            }else{
                slow(enemy,6+tier*4,tier==4?1:0);
                if(tier>=3)enemy.setSprinting(false);
            }
            WINDOWS.get(p).remove(path);
            return true;
        }
        if(last(p,gear,path,cooldown)!=null)return false;
        var delta=enemy.position().subtract(p.position()).multiply(1,0,1);
        if(delta.lengthSqr()<0.0001)return false;
        var forward=delta.normalize();
        var right=new Vec3(-forward.z,0,forward.x);
        switch(path) {
            case SWEEP -> {
                // Only move nearby living hostiles in front, never replay damage or a hit callback.
                var neighbours=level.getEntitiesOfClass(LivingEntity.class,enemy.getBoundingBox().inflate(2.5),
                        e->e!=enemy && e!=p && e instanceof Enemy && e.isAlive() && !p.isAlliedTo(e)
                                && e.position().subtract(p.position()).dot(forward)>0 && p.distanceToSqr(e)<=16
                                && p.hasLineOfSight(e));
                if(neighbours.isEmpty())return false;
                neighbours.sort(Comparator.comparingDouble(e->e.distanceToSqr(enemy)));
                for(int i=0;i<Math.min(tier,neighbours.size());i++){
                    var e=neighbours.get(i);
                    double side=e.position().subtract(enemy.position()).dot(right)<0?-1:1;
                    e.knockback(.18+tier*.06,-right.x*side,-right.z*side);
                }
            }
            case LUNGE -> {
                if(!p.isSprinting() && p.onGround())return false;
                brake(p,.25*tier);
                if(tier>=3)p.setSprinting(false);
                if(tier==4)enemy.setSprinting(false);
            }
            case INTERCEPT -> {
                if(!enemy.isSprinting() && enemy.getDeltaMovement().dot(forward)>=-.03)return false;
                enemy.setSprinting(false);
                enemy.knockback(.12+tier*.075,-forward.x,-forward.z);
                if(tier>=3)slow(enemy,4*tier,0);
            }
            case DRIVE -> {
                if(!p.isShiftKeyDown())return false;
                double side=p.getLookAngle().dot(right)<0?-1:1;
                enemy.knockback(.16+tier*.11,-right.x*side,-right.z*side);
                if(tier==4)enemy.setSprinting(false);
            }
            default -> {return false;}
        }
        remember(p,gear,path,enemy);
        return true;
    }

    static boolean shot(ServerPlayer p,ItemStack gear,Technique path,LivingEntity target,int tier,Vec3 start,boolean linked) {
        if(tier==0 || !eligible(p))return false;
        int window=tier*5+20+(linked?10:0);
        double distance=target.position().distanceTo(start);
        switch(path) {
            case DRAWKNIFE -> {
                remember(p,gear,path,target);
                p.displayClientMessage(path.text("ready"),true);
            }
            case SUPPRESS -> {
                if(last(p,gear,path,20)!=null)return false;
                remember(p,gear,path,target);
                slow(target,tier*8+(linked?10:0),tier>=3?1:0);
                if(tier>=2)target.setSprinting(false);
                if(tier>=4)target.addEffect(new MobEffectInstance(MobEffects.GLOWING,40,0));
            }
            case LOADOUT -> {
                return loadout(p,gear)!=null;
            }
            case QUICKDRAW -> {
                if(distance>=12)return false;
                remember(p,gear,path,target,linked);
                p.displayClientMessage(path.text("ready"),true);
            }
            case RANGEFINDER -> {
                long blocks=Math.round(distance);
                long height=Math.round(target.getY()-start.y);
                p.displayClientMessage(tier>=2 ? Component.translatable(ID+".range_both",blocks,height)
                        : Component.translatable(ID+".range",blocks),true);
                if(tier>=3 && distance>=12)target.addEffect(new MobEffectInstance(MobEffects.GLOWING,window,0));
                if(tier==4 && distance>=12 && target.isSprinting())target.setSprinting(false);
                return distance>=12;
            }
            case PURSUIT,FLANK -> {
                boolean same=path==Technique.PURSUIT;
                if(!chain(p,gear,path,target,window,same))return false;
                if(same){
                    slow(target,tier*6,tier==4?1:0);
                    if(tier>=3)target.setSprinting(false);
                }else{
                    speed(p,tier*7);
                    if(tier>=3)target.addEffect(new MobEffectInstance(MobEffects.GLOWING,5*tier,0));
                    if(tier==4)target.setSprinting(false);
                }
                WINDOWS.get(p).remove(path);
            }
            default -> {return false;}
        }
        return true;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void fasterDraw(LivingEntityUseItemEvent.Tick event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || event.getDuration()<=1 || !eligible(p))return;
        var gear=event.getItem();
        if(study(gear)==null || study(gear).path()!=Technique.QUICKDRAW || gear!=p.getUseItem())return;
        int tier=stage(gear);
        var shot=last(p,gear,Technique.QUICKDRAW,40);
        if(tier<1 || shot==null
                || Technique.active(p.serverLevel(),gear)!=Technique.QUICKDRAW)return;
        WINDOWS.get(p).remove(Technique.QUICKDRAW);
        int extra=tier+(shot.linked?1:0);
        event.setDuration(Math.max(1,event.getDuration()-SpecializationBalance.drawReduction(gear,p,extra)));
    }

    static boolean screen(ForgeboundApi.ShieldBlock block,int tier) {
        if(tier<1 || block.source().isEmpty() || !eligible(block.player()))return false;
        var source=block.source().get();
        var p=block.player();
        if(!source.is(DamageTypeTags.IS_PROJECTILE) || !(source.getEntity() instanceof LivingEntity shooter)
                || shooter==p || p.isAlliedTo(shooter) || !p.hasLineOfSight(shooter)
                || last(p,block.shield(),Technique.SCREENING,20)!=null)return false;
        remember(p,block.shield(),Technique.SCREENING,shooter);
        shooter.addEffect(new MobEffectInstance(MobEffects.GLOWING,10*tier+
                (Technique.SCREENING.linked(p.serverLevel(),block.shield())?10:0),0));
        if(tier>=3)speed(p,5*tier);
        if(tier==4)shooter.setSprinting(false);
        return true;
    }

    @SubscribeEvent
    public static void hurt(LivingDamageEvent.Post event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || !eligible(p) || !(event.getNewDamage()>0)
                || !(event.getSource().getEntity() instanceof LivingEntity foe) || foe==p || p.isAlliedTo(foe)
                || event.getSource().is(DamageTypeTags.BYPASSES_ARMOR))return;
        var level=p.serverLevel();
        var hat=p.getItemBySlot(EquipmentSlot.HEAD);
        if(event.getSource().is(DamageTypeTags.IS_PROJECTILE) && Technique.active(level,hat)==Technique.SENTRY
                && last(p,hat,Technique.SENTRY,20)==null) {
            int tier=stage(hat);
            if(tier>0){
                remember(p,hat,Technique.SENTRY,foe);
                var from=foe.position().subtract(p.position()).normalize();
                var at=p.getEyePosition().add(from.scale(1.3));
                level.sendParticles(p,ParticleTypes.END_ROD,false,at.x,at.y,at.z,3+tier,.08,.08,.08,0);
                if(tier>=2)p.displayClientMessage(Component.translatable(ID+".range",Math.round(p.distanceTo(foe))),true);
                if(tier>=3 && p.hasLineOfSight(foe))foe.addEffect(new MobEffectInstance(MobEffects.GLOWING,
                        tier*6+(Technique.SENTRY.linked(level,hat)?10:0),0));
            }
        }
        var chest=p.getItemBySlot(EquipmentSlot.CHEST);
        if(event.getNewDamage()>=p.getMaxHealth()/4 && Technique.active(level,chest)==Technique.RALLY
                && last(p,chest,Technique.RALLY,100)==null) {
            int tier=stage(chest);
            if(tier>0){
                remember(p,chest,Technique.RALLY,foe);
                int ticks=tier*8+(Technique.RALLY.linked(level,chest)?10:0);
                speed(p,ticks);
                if(p.getTeam()!=null)for(var friend:level.getEntitiesOfClass(ServerPlayer.class,p.getBoundingBox().inflate(2+tier),
                        f->f!=p && !f.isSpectator() && p.isAlliedTo(f) && p.hasLineOfSight(f)))speed(friend,ticks);
            }
        }
        var legs=p.getItemBySlot(EquipmentSlot.LEGS);
        if(Technique.active(level,legs)==Technique.SIDESTEP && last(p,legs,Technique.SIDESTEP,35)==null) {
            int tier=stage(legs);
            var lateral=Vec3.directionFromRotation(0,p.getYRot()-90);
            double direction=p.getKnownMovement().dot(lateral);
            if(Math.abs(direction)<=.01)direction=p.xxa;
            if(tier>0 && Math.abs(direction)>.01 && p.onGround()) {
                var side=lateral.scale(Math.signum(direction)*(.14+tier*.06));
                p.setDeltaMovement(side.x,p.getDeltaMovement().y,side.z);
                p.hurtMarked=true;
                remember(p,legs,Technique.SIDESTEP,foe);
                if(tier>=3)speed(p,10+(Technique.SIDESTEP.linked(level,legs)?10:0));
            }
        }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void land(LivingFallEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || !eligible(p) || event.getDistance()<3
                || !p.isShiftKeyDown() || p.isFallFlying() || p.isPassenger())return;
        var boots=p.getItemBySlot(EquipmentSlot.FEET);
        if(Technique.active(p.serverLevel(),boots)!=Technique.LANDING || last(p,boots,Technique.LANDING,20)!=null)return;
        int tier=stage(boots);
        if(tier>0){
            brake(p,tier*.25);
            if(tier>=3)speed(p,10+(Technique.LANDING.linked(p.serverLevel(),boots)?10:0));
        }
        remember(p,boots,Technique.LANDING,p);
        if(combatXP()>0)gain(p,boots,0,Focus.DEFENSE,1);
    }
}
