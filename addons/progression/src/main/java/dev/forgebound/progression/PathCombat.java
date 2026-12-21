package dev.forgebound.progression;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentActions;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.GearShotEvent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.*;

import java.util.UUID;
import java.util.WeakHashMap;
import static dev.forgebound.progression.Progression.*;

@EventBusSubscriber(modid=ID)
public final class PathCombat {
    private PathCombat() {}
    private record Window(UUID item,UUID target,long expiry) {
        boolean matches(ServerPlayer p, ItemStack item, LivingEntity victim) {
            var study=study(item);
            return study!=null && study.identity().equals(this.item) && expiry>=p.serverLevel().getGameTime()
                    && target.equals(victim.getUUID());
        }
    }
    private static final WeakHashMap<ServerPlayer,Window> COMBO=new WeakHashMap<>(), PARRY=new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer,Long> LAST_HURT=new WeakHashMap<>(), PROTECTED=new WeakHashMap<>();
    private static final ThreadLocal<Boolean> SHARING=ThreadLocal.withInitial(()->false);
    private static final class MeleeBatch {
        long tick=Long.MIN_VALUE;
        net.minecraft.resources.ResourceLocation dimension;
        final java.util.HashSet<UUID> credited=new java.util.HashSet<>();
    }
    private static final WeakHashMap<ServerPlayer,MeleeBatch> MELEE_BATCHES=new WeakHashMap<>();
    private static boolean enemy(ServerPlayer player,LivingEntity target){
        return player!=target && !player.isAlliedTo(target) && !(target instanceof net.minecraft.world.entity.decoration.ArmorStand);
    }

    private static boolean low(LivingEntity entity){return entity.getHealth()<=entity.getMaxHealth()*0.35f;}

    @SubscribeEvent
    public static void incoming(LivingIncomingDamageEvent event) {
        if (event.getAmount()<=0 || SHARING.get())return;
        var victim=event.getEntity();
        var attack=EquipmentActions.playerAttack(event.getSource());
        if(attack!=null && attack.attacker() instanceof ServerPlayer p && !attack.ranged()
                && !attack.gear().isEmpty() && enemy(p,victim)) {
            var tool=attack.gear();
            double extra=bonus(tool,Focus.COMBAT);
            var parry=PARRY.get(p);
            var shield=p.getOffhandItem();
            if(parry!=null && parry.matches(p,shield,victim) && Technique.active(p.serverLevel(),shield)==Technique.RIPOSTE){
                PARRY.remove(p);
                extra+=stage(shield)*0.05F;
                if(stage(shield)==4)victim.knockback(0.6,p.getX()-victim.getX(),p.getZ()-victim.getZ());
            }
            var path=Technique.active(p.serverLevel(),tool);
            if(path!=null) {
                int tier=stage(tool);
                float fraction=FOCUS.combat.get().floatValue()/100*tier/4;
                if(path==Technique.EXECUTE && low(victim))extra+=fraction*2;
                if(path==Technique.BREACH && COMBO.containsKey(p) && COMBO.get(p).matches(p,tool,victim)
                        && !event.getSource().is(DamageTypeTags.BYPASSES_ARMOR) && EquipmentContent.gearKind(tool)!=ToolKind.RAPIER) {
                    float pierce=Math.min(.5F,tier*.08F);
                    event.addReductionModifier(DamageContainer.Reduction.ARMOR,(c,reduction)->reduction*(1-pierce));
                }
                if(path==Technique.FRENZY && low(p))extra+=fraction*2;
            }
            if(extra>0)event.setAmount((float)(event.getAmount()*(1+SpecializationBalance.offense(tool,false,extra))));
        }
        if(!(victim instanceof ServerPlayer defender) || event.getSource().is(DamageTypeTags.BYPASSES_ARMOR))return;
        var held=defender.getMainHandItem();
        if(low(defender) && Technique.active(defender.serverLevel(),held)==Technique.FRENZY)
            event.setAmount(event.getAmount()*(1+stage(held)*0.025F));
        boolean hostile=event.getSource().getEntity() instanceof LivingEntity aggressor && enemy(defender,aggressor);
        boolean heavy=hostile && event.getAmount()>=defender.getMaxHealth()/4;
        double legacy=EquipmentActions.armor(defender).mapToDouble(stack->bonus(stack,Focus.DEFENSE)).max().orElse(0);
        int tier=heavy && defender.isShiftKeyDown()?best(defender,Technique.BRACE):0;
        double requested=Math.max(legacy,FOCUS.armor.get()/100*tier/4);
        if(requested>0)event.setAmount((float)(event.getAmount()*(1-SpecializationBalance.defense(defender,requested))));
    }

