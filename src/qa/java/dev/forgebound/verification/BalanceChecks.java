package dev.forgebound.verification;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.GearShotEvent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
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
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.*;
import java.lang.reflect.*;
import static dev.forgebound.verification.ReleaseChecks.check;

final class BalanceChecks {
    private final PathChecks books;
    private final WorldChecks w;
    private final ServerPlayer p;
    BalanceChecks(PathChecks checks){books=checks;w=books.w;p=w.player;}

    void run(String stage)throws Exception{
        switch(stage){
            case "arts_balance_cost" -> costs(false);
            case "arts_balance_curve" -> costs(true);
            case "arts_balance_combat" -> combat();
            case "arts_balance_material" -> material();
            case "arts_balance_guard" -> guard();
            case "arts_balance_custom" -> custom();
            case "arts_balance_batch" -> meleeBatch();
            default -> throw new IllegalArgumentException(stage);
        }
    }

    private ItemStack full(ItemStack gear,String path)throws Exception{
        var prepared=books.trained(gear,0);
        var offer=books.open(prepared);
        check(offer!=null,"No offer "+path+" "+w.lastMessage);
        int goal=(int)CatalogChecks.get(offer,"goal");
        prepared=books.trained(gear,goal);
        check(books.choose(books.open(prepared),path),"Select "+path);
        return prepared;
    }

    private Object invokeRules(String name,Class<?>[] types,Object... args)throws Exception{
        var owner=Class.forName("dev.forgebound.progression.Progression");
        var field=owner.getDeclaredField("FOCUS");field.setAccessible(true);
        var rules=field.get(null);
        var method=rules.getClass().getDeclaredMethod(name,types);method.setAccessible(true);
        return method.invoke(rules,args);
    }

    private void costs(boolean classic)throws Exception{
        var result=new TreeMap<String,Object>();
        var examples=new ArrayList<ItemStack>();
        dev.forgebound.equipment.EffectiveRecipeCatalog.current(w.level).assemblies(w.level).forEach(row->examples.add(row.output()));
        examples.addAll(CatalogChecks.creative(p));
        for(String id:List.of("travel_goggles","travel_vest","travel_wings","travel_boots"))examples.add(WorldChecks.item("forgebound:"+id));
        int[] prices={3,5,10,20,30};
        for(var gear:examples){
            if(!EquipmentContent.isWorkingGear(gear))continue;
            var kind=EquipmentContent.gearKind(gear);
            if(kind==ToolKind.ARROW || kind==ToolKind.BOLT)continue;
            if(EquipmentContent.gearDefinition(gear).getNamespace().equals("forgebound_agriculture")){
                var tag=(CompoundTag)gear.save(w.level.registryAccess());
                tag.getCompound("components").putInt("forgebound_agriculture:crop_practice",4);
                gear=ItemStack.parse(w.level.registryAccess(),tag).orElseThrow();
            }
            var probe=books.trained(gear,0);
            var offer=books.open(probe);
            if(offer==null)continue;
            var routes=books.options(offer).stream().map(o->o.toString().toLowerCase(Locale.ROOT)).toList();
            int goal=(int)CatalogChecks.get(offer,"goal");
            for(String name:routes){
                if(result.containsKey(name))continue;
                for(int tier=0;tier<=4;tier++){
                    int practice=(int)(((long)goal*tier+3)/4);
                    var sample=books.trained(gear,practice);
                    var first=books.open(sample);
                    check((int)CatalogChecks.get(first,"cost")==0 && (int)CatalogChecks.get(first,"retained")==practice,"Initial cost "+name);
                    check(books.choose(first,name) && books.points(sample)==practice,"Initial "+name);
                    var second=books.open(sample);
                    check((int)CatalogChecks.get(second,"cost")==prices[tier]
                            && (int)CatalogChecks.get(second,"retained")==(practice+1)/2,"Tier "+name+" "+tier);
                    if(tier==4){
                        var alternate=routes.stream().filter(k->!k.equals(name)).findFirst().orElseThrow();
                        p.giveExperienceLevels(30);
                        check(books.choose(second,alternate) && books.points(sample)==(goal+1)/2 && p.experienceLevel==0,"Payment "+name);
                        var legacy=training(sample);
                        check(legacy.experience()==76 && legacy.awardedSlots()==1,"Lost growth "+name);
                    }
                }
                result.put(name,Map.of("example",EquipmentContent.gearDefinition(gear).toString(),"goal",goal,
                        "minActions",(goal+3)/4,"onePointActions",goal));
            }
        }
        check(result.size()==53,"Expected 53 paths "+result.keySet());
        int prev=0;
        var values=new LinkedHashMap<String,Integer>();
        for(int base:new int[]{16,32,128,252,512,840,1766,10000,100000000}){
            int goal=(int)invokeRules("techniqueGoal",new Class[]{int.class},base);
            check(goal>=prev && goal<=Math.max(128,base),"Unbounded curve "+base+" "+goal);
            values.put(Integer.toString(base),goal);prev=goal;
        }
        var old=(int)invokeRules("goal",new Class[]{int.class},16);
        check(old==32 && values.get("16")==128,"Legacy/new distinction");
        w.result.put("classic",classic);
        w.result.put("curve",values);
        w.result.put("routes",result);
        w.result.put("costs",prices);
    }

