package dev.forgebound.verification;

import com.mojang.logging.LogUtils;
import dev.forgebound.material.MaterialReload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static dev.forgebound.verification.ReleaseChecks.check;
import static dev.forgebound.verification.WorldChecks.id;

/** Identical reload-only workload for comparing different builds on copies of the same world. */
final class ReloadChecks {
    private static final List<String> LABELS=List.of("warmup","enable","withdraw");
    private final MinecraftServer server;
    private final Map<String,Object> result;
    private final List<String> original;
    private int round;
    private long wall, cpu, mainThread, gc;
    private UUID revision;
    private CompletableFuture<Void> reload;

    ReloadChecks(MinecraftServer server,Map<String,Object> result) throws Exception {
        this.server=server;
        this.result=result;
        original=List.copyOf(server.getPackRepository().getSelectedIds());
        check(!original.contains("file/qa_reload_cost"),"Use a clean map copy");
        var folder=server.getWorldPath(LevelResource.DATAPACK_DIR).resolve("qa_reload_cost");
        var prices=folder.resolve("data/forgebound/forgebound/acquisition_costs");
        Files.createDirectories(prices);
        Files.writeString(folder.resolve("pack.mcmeta"),"""
                {"pack":{"pack_format":48,"description":"Temporary acquisition override"}}
                """);
        Files.writeString(prices.resolve("stone.json"),"""
                {"tier":2,"basis":"qa_reload","unit_cost":0.25}
                """);
        server.getPackRepository().reload();
    }

    boolean advance() {
        if (reload!=null) {
            if (!reload.isDone()) return false;
            reload.join();
            long elapsed=System.nanoTime()-wall;
            long work=process()-cpu;
            long active=thread()-mainThread;
            long pauses=gcTime()-gc;
            var catalog=MaterialReload.get(server.getResourceManager());
            var current=MaterialReload.revision(server.getResourceManager());
            check(!current.equals(revision),"Stale revision");
            check(catalog.acquisitionTier(id("stone")).orElseThrow()==(round==1?2:1),"Override not applied");
            var data=Map.of("wall_ms",elapsed/1e6,"process_cpu_ms",work/1e6,"main_cpu_ms",active/1e6,
                    "gc_ms",pauses,"recipes",server.getRecipeManager().getRecipes().size(),"materials",catalog.materialIds().size());
            result.put(LABELS.get(round),data);
            LogUtils.getLogger().info("QA RELOAD {} {}",LABELS.get(round),data);
            if (++round==LABELS.size()) return true;
        }
        var list=new ArrayList<>(original);
        if (round==1) list.add("file/qa_reload_cost");
        revision=MaterialReload.revision(server.getResourceManager());
        gc=gcTime();
        cpu=process();
        mainThread=thread();
        wall=System.nanoTime();
        reload=server.reloadResources(list);
        return false;
    }

    private static long process() {
        return ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os
                ? os.getProcessCpuTime() : 0;
    }
    private static long thread() { return ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime(); }
    private static long gcTime() { return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(bean->bean.getCollectionTime()).sum(); }
}