    private static int best(ServerPlayer p,Technique path) {
        return EquipmentActions.armor(p).filter(s->Technique.active(p.serverLevel(),s)==path)
                .mapToInt(Progression::stage).max().orElse(0);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void share(LivingDamageEvent.Pre event) {
        if(SHARING.get() || !(event.getEntity() instanceof ServerPlayer ally) || ally.getTeam()==null
                || ally.isCreative() || event.getNewDamage()<=0 || event.getSource().is(DamageTypeTags.BYPASSES_ARMOR)
                || !(event.getSource().getEntity() instanceof LivingEntity enemy) || !enemy(ally,enemy))return;
        var level=ally.serverLevel();
        long now=level.getGameTime();
        for(var guard:level.getEntitiesOfClass(ServerPlayer.class,ally.getBoundingBox().inflate(4))) {
            if(guard==ally || !ally.isAlliedTo(guard) || !guard.isShiftKeyDown() || !guard.isBlocking()
                    || guard.isSpectator() || guard.isCreative() || !guard.hasLineOfSight(ally)
                    // Vanilla rejects equal damage only during the first half of its hurt timer.
                    // The separate guard cooldown must still allow the paid 15-tick affinity.
                    || PROTECTED.getOrDefault(guard,0L)>now || guard.invulnerableTime>10)continue;
            var shield=guard.getUseItem();
            if(Technique.active(level,shield)!=Technique.PROTECT)continue;
            int tier=stage(shield);
            if(tier==0 || guard.distanceToSqr(ally)>(tier+1)*(tier+1))continue;
            float amount=Math.min(event.getNewDamage()*0.05F*tier,4);
            if(amount<=0 || guard.getHealth()<=amount+1)continue;
            SHARING.set(true);
            try {
                float before=guard.getHealth()+guard.getAbsorptionAmount();
                if(!guard.hurt(guard.damageSources().generic(),amount))continue;
                float paid=Math.min(amount,Math.max(0,before-guard.getHealth()-guard.getAbsorptionAmount()));
                PROTECTED.put(guard,now+(PathWork.linked(guard,shield,Technique.PROTECT)?15:20));
                if(paid<=0)continue;
                event.setNewDamage(event.getNewDamage()-paid);
                if(combatXP()>0)gain(guard,shield,combatXP(),Focus.DEFENSE,2);
                return;
            } finally { SHARING.remove(); }
        }
    }

    static int melee(ForgeboundApi.Melee hit,int xp) {
        var p=hit.player();
        if(xp<=0 || !enemy(p,hit.target()))return 0;
        var tool=hit.tool();
        var path=Technique.active(p.serverLevel(),tool);
        if(path==null)return 0;
        var batch=MELEE_BATCHES.computeIfAbsent(p,player->new MeleeBatch());
        long now=p.serverLevel().getGameTime();
        var dimension=p.serverLevel().dimension().location();
        if(batch.tick!=now || !dimension.equals(batch.dimension)){
            batch.tick=now;
            batch.dimension=dimension;
            batch.credited.clear();
        }
        if(!batch.credited.add(study(tool).identity()))return 0;
        int tier=stage(tool);
        if(CombatArts.hit(hit,path,tier))return 3;
        if(path==Technique.BREACH){
            var prior=COMBO.put(p,new Window(study(tool).identity(),hit.target().getUUID(),
                    p.serverLevel().getGameTime()+30+(PathWork.linked(p,tool,path)?15:0)));
            if(prior!=null && prior.matches(p,tool,hit.target())){
                if(tier==4 && hit.target().isAlive() && hit.target().isBlocking())hit.target().stopUsingItem();
                return 3;
            }
        }
        if(path==Technique.EXECUTE && hit.target().isDeadOrDying()){
            if(tier>=2)p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,10*tier+(PathWork.linked(p,tool,path)?20:0),0));
            if(tier==4){
                p.serverLevel().getEntitiesOfClass(LivingEntity.class,p.getBoundingBox().inflate(6),
                        e->e instanceof net.minecraft.world.entity.monster.Enemy && e.isAlive()
                                && enemy(p,e) && p.hasLineOfSight(e)).stream()
                        .min(java.util.Comparator.comparingDouble(p::distanceToSqr))
                        .ifPresent(next->next.addEffect(new MobEffectInstance(MobEffects.GLOWING,40,0)));
            }
            return 4;
        }
        if(path==Technique.FRENZY && low(p)){
            if(tier>=2)p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,10*tier,0));
            if(tier==4 && hit.target().isDeadOrDying())p.heal(PathWork.linked(p,tool,path)?2:1);
            return 3;
        }
        return 2;
    }

    static int armor(ForgeboundApi.ArmorDamage hit) {
        var p=hit.player();
        if(combatXP()==0 || SHARING.get() || study(hit.armor())==null)return 0;
        var path=Technique.active(p.serverLevel(),hit.armor());
        if(path==null || path.travel())return 0;
        var worn=EquipmentActions.armor(p).filter(s->{
            var active=Technique.active(p.serverLevel(),s);
            return active!=null && !active.travel();
        }).toList();
        if(worn.isEmpty())return 0;
        var history=WEAR.computeIfAbsent(p,k->new Rotation());
        long now=p.serverLevel().getGameTime();
        if(history.tick==now || worn.get(Math.floorMod(history.index,worn.size()))!=hit.armor())return 0;
        history.tick=now;
        history.index++;
        Long last=LAST_HURT.put(p,now);
        int escape=best(p,Technique.ESCAPE);
        if(escape>0 && last!=null && now-last<=40 && now>=history.nextEscape){
            int ticks=EquipmentActions.armor(p).filter(stack->Technique.active(p.serverLevel(),stack)==Technique.ESCAPE
                    && stage(stack)==escape).mapToInt(stack->10*escape+(PathWork.linked(p,stack,Technique.ESCAPE)?10:0))
                    .max().orElse(10*escape);
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,ticks,escape==4?1:0));
            history.nextEscape=now+80;
        }
        return 2;
    }
    private static final class Rotation { long tick=-1,nextEscape; int index; }
    private static final WeakHashMap<ServerPlayer,Rotation> WEAR=new WeakHashMap<>();

    static int block(ForgeboundApi.ShieldBlock hit) {
        var p=hit.player();
        var shield=hit.shield();
        var path=Technique.active(p.serverLevel(),shield);
        if(path==null || combatXP()==0)return 0;
        int tier=stage(shield);
        if(path==Technique.SCREENING && CombatArts.screen(hit,tier))return 3;
        if(path==Technique.RIPOSTE && tier>0 && p.getTicksUsingItem()<=5+tier
                && hit.source().isPresent() && hit.source().get().getEntity() instanceof LivingEntity attacker && enemy(p,attacker)){
            PARRY.put(p,new Window(study(shield).identity(),attacker.getUUID(),
                    p.serverLevel().getGameTime()+10+5*tier+(PathWork.linked(p,shield,path)?5:0)));
            p.displayClientMessage(path.text("ready"),true);
            return 3;
        }
        return 2;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void wall(LivingShieldBlockEvent event) {
        if(!event.getBlocked() || event.getBlockedDamage()<=0 || !(event.getEntity() instanceof ServerPlayer p))return;
        var tool=p.getUseItem();
        if(Technique.active(p.serverLevel(),tool)==Technique.WALL && p.isShiftKeyDown()){
            int tier=stage(tool);
            if(tier>0)event.setBlockedDamage(event.getBlockedDamage()*(1+FOCUS.shield.get().floatValue()/100*tier/4));
        }
    }

    @SubscribeEvent
    public static void steady(LivingKnockBackEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || !p.isShiftKeyDown())return;
        double reduction=EquipmentActions.armor(p).filter(s->Technique.active(p.serverLevel(),s)==Technique.BRACE)
                .mapToDouble(s->braceKnockback(p,s,Technique.BRACE)).max().orElse(0);
        var shield=p.getUseItem();
        if(p.isBlocking() && Technique.active(p.serverLevel(),shield)==Technique.WALL)
            reduction=Math.max(reduction,braceKnockback(p,shield,Technique.WALL));
        if(reduction>0)event.setStrength((float)(event.getStrength()*(1-reduction)));
    }

    private static double braceKnockback(ServerPlayer player,ItemStack stack,Technique path) {
        int tier=stage(stack);
        return tier*(PathWork.linked(player,stack,path)?.225:.20);
    }

    private record Shot(UUID owner,UUID item,Vec3 start,long tick,ItemStack carried,boolean linked,
                        net.minecraft.resources.ResourceLocation dimension) {}
    private static final WeakHashMap<AbstractArrow,Shot> SHOTS=new WeakHashMap<>();
    private record Volley(UUID owner, UUID item, long tick) {}
    private static final com.google.common.cache.Cache<Volley,Boolean> CREDIT=com.google.common.cache.CacheBuilder.newBuilder()
            .maximumSize(8192).expireAfterWrite(5,java.util.concurrent.TimeUnit.MINUTES).build();

    static void fired(ServerPlayer player,GearShotEvent event){
        var gear=event.gear();
        var path=Technique.active(player.serverLevel(),gear);
        if(path==null || !path.projectile())return;
        boolean paired=path.linked(player.serverLevel(),gear) || path.linked(player.serverLevel(),event.ammunition());
        if(path==Technique.LOADOUT)CombatArts.rememberLoadout(player,gear,event.ammunition(),paired);
        var kind=EquipmentContent.gearKind(gear);
        boolean thrown=kind!=ToolKind.SHORTBOW && kind!=ToolKind.LONGBOW && kind!=ToolKind.CROSSBOW;
        SHOTS.put(event.projectile(),new Shot(player.getUUID(),study(gear).identity(),player.position(),
                player.serverLevel().getGameTime(),thrown?gear:ItemStack.EMPTY,paired,player.serverLevel().dimension().location()));
    }

    @SubscribeEvent
    public static void impact(LivingDamageEvent.Post event){
        if(event.getNewDamage()<=0 || !(event.getSource().getDirectEntity() instanceof AbstractArrow arrow)
                || !(event.getSource().getEntity() instanceof ServerPlayer p) || !enemy(p,event.getEntity()))return;
        var shot=SHOTS.remove(arrow);
        if(shot==null || !shot.owner.equals(p.getUUID()) || !shot.dimension.equals(p.serverLevel().dimension().location()))return;
        var gear=shot.carried;
        if(gear.isEmpty()){
            var inv=p.getInventory();
            for(int i=0;i<inv.getContainerSize();i++){
                var candidate=inv.getItem(i);
                var active=study(candidate);
                if(active!=null && active.identity().equals(shot.item)){
                    if(!gear.isEmpty())return;
                    gear=candidate;
                }
            }
        }
        var level=p.serverLevel();
        var selected=study(gear);
        if(selected==null || !selected.identity().equals(shot.item))return;
        var path=Technique.active(level,gear);
        if(path==null || !path.projectile())return;
        if(CREDIT.asMap().putIfAbsent(new Volley(shot.owner,shot.item,shot.tick),true)!=null)return;
        var target=event.getEntity();
        int tier=stage(gear);
        boolean far=target.position().distanceToSqr(shot.start)>=144;
        if(tier>0 && path==Technique.MARKSMAN && far){
            target.addEffect(new MobEffectInstance(MobEffects.GLOWING,20*tier+(shot.linked?20:0),0));
            if(tier==4) p.displayClientMessage(path.text("ready"),true);
        }else if(tier>0 && path==Technique.PIN && !far){
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,5*tier+(shot.linked?5:0),tier==4?1:0));
            if(tier==4 && target.isSprinting())target.setSprinting(false);
        }
        boolean skilled=path==Technique.MARKSMAN ? far : path==Technique.PIN ? !far :
                CombatArts.shot(p,gear,path,target,tier,shot.start,shot.linked);
        int xp=combatExperience(p,gear,target,event.getNewDamage());
        if(xp>0)gain(p,gear,xp,Focus.COMBAT,skilled?3:2);
    }
}
