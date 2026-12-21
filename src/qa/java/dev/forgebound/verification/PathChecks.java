package dev.forgebound.verification;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.GearShotEvent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

import java.util.List;
import java.util.UUID;

import static dev.forgebound.verification.ReleaseChecks.check;
import static net.minecraft.world.InteractionHand.*;

final class PathChecks {
    final WorldChecks w;
    private final ServerPlayer p;
    private final BlockPos pos;
    private static final String TRAIN="forgebound_progression:training";
    private static final String PATH="forgebound_progression:specialization";
    PathChecks(WorldChecks world){w=world;p=w.player;pos=w.bench.south(5);}

    private CompoundTag save(ItemStack stack){return (CompoundTag)stack.save(w.level.registryAccess());}
    private CompoundTag component(ItemStack s,String k){return save(s).getCompound("components").getCompound(k);}
    int points(ItemStack s){return component(s,TRAIN).getInt("practice");}
    String path(ItemStack s){return component(s,PATH).getString("path");}
    ItemStack trained(ItemStack s,int points){
        var tag=save(s);
        if(!tag.contains("components"))tag.put("components",new CompoundTag());
        var state=tag.getCompound("components").getCompound(TRAIN);
        state.putInt("experience",76);
        state.putInt("practice",points);
        state.putInt("awarded",1);
        if(!state.contains("focus"))state.putString("focus","none");
        tag.getCompound("components").put(TRAIN,state);
        return ItemStack.parse(w.level.registryAccess(),tag).orElseThrow();
    }
    Object open(ItemStack gear)throws Exception{
        var manual=WorldChecks.item("forgebound_progression:training_manual");
        p.setShiftKeyDown(false);
        p.setItemInHand(MAIN_HAND,manual);
        p.setItemInHand(OFF_HAND,gear);
        if(!manual.use(w.level,p,MAIN_HAND).getResult().consumesAction())return null;
        var method=Class.forName("dev.forgebound.progression.StudyBook").getDeclaredMethod("pending",ServerPlayer.class);
        method.setAccessible(true);
        return roundTrip(method.invoke(null,p));
    }
    @SuppressWarnings("unchecked")
    private static Object roundTrip(Object value)throws Exception {
        var field=value.getClass().getDeclaredField("CODEC");
        field.setAccessible(true);
        var codec=(net.minecraft.network.codec.StreamCodec<io.netty.buffer.ByteBuf,Object>)field.get(null);
        var bytes=io.netty.buffer.Unpooled.buffer();
        try{
            codec.encode(bytes,value);
            Object result=codec.decode(bytes);
            check(result.equals(value) && !bytes.isReadable(),"Packet mismatch");
            return result;
        }finally{bytes.release();}
    }
    static boolean confirmIfOffered(WorldChecks world,String name)throws Exception{
        Class<?> book;
        try{book=Class.forName("dev.forgebound.progression.StudyBook");}
        catch(ClassNotFoundException oldVersion){return true;}
        var pending=book.getDeclaredMethod("pending",ServerPlayer.class);
        pending.setAccessible(true);
        var offer=pending.invoke(null,world.player);
        return offer!=null && new PathChecks(world).choose(offer,name);
    }
    private Object value(Object obj,String key)throws Exception{return CatalogChecks.get(obj,key);}
    List<?> options(Object quote)throws Exception{return (List<?>)value(quote,"choices");}
    boolean choose(Object quote,String name)throws Exception{
        check(quote!=null,"Missing offer "+name+" "+w.lastMessage);
        var options=options(quote);
        int index=-1;
        for(int i=0;i<options.size();i++)if(options.get(i).toString().equalsIgnoreCase(name))index=i;
        check(index>=0,"Missing choice "+name+" "+options);
        var type=Class.forName("dev.forgebound.progression.StudyBook$Select");
        var ctor=type.getDeclaredConstructor(UUID.class,int.class);
        ctor.setAccessible(true);
        var method=Class.forName("dev.forgebound.progression.StudyBook").getDeclaredMethod("confirm",ServerPlayer.class,type);
        method.setAccessible(true);
        return (boolean)method.invoke(null,p,roundTrip(ctor.newInstance(value(quote,"nonce"),index)));
    }
    ItemStack specialize(ItemStack item,String name)throws Exception{
        var tool=trained(item,32);
        check(choose(open(tool),name) && path(tool).equals(name),"Select "+name);
        return tool;
    }
    private ItemStack pick(){return w.build(ToolKind.PICKAXE,"copper_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding");}
    void hold(ItemStack tool) {
        p.getInventory().clearContent();
        p.setItemInHand(MAIN_HAND,tool);
        p.setShiftKeyDown(false);
    }

