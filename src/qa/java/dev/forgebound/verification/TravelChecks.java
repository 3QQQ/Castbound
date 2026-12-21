package dev.forgebound.verification;

import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.GearShotEvent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import java.util.List;
import static dev.forgebound.verification.ReleaseChecks.check;

final class TravelChecks {
    private final PathChecks books;
    private final WorldChecks w;
    private final ServerPlayer p;
    TravelChecks(PathChecks books){this.books=books;w=books.w;p=w.player;}

    void run(String stage)throws Exception {
        switch(stage){
            case "arts_travel" -> travel();
            case "arts_newwork" -> work();
            case "arts_loadout" -> loadout();
            case "arts_travel_water" -> water();
            case "arts_travel_restore" -> restore();
            default -> throw new IllegalArgumentException(stage);
        }
    }

    private ItemStack gear(String item,String path)throws Exception {
        return books.specialize(WorldChecks.item("forgebound:"+item),path);
    }

    private void frame(int delta) {
        long t=w.level.getGameTime();
        w.level.getServer().getWorldData().overworldData().setGameTime((t/10)*10+delta);
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
    }

    private void travel()throws Exception{
        var trail=gear("travel_goggles","trail");
        var night=gear("travel_goggles","nightwatch");
        var vest=gear("travel_vest","stealth");
        var swim=gear("travel_vest","swimmer");
        var wings=gear("travel_wings","descent");
        var landing=gear("travel_wings","touchdown");
        var boots=gear("travel_boots","stepper");
        var wading=gear("travel_boots","wading");
        var ordinary=books.trained(w.build(ToolKind.PLATE_HELMET,"copper_helmet_plating","leather_maille"),32);
        check(!books.options(books.open(ordinary)).toString().contains("TRAIL"),"Travel route leaked");
        books.hold(ItemStack.EMPTY);
        p.setItemSlot(EquipmentSlot.HEAD,trail);
        p.setItemSlot(EquipmentSlot.CHEST,vest);
        p.setItemSlot(EquipmentSlot.LEGS,wings);
        p.setItemSlot(EquipmentSlot.FEET,boots);
        w.move(w.bench.south(5));
        p.setOnGround(true);p.setShiftKeyDown(true);
        frame(10);
        p.setPos(p.position().add(1,0,0));frame(10);
        p.setShiftKeyDown(false);
        p.setPos(p.position().add(1,.6,0));frame(10);
        check(p.hasEffect(MobEffects.MOVEMENT_SPEED),"Stealth exit/step boost");
        p.setOnGround(false);p.setShiftKeyDown(true);
        p.setDeltaMovement(.5,-.6,.25);
        p.setPos(p.position().add(1,-.6,0));frame(10);
        check(p.getDeltaMovement().horizontalDistanceSqr()<.2 && Math.abs(p.getDeltaMovement().y+.6)<.001,
                "Descent horizontal only "+p.getDeltaMovement());
        p.setItemSlot(EquipmentSlot.LEGS,landing);
        p.setDeltaMovement(.4,-.4,.4);
        var fall=NeoForge.EVENT_BUS.post(new LivingFallEvent(p,6,1));
        check(!fall.isCanceled() && fall.getDistance()==6 && p.getDeltaMovement().horizontalDistanceSqr()<.0001
                && Math.abs(p.getDeltaMovement().y+.4)<.001,"Touchdown");
        // Walking in distinct cells supplies practice; the same stationary sample cannot farm it.
        var raw=WorldChecks.item("forgebound:travel_vest");
        p.setItemSlot(EquipmentSlot.CHEST,raw);
        p.setOnGround(true);p.setShiftKeyDown(false);
        frame(10);
        for(int i=0;i<15;i++){p.setPos(p.position().add(1,0,0));frame(10);}
        int xp=dev.forgebound.api.v1.ForgeboundApi.progression(raw).values().iterator().next().experience();
        check(xp==1,"Travel learning "+xp);
        for(int i=0;i<20;i++)frame(10);
        check(dev.forgebound.api.v1.ForgeboundApi.progression(raw).values().iterator().next().experience()==xp,"Idle XP");
        books.hold(w.build(ToolKind.PICKAXE,"copper_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding"));
        p.setItemSlot(EquipmentSlot.HEAD,night);
        var cave=w.bench.east(2).atY(w.level.getMinBuildHeight()+1);
        w.place(cave.below(),"minecraft:stone");w.place(cave,"minecraft:stone");
        w.level.setBlockAndUpdate(cave.above(),Blocks.AIR.defaultBlockState());
        p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.TORCH,2));
        w.move(cave);
        check(p.gameMode.destroyBlock(cave) && w.level.getBlockState(cave).is(Blocks.TORCH)
                && p.getOffhandItem().getCount()==1,"Nightwatch torch");
        var archive=(Container)w.level.getBlockEntity(w.storage);
        archive.setItem(2,trail.copy());archive.setItem(3,night.copy());
        archive.setItem(4,vest.copy());archive.setItem(5,swim.copy());
        archive.setItem(6,wings.copy());archive.setItem(7,landing.copy());
        archive.setItem(8,boots.copy());archive.setItem(9,wading.copy());
        w.result.put("travel","8 legal selections, descent, landing, stealth/step, walking XP, idle denied");
    }

    private void restore()throws Exception {
        var archive=(Container)w.level.getBlockEntity(w.storage);
        String[] names={"trail","nightwatch","stealth","swimmer","descent","touchdown","stepper","wading"};
        for(int i=0;i<names.length;i++)check(books.path(archive.getItem(i+2)).equals(names[i]),"Lost "+names[i]);
        w.result.put("restored",8);
    }

    private void water()throws Exception {
        var raw=WorldChecks.item("forgebound:travel_boots");
        var raised=w.modify(raw,new ItemStack(Items.LILY_PAD),new ItemStack(Items.LILY_PAD));
        var level=w.level;
        var traits=dev.forgebound.api.v1.ForgeboundApi.traitLevels(level,raised);
        var trait=net.minecraft.resources.ResourceLocation.parse("forgebound:upgrade_waterwalk");
        check(traits.getOrDefault(trait,0)>0,"Waterwalk upgrade missing "+traits);
        var boot=books.specialize(raised,"wading");
        var vest=gear("travel_vest","swimmer");
        var offer=books.open(boot);
        var links=offer.getClass().getDeclaredMethod("linked");
        links.setAccessible(true);
        check(links.invoke(offer).toString().contains("upgrade_waterwalk"),"Affinity not shown");
        var plain=gear("travel_boots","wading");
        check(!links.invoke(books.open(plain)).toString().contains("upgrade_waterwalk"),"Free waterwalk");
        books.hold(ItemStack.EMPTY);
        p.setItemSlot(EquipmentSlot.FEET,plain);
        p.setItemSlot(EquipmentSlot.CHEST,vest);
        var pos=w.bench.south(4);
        w.level.setBlockAndUpdate(pos,Blocks.WATER.defaultBlockState());
        w.level.setBlockAndUpdate(pos.above(),Blocks.WATER.defaultBlockState());
        p.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
        p.doTick();
        check(p.isInWater(),"Water fixture");
        frame(10);
        p.setPos(pos.getX()+1.5,pos.getY(),pos.getZ()+.5);
        w.place(pos.east().below(),"minecraft:stone");
        p.doTick();p.setOnGround(true);
        check(!p.isInWater(),"Shore fixture");
        frame(10);
        check(p.hasEffect(MobEffects.MOVEMENT_SPEED),"No shore reward");
        // A separate entry into water starts a new, legitimate swimming window.
        p.setItemSlot(EquipmentSlot.CHEST,vest.copy());
        w.level.setBlockAndUpdate(pos.south(),Blocks.WATER.defaultBlockState());
        w.level.setBlockAndUpdate(pos.south().above(),Blocks.WATER.defaultBlockState());
        p.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
        p.doTick();frame(10);
        for(int i=0;i<9;i++)frame(10);
        p.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+1.2);
        p.doTick();p.setXRot(0);p.setYRot(0);p.setSwimming(true);p.setSprinting(true);p.setDeltaMovement(Vec3.ZERO);
        check(p.isInWater() && p.isSwimming(),"Swimming fixture");
        var before=p.position();
        // Force a distinct accepted position after the normal water tick, not a motion from water flow.
        w.level.setBlockAndUpdate(pos.south(2),Blocks.WATER.defaultBlockState());
        w.level.setBlockAndUpdate(pos.south(2).above(),Blocks.WATER.defaultBlockState());
        p.setPos(before.add(0,0,1));
        frame(10);
        check(p.getDeltaMovement().horizontalDistanceSqr()>.01,"No swim stroke "+before+" -> "+p.position()+" sprint "+p.isSprinting()+" route "+books.path(p.getItemBySlot(EquipmentSlot.CHEST)));
        w.result.put("water","actual water/shore, paid waterwalk affinity, no default affinity");
    }

    private void work()throws Exception {
        var sh=books.specialize(w.build(ToolKind.HAMMER,"copper_hammer_head","copper_tough_rod","oak_large_plate","copper_large_plate"),"preserve");
        var pos=w.bench.south(4);
        // Check that the plan filters materials using the actual selected tool rather than the part name.
        var method=Class.forName("dev.forgebound.equipment.WorkshopWork$Area").getDeclaredConstructor(ServerPlayer.class,ItemStack.class,BlockPos.class,net.minecraft.world.level.block.state.BlockState.class);
        method.setAccessible(true);
        books.hold(sh);
        var plan=(net.neoforged.bus.api.Event)method.newInstance(p,sh,pos,Blocks.STONE.defaultBlockState());
        NeoForge.EVENT_BUS.post(plan);
        var allow=plan.getClass().getDeclaredMethod("allows",BlockPos.class);allow.setAccessible(true);
        w.place(pos.east(),"minecraft:iron_ore");
        check(!(boolean)allow.invoke(plan,pos.east()),"Ore filter");
        var chisel=books.specialize(w.build(ToolKind.CHISEL,"copper_chisel_head","oak_pickaxe_handle"),"pattern");
        books.hold(chisel);p.setShiftKeyDown(true);p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.STONE_BRICKS));
        var carve=Class.forName("dev.forgebound.equipment.WorkshopWork$Carve").getDeclaredConstructor(ServerPlayer.class,ItemStack.class,BlockPos.class,net.minecraft.world.level.block.state.BlockState.class,net.minecraft.world.level.block.Block.class);
        carve.setAccessible(true);
        for(var result:List.of(Blocks.STONE_BRICKS,Blocks.CHISELED_SANDSTONE)){
            var c=(net.neoforged.bus.api.Event)carve.newInstance(p,chisel,pos,Blocks.STONE.defaultBlockState(),result);
            NeoForge.EVENT_BUS.post(c);
            check((boolean)c.getClass().getMethod("allowed").invoke(c)==(result==Blocks.STONE_BRICKS),"Pattern sample");
        }
        for(var pair:List.of("shovel:leveling","scythe:tending","hatchet:stripwood")){
            var kind=pair.split(":")[0];
            var items=dev.forgebound.equipment.EffectiveRecipeCatalog.current(w.level).assemblies(w.level);
            var candidate=items.stream().map(row->row.output()).filter(stack->EquipmentContent.gearKind(stack)!=null
                    && EquipmentContent.gearKind(stack).typeId().getPath().equals(kind)
                    && !EquipmentContent.gearDefinition(stack).getNamespace().equals("forgebound_agriculture")).findFirst().orElseThrow();
            var tool=books.specialize(candidate,pair.split(":")[1]);
            books.hold(tool);
            var a=(net.neoforged.bus.api.Event)method.newInstance(p,tool,pos,Blocks.STONE.defaultBlockState());
            NeoForge.EVENT_BUS.post(a);
            w.place(pos.above(),"minecraft:stone");w.place(pos.east(),"minecraft:poppy");
            var cell=kind.equals("shovel")?pos.above():pos.east();
            check(!(boolean)allow.invoke(a,cell),"Work filter "+kind);
        }
        var shovel=books.specialize(w.build(ToolKind.SHOVEL,"copper_shovel_head","oak_pickaxe_handle"),"leveling");
        books.hold(shovel);w.move(pos);
        w.place(pos,"minecraft:dirt");w.place(pos.east().above(),"minecraft:dirt");
        check(p.gameMode.destroyBlock(pos),"Grade primary");
        p.setShiftKeyDown(true);
        check(!p.gameMode.destroyBlock(pos.east().above()) && w.level.getBlockState(pos.east().above()).is(Blocks.DIRT),"Grade guard");
        p.setShiftKeyDown(false);
        check(p.gameMode.destroyBlock(pos.east().above()),"Grade override");
        w.result.put("filters","leveling, tending, stripping, carving sample and ore");
    }

    private void loadout()throws Exception {
        var rows=dev.forgebound.equipment.EffectiveRecipeCatalog.current(w.level).assemblies(w.level);
        var cross=rows.stream().map(row->row.output()).filter(s->EquipmentContent.gearKind(s)==ToolKind.CROSSBOW).findFirst().orElseThrow();
        var launcher=books.specialize(cross,"loadout");
        var bolts=rows.stream().map(row->row.output()).filter(s->EquipmentContent.gearKind(s)==ToolKind.BOLT).toList();
        check(!bolts.isEmpty(),"No bolts");
        var chosen=bolts.getFirst().copy();
        books.hold(launcher);
        var shot=GearShotEvent.class.getDeclaredConstructor(net.minecraft.world.entity.player.Player.class,ItemStack.class,AbstractArrow.class,ItemStack.class);
        shot.setAccessible(true);
        var arrow=new Arrow(EntityType.ARROW,w.level);
        arrow.setOwner(p);
        NeoForge.EVENT_BUS.post(shot.newInstance(p,launcher,arrow,chosen));
        var arts=Class.forName("dev.forgebound.progression.CombatArts");
        var memory=arts.getDeclaredMethod("loadout",ServerPlayer.class,ItemStack.class);memory.setAccessible(true);
        check(EquipmentContent.gearMaterials(chosen).equals(memory.invoke(null,p,launcher)),"Bolt memory");
        var alternate=bolts.stream().filter(b->!EquipmentContent.gearMaterials(b).equals(EquipmentContent.gearMaterials(chosen))).findFirst();
        var ammo=Class.forName("dev.forgebound.equipment.WorkshopWork$Ammo");
        var event=(net.neoforged.bus.api.Event)ammo.getConstructor(ServerPlayer.class,ItemStack.class).newInstance(p,launcher);
        NeoForge.EVENT_BUS.post(event);
        var preferred=ammo.getDeclaredMethod("preferred",ItemStack.class);preferred.setAccessible(true);
        check((boolean)preferred.invoke(event,chosen) && !((boolean)preferred.invoke(event,new ItemStack(Items.ARROW))),"Resolved preference");
        if(alternate.isPresent())check(!(boolean)preferred.invoke(event,alternate.get()),"Wrong composition");
        var select=Class.forName("dev.forgebound.equipment.RangedUse").getDeclaredMethod("standardAmmunition",
                net.minecraft.world.entity.player.Player.class,ItemStack.class,boolean.class,boolean.class);
        select.setAccessible(true);
        p.getInventory().setItem(4,chosen);
        if(alternate.isPresent())p.getInventory().setItem(1,alternate.get());
        Object picked=select.invoke(null,p,launcher,true,true);
        var stock=picked.getClass().getDeclaredMethod("stack");stock.setAccessible(true);
        check(stock.invoke(picked)==chosen,"Default hand inventory ignored preference");
        if(alternate.isPresent()){
            p.setItemInHand(InteractionHand.OFF_HAND,alternate.get());
            check(stock.invoke(select.invoke(null,p,launcher,true,true))==alternate.get(),"Explicit offhand ignored");
        }
        var suppression=books.specialize(cross,"suppress");
        books.hold(suppression);
        var bolt=new Arrow(EntityType.ARROW,w.level);bolt.setOwner(p);
        NeoForge.EVENT_BUS.post(shot.newInstance(p,suppression,bolt,chosen));
        var foe=new Zombie(w.level);foe.setPos(p.position().add(0,0,4));foe.setSprinting(true);
        check(foe.hurt(p.damageSources().arrow(bolt,p),2) && foe.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                && foe.hasEffect(MobEffects.GLOWING) && !foe.isSprinting(),"Suppression");
        var knife=books.specialize(rows.stream().map(row->row.output()).filter(b->EquipmentContent.gearKind(b)==ToolKind.DAGGER)
                .findFirst().orElseThrow(),"drawknife");
        books.hold(knife);
        var thrown=new Arrow(EntityType.ARROW,w.level);thrown.setOwner(p);
        NeoForge.EVENT_BUS.post(shot.newInstance(p,knife,thrown,knife));
        var victim=new Zombie(w.level);victim.setPos(p.position().add(0,0,2));
        check(victim.hurt(p.damageSources().arrow(thrown,p),2),"Dagger mark");
        victim.invulnerableTime=0;
        check(victim.hurt(p.damageSources().playerAttack(p),2) && victim.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Dagger follow-up");
        w.result.put("loadout","actual inventory preference, explicit offhand, suppression, dagger follow-up");
    }
}
