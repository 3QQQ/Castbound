package dev.forgebound.progression;

import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import java.util.WeakHashMap;
import java.util.UUID;
import static dev.forgebound.progression.Progression.*;

@EventBusSubscriber(modid=ID)
public final class PathWork {
    private PathWork() {}
    private static final TagKey<Block> ORES=TagKey.create(Registries.BLOCK,ResourceLocation.parse("c:ores"));
    private record Run(UUID item, ResourceLocation world, BlockPos last, Direction facing, int count, long tick, long lamp) {}
    private static final WeakHashMap<ServerPlayer,Run> RUNS=new WeakHashMap<>();
    private record Grade(UUID item,ResourceLocation world,int y,long expires) {}
    private static final WeakHashMap<ServerPlayer,Grade> GRADES=new WeakHashMap<>();

    @SubscribeEvent(priority=EventPriority.HIGH)
    public static void deliberate(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent event) {
        if(!(event.getPlayer() instanceof ServerPlayer player) || !player.isShiftKeyDown() || player.hasInfiniteMaterials())return;
        var tool=player.getMainHandItem();
        var path=Technique.active(player.serverLevel(),tool);
        int tier=path==Technique.LEVELING || path==Technique.TENDING?stage(tool):0;
        if(tier<3)return;
        var level=player.serverLevel();
        var state=event.getState();
        if(path==Technique.TENDING && (state.getBlock() instanceof net.minecraft.world.level.block.CropBlock
                || state.is(net.minecraft.tags.BlockTags.FLOWERS)))event.setCanceled(true);
        if(path==Technique.LEVELING){
            var grade=GRADES.get(player);
            if(grade!=null && grade.item.equals(study(tool).identity()) && grade.world.equals(level.dimension().location())
                    && level.getGameTime()<=grade.expires && event.getPos().getY()!=grade.y)event.setCanceled(true);
        }
    }