    void run(String stage)throws Exception{
        w.place(w.bench,"forgebound:assembly_bench");
        w.place(w.forge,"forgebound:tool_forge");
        if(stage.equals("paths_core")){new ExtensionChecks(w).integratedTraining();return;}
        if(stage.equals("paths_farm")){farm();return;}
        if(stage.equals("paths_combat")){combat();return;}
        if(stage.equals("paths_work")){work();return;}
        if(stage.equals("paths_guard")){guard();return;}
        if(stage.equals("paths_range")){range();return;}
        if(stage.equals("paths_craft")){craft();return;}
        if(stage.equals("paths_tiers")){tiers();return;}
        if(stage.equals("paths_service")){service();return;}
        if(stage.startsWith("arts_")){new ArtsChecks(this).run(stage);return;}
        var archive=(Container)w.level.getBlockEntity(w.storage);
        var old=archive.getItem(0).copy();
        if(stage.equals("paths_restore")){
            check(path(old).equals("prospect") && points(old)==16 && component(old,TRAIN).getInt("awarded")==1,"Reloaded training");
            check((int)value(open(old),"cost")==10,"Reloaded cost");
            w.result.put("restart",component(old,TRAIN).toString());
            return;
        }
        var before=save(old);
        var offer=open(old);
        check(offer!=null && save(old).equals(before),"Read only manual");
        if(stage.equals("paths_override")){
            check(options(offer).toString().equals("[GATHER]"),"Custom choices "+options(offer));
            check(choose(offer,"gather") && points(old)==4,"Custom selection");
            var iron=trained(w.build(ToolKind.PICKAXE,"iron_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding"),0);
            var links=value(open(iron),"linked").toString();
            check(links.contains("reinforced"),"Custom material link "+links+" actual "+ForgeboundApi.traitLevels(w.level,iron));
            w.result.put("links",links);
            w.result.put("override",true);return;
        }
        check((int)value(offer,"cost")==0 && (int)value(offer,"retained")==4,"Legacy transfer");
        p.setItemInHand(OFF_HAND,old.copy());
        check(!choose(offer,"tunnel") && save(old).equals(before),"Stale menu accepted");
        offer=open(old);
        check(choose(offer,"tunnel") && !choose(offer,"prospect") && points(old)==4,"Legacy or replay");
        hold(old);
        for(int i=0;i<4;i++){
            var target=pos.east(i);
            w.move(target);
            w.place(target,"minecraft:stone");
            check(p.gameMode.destroyBlock(target),"Mine "+i);
        }
        check(points(old)>4,"No training from real breaks "+component(old,TRAIN));
        w.result.put("mining",points(old));
        var mastered=trained(old,32);
        var quote=open(mastered);
        check((int)value(quote,"cost")==30 && (int)value(quote,"retained")==16,"Mastery quote");
        check(!choose(quote,"prospect") && points(mastered)==32 && p.experienceLevel==0,"Insufficient balance");
        p.giveExperienceLevels(30);
        quote=open(mastered);
        check(choose(quote,"prospect") && p.experienceLevel==0 && points(mastered)==16,"Paid change");
        check(component(mastered,TRAIN).getInt("awarded")==1 && component(mastered,TRAIN).getInt("experience")==76,"XP changed");
        archive.setItem(0,mastered.copy());
        w.result.put("paid",30);
        w.result.put("kept",16);
        if(stage.equals("paths_old"))return;
        var hammer=specialize(w.build(ToolKind.HAMMER,"copper_hammer_head","copper_tough_rod","oak_large_plate","copper_large_plate"),"sort");
        hold(hammer);
        w.move(pos.above());
        p.setXRot(90);
        for(var at:BlockPos.betweenClosed(pos.offset(-1,0,-1),pos.offset(1,0,1)))w.place(at,"minecraft:stone");
        w.place(pos.east(),"minecraft:iron_ore");
        check(p.gameMode.destroyBlock(pos) && w.level.getBlockState(pos.east()).is(Blocks.IRON_ORE)
                && w.level.isEmptyBlock(pos.west()),"Area filter");
        w.result.put("area","stone broken; iron ore retained");
    }

