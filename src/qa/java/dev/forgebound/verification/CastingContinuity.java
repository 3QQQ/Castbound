package dev.forgebound.verification;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.Map;
import java.util.Objects;
import static dev.forgebound.verification.ReleaseChecks.check;
import static dev.forgebound.verification.WorldChecks.id;
import static dev.forgebound.verification.WorldChecks.item;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.*;

/** Observe real chunk retirement and real casting ticks, without advancing the machine by hand. */
final class CastingContinuity {
    private final ServerLevel level;
    private final Map<String,Object> result;
    private final ChunkPos chunk;
    private final BlockPos tank,drain,line,table;
    private int phase,elapsed;

    CastingContinuity(ServerLevel level,Map<String,Object> result) {
        this.level=level;
        this.result=result;
        var spawn=new ChunkPos(level.getSharedSpawnPos());
        chunk=new ChunkPos(spawn.x+24,spawn.z+24);
        tank=chunk.getBlockAt(5,level.getMaxBuildHeight()-16,5);
        drain=tank.south().east(2);
        line=drain.east();
        table=line.east();
    }

    boolean advance() throws Exception {
        check(++elapsed<=1600,"Timeout during casting phase "+phase);
        switch(phase){
            case 0 -> {
                check(level.setChunkForced(chunk.x,chunk.z,true),"Expected unused QA chunk");
                level.getChunkAt(tank);
                build();
                var source=fluid(drain,Direction.EAST);
                int capacity=source.fill(copper(80000),SIMULATE);
                check(capacity==64000 && amount(source)==0,"Capacity simulation changed the tank "+capacity);
                check(source.fill(copper(72),EXECUTE)==72,"Cannot supply the first half");
                result.put("capacity_mb",capacity);
                power(true);
                next();
            }
            case 1 -> {
                if(elapsed<18)return false;
                assertVolumes(0,72);
                var gold=new FluidStack(BuiltInRegistries.FLUID.get(id("molten_gold")),144);
                check(fluid(drain,Direction.EAST).fill(gold,EXECUTE)==144,"Cannot test incompatible supply");
                next();
            }
            case 2 -> {
                if(elapsed<12)return false;
                assertVolumes(144,72);
                power(false);
                var gold=fluid(drain,Direction.EAST).drain(144,EXECUTE);
                check(gold.getAmount()==144 && gold.getFluid()==BuiltInRegistries.FLUID.get(id("molten_gold")),"Incompatible fluid lost");
                check(level.setChunkForced(chunk.x,chunk.z,false),"Ticket was lost");
                next();
            }
            case 3 -> {
                if(level.getChunkSource().hasChunk(chunk.x,chunk.z))return false;
                result.put("ticks_until_unloaded",elapsed);
                next();
            }
            case 4 -> {
                if(elapsed<20)return false;
                check(!level.getChunkSource().hasChunk(chunk.x,chunk.z),"Chunk unexpectedly reloaded");
                check(level.setChunkForced(chunk.x,chunk.z,true),"Cannot reload chunk");
                level.getChunkAt(tank);
                next();
            }
            case 5 -> {
                if(elapsed<16)return false;
                assertVolumes(0,72);
                var stack=fluid(table,Direction.UP).getFluidInTank(0);
                check(stack.getFluid()==copper(1).getFluid(),"Wrong saved metal");
                result.put("retained_pour_mb",72);
                blockOutput(true);
                check(fluid(drain,Direction.EAST).fill(copper(216),EXECUTE)==216,"Missing refill");
                power(true);
                next();
            }
            case 6 -> {
                if(elapsed<16)return false;
                assertVolumes(216,72);
                check(items(line,Direction.DOWN).getStackInSlot(1).getCount()==64,"Full storage changed");
                blockOutput(false);
                result.put("blocked_ticks",elapsed);
                next();
            }
            case 7 -> {
                if(elapsed<225)return false;
                assertVolumes(0,0);
                var output=items(line,Direction.DOWN);
                var ingots=output.extractItem(1,64,false);
                check(ingots.is(Items.COPPER_INGOT) && ingots.getCount()==2
                        && output.extractItem(1,64,false).isEmpty() && items(table,Direction.DOWN).getStackInSlot(0).isEmpty(),
                        "Expected two ingots for 288 mB, found "+ingots);
                check(items(table,Direction.UP).getStackInSlot(0).is(item("forgebound:ingot_cast").getItem()),"Cast lost");
                result.put("returned_gold_mb",144);
                result.put("copper_in_mb",288);
                result.put("ingots_out",2);
                result.put("cast_retained",true);
                power(false);
                level.setChunkForced(chunk.x,chunk.z,false);
                return true;
            }
        }
        return false;
    }

