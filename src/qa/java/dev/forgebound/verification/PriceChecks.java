package dev.forgebound.verification;

import com.mojang.logging.LogUtils;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialReload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import static dev.forgebound.verification.ReleaseChecks.check;

/** Request detailed prices off-tick, as an operator would. Only publish finished results on the server thread. */
final class PriceChecks {
    private final MinecraftServer server;
    private final MaterialCatalog catalog;
    private final Map<String,Object> result;
    private final List<ResourceLocation> targets;
    private final Map<String,Object> prices=new TreeMap<>();
    private final Map<String,Long> slow=new TreeMap<>();
    private final AtomicInteger submissions = new AtomicInteger();
    private final Executor worker;
    private final long start=System.nanoTime();
    private long queryStart;
    private int ticks;
    private int index;
    private int unitCosts;
    private long maxRequest;
    private CompletableFuture<Optional<MaterialCatalog.AcquisitionQuote>> pending;
    private ResourceLocation item;

    PriceChecks(MinecraftServer server,Map<String,Object> result) {
        this.server=server;
        this.catalog=MaterialReload.get(server.getResourceManager());
        this.result=result;
        worker=job->{
            submissions.incrementAndGet();
            net.minecraft.Util.backgroundExecutor().execute(()->{
                check(!server.isSameThread(),"Detailed price on server thread");
                job.run();
            });
        };
        targets=catalog.materialIds().stream().filter(id->catalog.acquisitionTier(id).isPresent()).sorted().toList();
        check(!targets.isEmpty(),"No priced materials");
    }

    boolean advance() {
        ticks++;
        check(catalog==MaterialReload.get(server.getResourceManager()),"Unexpected revision change");
        if(pending!=null && !pending.isDone()) {
            if(ticks%400==0)LogUtils.getLogger().info("QA PRICE waiting for {} ({}/{})",item,index,targets.size());
            return false;
        }
        // High-throughput direct lookups may settle in the same tick, bounded by a small time slice.
        long slice=System.nanoTime();
        do {
            if(pending!=null) {
                var quote=pending.join().orElseThrow();
                var summary=catalog.acquisitionSummary(item).orElseThrow();
                check(summary.tier()==quote.tier() && summary.basis().equals(quote.basis())
                        && summary.powerTier().equals(quote.powerTier()),"Summary changed "+item);
                if(quote.unitCost().isPresent()) {
                    check(Double.isFinite(quote.unitCost().get()) && quote.unitCost().get()>=0,"Invalid work "+item);
                    unitCosts++;
                }
                check(catalog.acquisitionQuoteAsync(item,worker).isDone(),"Missed completed cache for "+item);
                prices.put(item.toString(),List.of(quote.tier(),quote.powerTier().orElse(-1),quote.unitCost().orElse(-1d),
                        quote.basis(),quote.workRecipe().map(Object::toString).orElse("")));
                long ms=(System.nanoTime()-queryStart)/1_000_000;
                if(ms>=500)slow.put(item.toString(),ms);
                if(index%100==0 || ms>1000)LogUtils.getLogger().info("QA PRICE {}/{} {} {} ms",index,targets.size(),item,ms);
                pending=null;
            }
            if(index==targets.size()) {
                result.put("unit_costs",unitCosts);
                result.put("tiers",targets.size());
                result.put("prices",prices);
                result.put("ticks",ticks);
                result.put("background_jobs",submissions.get());
                result.put("long_queries_ms",slow);
                result.put("duration_ms",(System.nanoTime()-start)/1_000_000);
                result.put("max_submission_ms",maxRequest/1e6);
                check(unitCosts>0 && submissions.get()>0,"Expected some calculated costs");
                return true;
            }
            item=targets.get(index++);
            queryStart=System.nanoTime();
            pending=catalog.acquisitionQuoteAsync(item,worker);
            int jobs=submissions.get();
            var duplicate=catalog.acquisitionQuoteAsync(item,worker);
            duplicate.cancel(false);
            check(jobs==submissions.get() && !pending.isCancelled(),"Duplicate query or cancellation leak");
            maxRequest=Math.max(maxRequest,System.nanoTime()-queryStart);
        } while(pending.isDone() && System.nanoTime()-slice<2_000_000);
        return false;
    }
}
