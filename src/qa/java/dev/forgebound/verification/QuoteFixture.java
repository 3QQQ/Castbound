package dev.forgebound.verification;

import dev.forgebound.material.MaterialReload;
import net.minecraft.server.MinecraftServer;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/** Compact dump of the active recipe graph for offline profiling. No world or player data. */
final class QuoteFixture {
    private final Map<Class<?>,Map<String,Field>> fields = new HashMap<>();

    @SuppressWarnings("unchecked")
    private <T> T field(Object object,String name) throws ReflectiveOperationException {
        var members=fields.computeIfAbsent(object.getClass(),ignored->new HashMap<>());
        var field=members.get(name);
        if(field==null) {
            field=object.getClass().getDeclaredField(name);
            field.setAccessible(true);
            members.put(name,field);
        }
        return (T)field.get(object);
    }

    void capture(MinecraftServer server,Path dir,Map<String,Object> result) throws Exception {
        var catalog=MaterialReload.get(server.getResourceManager());
        var resolved=this.<Optional<?>>field(catalog,"acquisition").orElseThrow();
        var unit=this.<Optional<?>>field(resolved,"unitQuotes").orElseThrow();
        Map<Object,List<Object>> graph=field(unit,"recipes");
        Map<Object,Object> roots=field(unit,"roots");
        Map<Object,Integer> fallback=field(unit,"fallback");
        Map<Object,Object> stocks=field(unit,"stocks");
        Set<Object> production=field(unit,"productionStocks");
        var ids=new LinkedHashMap<Object,Integer>();
        for (var keys:List.of(graph.keySet(),roots.keySet(),fallback.keySet(),stocks.keySet(),production))
            for (var key:keys) ids.computeIfAbsent(key,x->ids.size());
        for (var list:graph.values()) for (var route:list) {
            for(var output:this.<Set<?>>field(route,"outputs")) ids.computeIfAbsent(output,x->ids.size());
            for(var input:this.<List<?>>field(route,"inputs")) for(var resource:this.<List<?>>field(input,"resources"))
                ids.computeIfAbsent(resource,x->ids.size());
        }

        try(var out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(dir.resolve("stock.bin.gz")))))) {
            out.writeInt(1);
            out.writeInt(ids.size());
            for(var key:ids.keySet()) {
                out.writeUTF(this.<Object>field(key,"kind").toString());
                out.writeUTF(this.<Object>field(key,"id").toString());
                out.writeUTF(Objects.toString(stocks.get(key),""));
                out.writeInt(fallback.getOrDefault(key,0));
                out.writeBoolean(production.contains(key));
                var root=roots.get(key);
                out.writeInt(root==null?0:this.<Integer>field(root,"tier"));
                if(root!=null) out.writeDouble(this.<Double>field(root,"costPerProduct"));
            }
            out.writeInt(graph.size());
            for(var entry:graph.entrySet()) {
                out.writeInt(ids.get(entry.getKey()));
                out.writeInt(entry.getValue().size());
                for(var route:entry.getValue()){
                    out.writeUTF(this.<Object>field(route,"id").toString());
                    out.writeInt(this.<Integer>field(route,"process"));
                    out.writeInt(this.<Integer>field(route,"products"));
                    out.writeBoolean(this.<Boolean>field(route,"machine"));
                    out.writeInt(this.<Integer>field(route,"usageTicks"));
                    out.writeInt(this.<Integer>field(route,"minimumTier"));
                    out.writeDouble(this.<Double>field(route,"expectedProducts"));
                    out.writeInt(this.<Integer>field(route,"operationUnits"));
                    out.writeUTF(field(route,"conditions"));
                    var outputs=this.<Set<?>>field(route,"outputs");
                    out.writeInt(outputs.size());
                    for(var output:outputs) out.writeInt(ids.get(output));
                    var inputs=this.<List<?>>field(route,"inputs");
                    out.writeInt(inputs.size());
                    for(var input:inputs) {
                        out.writeInt(this.<Integer>field(input,"count"));
                        out.writeBoolean(this.<Boolean>field(input,"retained"));
                        out.writeDouble(this.<Double>field(input,"expectedCount"));
                        out.writeBoolean(this.<Boolean>field(input,"distinct"));
                        var resources=this.<List<?>>field(input,"resources");
                        out.writeInt(resources.size());
                        for(var resource:resources)out.writeInt(ids.get(resource));
                    }
                }
            }
        }
        result.put("resources",ids.size());
        result.put("products",graph.size());
        result.put("recipes",graph.values().stream().mapToInt(List::size).sum());
    }
}