    void plant(BlockPos at,boolean potato){
        w.level.setBlockAndUpdate(at.below(),Blocks.FARMLAND.defaultBlockState());
        w.level.setBlockAndUpdate(at,(potato?Blocks.POTATOES:Blocks.CARROTS).defaultBlockState().setValue(CropBlock.AGE,7));
    }
    int age(BlockPos at){return w.level.getBlockState(at).getValue(CropBlock.AGE);}
    void harvest(ItemStack hoe,boolean area,float yaw){
        hold(hoe);
        w.move(pos.above());
        p.setYRot(yaw);
        p.setXRot(90);
        p.setShiftKeyDown(area);
        var hit=new BlockHitResult(pos.getCenter().add(0,.5,0),Direction.UP,pos,false);
        check(p.gameMode.useItemOn(p,w.level,hoe,MAIN_HAND,hit).consumesAction(),"Crop action");
    }
    private void farm()throws Exception{
        var catalog=ForgeboundApi.catalog(w.level);
        var head=catalog.partStack(net.minecraft.resources.ResourceLocation.parse("forgebound_agriculture:field_hoe_head")).orElseThrow();
        var hoe=w.assemble(ToolKind.HOE,List.of(head,catalog.partStack(WorldChecks.id("hoe_handle")).orElseThrow()));
        check(open(hoe)==null,"Premature farming");
        for(int i=0;i<16;i++){plant(pos,false);harvest(hoe,false,0);check(age(pos)==0,"Unplanted");}
        check(component(hoe,TRAIN).getInt("experience")==16,"Farm XP counted twice "+component(hoe,TRAIN));
        check(choose(open(hoe),"row"),"Learn row");
        hoe=trained(hoe,32);
        plant(pos,false);harvest(hoe,false,0);
        for(var at:List.of(pos,pos.east(),pos.west(),pos.north(),pos.south()))plant(at,false);
        harvest(hoe,true,90);
        check(age(pos.north())==0 && age(pos.south())==0 && age(pos.west())==7 && age(pos.east())==7,"Locked row");
        p.setShiftKeyDown(false);
        p.giveExperienceLevels(30);
        check(choose(open(hoe),"select"),"Learn select");
        plant(pos,false);plant(pos.east(),true);
        harvest(hoe,true,90);
        check(age(pos)==0 && age(pos.east())==7 && age(pos.west())==0,"Mixed crop");
        check(points(hoe)==18,"Wrong batch practice "+points(hoe));
        w.result.put("crops","16 XP, row lock, mixed crop, two points for one batch");
    }

