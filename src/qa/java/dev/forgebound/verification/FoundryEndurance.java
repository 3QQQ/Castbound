package dev.forgebound.verification;

import com.mojang.logging.LogUtils;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.WorkshopDefaults;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Four independent smelteries and four continuous casting lines in a disposable test world. */
final class FoundryEndurance {
    static final int TICKS=12000, STOCK=36000, INGOT=144, PART=72;
    static final ResourceLocation PART_ID=WorkshopDefaults.partId("wide_guard",id("forgebound:bronze"));
    private final List<Rig> RIGS=new ArrayList<>();
    private final long[] SAMPLES=new long[TICKS];
    private long base=-1, wall, paused, blocked;
    boolean advance(net.minecraft.server.MinecraftServer server, java.util.Map<String, Object> result) throws Exception {
        var level=server.overworld();
        if(base<0) {
            for(int n=0;n<4;n++) RIGS.add(setup(level,2+16*n, level.getMaxBuildHeight()-16));
            base=level.getGameTime();
            wall=System.nanoTime();
            log("START four 2x2x3 smelteries and four deep-tank continuous lines; 12000 native ticks");
            return false;
        }
        int elapsed=(int)(level.getGameTime()-base);
        require(elapsed>=1 && elapsed<=TICKS, "Unexpected native clock "+elapsed);
        SAMPLES[elapsed-1]=server.getAverageTickTimeNanos();
        var first=RIGS.getFirst();
        if(elapsed==2000){place(level,first.power(),"minecraft:air");paused=source(level,first);}
        if(elapsed==2200){require(source(level,first)==paused,"Unpowered line drew metal");place(level,first.power(),"minecraft:redstone_block");}
        if(elapsed==6000){collect(level,first);blockOutput(level,first,true);blocked=source(level,first);}
        if(elapsed==6120){require(source(level,first)==blocked,"Full output drew metal");blockOutput(level,first,false);}
        if(elapsed==9000){
            for(var rig:RIGS){
                for(var pos:List.of(rig.smeltery,rig.smelteryDrain,rig.tank,rig.source,rig.machine,rig.table)){
                    var block=level.getBlockEntity(pos);
                    block.loadWithComponents(block.saveWithFullMetadata(level.registryAccess()),level.registryAccess());
                }
            }
            server.saveEverything(false,true,false);
            log("Saved and reloaded live machine and reservoir payloads at tick "+elapsed);
        }
        if(elapsed%20==0) for(var rig:RIGS) service(level,rig);
        if(elapsed%1200==0){
            for(var rig:RIGS)checkBalance(level,rig);
            log("CHECK tick="+elapsed+" cast parts="+RIGS.stream().mapToInt(r->r.parts).sum()+" smelted bronze mB="+RIGS.stream().mapToInt(r->r.bronze).sum());
        }
        if(elapsed==TICKS){
            require(RIGS.stream().allMatch(r->r.parts>=170 && r.bronze>=10000),"Insufficient real processing per rig");
            var sorted=SAMPLES.clone();Arrays.sort(sorted);
            log(String.format(java.util.Locale.ROOT,"PASS native ticks=%d elapsed=%.1f s avgTickSample p50=%.2f ms p95=%.2f ms",
                    elapsed,(System.nanoTime()-wall)/1e9,sorted[TICKS/2]/1e6,sorted[(int)(TICKS*.95)]/1e6));
            result.put("ticks", elapsed);
            result.put("cast_parts", RIGS.stream().mapToInt(r->r.parts).sum());
            result.put("bronze_mb", RIGS.stream().mapToInt(r->r.bronze).sum());
            result.put("elapsed_seconds", (System.nanoTime()-wall)/1e9);
            return true;
        }
        return false;
    }

