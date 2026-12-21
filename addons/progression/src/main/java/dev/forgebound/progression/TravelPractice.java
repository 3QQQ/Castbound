package dev.forgebound.progression;

import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;

import java.util.EnumMap;
import java.util.WeakHashMap;

import static dev.forgebound.progression.Progression.*;

@EventBusSubscriber(modid=ID)
public final class TravelPractice {
    private TravelPractice() {}

    private static final class Journey {
        ItemStack gear;
        java.util.UUID studyId;
        ResourceLocation dimension;
        Vec3 previous;
        BlockPos waypoint;
        final java.util.LinkedHashSet<BlockPos> visited=new java.util.LinkedHashSet<>();
        long time, nextAward, nextEffect;
        boolean wet, grounded, crouching;
    }

    private static final WeakHashMap<ServerPlayer,EnumMap<EquipmentSlot,Journey>> JOURNEYS=new WeakHashMap<>();
    private static final EquipmentSlot[] SLOTS={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};

    private static boolean eligible(ServerPlayer player) {
        return player.isAlive() && !player.hasInfiniteMaterials() && !player.isSpectator()
                && !player.isPassenger() && !(player instanceof net.neoforged.neoforge.common.util.FakePlayer);
    }

    private static boolean traveler(ItemStack gear) {
        var id=EquipmentContent.gearDefinition(gear);
        return id!=null && id.getNamespace().equals("forgebound")
                && (id.getPath().equals("travel_goggles") || id.getPath().equals("travel_vest")
                || id.getPath().equals("travel_wings") || id.getPath().equals("travel_boots"))
                && EquipmentContent.isWorkingGear(gear);
    }

    @SubscribeEvent
    public static void step(PlayerTickEvent.Post event) {
        if(!(event.getEntity() instanceof ServerPlayer player) || !eligible(player))return;
        long now=player.serverLevel().getGameTime();
        if(now%10!=0)return;
        var journeys=JOURNEYS.computeIfAbsent(player,key->new EnumMap<>(EquipmentSlot.class));
        for(var slot:SLOTS){
            var gear=player.getItemBySlot(slot);
            if(!traveler(gear)){journeys.remove(slot);continue;}
            var path=Technique.active(player.serverLevel(),gear);
            if(path!=null && !path.travel()){journeys.remove(slot);continue;}
            var state=journeys.computeIfAbsent(slot,key->new Journey());
            walk(player,gear,path,state,now);
        }
    }