    private void craft()throws Exception{
        var hoe=specialize(w.build(ToolKind.HOE,"iron_hoe_head","hoe_handle"),"cultivate");
        hold(hoe);
        w.move(pos);
        w.place(pos,"minecraft:dirt");
        p.setItemInHand(OFF_HAND,new ItemStack(Items.CARROT,2));
        var hit=new BlockHitResult(pos.getCenter().add(0,.5,0),Direction.UP,pos,false);
        check(p.gameMode.useItemOn(p,w.level,hoe,MAIN_HAND,hit).consumesAction(),"Till");
        check(w.level.getBlockState(pos.above()).is(Blocks.CARROTS) && p.getOffhandItem().getCount()==1,
                "Sow "+w.level.getBlockState(pos)+" "+w.level.getBlockState(pos.above())+" "+p.getOffhandItem());
        var shears=trained(specialize(w.build(ToolKind.SHEARS,"iron_shear_blade","iron_shear_blade"),"flock"),8);
        hold(shears);
        var sheep=EntityType.SHEEP.create(w.level);
        sheep.setPos(p.position());
        check(shears.interactLivingEntity(p,sheep,MAIN_HAND).consumesAction() && sheep.isSheared() && points(shears)==9,"Shear");
        shears.interactLivingEntity(p,sheep,MAIN_HAND);
        check(points(shears)==9,"Duplicate wool");
        var chisel=specialize(w.build(ToolKind.CHISEL,"copper_chisel_head","oak_pickaxe_handle"),"artisan");
        hold(chisel);
        p.setXRot(90);
        for(int i=0;i<2;i++){
            var at=pos.east(i+2);
            w.place(at,"minecraft:stone");
            w.move(at);
            chisel.finishUsingItem(w.level,p);
            check(w.level.getBlockState(at).is(Blocks.STONE_BRICKS),"Carving");
        }
        check(p.hasEffect(MobEffects.DIG_SPEED),"Carving streak");
        w.result.put("craft","one seed, no repeat shear, two stone bricks");
    }

    private void service()throws Exception{
        var base=specialize(pick(),"prospect");
        var station=w.menu(w.bench);
        check(station.clickMenuButton(p,1),"Replace part");
        station.getSlot(0).set(base.copy());
        check(station.clickMenuButton(p,4),"Select head");
        station.getSlot(1).set(ForgeboundApi.catalog(w.level).partStack(WorldChecks.id("iron_pickaxe_head")).orElseThrow());
        var changed=station.quickMoveStack(p,dev.forgebound.equipment.AssemblyMenu.RESULT_SLOT);
        check(EquipmentContent.gearPartIds(changed).contains(WorldChecks.id("iron_pickaxe_head"))
                && component(changed,PATH).equals(component(base,PATH)) && points(changed)==32,"Lost route on replacement");
        var hammer=trained(specialize(w.build(ToolKind.HAMMER,"copper_hammer_head","copper_tough_rod","oak_large_plate","copper_large_plate"),"sort"),8);
        hold(hammer);
        w.move(pos.above());
        p.setXRot(90);
        for(var at:BlockPos.betweenClosed(pos.offset(-1,0,-1),pos.offset(1,0,1)))w.place(at,"minecraft:stone");
        check(p.gameMode.destroyBlock(pos) && w.level.isEmptyBlock(pos.east()),"No area");
        check(points(hammer)==11,"Expected 1 + floor(sqrt(8)) points "+points(hammer));
        w.result.put("swap",path(changed));
        w.result.put("area_practice",points(hammer)-8);
    }

    private void tiers()throws Exception{
        var tool=pick();
        int[] costs={3,5,10,20,30};
        for(int i=0;i<=4;i++){
            var a=trained(tool,i*8);
            check(choose(open(a),"gather"),"First choice "+i);
            var offer=open(a);
            check((int)value(offer,"cost")==costs[i] && (int)value(offer,"retained")==i*4,"Price "+i);
            p.giveExperienceLevels(costs[i]);
            check(choose(offer,"prospect") && p.experienceLevel==0 && points(a)==i*4,"Payment "+i);
        }
        var focus=specialize(tool,"gather");
        p.giveExperienceLevels(30);
        var offer=open(focus);
        focus.setDamageValue(1);
        check(!choose(offer,"tunnel") && p.experienceLevel==30 && points(focus)==32,"Stale stack");
        var fixed=w.modify(focus,Items.COPPER_INGOT.getDefaultInstance());
        check(component(focus,PATH).equals(component(fixed,PATH)) && points(fixed)==32,"Repair");
        var upgraded=w.modify(fixed,Items.REDSTONE.getDefaultInstance());
        check(component(fixed,PATH).equals(component(upgraded,PATH)) && points(upgraded)==32,"Upgrade");
        w.result.put("tiers",costs);
        w.result.put("service","changed gear rejected, repaired and modified");
    }