    static final class Rig {
        final BlockPos smeltery,smelteryDrain,tank,source,machine,table;
        int ingots,bronze,parts;
        Rig(BlockPos smeltery,BlockPos smelteryDrain,BlockPos tank,BlockPos source,BlockPos machine,BlockPos table) {
            this.smeltery=smeltery;this.smelteryDrain=smelteryDrain;this.tank=tank;this.source=source;this.machine=machine;this.table=table;
        }
        BlockPos power(){return machine.above();}
    }

    static Rig setup(ServerLevel level, int x, int y) throws Exception {
        level.setChunkForced(x>>4,0,true);
        var smeltery=new BlockPos(x,y,2);
        var smelteryDrain=new BlockPos(x-1,y,3);
        var fuel=new BlockPos(x+2,y,3);
        chamber(level,x,y,3,3,false);
        place(level,smeltery,"forgebound:smeltery_controller");
        face(level,smelteryDrain,"forgebound:smeltery_drain",Direction.WEST);
        place(level,fuel,"forgebound:seared_tank");
        require(port(level,fuel,Direction.UP).fill(new FluidStack(Fluids.LAVA,4000),IFluidHandler.FluidAction.EXECUTE)==4000,"Cannot charge fuel");
        var tank=new BlockPos(x,y,8);
        var source=new BlockPos(x+2,y,9);
        chamber(level,x,y,9,4,true);
        place(level,tank,"forgebound_metallurgy:deep_tank_controller");
        face(level,source,"forgebound:smeltery_drain",Direction.EAST);
        var owner=level.getBlockEntity(tank);
        var refresh=owner.getClass().getSuperclass().getDeclaredMethod("refreshStructure");
        refresh.setAccessible(true);
        require(Boolean.TRUE.equals(refresh.invoke(owner)),"Deep tank not formed");
        require(port(level,source,Direction.EAST).fill(fluid("bronze",STOCK),IFluidHandler.FluidAction.EXECUTE)==STOCK,"Cannot charge deep tank");
        var machine=source.east();
        var table=machine.east();
        face(level,machine,"forgebound_engineering:continuous_casting",Direction.EAST);
        place(level,table,"forgebound:casting_table");
        var entity=level.getBlockEntity(table);
        var setMold=entity.getClass().getDeclaredField("mold");
        setMold.setAccessible(true);
        setMold.set(entity,stack("forgebound:wide_guard_cast"));
        place(level,machine.above(),"minecraft:redstone_block");
        return new Rig(smeltery,smelteryDrain,tank,source,machine,table);
    }

    private static void chamber(ServerLevel level,int x,int base,int z,int height,boolean lid){
        for(int a=x;a<=x+1;a++)for(int b=z;b<=z+1;b++){
            place(level,new BlockPos(a,base-1,b),"forgebound:seared_bricks");
            if(lid)place(level,new BlockPos(a,base+height,b),"minecraft:glass");
        }
        for(int y=base;y<base+height;y++){
            for(int a=x;a<=x+1;a++){
                place(level,new BlockPos(a,y,z-1),"forgebound:seared_bricks");
                place(level,new BlockPos(a,y,z+2),"forgebound:seared_bricks");
            }
            for(int b=z;b<=z+1;b++){
                place(level,new BlockPos(x-1,y,b),"forgebound:seared_bricks");
                place(level,new BlockPos(x+2,y,b),"forgebound:seared_bricks");
            }
        }
    }

    static void service(ServerLevel level, Rig rig) {
        feed(level, rig);
        var drained = port(level, rig.smelteryDrain, Direction.WEST).drain(fluid("bronze", 4096), IFluidHandler.FluidAction.EXECUTE);
        rig.bronze += drained.getAmount();
        collect(level, rig);
    }

    private static void feed(ServerLevel level,Rig rig){
        var items=items(level,rig.smeltery,Direction.UP);
        if(items.getSlots()<12)return;
        for(int n=0;n<12;n++)if(!items.getStackInSlot(n).isEmpty())return;
        for(int n=0;n<12;n++){
            var metal=stack(n%4==3?"forgebound:tin_ingot":"minecraft:copper_ingot");
            require(items.insertItem(n,metal,false).isEmpty(),"Smeltery rejected intended feed");
            rig.ingots++;
        }
    }

