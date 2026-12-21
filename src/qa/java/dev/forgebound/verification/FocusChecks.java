package dev.forgebound.verification;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.GearShotEvent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.List;
import java.util.Map;

import static dev.forgebound.verification.ReleaseChecks.check;

/** Runs against packaged Progression, including a real world saved by 0.1.2. */
final class FocusChecks {
    private static final String KEY = "forgebound_progression:training";
    private final WorldChecks w;
    private final ServerPlayer player;
    private final ItemStack manual = WorldChecks.item("forgebound_progression:training_manual");

    FocusChecks(WorldChecks w) { this.w = w; player = w.player; }

    private ForgeboundApi.Progression progress(ItemStack stack) {
        return ForgeboundApi.progression(stack).values().iterator().next();
    }

    private CompoundTag save(ItemStack item) { return (CompoundTag)item.save(w.level.registryAccess()); }
    private CompoundTag data(ItemStack item) { return save(item).getCompound("components").getCompound(KEY); }

    private static final String PATH = "forgebound_progression:specialization";
    private String selected(ItemStack stack) {
        return save(stack).getCompound("components").getCompound(PATH).getString("path");
    }

    private boolean use(ItemStack stack, boolean sneak) throws Exception {
        player.setShiftKeyDown(sneak);
        player.setItemInHand(InteractionHand.MAIN_HAND,manual);
        player.setItemInHand(InteractionHand.OFF_HAND,stack);
        var result=manual.use(w.level,player,InteractionHand.MAIN_HAND);
        player.setShiftKeyDown(false);
        if(!result.getResult().consumesAction())return false;
        if(sneak || data(stack).getString("focus").equals("defense"))return true;
        String choice=switch(dev.forgebound.equipment.EquipmentContent.gearKind(stack)){
            case SHORTBOW -> "marksman";
            default -> selected(stack).equals("gather")?"prospect":"gather";
        };
        return PathChecks.confirmIfOffered(w,choice);
    }

    private void mine(ItemStack pick,int count) {
        player.getInventory().clearContent();
        player.setItemInHand(InteractionHand.MAIN_HAND,pick);
        var pos=w.bench.west(2);
        w.move(pos);
        for(int i=0;i<count;i++){
            w.place(pos,"minecraft:stone");
            check(player.gameMode.destroyBlock(pos),"Mining failed at "+i);
        }
    }

    private ItemStack example(ItemStack gear, String focus, int points) {
        var tag=save(gear);
        tag.getCompound("components").remove(PATH); // explicitly exercise the legacy bonus paths
        var state=data(gear);
        state.putInt("awarded",state.getInt("awarded"));
        state.putString("focus",focus);
        state.putInt("experience",76);
        state.putInt("practice",points);
        tag.getCompound("components").put(KEY,state);
        return ItemStack.parse(w.level.registryAccess(),tag).orElseThrow();
    }

    private int[] display(ItemStack item){
        for(var line : ForgeboundApi.equipmentInformation(item)) {
            if(line.getContents() instanceof TranslatableContents tr && tr.getKey().equals("forgebound_progression.specialized")){
                var args=tr.getArgs();
                return new int[]{(int)args[2],(int)args[3]};
            }
            if(line.getContents() instanceof TranslatableContents tr && tr.getKey().equals("forgebound_progression.practice")){
                var args=tr.getArgs();
                return new int[]{(int)args[1],(int)args[2]};
            }
        }
        throw new IllegalStateException("No focus tooltip for "+item);
    }