    private ForgeboundApi.Progression training(ItemStack sample) {
        return ForgeboundApi.progression(sample).values().iterator().next();
    }

    private Zombie target() {
        var foe=new Zombie(w.level);
        foe.setPos(p.position().add(0,0,1));
        return foe;
    }

    private float hit(ItemStack gear,Zombie target) {
        books.hold(gear);
        return NeoForge.EVENT_BUS.post(new LivingIncomingDamageEvent(target,new DamageContainer(
                p.damageSources().playerAttack(p),10))).getAmount();
    }

    private void trainArsenal(ItemStack gear) {
        var manual=WorldChecks.item("forgebound_arsenal:field_manual");
        books.hold(manual);
        p.setItemInHand(InteractionHand.OFF_HAND,gear);
        manual.use(w.level,p,InteractionHand.MAIN_HAND);
        check(manual.isEmpty(),"Arsenal training");
    }

    private void combat()throws Exception{
        var sword=w.build(ToolKind.BROADSWORD,"copper_sword_blade","oak_pickaxe_handle","copper_wide_guard");
        var quartz=w.modify(sword,new ItemStack(Items.QUARTZ));
        trainArsenal(quartz);
        var target=target();
        target.setHealth(4);
        float trained=hit(quartz,target);
        var execute=full(quartz,"execute");
        float specialized=hit(execute,target);
        check(specialized>trained && specialized-trained<=1.31f,"Offense budget "+trained+" "+specialized);
        target.setHealth(20);
        check(Math.abs(hit(execute,target)-trained)<.001,"Passive execution");
        var shield=full(w.build(ToolKind.TRAVELERS_SHIELD,"oak_travelers_shield_core","leather_shield_face"),"riposte");
        target.setHealth(4);
        books.hold(execute);
        p.setItemInHand(InteractionHand.OFF_HAND,shield);
        p.startUsingItem(InteractionHand.OFF_HAND);
        dev.forgebound.api.v1.CoreApi.shieldBlocked(p,shield,4,p.damageSources().mobAttack(target));
        p.stopUsingItem();
        var combo=NeoForge.EVENT_BUS.post(new LivingIncomingDamageEvent(target,new DamageContainer(p.damageSources().playerAttack(p),10))).getAmount();
        check(combo<=specialized+.001,"Riposte stacking "+combo+" "+specialized);
        var chest=w.build(ToolKind.PLATE_CHESTPLATE,"copper_chestplate_plating","leather_maille");
        trainArsenal(chest);
        var brace=full(chest,"brace");
        books.hold(ItemStack.EMPTY);
        p.setItemSlot(EquipmentSlot.CHEST,brace);
        p.setShiftKeyDown(true);
        float reduced=NeoForge.EVENT_BUS.post(new LivingIncomingDamageEvent(p,new DamageContainer(p.damageSources().mobAttack(target),10))).getAmount();
        check(reduced>=8.499 && reduced<9.01,"Defense budget "+reduced);
        var bow=full(w.build(ToolKind.SHORTBOW,"oak_classic_bow_limb","string_bowstring","oak_classic_bow_limb"),"quickdraw");
        var fast=w.modify(bow,new ItemStack(Items.REDSTONE));
        books.hold(fast);
        var arrow=new Arrow(EntityType.ARROW,w.level);arrow.setOwner(p);
        var shot=GearShotEvent.class.getDeclaredConstructor(net.minecraft.world.entity.player.Player.class,ItemStack.class,AbstractArrow.class,ItemStack.class);
        shot.setAccessible(true);
        NeoForge.EVENT_BUS.post(shot.newInstance(p,fast,arrow,ItemStack.EMPTY));
        target=target();target.setPos(p.position().add(0,0,4));
        check(target.hurt(p.damageSources().arrow(arrow,p),2),"Hit for reload");
        p.startUsingItem(InteractionHand.MAIN_HAND);
        int ticks=EquipmentContent.rangedDrawTicks(fast,p);
        var tick=NeoForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Tick(p,fast,20));
        int saved=20-tick.getDuration();
        check(saved==Math.min(4,ticks/4),"Draw budget "+ticks+" "+saved);
        check(NeoForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Tick(p,fast,20)).getDuration()==20,"Repeated credit");
        w.result.put("arsenalQuartz",trained);w.result.put("execution",specialized);w.result.put("riposteAndExecution",combo);
        w.result.put("brace",reduced);w.result.put("drawTicks",ticks);w.result.put("drawSaved",saved);
    }

    private void guard()throws Exception {
        // Pure composition budget, including custom values above the configured limits.
        var owner=Class.forName("dev.forgebound.progression.SpecializationBalance");
        var offense=owner.getDeclaredMethod("offense",ItemStack.class,boolean.class,double.class);
        var defense=owner.getDeclaredMethod("defense",net.minecraft.world.entity.LivingEntity.class,double.class);
        offense.setAccessible(true);defense.setAccessible(true);
        var sword=w.build(ToolKind.BROADSWORD,"copper_sword_blade","oak_pickaxe_handle","copper_wide_guard");
        trainArsenal(sword);
        double factor=(double)offense.invoke(null,sword,false,1.0);
        check(Math.abs((1+factor)*1.12-1.25)<1e-6,"Offense cap");
        var chest=w.build(ToolKind.PLATE_CHESTPLATE,"copper_chestplate_plating","leather_maille");
        trainArsenal(chest);books.hold(ItemStack.EMPTY);p.setItemSlot(EquipmentSlot.CHEST,chest);
        double reduction=(double)defense.invoke(null,p,1.0);
        check(Math.abs((1-reduction)*.9-.85)<1e-6,"Defense cap");
        w.result.put("maximumOffense",1.12*(1+factor));
        w.result.put("minimumRemainingDamage",.9*(1-reduction));
        // A protected ally only receives credit for the health/absorption actually paid by the guard.
        var shield=full(w.build(ToolKind.TRAVELERS_SHIELD,"oak_travelers_shield_core","leather_shield_face"),"protect");
        for(int i=0;i<65;i++)p.tick();
        books.hold(shield);p.setShiftKeyDown(true);p.startUsingItem(InteractionHand.MAIN_HAND);
        for(int i=0;i<8;i++)p.doTick();
        p.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,200,1));
        var ally=new ServerPlayer(w.level.getServer(),w.level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"BalanceAlly"),
                net.minecraft.server.level.ClientInformation.createDefault());
        ally.setPos(p.position().add(2,0,0));
        var team=w.level.getScoreboard().addPlayerTeam("balance_test");
        w.level.getScoreboard().addPlayerToTeam(p.getScoreboardName(),team);
        w.level.getScoreboard().addPlayerToTeam(ally.getScoreboardName(),team);
        w.level.addNewPlayer(p);
        var foe=target();
        var source=ally.damageSources().mobAttack(foe);
        float before=p.getHealth()+p.getAbsorptionAmount();
        var damage=new net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Pre(ally,new DamageContainer(source,10));
        NeoForge.EVENT_BUS.post(damage);
        float paid=before-p.getHealth()-p.getAbsorptionAmount();
        check(paid>0 && paid<2 && Math.abs(10-damage.getNewDamage()-paid)<.001,"Guard actual payment "+paid+" "+damage.getNewDamage());
        w.result.put("guardPaid",paid);w.result.put("allyRemainder",damage.getNewDamage());
        var second=new net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Pre(ally,new DamageContainer(source,10));
        NeoForge.EVENT_BUS.post(second);check(second.getNewDamage()==10,"Repeated sharing");
        w.level.getScoreboard().removePlayerTeam(team);
        w.level.removePlayerImmediately(p,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
    }

    private void custom()throws Exception {
        var pick=w.build(ToolKind.PICKAXE,"copper_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding");
        var sample=books.trained(pick,48);
        var first=books.open(sample);
        check((int)CatalogChecks.get(first,"goal")==48 && books.choose(first,"gather"),"Custom minimum");
        var second=books.open(sample);
        check((int)CatalogChecks.get(second,"cost")==30 && (int)CatalogChecks.get(second,"retained")==36,"Custom retain");
        p.giveExperienceLevels(30);
        check(books.choose(second,"prospect") && books.points(sample)==36,"Custom payment");
        check((int)invokeRules("techniqueGoal",new Class[]{int.class},1766)==1766,"Compression disable");
        var balance=Class.forName("dev.forgebound.progression.SpecializationBalance");
        var offense=balance.getDeclaredMethod("offense",ItemStack.class,boolean.class,double.class);offense.setAccessible(true);
        var blade=w.build(ToolKind.BROADSWORD,"copper_sword_blade","oak_pickaxe_handle","copper_wide_guard");
        trainArsenal(blade);
        double add=(double)offense.invoke(null,blade,false,1.0);
        check(Math.abs(1.12*(1+add)-1.20)<1e-6,"Custom cap");
        w.result.put("goal",48);w.result.put("kept",36);w.result.put("uncompressedGoal",1766);w.result.put("combinedAttack",1.12*(1+add));
    }

    private void meleeBatch()throws Exception {
        var blade=w.build(ToolKind.BROADSWORD,"copper_sword_blade","oak_pickaxe_handle","copper_wide_guard");
        var sample=books.trained(blade,32);
        check(books.choose(books.open(sample),"execute"),"Learn execute");
        books.hold(sample);
        for(int i=0;i<4;i++){
            var foe=target();
            check(foe.hurt(p.damageSources().playerAttack(p),2),"Hit "+i);
        }
        check(books.points(sample)==34,"Multiple rewards in one tick "+books.points(sample));
        var mastered=full(blade,"execute");
        books.hold(mastered);
        var next=target();next.setPos(p.position().add(1,0,1));
        w.level.addFreshEntity(next);
        var victim=target();victim.setHealth(1);
        check(victim.hurt(p.damageSources().playerAttack(p),8),"Execution kill");
        check(next.hasEffect(MobEffects.GLOWING) && !p.hasEffect(MobEffects.DIG_SPEED),"Execution reward");
        w.result.put("oneTickFourHits",books.points(sample)-32);
        w.result.put("execution","visible next hostile marked; no haste");
    }

    private void material()throws Exception {
        var level=w.level;
        var technique=Class.forName("dev.forgebound.progression.Technique");
        var field=technique.getDeclaredField("LINKS");field.setAccessible(true);
        var extension=(dev.forgebound.material.MaterialReload.Extension<?>)field.get(null);
        @SuppressWarnings("unchecked") var configured=(Map<ResourceLocation,List<ResourceLocation>>)extension.get(level.getServer().getResourceManager());
        var match=technique.getDeclaredMethod("match",net.minecraft.server.level.ServerLevel.class,Map.class);match.setAccessible(true);
        int entries=0;var distinct=new HashSet<ResourceLocation>();
        for(Object route:technique.getEnumConstants()){
            var id=ResourceLocation.fromNamespaceAndPath("forgebound_progression",((Enum<?>)route).name().toLowerCase(Locale.ROOT));
            var ids=configured.get(id);
            check(ids!=null && !ids.isEmpty(),"Missing link "+id);
            check(match.invoke(route,level,Map.of())==null,"Free link "+id);
            var enabled=new LinkedHashMap<ResourceLocation,Integer>();
            for(var trait:ids){
                entries++;distinct.add(trait);enabled.put(trait,1);
                check(trait.equals(match.invoke(route,level,Map.of(trait,1))),"Individual match "+trait);
                check(match.invoke(route,level,Map.of(trait,0))==null,"Inactive link "+trait);
            }
            check(ids.getFirst().equals(match.invoke(route,level,enabled)),"Multiple links "+id);
        }
        check(configured.size()==53 && entries==203 && distinct.size()==105,"Link coverage");
        w.result.put("links",configured.size());
        w.result.put("entries",entries);
        w.result.put("distinct",distinct.size());
        var base=w.build(ToolKind.PICKAXE,"stone_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding");
        var tool=full(w.modify(base,new ItemStack(Items.REDSTONE,1)),"tunnel");
        var offer=books.open(tool);
        check(CatalogChecks.get(offer,"linked").toString().contains("stonebound"),"Alternate stonebound link "+CatalogChecks.get(offer,"linked"));
        var stat=training(tool);
        books.hold(tool);
        var pos=w.bench.south(5);
        p.setYRot(0);
        for(int i=0;i<3;i++){
            var at=pos.east(i);w.place(at,"minecraft:stone");w.move(at);
            check(p.gameMode.destroyBlock(at),"Tunnelling practice");
        }
        var next=pos.east(3);
        p.setYRot(90);
        float speed=NeoForge.EVENT_BUS.post(new PlayerEvent.BreakSpeed(p,Blocks.STONE.defaultBlockState(),10,next)).getNewSpeed();
        check(speed>10 && speed<=11.501,"Scoped turn-linked speed "+speed);
        books.hold(base);
        float other=NeoForge.EVENT_BUS.post(new PlayerEvent.BreakSpeed(p,Blocks.STONE.defaultBlockState(),10,next)).getNewSpeed();
        check(Math.abs(other-10)<.001,"Mining bonus leaked "+other);
        check(!p.hasEffect(MobEffects.DIG_SPEED),"Global haste leaked");
        w.result.put("stoneboundTurnSpeed",speed);
        w.result.put("otherToolSpeed",other);
        w.result.put("retainedXP",stat.experience());
    }
}
