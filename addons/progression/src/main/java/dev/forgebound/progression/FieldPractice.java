package dev.forgebound.progression;

import dev.forgebound.agriculture.Agriculture;
import dev.forgebound.equipment.WorkshopWork;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.NeoForge;
import java.util.UUID;
import java.util.WeakHashMap;

import static dev.forgebound.progression.Progression.*;

/** Only linked on cores providing WorkshopWork. The original crop action owns seed payment and wear. */
final class FieldPractice {
    private record Last(UUID id, ResourceLocation world, long time, Direction row, Block crop) {}
    private static final WeakHashMap<ServerPlayer,Last> LAST=new WeakHashMap<>();
    static void register() {
        NeoForge.EVENT_BUS.addListener(FieldPractice::field);
        NeoForge.EVENT_BUS.addListener(FieldPractice::area);
        NeoForge.EVENT_BUS.addListener(FieldPractice::finish);
        NeoForge.EVENT_BUS.addListener(FieldPractice::carve);
        NeoForge.EVENT_BUS.addListener(FieldPractice::stripSample);
        if(Progression.extendedWorkHooks) {
            NeoForge.EVENT_BUS.addListener(FieldPractice::pattern);
            NeoForge.EVENT_BUS.addListener(FieldPractice::ammo);
        }
    }
    static boolean extra(){return WorkshopWork.extraBreak();}
    static boolean ready(ItemStack tool){return Agriculture.trained(tool);}

    private static void ammo(WorkshopWork.Ammo plan) {
        var remembered=CombatArts.loadout(plan.player,plan.launcher);
        if(remembered!=null)plan.prefer(bolt->remembered.equals(dev.forgebound.equipment.EquipmentContent.gearMaterials(bolt)));
    }

    private static void pattern(WorkshopWork.Carve plan) {
        if(Technique.active(plan.player.serverLevel(),plan.tool)!=Technique.PATTERN || stage(plan.tool)<3
                || !plan.player.isShiftKeyDown())return;
        if(plan.player.getOffhandItem().getItem() instanceof net.minecraft.world.item.BlockItem sample
                && plan.result!=sample.getBlock())plan.decline();
    }