    private static void walk(ServerPlayer player,ItemStack gear,Technique path,Journey state,long now) {
        var level=player.serverLevel();
        Vec3 position=player.position();
        boolean wet=player.isInWater(), grounded=player.onGround(), crouching=player.isShiftKeyDown();
        var selected=study(gear);
        var identity=selected==null?null:selected.identity();
        if(state.gear!=gear || !java.util.Objects.equals(state.studyId,identity)
                || !level.dimension().location().equals(state.dimension) || state.previous==null
                || now-state.time>30 || now<state.time){
            state.gear=gear;
            state.studyId=identity;
            state.visited.clear();
            state.dimension=level.dimension().location();
            state.previous=position;
            state.waypoint=player.blockPosition();
            state.time=now;
            state.wet=wet;
            state.grounded=grounded;
            state.crouching=crouching;
            state.nextAward=now+120;
            return;
        }
        Vec3 movement=position.subtract(state.previous);
        boolean real=movement.lengthSqr()>=.25 && movement.lengthSqr()<=100;
        int tier=path==null?0:stage(gear);
        boolean linked=tier>0 && path.linked(level,gear);
        if(!real && movement.lengthSqr()>100)state.waypoint=player.blockPosition();
        boolean trained=false;
        if(path!=null)switch(path){
            case TRAIL -> {
                if(state.waypoint==null || player.blockPosition().distSqr(state.waypoint)>144*tier*tier+144) {
                    if(real){state.waypoint=BlockPos.containing(state.previous);trained=true;}
                }
                if(tier>0 && crouching && !real && state.waypoint!=null && now>=state.nextEffect) {
                    var direction=Vec3.atCenterOf(state.waypoint).subtract(player.getEyePosition()).normalize();
                    var at=player.getEyePosition().add(direction.scale(1.5));
                    level.sendParticles(player,ParticleTypes.END_ROD,false,at.x,at.y,at.z,3+tier,.05,.05,.05,0);
                    if(tier>=2)player.displayClientMessage(Component.translatable(ID+".trail_distance",
                            Math.round(player.position().distanceTo(Vec3.atCenterOf(state.waypoint)))),true);
                    state.nextEffect=now+(linked?20:30);
                }
            }
            case NIGHTWATCH -> trained=real && !level.canSeeSky(player.blockPosition())
                    && level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,player.blockPosition())<8;
            case STEALTH -> {
                trained=real && crouching;
                if(tier>0 && state.crouching && !crouching && real && now>=state.nextEffect){
                    player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,8*tier+(linked?10:0),0));
                    state.nextEffect=now+80;
                }
            }
            case SWIMMER,WADING -> {
                trained=real && wet;
                if(path==Technique.WADING && linked && real && level.getFluidState(player.blockPosition().below())
                        .is(net.minecraft.tags.FluidTags.WATER))trained=true;
                if(tier>0 && state.wet && !wet && real && grounded && now>=state.nextEffect){
                    player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,10*tier+(linked?10:0),0));
                    state.nextEffect=now+80;
                }
                if(path==Technique.SWIMMER && tier>=2 && real && wet && player.isSwimming()
                        && player.isSprinting() && now>=state.nextEffect){
                    var direction=player.getLookAngle().multiply(1,0,1).normalize();
                    if(direction.lengthSqr()>0){
                        player.push(direction.x*(.06*tier),0,direction.z*(.06*tier));
                        player.hurtMarked=true;
                        state.nextEffect=now+(linked?60:80);
                    }
                }
            }
            case DESCENT -> {
                trained=real && !grounded && movement.y<-.35;
                if(tier>0 && trained && crouching && !player.isFallFlying() && !wet && now>=state.nextEffect){
                    brake(player,Math.min(1,.15*tier+(linked?.1:0)));
                    state.nextEffect=now+10;
                }
            }
            case TOUCHDOWN -> {
                trained=!state.grounded && grounded && real;
                if(tier>0 && trained && crouching && now>=state.nextEffect){
                    brake(player,.25*tier);
                    if(linked && tier>=3)player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,20,0));
                    state.nextEffect=now+40;
                }
            }
            case STEPPER -> {
                trained=grounded && real && movement.y>=.4 && movement.y<=1.5;
                if(tier>0 && trained && now>=state.nextEffect){
                    if(tier>=3 && crouching)brake(player,tier*.25);
                    player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,8*tier+(linked?10:0),0));
                    state.nextEffect=now+60;
                }
            }
            default -> {}
        }
        else trained=real && (grounded || wet);
        // At most one award per six seconds per equipped piece; idle motion and teleports never award.
        var cell=new BlockPos(Math.floorDiv(player.getBlockX(),4),Math.floorDiv(player.getBlockY(),4),Math.floorDiv(player.getBlockZ(),4));
        if(trained && now>=state.nextAward && combatXP()>0 && state.visited.add(cell)){
            if(state.visited.size()>32)state.visited.remove(state.visited.iterator().next());
            state.nextAward=now+120;
            gain(player,gear,1,Focus.DEFENSE,path==null?0:2);
        }
        state.previous=position;
        state.time=now;
        state.wet=wet;
        state.grounded=grounded;
        state.crouching=crouching;
    }

    @SubscribeEvent
    public static void illuminate(BlockDropsEvent event) {
        if(!(event.getBreaker() instanceof ServerPlayer player) || !eligible(player))return;
        var goggles=player.getItemBySlot(EquipmentSlot.HEAD);
        var level=player.serverLevel();
        if(Technique.active(level,goggles)!=Technique.NIGHTWATCH)return;
        int tier=stage(goggles);
        if(tier<4 && !(tier>=3 && Technique.NIGHTWATCH.linked(level,goggles)))return;
        var pos=event.getPos();
        if(!level.canSeeSky(pos) && level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,pos)<8
                && player.getOffhandItem().is(Items.TORCH))PathWork.placeOffhand(player,pos);
    }

    private static void brake(ServerPlayer player,double fraction) {
        var movement=player.getDeltaMovement();
        player.setDeltaMovement(movement.multiply(1-fraction,1,1-fraction));
        player.hurtMarked=true;
    }

    @SubscribeEvent
    public static void landing(LivingFallEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player) || !eligible(player) || !player.isShiftKeyDown()
                || event.getDistance()<3 || player.isFallFlying())return;
        var gear=player.getItemBySlot(EquipmentSlot.LEGS);
        if(Technique.active(player.serverLevel(),gear)!=Technique.TOUCHDOWN)return;
        int tier=stage(gear);
        if(tier>0)brake(player,tier*.25);
    }
}
