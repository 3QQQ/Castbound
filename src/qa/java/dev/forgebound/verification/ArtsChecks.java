package dev.forgebound.verification;

import dev.forgebound.equipment.GearShotEvent;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;

import static dev.forgebound.verification.ReleaseChecks.check;

/** Exercise technique selection via the real manual offer, including both network codecs. */
final class ArtsChecks {
    private final PathChecks books;
    private final WorldChecks w;
    private final ServerPlayer p;

    ArtsChecks(PathChecks books) {this.books=books;w=books.w;p=w.player;}

    void run(String stage)throws Exception {
        switch(stage) {
            case "arts_melee" -> melee();
            case "arts_ranged" -> ranged();
            case "arts_area" -> area();
            case "arts_defense" -> defense();
            case "arts_restore" -> restore();
            case "arts_catalog" -> catalog();
            case "arts_crops" -> crops();
            case "arts_travel","arts_newwork","arts_loadout","arts_travel_restore","arts_travel_water" -> new TravelChecks(books).run(stage);
            case "arts_balance_cost","arts_balance_curve","arts_balance_combat","arts_balance_material","arts_balance_guard","arts_balance_custom","arts_balance_batch" ->
                    new BalanceChecks(books).run(stage);
            case "arts_matrix_work","arts_matrix_melee","arts_matrix_defense","arts_matrix_curve","arts_matrix_stacked","arts_matrix_links","arts_matrix_mixedarmor","arts_matrix_sweep","arts_matrix_ceiling","arts_affinity_core","arts_affinity_pack","arts_affinity_retry","arts_affinity_r7","arts_affinity_r7_override" -> new MatrixChecks(books).run(stage);
            default -> throw new IllegalArgumentException(stage);
        }
    }

    private void catalog()throws Exception {
        var rows=dev.forgebound.equipment.EffectiveRecipeCatalog.current(w.level).assemblies(w.level);
        var samples=new java.util.ArrayList<ItemStack>();
        rows.forEach(row->samples.add(row.output()));
        samples.addAll(CatalogChecks.creative(p));
        for(String id:java.util.List.of("travel_vest","travel_goggles","travel_wings","travel_boots"))
            samples.add(WorldChecks.item("forgebound:"+id));
        var results=new java.util.TreeMap<String,String>();
        var types=java.util.EnumSet.noneOf(ToolKind.class);
        for(var item:samples){
            var kind=EquipmentContent.gearKind(item);
            if(kind==null || !EquipmentContent.isWorkingGear(item))continue;
            types.add(kind);
            var id=EquipmentContent.gearDefinition(item);
            var name=id==null?item.getDescriptionId():id.toString();
            if(results.containsKey(name))continue;
            var prepared=books.trained(item,12);
            check(books.points(prepared)==12,"No training component on "+name);
            var snapshot=prepared.copy();
            var offer=books.open(prepared);
            check(ItemStack.matches(snapshot,prepared),"Preview changed "+name);
            if(kind==ToolKind.ARROW || kind==ToolKind.BOLT || name.startsWith("forgebound_agriculture:")){
                check(offer==null,"Premature choice "+name);
                results.put(name,"gated");
                continue;
            }
            check(offer!=null,"No offer "+name+" "+w.lastMessage);
            var list=books.options(offer);
            check(list.size()>=2 && list.size()<=6 && list.stream().distinct().count()==list.size(),"Bad list "+name);
            results.put(name,list.toString());
        }
        var missing=java.util.EnumSet.allOf(ToolKind.class);missing.removeAll(types);
        check(missing.isEmpty(),"Missing kinds "+missing);
        w.result.put("kinds",types.size());
        w.result.put("definitions",results.size());
        w.result.put("choices",results);
    }

    private void crops()throws Exception {
        var cat=dev.forgebound.api.v1.ForgeboundApi.catalog(w.level);
        var head=cat.partStack(net.minecraft.resources.ResourceLocation.parse("forgebound_agriculture:field_hoe_head")).orElseThrow();
        var tool=w.assemble(ToolKind.HOE,java.util.List.of(head,cat.partStack(WorldChecks.id("hoe_handle")).orElseThrow()));
        var pos=w.bench.south(5);
        for(int i=0;i<4;i++){books.plant(pos,false);books.harvest(tool,false,0);}
        var select=books.specialize(tool,"select");
        books.plant(pos,false);books.harvest(select,false,0);
        books.plant(pos,true);books.plant(pos.north(),true);books.plant(pos.south(),false);
        books.harvest(select,true,0);
        check(books.age(pos)==0 && books.age(pos.north())==7 && books.age(pos.south())==0,"Single sample lost");
        w.level.getServer().getWorldData().overworldData().setGameTime(w.level.getGameTime()+300);
        books.plant(pos,true);books.plant(pos.south(),false);books.harvest(select,true,0);
        check(books.age(pos.north())==0 && books.age(pos.south())==7,"Expired sample");
        w.result.put("crop","single sample, centre, expiry");
    }

    private Zombie foe(double distance) {
        var target=new Zombie(w.level);
        target.setPos(p.position().add(0,0,distance));
        return target;
    }