    private void build() throws Exception {
        for(int y=-1;y<=4;y++) for(int x=-1;x<=2;x++) for(int z=0;z<=3;z++) {
            boolean inX=x==0 || x==1;
            boolean inZ=z==1 || z==2;
            boolean end=y==-1 || y==4;
            if (end ? inX && inZ : inX != inZ)
                level.setBlockAndUpdate(tank.offset(x,y,z),y==4?Blocks.GLASS.defaultBlockState()
                        :BuiltInRegistries.BLOCK.get(id("seared_bricks")).defaultBlockState());
        }
        level.setBlockAndUpdate(tank,BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("forgebound_metallurgy:deep_tank_controller")).defaultBlockState());
        face(drain,"forgebound:smeltery_drain");
        var controller=Objects.requireNonNull(level.getBlockEntity(tank));
        var refresh=controller.getClass().getSuperclass().getDeclaredMethod("refreshStructure");
        refresh.setAccessible(true);
        check(Boolean.TRUE.equals(refresh.invoke(controller)),"Chamber did not form");
        face(line,"forgebound_engineering:continuous_casting");
        level.setBlockAndUpdate(table,BuiltInRegistries.BLOCK.get(id("casting_table")).defaultBlockState());
        check(items(table,Direction.UP).insertItem(0,item("forgebound:ingot_cast"),false).isEmpty(),"Cannot insert cast");
    }

    private void face(BlockPos pos,String key) {
        var block=BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse(key));
        level.setBlockAndUpdate(pos,block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST));
    }

    private void blockOutput(boolean full) throws Exception {
        var machine=Objects.requireNonNull(level.getBlockEntity(line));
        var field=machine.getClass().getDeclaredField("inventory");
        field.setAccessible(true);
        ((ItemStackHandler)field.get(machine)).setStackInSlot(1,full?new ItemStack(Items.COBBLESTONE,64):ItemStack.EMPTY);
    }

    private void assertVolumes(int source,int poured) {
        int stored=amount(fluid(drain,Direction.EAST));
        int actual=amount(fluid(table,Direction.UP));
        check(stored==source && actual==poured,"Unexpected fluid balance in phase "+phase+": "+stored+"/"+actual);
    }

    private static int amount(IFluidHandler tank) { return tank.getFluidInTank(0).getAmount(); }
    private static FluidStack copper(int amount) { return new FluidStack(BuiltInRegistries.FLUID.get(id("molten_copper")),amount); }
    private IFluidHandler fluid(BlockPos pos,Direction side) {
        return Objects.requireNonNull(level.getCapability(Capabilities.FluidHandler.BLOCK,pos,side),"Missing fluid handler "+pos);
    }
    private IItemHandler items(BlockPos pos,Direction side) {
        return Objects.requireNonNull(level.getCapability(Capabilities.ItemHandler.BLOCK,pos,side),"Missing item handler "+pos);
    }
    private void power(boolean on){ level.setBlockAndUpdate(line.above(),(on?Blocks.REDSTONE_BLOCK:Blocks.AIR).defaultBlockState()); }
    private void next(){ elapsed=0; phase++; }
}