    private void work()throws Exception{
        var axe=specialize(w.build(ToolKind.HATCHET,"copper_hatchet_head","oak_pickaxe_handle"),"fell");
        hold(axe);
        w.move(pos);
        p.setItemInHand(OFF_HAND,new ItemStack(Items.OAK_SAPLING,2));
        w.place(pos.below(),"minecraft:dirt");
        w.place(pos,"minecraft:oak_log");
        check(p.gameMode.destroyBlock(pos),"Log");
        check(w.level.getBlockState(pos).is(Blocks.OAK_SAPLING) && p.getOffhandItem().getCount()==1,
                "Replant "+w.level.getBlockState(pos)+" "+p.getOffhandItem());
        w.result.put("saplings",p.getOffhandItem().getCount());
        var tool=specialize(pick(),"tunnel");
        hold(tool);
        p.setItemInHand(OFF_HAND,new ItemStack(Items.TORCH,2));
        var tunnel=pos.atY(w.level.getMinBuildHeight()+1);
        for(int i=0;i<3;i++){
            var at=tunnel.east(i);
            w.place(at.below(),"minecraft:stone");
            w.place(at,"minecraft:stone");
            w.level.setBlockAndUpdate(at.above(),Blocks.AIR.defaultBlockState());
            w.move(at);
            check(p.gameMode.destroyBlock(at),"Tunnel");
        }
        var next=tunnel.east(3);
        var speed=NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerEvent.BreakSpeed(p,Blocks.STONE.defaultBlockState(),10,next));
        check(speed.getNewSpeed()>10,"No tunnelling speed");
        check(w.level.getBlockState(tunnel.east(2)).is(Blocks.TORCH) && p.getOffhandItem().getCount()==1,
                "Lamp "+w.level.getBlockState(tunnel.east(2))+" "+p.getOffhandItem()+" sky "+w.level.canSeeSky(tunnel.east(2)));
        w.result.put("torches",p.getOffhandItem().getCount());
        var catalog=ForgeboundApi.catalog(w.level);
        var sickle=w.assemble(ToolKind.SCYTHE,List.of(
            catalog.partStack(net.minecraft.resources.ResourceLocation.parse("forgebound_agriculture:harvest_sickle_head")).orElseThrow(),
            catalog.partStack(WorldChecks.id("oak_tough_rod")).orElseThrow(),
            catalog.partStack(WorldChecks.id("oak_tough_binding")).orElseThrow(),
            catalog.partStack(WorldChecks.id("oak_tough_rod")).orElseThrow()));
        for(int i=0;i<4;i++){plant(pos,false);harvest(sickle,false,0);}
        sickle=specialize(sickle,"rotate");
        plant(pos,false);harvest(sickle,false,0);
        plant(pos,true);plant(pos.north(),true);plant(pos.east(),false);
        harvest(sickle,true,0);
        check(age(pos)==0 && age(pos.north())==0 && age(pos.east())==7 && p.hasEffect(MobEffects.MOVEMENT_SPEED),"Rotation");
        w.result.put("rotation",true);
    }

    private void range()throws Exception{
        var bow=trained(specialize(w.build(ToolKind.SHORTBOW,"oak_classic_bow_limb","string_bowstring","oak_classic_bow_limb"),"pin"),16);
        var shot=GearShotEvent.class.getDeclaredConstructor(net.minecraft.world.entity.player.Player.class,ItemStack.class,AbstractArrow.class,ItemStack.class);
        shot.setAccessible(true);
        hold(bow);
        var arrow=new Arrow(EntityType.ARROW,w.level);
        arrow.setOwner(p);
        NeoForge.EVENT_BUS.post(shot.newInstance(p,bow,arrow,ItemStack.EMPTY));
        check(points(bow)==16,"Arrow on miss");
        var victim=new Zombie(w.level);victim.setPos(p.position().add(4,0,0));
        check(victim.hurt(p.damageSources().arrow(arrow,p),5) && victim.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                && points(bow)==19,"Pin");
        var other=new Zombie(w.level);other.setPos(victim.position());
        other.hurt(p.damageSources().arrow(arrow,p),5);
        check(points(bow)==19 && !other.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Pierce counted twice");
        w.result.put("pin","16 before and after miss, 19 after first and second hit");
        var tool=specialize(w.build(ToolKind.BROADSWORD,"copper_sword_blade","oak_pickaxe_handle","copper_wide_guard"),"breach");
        hold(tool);
        var enemy=new Zombie(w.level);
        enemy.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Items.DIAMOND_CHESTPLATE));
        enemy.setPos(p.position());
        enemy.hurt(p.damageSources().playerAttack(p),5);
        float first=enemy.getMaxHealth()-enemy.getHealth();
        enemy.invulnerableTime=0;
        var health=enemy.getHealth();
        enemy.hurt(p.damageSources().playerAttack(p),5);
        float second=health-enemy.getHealth();
        check(first>0 && second>first,"Breach "+first+" / "+second);
        w.result.put("breach",List.of(first,second));
    }

    private void guard()throws Exception{
        for(int i=0;i<65;i++)p.tick(); // expire vanilla spawn protection before testing actual damage
        var shield=w.build(ToolKind.TRAVELERS_SHIELD,"oak_travelers_shield_core","leather_shield_face");
        var wall=specialize(shield,"wall");
        hold(wall);
        p.setShiftKeyDown(true);
        p.startUsingItem(MAIN_HAND);
        for(int i=0;i<8;i++)p.doTick();
        check(p.isBlocking() && p.isShiftKeyDown(),"Wall stance "+p.getTicksUsingItem()+" "+p.isShiftKeyDown());
        var push=new net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent(p,1,1,0);
        NeoForge.EVENT_BUS.post(push);
        check(push.getStrength()<=0.21,"Wall "+push.getStrength());
        p.stopUsingItem();
        w.result.put("knockback",push.getStrength());
        var guard=specialize(shield,"protect");
        hold(guard);
        p.setShiftKeyDown(true);
        p.startUsingItem(MAIN_HAND);
        for(int i=0;i<8;i++)p.doTick();
        check(p.isBlocking() && p.isShiftKeyDown(),"Guard stance "+p.getTicksUsingItem()+" "+p.isShiftKeyDown());
        var level=w.level;
        var other=new ServerPlayer(level.getServer(),level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"GuardAlly"),
                net.minecraft.server.level.ClientInformation.createDefault());
        other.setPos(p.position().add(2,0,0));
        var team=level.getScoreboard().addPlayerTeam("guard_test");
        level.getScoreboard().addPlayerToTeam(p.getScoreboardName(),team);
        level.getScoreboard().addPlayerToTeam(other.getScoreboardName(),team);
        level.addNewPlayer(p);
        check(other.getTeam()!=null && other.isAlliedTo(p) && p.hasLineOfSight(other)
                && level.getEntitiesOfClass(ServerPlayer.class,other.getBoundingBox().inflate(4)).contains(p),
                "Guard setup "+other.getTeam()+" "+other.isAlliedTo(p)+" "+p.hasLineOfSight(other)+" "+p.position());
        var attacker=new Zombie(level);
        var source=other.damageSources().mobAttack(attacker);
        var event=new net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Pre(other,new DamageContainer(source,10));
        float before=p.getHealth();
        NeoForge.EVENT_BUS.post(event);
        check(event.getNewDamage()==8 && before>p.getHealth(),"No share "+event.getNewDamage()+" "+p.isBlocking()
                +" "+p.isShiftKeyDown()+" "+p.invulnerableTime+" "+path(p.getUseItem())+" "+p.getHealth());
        var twice=new net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Pre(other,new DamageContainer(source,10));
        NeoForge.EVENT_BUS.post(twice);
        check(twice.getNewDamage()==10,"Shared twice");
        w.result.put("ally",List.of(10,event.getNewDamage(),before-p.getHealth()));
        level.getScoreboard().removePlayerTeam(team);
        level.removePlayerImmediately(p,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
    }

    private float damage(ItemStack weapon,Zombie target){
        hold(weapon);
        var hit=new LivingIncomingDamageEvent(target,new DamageContainer(p.damageSources().playerAttack(p),10));
        return NeoForge.EVENT_BUS.post(hit).getAmount();
    }

    private void combat()throws Exception {
        var sword=w.build(ToolKind.BROADSWORD,"copper_sword_blade","oak_pickaxe_handle","copper_wide_guard");
        var manual=WorldChecks.item("forgebound_arsenal:field_manual");
        hold(manual);
        p.setItemInHand(OFF_HAND,sword);
        manual.use(w.level,p,MAIN_HAND);
        check(manual.isEmpty(),"Arsenal training");
        var target=new Zombie(w.level);
        target.setPos(p.position());
        float base=damage(sword,target);
        var execute=specialize(sword,"execute");
        check(Math.abs(damage(execute,target)-base)<0.001,"Passive damage duplicated");
        target.setHealth(4);
        check(damage(execute,target)>base,"Execution missing");
        check(target.hurt(p.damageSources().playerAttack(p),12) && p.hasEffect(MobEffects.MOVEMENT_SPEED),"Execution reward");
        var frenzy=specialize(sword,"frenzy");
        target=new Zombie(w.level);
        float safe=damage(frenzy,target);
        p.setHealth(5);
        check(damage(frenzy,target)>safe,"Frenzy");
        p.setHealth(20);
        var bow=specialize(w.build(ToolKind.SHORTBOW,"oak_classic_bow_limb","string_bowstring","oak_classic_bow_limb"),"marksman");
        bow=trained(bow,16);
        hold(bow);
        var shot=GearShotEvent.class.getDeclaredConstructor(net.minecraft.world.entity.player.Player.class,ItemStack.class,AbstractArrow.class,ItemStack.class);
        shot.setAccessible(true);
        for(int i=0;i<2;i++){
            var arrow=new Arrow(EntityType.ARROW,w.level);
            arrow.setOwner(p);
            NeoForge.EVENT_BUS.post(shot.newInstance(p,bow,arrow,ItemStack.EMPTY));
            check(points(bow)==(i==0?16:19),"XP on miss");
            var victim=new Zombie(w.level);
            victim.setPos(p.position().add(18,0,0));
            check(victim.hurt(p.damageSources().arrow(arrow,p),5),"Arrow hit");
            check(points(bow)==19 && (i!=0 || victim.hasEffect(MobEffects.GLOWING)),"Ranged batch "+points(bow));
        }
        var chest=specialize(w.build(ToolKind.PLATE_CHESTPLATE,"copper_chestplate_plating","leather_maille"),"brace");
        hold(ItemStack.EMPTY);
        p.setItemSlot(EquipmentSlot.CHEST,chest);
        p.setShiftKeyDown(true);
        var incoming=new LivingIncomingDamageEvent(p,new DamageContainer(p.damageSources().mobAttack(target),10));
        check(NeoForge.EVENT_BUS.post(incoming).getAmount()<10,"Bracing");
        p.setShiftKeyDown(false);
        var shield=specialize(w.build(ToolKind.TRAVELERS_SHIELD,"oak_travelers_shield_core","leather_shield_face"),"riposte");
        hold(sword);
        p.setItemInHand(OFF_HAND,shield);
        p.startUsingItem(OFF_HAND);
        dev.forgebound.api.v1.CoreApi.shieldBlocked(p,shield,4,p.damageSources().mobAttack(target));
        p.stopUsingItem();
        var a=new LivingIncomingDamageEvent(target,new DamageContainer(p.damageSources().playerAttack(p),10));
        var b=new LivingIncomingDamageEvent(target,new DamageContainer(p.damageSources().playerAttack(p),10));
        check(NeoForge.EVENT_BUS.post(a).getAmount()>NeoForge.EVENT_BUS.post(b).getAmount(),"One riposte");
        w.result.put("combat","Arsenal, execute, frenzy, volley, brace, riposte");
    }
}