    private void strike(Zombie target) {
        target.invulnerableTime=0;
        check(target.hurt(p.damageSources().playerAttack(p),2),"No hit");
    }

    private void melee()throws Exception {
        var blade=w.build(ToolKind.BROADSWORD,"copper_sword_blade","oak_pickaxe_handle","copper_wide_guard");
        var rapier=w.build(ToolKind.RAPIER,"copper_sword_blade","oak_pickaxe_handle","copper_crossbar");
        var sword=w.build(ToolKind.LONGSWORD,"copper_sword_blade","oak_pickaxe_handle","copper_hand_guard");
        var pan=w.build(ToolKind.FRYING_PAN,"copper_frying_pan_head","oak_pickaxe_handle");
        var hammer=w.build(ToolKind.WARHAMMER,"copper_hammer_head","copper_tough_rod","oak_large_plate","copper_large_plate");
        var options=books.options(books.open(books.trained(rapier,8))).toString();
        check(options.contains("DUEL") && !options.contains("BREACH"),"Armor bypass duplication "+options);
        var duel=books.specialize(rapier,"duel");
        books.hold(duel);
        var target=foe(1);
        strike(target);
        check(!target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Early duel");
        w.level.getServer().getWorldData().overworldData().setGameTime(w.level.getGameTime()+6);
        strike(target);
        check(target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Second stab");
        var retreat=books.specialize(rapier,"retreat");
        books.hold(retreat);
        p.setOnGround(true);
        p.setShiftKeyDown(true);
        p.setXRot(0);
        p.setYRot(0);
        p.setDeltaMovement(Vec3.ZERO);
        var second=foe(1);
        strike(second);
        w.level.getServer().getWorldData().overworldData().setGameTime(w.level.getGameTime()+6);
        strike(second);
        check(p.getDeltaMovement().z<-.4,"Missing retreat "+p.getDeltaMovement());
        books.hold(books.specialize(sword,"lunge"));
        p.setSprinting(true);
        p.setDeltaMovement(0,.2,.6);
        strike(foe(1));
        check(Math.abs(p.getDeltaMovement().z)<.001 && Math.abs(p.getDeltaMovement().y-.2)<.001,"Lunge braking");
        books.hold(books.specialize(hammer,"intercept"));
        var rusher=foe(1);
        rusher.setSprinting(true);
        strike(rusher);
        check(!rusher.isSprinting() && rusher.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Rush");
        books.hold(books.specialize(pan,"drive"));
        p.setShiftKeyDown(true);
        var pushed=foe(1);
        strike(pushed);
        check(Math.abs(pushed.getDeltaMovement().x)>.1,"Pan push "+pushed.getDeltaMovement());
        books.hold(books.specialize(blade,"sweep"));
        var side=foe(1);
        side.setPos(side.position().add(1,0,0));
        w.level.addFreshEntity(side);
        var hp=side.getHealth();
        strike(foe(1));
        check(side.getDeltaMovement().x>0 && side.getHealth()==hp,"Sweep copied damage or missed "+side.getDeltaMovement());
        var archive=(Container)w.level.getBlockEntity(w.storage);
        archive.setItem(1,duel.copy());
        w.result.put("melee","duel, retreat, lunge, intercept, drive, sweep");
        w.result.put("rapier",options);
    }

    private void restore()throws Exception {
        var saved=((Container)w.level.getBlockEntity(w.storage)).getItem(1);
        check(books.path(saved).equals("duel") && books.points(saved)==32,"Lost selection");
        check(books.options(books.open(saved)).toString().contains("DUEL"),"Missing saved route");
        w.result.put("restored",books.path(saved));
    }

    private void shoot(ItemStack gear,Zombie target)throws Exception {
        var shot=GearShotEvent.class.getDeclaredConstructor(net.minecraft.world.entity.player.Player.class,ItemStack.class,AbstractArrow.class,ItemStack.class);
        shot.setAccessible(true);
        var arrow=new Arrow(EntityType.ARROW,w.level);
        arrow.setOwner(p);
        NeoForge.EVENT_BUS.post(shot.newInstance(p,gear,arrow,ItemStack.EMPTY));
        target.invulnerableTime=0;
        check(target.hurt(p.damageSources().arrow(arrow,p),2),"Miss");
        w.level.getServer().getWorldData().overworldData().setGameTime(w.level.getGameTime()+3);
    }

    private void ranged()throws Exception {
        var bow=w.build(ToolKind.SHORTBOW,"oak_classic_bow_limb","string_bowstring","oak_classic_bow_limb");
        var longbow=w.build(ToolKind.LONGBOW,"oak_classic_bow_limb","string_bowstring","oak_classic_bow_limb","oak_large_plate");
        var star=w.build(ToolKind.SHURIKEN,"copper_shuriken","copper_shuriken","copper_shuriken","copper_shuriken");
        var draw=books.specialize(bow,"quickdraw");
        books.hold(draw);
        shoot(draw,foe(4));
        p.startUsingItem(InteractionHand.MAIN_HAND);
        for(int expected:new int[]{16,20}) {
            var use=NeoForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Tick(p,draw,20));
            check(use.getDuration()==expected,"Quickdraw "+use.getDuration());
        }
        p.stopUsingItem();
        var ranging=books.specialize(longbow,"rangefinder");
        books.hold(ranging);
        var target=foe(18);
        shoot(ranging,target);
        check(target.hasEffect(MobEffects.GLOWING) && w.lastMessage.toString().contains("range_both"),"Ranging "+w.lastMessage);
        var chase=books.specialize(star,"pursuit");
        books.hold(chase);
        var other=foe(6);
        shoot(chase,other);
        check(!other.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Early pursuit");
        shoot(chase,other);
        check(other.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Pursuit");
        var flank=books.specialize(bow,"flank");
        books.hold(flank);
        var foe=foe(8);
        shoot(flank,foe(5));
        shoot(flank,foe);
        check(foe.hasEffect(MobEffects.GLOWING) && p.hasEffect(MobEffects.MOVEMENT_SPEED),"Flank");
        w.result.put("ranged","single charge, range, repeat and switch");
    }

    private void area()throws Exception {
        var hammer=w.build(ToolKind.HAMMER,"copper_hammer_head","copper_tough_rod","oak_large_plate","copper_large_plate");
        var pos=w.bench.south(4);
        for(String mode:new String[]{"trench","preserve"}){
            var tool=books.specialize(hammer,mode);
            books.hold(tool);
            w.move(pos.above());
            p.setXRot(90);
            p.setYRot(0);
            for(var at:net.minecraft.core.BlockPos.betweenClosed(pos.offset(-1,0,-1),pos.offset(1,0,1)))w.place(at,"minecraft:stone");
            w.place(pos.north(),"minecraft:iron_ore");
            w.place(pos.east(),"minecraft:andesite");
            if(mode.equals("preserve"))p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.ANDESITE));
            check(p.gameMode.destroyBlock(pos),"Primary");
            check(w.level.getBlockState(pos.north()).is(Blocks.IRON_ORE)
                    && w.level.getBlockState(pos.east()).is(Blocks.ANDESITE)
                    && w.level.isEmptyBlock(pos.south()) && w.level.isEmptyBlock(pos.west())==mode.equals("preserve"),
                    "Invalid area "+mode+" "+w.level.getBlockState(pos.north())+" "+w.level.getBlockState(pos.east())+" "+w.level.getBlockState(pos.west()));
        }
        w.result.put("area","axis, ore, sample, centre");
    }

    private void defense()throws Exception {
        var helm=books.specialize(w.build(ToolKind.PLATE_HELMET,"copper_helmet_plating","leather_maille"),"sentry");
        var chest=books.specialize(w.build(ToolKind.PLATE_CHESTPLATE,"copper_chestplate_plating","leather_maille"),"rally");
        var pants=books.specialize(w.build(ToolKind.PLATE_LEGGINGS,"copper_leggings_plating","leather_maille"),"sidestep");
        var boots=books.specialize(w.build(ToolKind.PLATE_BOOTS,"copper_boots_plating","leather_maille"),"landing");
        var shield=books.specialize(w.build(ToolKind.TRAVELERS_SHIELD,"oak_travelers_shield_core","leather_shield_face"),"screening");
        books.hold(shield);
        var attacker=foe(5);
        var arrow=new Arrow(EntityType.ARROW,w.level);
        arrow.setOwner(attacker);
        var source=p.damageSources().arrow(arrow,attacker);
        dev.forgebound.api.v1.CoreApi.shieldBlocked(p,shield,5,source);
        check(attacker.hasEffect(MobEffects.GLOWING),"Screening");
        attacker.removeEffect(MobEffects.GLOWING);
        p.removeEffect(MobEffects.MOVEMENT_SPEED);
        books.hold(ItemStack.EMPTY);
        for(int i=0;i<65;i++)p.tick();
        p.setItemSlot(EquipmentSlot.HEAD,helm);
        p.setItemSlot(EquipmentSlot.CHEST,chest);
        p.setItemSlot(EquipmentSlot.LEGS,pants);
        p.setItemSlot(EquipmentSlot.FEET,boots);
        p.setOnGround(true);
        p.setYRot(0);
        p.xxa=1;
        p.setDeltaMovement(Vec3.ZERO);
        check(p.hurt(source,14),"No damage");
        check(attacker.hasEffect(MobEffects.GLOWING),"Lookout");
        check(p.hasEffect(MobEffects.MOVEMENT_SPEED) && p.getEffect(MobEffects.MOVEMENT_SPEED).getDuration()>=32,"Rally");
        check(Math.abs(p.getDeltaMovement().x)>.1,"Sidestep "+p.getDeltaMovement());
        p.setShiftKeyDown(true);
        p.setDeltaMovement(.5,-.4,.5);
        var fall=NeoForge.EVENT_BUS.post(new LivingFallEvent(p,6,1));
        check(!fall.isCanceled() && fall.getDistance()==6 && p.getDeltaMovement().horizontalDistanceSqr()<.001
                && Math.abs(p.getDeltaMovement().y+.4)<.001,"Boots");
        w.result.put("defense","shield, helm, chest, legs, landing; fall damage unchanged");
    }
}