    static boolean linked(ServerPlayer player, ItemStack tool, Technique path) {
        return path.linked(player.serverLevel(),tool);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void mined(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer p) || p.hasInfiniteMaterials() || p.isSpectator()
                || miningXP()==0) return;
        var gear=p.getMainHandItem();
        var study=study(gear);
        if(study==null || study(event.getTool())==null || !study.identity().equals(study(event.getTool()).identity())
                || !EquipmentContent.isWorkingGear(gear)) return;
        var level=p.serverLevel();
        var pos=event.getPos();
        var state=event.getState();
        if(state.getDestroySpeed(level,pos)<=0 || !suited(gear,state) || !p.hasCorrectToolForDrops(state,level,pos)) return;
        var route=Technique.active(level,gear);
        boolean extra=workHooks && FieldPractice.extra();
        if(extra && route==Technique.TUNNEL){
            gain(p,gear,miningXP(),Focus.MINER,0);
            return;
        }
        boolean ore=state.is(ORES);
        boolean wood=state.is(BlockTags.LOGS);
        int tier=stage(gear);
        if(route==Technique.LEVELING && !p.isShiftKeyDown() && !extra && tier>=2)
            GRADES.put(p,new Grade(study.identity(),level.dimension().location(),pos.getY(),level.getGameTime()+200+
                    (linked(p,gear,route)?100:0)));
        int points=1;
        boolean collect=false;
        if(route==Technique.TUNNEL && !extra && !ore && !wood) {
            long tick=level.getGameTime();
            var old=RUNS.get(p);
            var world=level.dimension().location();
            boolean same=old!=null && old.item.equals(study.identity()) && old.world.equals(world);
            boolean continuation=same && tick-old.tick<=60 && old.last.distManhattan(pos)<=2
                    && !old.last.equals(pos) && (old.facing==p.getDirection() || tier>=3 && linked(p,gear,route));
            int count=continuation?old.count+1:1;
            long lamp=same?old.lamp:-100;
            if(count>=3) {
                points=2;
                if(tier>=4 && tick-lamp>=60 && light(p,pos))lamp=tick;
            }
            RUNS.put(p,new Run(study.identity(),world,pos.immutable(),p.getDirection(),count,tick,lamp));
        } else if(route==Technique.PROSPECT && ore && !extra) {
            points=3;
            if(tier>0) {
                for(Direction side:Direction.values()) {
                    var next=pos.relative(side);
                    if(!level.hasChunkAt(next) || !level.getBlockState(next).is(state.getBlock())
                            || !level.mayInteract(p,next) || !p.canInteractWithBlock(next,0))continue;
                    var hit=level.clip(new ClipContext(p.getEyePosition(),next.getCenter(),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));
                    if(hit.getType()!=BlockHitResult.Type.BLOCK || !next.equals(hit.getBlockPos()))continue;
                    var at=hit.getLocation();
                    level.sendParticles(p,ParticleTypes.END_ROD,false,at.x,at.y,at.z,2+tier,0.1,0.1,0.1,0.0);
                    if(tier<3)break;
                }
                collect=tier>=4 || tier>=2 && linked(p,gear,route);
            }
        } else if(route==Technique.GATHER || route==Technique.FELL && wood || route==Technique.SORT && !extra) {
            collect=tier>0;
            if(wood && route==Technique.FELL)points=2;
        }
        if(route==Technique.TUNNEL && (ore || wood))RUNS.remove(p);
        if(route==Technique.FELL && wood && !extra && tier>=4 && level.getBlockState(pos.below()).is(BlockTags.DIRT)
                && p.getOffhandItem().is(net.minecraft.tags.ItemTags.SAPLINGS)) {
            placeOffhand(p,pos);
        }
        if(collect && !p.isShiftKeyDown()) {
            double range=1.5+tier+(linked(p,gear,route)?1:0);
            if(p.distanceToSqr(pos.getCenter())<=range*range) {
                for(var drop:event.getDrops()){
                    if(drop.getItem().isEmpty())continue;
                    Vec3 toward=p.getEyePosition().subtract(drop.position()).normalize();
                    drop.setDeltaMovement(toward.scale(0.12*tier));
                    if(tier>=4)drop.setNoPickUpDelay();
                }
            }
        }
        gain(p,gear,miningXP(),Focus.MINER,extra?0:points);
    }

    // Only the actual offhand torch can be placed, using the normal game mode and item checks.
    private static boolean light(ServerPlayer player,BlockPos pos) {
        var level=player.serverLevel();
        var torch=player.getOffhandItem();
        return torch.is(Items.TORCH) && level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK,pos)<8
                && !level.canSeeSky(pos) && placeOffhand(player,pos);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void tunnelSpeed(net.neoforged.neoforge.event.entity.player.PlayerEvent.BreakSpeed event) {
        if(!(event.getEntity() instanceof ServerPlayer p) || event.getPosition().isEmpty())return;
        var tool=p.getMainHandItem();
        var level=p.serverLevel();
        if(Technique.active(level,tool)!=Technique.TUNNEL || !suited(tool,event.getState())
                || event.getState().is(ORES) || event.getState().is(BlockTags.LOGS))return;
        var run=RUNS.get(p);
        int tier=stage(tool);
        if(tier<1 || run==null || run.count<3 || !run.item.equals(study(tool).identity())
                || !run.world.equals(level.dimension().location()) || level.getGameTime()-run.tick>60
                || run.last.distManhattan(event.getPosition().get())>2
                || run.last.equals(event.getPosition().get())
                || run.facing!=p.getDirection() && !(tier>=3 && linked(p,tool,Technique.TUNNEL)))return;
        // Scale the already accepted break speed once, only for this tool and this eligible block.
        event.setNewSpeed(event.getNewSpeed()*(1+FOCUS.mining.get().floatValue()/100*tier/4));
    }

    static boolean placeOffhand(ServerPlayer player,BlockPos pos) {
        var level=player.serverLevel();
        var torch=player.getOffhandItem();
        if(player.isShiftKeyDown() || !level.isEmptyBlock(pos) || !player.canInteractWithBlock(pos,0)
                || !(torch.getItem() instanceof net.minecraft.world.item.BlockItem)
                || level.getBlockState(pos.below()).hasBlockEntity() || player.getCooldowns().isOnCooldown(torch.getItem())
                || !level.mayInteract(player,pos) || !level.mayInteract(player,pos.below())
                || !(level.getBlockState(pos.below()).is(net.minecraft.world.level.block.Blocks.FARMLAND)
                || level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)))return false;
        var hit=new BlockHitResult(Vec3.atBottomCenterOf(pos),Direction.UP,pos.below(),false);
        return player.gameMode.useItemOn(player,level,torch,InteractionHand.OFF_HAND,hit).consumesAction();
    }
}