    private static void stripSample(dev.forgebound.equipment.ResolvedBlockUseEvent use) {
        var event=use.interaction();
        if(event.isCanceled() || !(event.getEntity() instanceof ServerPlayer p) || !p.isShiftKeyDown()
                || p.hasInfiniteMaterials() || event.getHand()!=net.minecraft.world.InteractionHand.MAIN_HAND)return;
        var gear=p.getMainHandItem();
        if(Technique.active(p.serverLevel(),gear)!=Technique.STRIPWOOD || stage(gear)<4)return;
        var state=p.serverLevel().getBlockState(event.getPos());
        if(!state.is(net.minecraft.tags.BlockTags.LOGS))return;
        if(p.getOffhandItem().getItem() instanceof net.minecraft.world.item.BlockItem sample
                && sample.getBlock().defaultBlockState().is(net.minecraft.tags.BlockTags.LOGS) && !state.is(sample.getBlock())){
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    private static void carve(net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Start event) {
        if(!(event.getEntity() instanceof ServerPlayer player) || event.getDuration()<=1
                || dev.forgebound.equipment.EquipmentContent.gearKind(event.getItem())!=dev.forgebound.equipment.ToolKind.CHISEL)return;
        var last=LAST.get(player);
        var study=study(event.getItem());
        if(study==null || last==null || !last.id.equals(study.identity())
                || !last.world.equals(player.serverLevel().dimension().location())
                || player.serverLevel().getGameTime()-last.time>60
                || Technique.active(player.serverLevel(),event.getItem())!=Technique.ARTISAN)return;
        int rank=stage(event.getItem());
        if(rank>=2)event.setDuration(Math.max(1,event.getDuration()-Math.min(rank,event.getDuration()/4)));
    }

    private static void finish(WorkshopWork.Finish action) {
        var p=action.player;
        var tool=action.tool;
        if(miningXP()==0 || p instanceof net.neoforged.neoforge.common.util.FakePlayer || Technique.field(tool))return;
        var level=p.serverLevel();
        var style=Technique.active(level,tool);
        int tier=style==null?0:stage(tool);
        int points=1;
        if(style==Technique.CULTIVATE && action.original.is(net.minecraft.world.level.block.Blocks.FARMLAND)){
            if(tier>0) {
                var center=action.center.above().getCenter();
                level.sendParticles(p,net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,false,
                        center.x,center.y,center.z,1+tier,0.1,0.1,0.1,0);
            }
            if(tier>=2 && p.getMainHandItem()==tool && p.getOffhandItem().getItem() instanceof net.minecraft.world.item.BlockItem item
                    && item.getBlock() instanceof net.minecraft.world.level.block.CropBlock
                    && PathWork.placeOffhand(p,action.center.above())){
                points=2;
                if(tier>=3)p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED,
                        (tier==4?40:20)+(PathWork.linked(p,tool,style)?10:0),0));
            }
        }else if(style==Technique.FLOCK && tier>0 && action.task==WorkshopWork.Finish.Task.SHEAR){
            int shown=0;
            for(var target:level.getEntitiesOfClass(net.minecraft.world.entity.animal.Sheep.class,p.getBoundingBox().inflate(2+tier))){
                if(target.isSheared() || target.isBaby() || !p.hasLineOfSight(target))continue;
                var at=target.position();
                level.sendParticles(p,net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,false,
                        at.x,target.getEyeY()+0.4,at.z,5,0.12,0.1,0.12,0);
                if(++shown>=tier)break;
            }
            if(tier>=3 && shown>0)p.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED,10*tier+(PathWork.linked(p,tool,style)?10:0),0));
        }else if(style==Technique.STRIPWOOD && tier>0 && action.task==WorkshopWork.Finish.Task.SURFACE
                && action.original.is(net.minecraft.tags.BlockTags.LOGS)){
            var center=action.center.getCenter();
            for(var direction:Direction.values()){
                var at=action.center.relative(direction);
                if(!level.hasChunkAt(at) || !level.getBlockState(at).is(net.minecraft.tags.BlockTags.LOGS)
                        || level.getBlockState(at).is(action.original.getBlock()) || !p.canInteractWithBlock(at,0))continue;
                var edge=at.getCenter();
                level.sendParticles(p,net.minecraft.core.particles.ParticleTypes.END_ROD,false,
                        edge.x,edge.y,edge.z,1+tier,.12,.12,.12,0);
                if(tier<3)break;
            }
            points=2;
            if(tier>=4 && style.linked(level,tool))p.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    net.minecraft.world.effect.MobEffects.DIG_SPEED,30,0));
        }else if((style==Technique.ARTISAN || style==Technique.PATTERN) && tier>0){
            var previous=LAST.get(p);
            var current=study(tool);
            var time=level.getGameTime();
            var world=level.dimension().location();
            if(previous!=null && previous.id.equals(current.identity()) && previous.world.equals(world)
                    && previous.crop==action.original.getBlock() && time-previous.time<=60) {
                points=2;
                p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DIG_SPEED,
                        tier*15+(PathWork.linked(p,tool,style)?10:0),tier==4?1:0));
            }
            LAST.put(p,new Last(current.identity(),world,time,p.getDirection(),action.original.getBlock()));
            if(style==Technique.PATTERN){
                p.displayClientMessage(net.minecraft.network.chat.Component.translatable(ID+".pattern_result",
                        action.original.getBlock().getName()),true);
                if(tier>=2)level.sendParticles(p,net.minecraft.core.particles.ParticleTypes.END_ROD,false,
                        action.center.getX()+.5,action.center.getY()+1,action.center.getZ()+.5,tier,.1,.03,.1,0);
            }
        }
        gain(p,tool,miningXP(),Focus.MINER,points);
    }

    private static void area(WorkshopWork.Area plan) {
        var player=plan.player;
        var level=player.serverLevel();
        var path=Technique.active(level,plan.tool);
        if(path==null || path.focus!=Focus.MINER || miningXP()==0 || Technique.field(plan.tool))return;
        // A successful batch receives a bounded bonus, never one practice award per extra block.
        plan.afterExtras(count->{
            int primaryBudget=path==Technique.PROSPECT?3:path==Technique.TUNNEL || path==Technique.FELL?2:1;
            int extra=Math.min(FOCUS.perAction.get()-primaryBudget,(int)Math.sqrt(count));
            if(extra>0 && player.getMainHandItem()==plan.tool)gain(player,plan.tool,0,Focus.MINER,extra);
        });
        if(path==Technique.STRIPWOOD){
            if(stage(plan.tool)>0)plan.restrict(pos->level.hasChunkAt(pos)
                    && level.getBlockState(pos).is(net.minecraft.tags.BlockTags.LOGS));
            return;
        }
        if(path==Technique.LEVELING || path==Technique.TENDING){
            int tier=stage(plan.tool);
            if(tier<1)return;
            boolean paired=path.linked(level,plan.tool);
            plan.restrict(pos->{
                if(!level.hasChunkAt(pos))return false;
                var state=level.getBlockState(pos);
                if(path==Technique.LEVELING)return pos.getY()==plan.center.getY()
                        && (tier<3 && !paired || !state.hasBlockEntity());
                if(state.getBlock() instanceof net.minecraft.world.level.block.CropBlock)return false;
                if((tier>=2 || paired) && state.is(net.minecraft.tags.BlockTags.FLOWERS))return false;
                return tier<4 || !(player.getOffhandItem().getItem() instanceof net.minecraft.world.item.BlockItem b) || !state.is(b.getBlock());
            });
            return;
        }
        if(path==Technique.TRENCH || path==Technique.PRESERVE) {
            int tier=stage(plan.tool);
            if(tier==0)return;
            boolean alongX=player.getDirection().getAxis()==Direction.Axis.X;
            var ore=net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK,net.minecraft.resources.ResourceLocation.parse("c:ores"));
            var sample=player.getOffhandItem().getItem() instanceof net.minecraft.world.item.BlockItem b?b.getBlock():null;
            boolean paired=path.linked(level,plan.tool);
            plan.restrict(pos->{
                if(!level.hasChunkAt(pos))return false;
                var state=level.getBlockState(pos);
                if(path==Technique.PRESERVE) {
                    if(state.is(ore))return false;
                    if(tier>=2 && state.hasBlockEntity())return false;
                    if((tier>=3 || paired) && state.is(net.minecraft.tags.BlockTags.LOGS))return false;
                    return tier<4 || sample==null || !state.is(sample);
                }
                if(alongX?pos.getZ()!=plan.center.getZ():pos.getX()!=plan.center.getX())return false;
                if(tier>=2 && pos.getY()<plan.center.getY())return false;
                if((tier>=3 || paired) && state.is(ore))return false;
                return tier<4 || sample==null || state.is(sample);
            });
            return;
        }
        if(path!=Technique.SORT || stage(plan.tool)<1)return;
        var sample=player.getOffhandItem();
        var match=stage(plan.tool)>=4 && sample.getItem() instanceof net.minecraft.world.item.BlockItem item
                ?item.getBlock():plan.original.getBlock();
        plan.restrict(pos->level.hasChunkAt(pos) && level.getBlockState(pos).is(match));
    }

    private static void field(WorkshopWork.Field plan) {
        var p=plan.player;
        if(p.hasInfiniteMaterials() || p instanceof net.neoforged.neoforge.common.util.FakePlayer)return;
        var tool=plan.tool;
        var level=p.serverLevel();
        var study=study(tool);
        Technique route=plan.trained?Technique.active(level,tool):null;
        int tier=route==null?0:stage(tool);
        var previous=LAST.get(p);
        long time=level.getGameTime();
        var world=level.dimension().location();
        var crop=plan.original.getBlock();
        int window=100+tier*20+(route!=null && PathWork.linked(p,tool,route)?60:0);
        boolean same=previous!=null && study!=null && previous.id.equals(study.identity())
                && previous.world.equals(world) && time-previous.time<=window;
        boolean rotated=same && previous.crop!=crop;
        // A single harvest sets the sample. Batch harvesting does not replace it with a stray centre crop.
        Block sample=route==Technique.SELECT && plan.area && tier>=3 && same ? previous.crop : crop;
        if(plan.area && tier>0){
            if(route==Technique.ROW && same)plan.align(previous.row);
            if(route==Technique.SELECT) {
                var match=tier>=4 && p.getOffhandItem().getItem() instanceof net.minecraft.world.item.BlockItem seed
                        && seed.getBlock() instanceof net.minecraft.world.level.block.CropBlock ?seed.getBlock():sample;
                plan.restrict(state->state.is(match));
            }
            if(route==Technique.ROTATE && same)plan.restrict(state->!state.is(previous.crop));
        }
        var direction=plan.direction();
        plan.onSuccess(count->{
            int points=count>=5?3:count>=2?2:1;
            if(route==Technique.ROTATE && rotated)points++;
            if(route!=null){
                LAST.put(p,new Last(study.identity(),world,time,direction,sample));
                if(tier>=2 && plan.area && (route!=Technique.ROTATE || rotated)) {
                    // Highlight only mature neighbours actually left for the next pass.
                    for(var pos:net.minecraft.core.BlockPos.betweenClosed(plan.center.offset(-1,0,-1),plan.center.offset(1,0,1))){
                        if(!level.hasChunkAt(pos) || !dev.forgebound.equipment.CropHarvest.isRipe(level,pos))continue;
                        var at=pos.getCenter();
                        level.sendParticles(p,net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,false,
                                at.x,at.y+0.5,at.z,tier,0.08,0.05,0.08,0);
                    }
                }
                if(tier>=4 && count>=2 && (route==Technique.ROW || route==Technique.ROTATE && rotated))
                    p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED,40,0));
            }
            if(miningXP()>0)gain(p,tool,miningXP(),Focus.MINER,plan.trained?points:0);
        });
    }
}