    void run(String stage) throws Exception {
        w.place(w.bench,"forgebound:assembly_bench");
        w.place(w.forge,"forgebound:tool_forge");
        if(stage.equals("focus_seed")){
            var pick=w.build(ToolKind.PICKAXE,"copper_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding");
            mine(pick,72);
            check(use(pick,false),"Old manual");
            mine(pick,4);
            var state=data(pick);
            check(state.getInt("practice")==4 && state.getInt("experience")==76 && state.getInt("awarded")==1
                    && !state.contains("practice_base"),"Invalid legacy data "+state);
            w.place(w.storage,"minecraft:barrel");
            ((Container)w.level.getBlockEntity(w.storage)).setItem(0,pick.copy());
            w.result.put("original",state.toString());
            return;
        }
        var pick=((Container)w.level.getBlockEntity(w.storage)).getItem(0).copy();
        if (stage.equals("focus_restore")) {
            var saved=data(pick);
            check(saved.getInt("experience")==76 && saved.getInt("awarded")==1 && saved.getInt("level")==3
                    && saved.getInt("practice")==2 && switched(pick)
                    && saved.getInt("practice_base")==16 && display(pick)[0]==33,"Saved switch "+saved);
            w.result.put("reloaded", saved.toString());
            return;
        }
        var before=save(pick);
        var record=data(pick);
        check(record.getInt("awarded")==1 && record.getInt("experience")==76 && record.getInt("practice")==4
                && record.getString("focus").equals("miner"),"Legacy state changed "+record);
        check(use(pick,true) && before.equals(save(pick)),"Preview mutated saved data");
        if(hasPaths()){
            check(use(pick,false) && selected(pick).equals("gather") && progress(pick).practice()==4,"Legacy selection");
            before=save(pick);
        }
        if (stage.equals("focus_switch")) {
            checkSwitches(pick,32,new int[]{2,4,6,8,10},75);
            return;
        }
        if (stage.equals("focus_save")) {
            checkSwitches(pick,33,new int[]{3,5,10,20,30},50);
            check(display(pick)[0]==33 && display(example(pick,"miner",8))[1]==0
                    && display(example(pick,"miner",9))[1]==1 && display(example(pick,"miner",32))[1]==3,
                    "Non-divisible stage rounding");
            var old=example(pick,"miner",100);
            mine(old,1);
            check(progress(old).practice()==100 && display(old)[1]==4, "Lost surplus legacy practice");
            var preview=save(pick);
            player.getAbilities().instabuild=true;
            check(use(pick,true) && preview.equals(save(pick)), "Preview changed item");
            check(w.lastMessage.getSiblings().stream().anyMatch(c -> c.getContents() instanceof TranslatableContents tr
                    && tr.getKey().equals("forgebound_progression.price") && tr.getArgs()[0].equals(0)), "Creative price");
            player.getAbilities().instabuild=false;
            player.giveExperienceLevels(3);
            check(use(pick,false) && player.experienceLevel==0 && progress(pick).practice()==2, "Switch before save");
            ((Container)w.level.getBlockEntity(w.storage)).setItem(0,pick.copy());
            w.result.put("saved",data(pick).toString());
            return;
        }
        var hammer=w.build(ToolKind.HAMMER,"copper_hammer_head","copper_tough_rod","oak_large_plate","copper_large_plate");
        if(stage.equals("focus_curve")){
            int a=display(pick)[0], b=display(example(hammer,"miner",4))[0];
            check(a>32 && b>a,"Equipment thresholds "+a+" "+b);
            check(progress(pick).practice()==4 && progress(pick).experience()==76,"Curve changed practice or XP");
            var fresh=w.build(ToolKind.PICKAXE,"copper_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding");
            check(use(fresh,false) && data(fresh).getInt("next_experience")==a,"First step mismatch");
            var sword=w.build(ToolKind.BROADSWORD,"copper_sword_blade","oak_pickaxe_handle","copper_wide_guard");
            var combat=example(sword,"combat",0);
            player.setItemInHand(InteractionHand.MAIN_HAND,combat);
            var target=new Zombie(w.level);
            target.setPos(player.position());
            check(target.hurt(player.damageSources().playerAttack(player),12),"No melee hit");
            check(progress(combat).practice()==4 && progress(combat).experience()>80,"Per-hit cap "+data(combat));
            w.result.put("hit",data(combat).toString());
            w.result.put("curve",List.of(a,b));
            return;
        }
        boolean custom=stage.equals("focus_custom");
        int goal=custom?48:32, price=3;
        check(display(pick)[0]==goal && display(pick)[1]==0,"Unexpected initial stage");
        var fresh=w.build(ToolKind.PICKAXE,"copper_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding");
        check(!use(fresh,false),"Locked at level zero");
        mine(fresh,16);
        check(use(fresh,false) && progress(fresh).focus().equals("miner") && player.experienceLevel==0,"First focus");
        mine(fresh,goal/4);
        check(display(fresh)[1]==1,"First milestone");
        player.giveExperienceLevels(price-1);
        check(!use(pick,false) && save(pick).equals(before) && player.experienceLevel==price-1,"Unpaid switch");
        player.giveExperienceLevels(1);
        check(use(pick,false) && player.experienceLevel==0 && switched(pick)
                && progress(pick).practice()==2,"Paid switch");
        var saved=data(pick);
        for(String k:List.of("experience","level","awarded","next_experience"))
            check(record.getInt(k)==saved.getInt(k),"Changed "+k);
        if(!hasPaths())mine(pick,1);
        check(progress(pick).practice()==2,"Wrong action trained combat");
        w.result.put("legacy",record.toString());
        w.result.put("paid",price);
        w.result.put("goal",goal);
        testEvents(pick,goal,custom);
    }

    private boolean switched(ItemStack item) {
        return hasPaths()?selected(item).equals("prospect"):data(item).getString("focus").equals("combat");
    }

    private static boolean hasPaths(){
        try { Class.forName("dev.forgebound.progression.StudyBook"); return true; }
        catch(ClassNotFoundException old){return false;}
    }