    private static void collect(ServerLevel level,Rig rig) {
        var port=items(level,rig.machine,Direction.DOWN);
        var out=port.getStackInSlot(1);
        if(out.isEmpty() || out.is(net.minecraft.world.item.Items.COBBLESTONE))return;
        require(PART_ID.equals(EquipmentContent.partId(out)) && EquipmentContent.castCharge(out).amount()==PART,"Wrong continuous output");
        rig.parts+=port.extractItem(1,64,false).getCount();
    }

    private static void blockOutput(ServerLevel level,Rig rig,boolean blocked) throws Exception {
        BlockEntity machine=level.getBlockEntity(rig.machine);
        var field=machine.getClass().getDeclaredField("inventory");
        field.setAccessible(true);
        ((ItemStackHandler)field.get(machine)).setStackInSlot(1,blocked?stack("minecraft:cobblestone").copyWithCount(64):ItemStack.EMPTY);
    }

    private static long source(ServerLevel level,Rig rig){
        return port(level,rig.source,Direction.EAST).getFluidInTank(0).getAmount();
    }

    static void checkBalance(ServerLevel level,Rig rig) {
        var items=items(level,rig.smeltery,Direction.UP);
        int raw=0;
        for(int n=0;n<items.getSlots();n++)raw+=items.getStackInSlot(n).getCount();
        var old=port(level,rig.smelteryDrain,Direction.WEST);
        int remaining=0;
        for(int n=0;n<old.getTanks();n++)remaining+=old.getFluidInTank(n).getAmount();
        require(rig.ingots*INGOT==raw*INGOT+remaining+rig.bronze,"Smeltery lost or duplicated input volume");
        var out=items(level,rig.machine,Direction.DOWN).getStackInSlot(1);
        int delivered=out.is(net.minecraft.world.item.Items.COBBLESTONE)?0:out.getCount();
        int ready=MetallurgyContent.extractCastingResult(level,rig.table,64,true).getCount();
        int wet=port(level,rig.table,Direction.UP).getFluidInTank(0).getAmount();
        var machine=level.getBlockEntity(rig.machine);
        int buffered=FluidStack.parseOptional(level.registryAccess(),
                machine.saveWithoutMetadata(level.registryAccess()).getCompound("buffer").getCompound("Fluid")).getAmount();
        require(STOCK==source(level,rig)+wet+buffered+PART*(rig.parts+delivered+ready),
                "Continuous feed lost or duplicated input volume");
    }

    private static IItemHandler items(ServerLevel level,BlockPos pos,Direction face){
        return java.util.Objects.requireNonNull(level.getCapability(Capabilities.ItemHandler.BLOCK,pos,face));
    }
    private static IFluidHandler port(ServerLevel level,BlockPos pos,Direction face){
        return java.util.Objects.requireNonNull(level.getCapability(Capabilities.FluidHandler.BLOCK,pos,face));
    }
    private static void place(ServerLevel level,BlockPos pos,String name){level.setBlockAndUpdate(pos,BuiltInRegistries.BLOCK.get(id(name)).defaultBlockState());}
    private static void face(ServerLevel level,BlockPos pos,String name,Direction face){level.setBlockAndUpdate(pos,BuiltInRegistries.BLOCK.get(id(name)).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,face));}
    private static FluidStack fluid(String metal,int amount){return new FluidStack(BuiltInRegistries.FLUID.get(id("forgebound:molten_"+metal)),amount);}
    private static ItemStack stack(String name){return new ItemStack(BuiltInRegistries.ITEM.getOptional(id(name)).orElseThrow());}
    private static ResourceLocation id(String name){return ResourceLocation.parse(name);}
    private static void require(boolean ok,String msg){if(!ok)throw new IllegalStateException(msg);}
    private static void log(String msg){LogUtils.getLogger().info("SOAK QA {}",msg);}
}
