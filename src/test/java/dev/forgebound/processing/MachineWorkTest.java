package dev.forgebound.processing;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class MachineWorkTest {
    @BeforeAll
    static void bootstrap() {
        if (LoadingModList.get()==null) LoadingModList.of(List.of(),List.of(),List.of(),List.of(),Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void resumesValidLegacyProgressAndDiscardsCorruptBatches() {
        var tag = new CompoundTag();
        tag.putInt("work",17);
        var work = new MachineWork(()->{});
        work.load(tag,"work");
        assertEquals(0,work.progress());
        tag.putString("recipe","test:new_batch");
        work.load(tag,"work");
        assertEquals(17,work.progressFor(ResourceLocation.parse("test:new_batch")));
        work.load(tag,"work",false);
        assertEquals(0,work.progress());
        work.load(tag,"work",true);
        work.select(ResourceLocation.parse("test:new_batch"),false);
        assertEquals(0,work.progress());
    }

    @Test
    void rejectsEarlyBlockedStaleAndDuplicateCompletion() {
        var work = new MachineWork(()->{});
        var input = new ItemStack(Items.IRON_INGOT,3);
        var plan = new MachineWork.Signature(input,new ItemStack(Items.IRON_NUGGET,9),2,40);
        var writes = new AtomicInteger();
        java.util.function.BiConsumer<ItemStack,ItemStack> write = (remaining,result)->{
            assertEquals(1,remaining.getCount());
            assertEquals(64,result.getCount());
            writes.incrementAndGet();
        };
        work.select(ResourceLocation.parse("test:press"),false);
        work.advance(40,39);
        var output = new ItemStack(Items.IRON_NUGGET,55);
        assertFalse(work.finish(plan,input,output,64,write));
        assertTrue(work.advance(40));
        assertFalse(work.finish(plan,input,output.copyWithCount(56),64,write));
        assertFalse(work.finish(plan,input.copyWithCount(1),output,64,write));
        assertFalse(work.finish(plan,new ItemStack(Items.COPPER_INGOT,3),output,64,write));
        assertEquals(40,work.progress());
        assertTrue(work.finish(plan,input,output,64,write));
        assertFalse(work.finish(plan,input,output,64,write));
        assertEquals(1,writes.get());
    }
}