    private void checkSwitches(ItemStack pick,int goal,int[] prices,int percent) throws Exception {
        for(int i=0;i<=4;i++) {
            int points=i==0?5:(i*goal+3)/4;
            int kept=(points*percent+99)/100;
            var tool=example(pick,"miner",points);
            if(hasPaths())check(use(tool,false) && selected(tool).equals("gather"),"Initial transfer");
            var before=save(tool);
            int price=prices[i];
            player.giveExperienceLevels(price-1);
            check(use(tool,true) && before.equals(save(tool)),"Preview wrote to tool");
            check(w.lastMessage.getSiblings().stream().anyMatch(c -> c.getContents() instanceof TranslatableContents tr
                    && tr.getKey().equals("forgebound_progression.price") && tr.getArgs()[0].equals(price)
                    && tr.getArgs()[1].equals(kept)),"Preview mismatch "+i);
            check(!use(tool,false) && player.experienceLevel==price-1 && before.equals(save(tool)),"Partial payment");
            player.giveExperienceLevels(1);
            check(use(tool,false) && player.experienceLevel==0 && progress(tool).practice()==kept
                    && switched(tool) && display(tool)[1]==kept*4/goal,"Paid tier "+i);
            var state=data(tool);
            check(state.getInt("experience")==76 && state.getInt("level")==3 && state.getInt("awarded")==1,"Lost XP");
            w.result.put("switch_"+i,Map.of("cost",price,"before",points,"after",kept));
            int again=prices[kept*4/goal];
            player.giveExperienceLevels(again);
            check(use(tool,false) && player.experienceLevel==0 && progress(tool).focus().equals("miner")
                    && progress(tool).practice()==(kept*percent+99)/100,"Return switch "+i);
        }
    }

    private void testEvents(ItemStack pick,int goal,boolean custom) throws Exception {
        var chest=w.build(ToolKind.PLATE_CHESTPLATE,"copper_chestplate_plating","leather_maille");
        var shield=w.build(ToolKind.TRAVELERS_SHIELD,"oak_travelers_shield_core","leather_shield_face");
        var bow=w.build(ToolKind.SHORTBOW,"oak_classic_bow_limb","string_bowstring","oak_classic_bow_limb");
        var trainedShield=example(shield,"defense",8);
        var previous=save(trainedShield);
        check(use(trainedShield,false) && previous.equals(save(trainedShield)),"Repeated defense selection");
        var trainedBow=example(bow,"none",0);
        check(use(trainedBow,false) && progress(trainedBow).focus().equals("combat"),"Bow should choose combat first");
        var zombie=new Zombie(w.level);
        var shot=GearShotEvent.class.getDeclaredConstructor(net.minecraft.world.entity.player.Player.class,ItemStack.class,AbstractArrow.class,ItemStack.class);
        shot.setAccessible(true);
        double[] base=new double[5];
        for(int i=0;i<=4;i++){
            int points=i*goal/4;
            var tool=example(pick,"miner",points);
            check(display(tool)[1]==i,"Display stage "+i);
            if(i>0)check(display(example(pick,"miner",points-1))[1]==i-1,"Early benefit");
            player.getInventory().clearContent();
            player.setItemInHand(InteractionHand.MAIN_HAND,tool);
            var speed=NeoForge.EVENT_BUS.post(new PlayerEvent.BreakSpeed(player,Blocks.STONE.defaultBlockState(),10,w.bench));
            player.setItemInHand(InteractionHand.MAIN_HAND,example(pick,"combat",points));
            var melee=NeoForge.EVENT_BUS.post(new LivingIncomingDamageEvent(zombie,new DamageContainer(player.damageSources().playerAttack(player),10)));
            var arrow=new Arrow(EntityType.ARROW,w.level);
            arrow.setBaseDamage(10);
            NeoForge.EVENT_BUS.post(shot.newInstance(player,example(bow,"combat",points),arrow,ItemStack.EMPTY));
            player.setItemSlot(EquipmentSlot.CHEST,example(chest,"defense",points));
            var armor=NeoForge.EVENT_BUS.post(new LivingIncomingDamageEvent(player,new DamageContainer(player.damageSources().mobAttack(zombie),10)));
            player.setItemSlot(EquipmentSlot.CHEST,ItemStack.EMPTY);
            player.setItemInHand(InteractionHand.MAIN_HAND,example(shield,"defense",points));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            var block=NeoForge.EVENT_BUS.post(new LivingShieldBlockEvent(player,new DamageContainer(player.damageSources().generic(),100),true));
            player.stopUsingItem();
            double[] values={speed.getNewSpeed(),melee.getAmount(),arrow.getBaseDamage(),armor.getAmount(),block.getBlockedDamage()};
            double[] rates=custom?new double[]{20,12,12,-8,16}:new double[]{15,8,8,-5,5};
            if(i==0)base=values;
            // The copper trait adds flat damage after the focus multiplies the incoming 10.
            for(int k=0;k<values.length;k++)
                check(base[k]>0 && Math.abs((values[k]-base[k])/(k==1?10:base[k])-rates[k]*i/400)<0.0001,
                        "Effect "+k+" stage "+i+" got "+values[k]+" from "+base[k]);
            w.result.put("stage_"+i,values);
        }
    }
}
