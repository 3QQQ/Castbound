package dev.forgebound.verification;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.*;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import java.lang.reflect.Method;
import java.util.*;
import static dev.forgebound.verification.ReleaseChecks.check;

/** Only previously absent affinities and their corrected paid equivalents. */
final class AffinityAcquisitionChecks {
    private static final List<String> TARGETS=List.of(
            "drawknife/forgebound:spiny_throw",
            "duel/forgebound:void_sapping",
            "marksman/forgebound:quantum",
            "pin/forgebound:frost",
            "protect/forgebound:tanned",
            "protect/forgebound:transcendent",
            "quickdraw/forgebound:woodwind",
            "rotate/forgebound:preserved",
            "row/forgebound:ductile",
            "select/forgebound:preserved",
            "sort/forgebound:inverted_endurance",
            "sort/forgebound:transcendent",
            "suppress/forgebound:frost",
            "tunnel/forgebound:heat_resist",
            "nightwatch/forgebound:upgrade_headlight",
            "nightwatch/forgebound:upgrade_starlight",
            "stepper/forgebound:upgrade_slimy_soles",
            "swimmer/forgebound:upgrade_turtle_shell_swim",
            "swimmer/forgebound:aquaculture_poseidon_breathing",
            "touchdown/forgebound:upgrade_feather_fall",
            "trail/forgebound:upgrade_starlight",
            "trail/forgebound:upgrade_headlight",
            "wading/forgebound:aquaculture_poseidon_swim",
            "wading/forgebound:upgrade_turtle_shell_swim",
            "wall/forgebound:frostshield",
            "marksman/forgebound:upgrade_quantum",
            "pin/forgebound:upgrade_freezing");
    private final AffinityChecks effects;
    private final MatrixChecks matrix;
    private final PathChecks books;
    private final WorldChecks w;
    private final ServerLevel level;
    private final ServerPlayer p;
    private final EffectiveRecipeCatalog recipes;
    private final ForgeboundApi.Catalog catalog;
    private final ResourceManager resources;
    private final Method partInput,display;
    private final Map<String,Sample> witnesses=new TreeMap<>();
    private record Sample(ItemStack gear,ItemStack ammo,List<String> payment,String selected) {}
    AffinityAcquisitionChecks(AffinityChecks effects,MatrixChecks matrix,PathChecks books)throws Exception{
        this.effects=effects;this.matrix=matrix;this.books=books;w=books.w;p=w.player;level=w.level;
        resources=level.getServer().getResourceManager();recipes=EffectiveRecipeCatalog.current(level);catalog=ForgeboundApi.catalog(level);
        partInput=method(Class.forName("dev.forgebound.equipment.ToolPart"),"fromInput",ResourceManager.class,ItemStack.class,ToolKind.class,int.class);
        display=method(Class.forName("dev.forgebound.equipment.ToolAssembly"),"display",ServerLevel.class,ResourceLocation.class,ToolKind.class,List.class);
    }
    private static Method method(Class<?> type,String name,Class<?>...types)throws Exception{
        var m=type.getDeclaredMethod(name,types);m.setAccessible(true);return m;
    }
    private static String path(String key){return key.substring(0,key.indexOf('/'));}
    private static ResourceLocation trait(String key){return ResourceLocation.parse(key.substring(key.indexOf('/')+1));}
    private static ResourceLocation id(String path){return ResourceLocation.parse(path);}
    static void verifySources(net.minecraft.server.MinecraftServer server,Map<String,Object> result)throws Exception{
        var required=new LinkedHashMap<String,List<String>>();
        required.put("thaumaturge",List.of("thaumaturge:crucible/void_ingot"));
        required.put("advanced_ae",List.of("advanced_ae:quantum_alloy","forgebound:trait_upgrades/quantum"));
        required.put("bigreactors",List.of("bigreactors:reprocessor/blutonium_to_ludicrite"));
        required.put("immersiveengineering",List.of("immersiveengineering:crafting/treated_wood_horizontal"));
        required.put("anvilcraft",List.of("anvilcraft:time_warp/frost_metal_ingot_0","anvilcraft:time_warp/frost_metal_ingot_3"));
        required.put("chemica",List.of("chemica:mixing/heat_resistant_tough_alloy"));
        required.put("excessive_utilities",List.of("excessive_utilities:division/semi_unstable_nugget","excessive_utilities:mobius_ingot_from_semi_unstable_nuggets"));
        required.put("aquaculture",List.of("forgebound:trait_upgrades/aquaculture_poseidon","aquaculture:neptunium_ingot_from_nuggets"));
        required.put("forgebound",List.of("forgebound:trait_upgrades/headlight","forgebound:trait_upgrades/starlight",
                "forgebound:trait_upgrades/turtle_shell","forgebound:trait_upgrades/slimy_soles",
                "forgebound:trait_upgrades/feather_fall","forgebound:trait_upgrades/freezing"));
        var active=new TreeMap<String,Object>();
        for(var entry:required.entrySet()){
            if(!net.neoforged.fml.ModList.get().isLoaded(entry.getKey()))continue;
            for(var name:entry.getValue()){
                var rid=id(name);
                var holder=server.getRecipeManager().byKey(rid).orElseThrow(()->new IllegalStateException("Missing active recipe "+rid));
                var resource=server.getResourceManager().getResource(rid.withPrefix("recipe/").withSuffix(".json")).orElseThrow();
                try(var reader=resource.openAsReader()){
                    var data=com.google.gson.JsonParser.parseReader(reader);
                    active.put(name,Map.of("pack",resource.sourcePackId(),"recipe",data.toString(),
                            "serializer",String.valueOf(net.minecraft.core.registries.BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()))));
                }
            }
        }
        var loot=new TreeMap<String,Object>();
        var tables=Map.of("divinerpg",List.of("divinerpg:loot_table/entities/frost","divinerpg:loot_table/entities/glacide"),
                "aquaculture",List.of("aquaculture:loot_table/gameplay/fishing/neptunium","aquaculture:loot_table/box/neptunes_bounty"));
        for(var entry:tables.entrySet()){
            if(!net.neoforged.fml.ModList.get().isLoaded(entry.getKey()))continue;
            for(var name:entry.getValue()){
                var file=id(name).withSuffix(".json");
                var lootId=ResourceLocation.fromNamespaceAndPath(file.getNamespace(),id(name).getPath().substring("loot_table/".length()));
                var table=server.reloadableRegistries().getLootTable(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.LOOT_TABLE,lootId));
                check(table!=net.minecraft.world.level.storage.loot.LootTable.EMPTY,"Missing active loot "+lootId);
                var res=server.getResourceManager().getResource(file).orElseThrow();
                try(var reader=res.openAsReader()){loot.put(lootId.toString(),Map.of("pack",res.sourcePackId(),"table",com.google.gson.JsonParser.parseReader(reader).toString()));}
            }
        }
        result.put("registeredRecipes",active);result.put("registeredLoot",loot);
        result.put("mods",net.neoforged.fml.ModList.get().getMods().stream().map(m->m.getModId()+":"+m.getVersion()).sorted().toList());
    }
    private static boolean ammoCompatible(ToolKind ammo,ToolKind launcher){
        return ammo==ToolKind.BOLT?launcher==ToolKind.CROSSBOW:ammo==ToolKind.ARROW&&(launcher==ToolKind.SHORTBOW||launcher==ToolKind.LONGBOW);
    }
    private boolean selected(String key){var sample=witnesses.get(key);return sample!=null&&sample.selected.equals(trait(key).toString());}
    private void record(String key,ItemStack gear,ItemStack ammo,List<String> payment)throws Exception{
        if(selected(key)||!effects.options(gear).contains(path(key)))return;
        var source=ammo.isEmpty()?gear:ammo;
        if(ForgeboundApi.traitLevels(level,source).getOrDefault(trait(key),0)<=0)return;
        var first=effects.matched(path(key),gear);
        if(first==null&&!ammo.isEmpty())first=effects.matched(path(key),ammo);
        if(first!=null&&(witnesses.get(key)==null||first.equals(trait(key))))
            witnesses.put(key,new Sample(gear,ammo,payment,first.toString()));
    }
    private ItemStack fit(EffectiveAssemblyCatalog.Recipe row,int slot,ItemStack candidate)throws Exception{
        var inputs=new ArrayList<Object>();
        for(int i=0;i<row.inputs().size();i++){
            var input=partInput.invoke(null,resources,i==slot?candidate:row.inputs().get(i),row.tool().kind(),i);
            if(input==null)return ItemStack.EMPTY;
            inputs.add(input);
        }
        return (ItemStack)display.invoke(null,level,row.id(),row.tool().kind(),inputs);
    }
    private ItemStack plain(String path,List<MatrixChecks.Candidate> all,ToolKind ammunition)throws Exception{
        for(var candidate:all){
            var gear=candidate.item();
            if(ammunition!=null&&!ammoCompatible(ammunition,EquipmentContent.gearKind(gear)))continue;
            if(effects.options(gear).contains(path)&&effects.matched(path,gear)==null)return gear;
        }
        return ItemStack.EMPTY;
    }
    private void scan(List<MatrixChecks.Candidate> all,Set<String> remaining,Map<String,List<MatrixChecks.Candidate>> byRoute)throws Exception{
        for(var key:remaining)for(var candidate:byRoute.getOrDefault(path(key),List.of())){
            record(key,candidate.item(),ItemStack.EMPTY,List.of());
            if(selected(key))break;
        }
        var launchers=new HashMap<String,ItemStack>();
        for(var path:List.of("marksman","pin","quickdraw","suppress"))for(var kind:List.of(ToolKind.ARROW,ToolKind.BOLT))
            launchers.put(path+"/"+kind,plain(path,all,kind));
        for(var row:recipes.assemblies(level)){
            var kind=row.tool().kind();
            boolean ammunition=kind==ToolKind.ARROW||kind==ToolKind.BOLT;
            var routes=ammunition?List.of("marksman","pin","quickdraw","suppress"):effects.options(row.output());
            var keys=remaining.stream().filter(key->routes.contains(path(key))&&!selected(key)
                    && (!ammunition||!launchers.get(path(key)+"/"+kind).isEmpty())).toList();
            if(keys.isEmpty())continue;
            for(var key:keys){
                if(ammunition)record(key,launchers.get(path(key)+"/"+kind),row.output(),List.of());
                else record(key,row.output(),ItemStack.EMPTY,List.of());
            }
            for(int slot=0;slot<row.partsBySlot().size();slot++)for(var part:row.partsBySlot().get(slot)){
                var definition=EquipmentContent.partId(part);
                if(definition==null)continue;
                // Uses the actual fitting rule including the insert in compound bolts.
                var actual=catalog.partTraits(row.id(),slot,definition).orElse(Map.of());
                var matches=keys.stream().filter(key->!selected(key)&&actual.getOrDefault(trait(key),0)>0).toList();
                if(matches.isEmpty())continue;
                var gear=fit(row,slot,part);
                if(gear.isEmpty())continue;
                for(var key:matches){
                    if(ammunition)record(key,launchers.get(path(key)+"/"+kind),gear,List.of());
                    else record(key,gear,ItemStack.EMPTY,List.of());
                }
            }
        }
    }
    private ItemStack item(String key,int count){return BuiltInRegistries.ITEM.getOptional(id(key)).map(i->new ItemStack(i,count)).orElse(ItemStack.EMPTY);}
    private ItemStack[] payment(String trait){
        return switch(trait){
            case "upgrade_headlight" -> new ItemStack[]{new ItemStack(Items.LANTERN),new ItemStack(Items.GLOWSTONE_DUST)};
            case "upgrade_starlight" -> new ItemStack[]{new ItemStack(Items.AMETHYST_SHARD),new ItemStack(Items.GLOWSTONE)};
            case "upgrade_slimy_soles" -> new ItemStack[]{new ItemStack(Items.SLIME_BLOCK,2),new ItemStack(Items.REDSTONE,2),new ItemStack(Items.SLIME_BALL,2)};
            case "upgrade_turtle_shell_swim" -> new ItemStack[]{new ItemStack(Items.TURTLE_SCUTE,3)};
            case "aquaculture_poseidon_swim","aquaculture_poseidon_breathing" -> new ItemStack[]{item("aquaculture:neptunium_ingot",3),item("aquaculture:tin_can",1),item("aquaculture:redstone_hook",1)};
            case "upgrade_feather_fall" -> new ItemStack[]{new ItemStack(Items.SLIME_BLOCK),new ItemStack(Items.ENDER_PEARL),new ItemStack(Items.FEATHER,6)};
            case "upgrade_quantum" -> new ItemStack[]{item("advanced_ae:quantum_alloy",1),new ItemStack(Items.AMETHYST_SHARD)};
            case "upgrade_freezing" -> new ItemStack[]{new ItemStack(Items.POWDER_SNOW_BUCKET)};
            default -> null;
        };
    }
    private void paid(Set<String> remaining,List<MatrixChecks.Candidate> all,Map<String,List<MatrixChecks.Candidate>> byRoute,Map<String,String> failures)throws Exception{
        var prepared=new HashMap<String,ItemStack>();
        for(var key:remaining){
            if(selected(key))continue;
            var payment=payment(trait(key).getPath());
            if(payment==null||Arrays.stream(payment).anyMatch(ItemStack::isEmpty))continue;
            var source=plain(path(key),all,null);
            if(source.isEmpty())source=byRoute.get(path(key)).getFirst().item();
            var cache=EquipmentContent.gearDefinition(source)+"/"+trait(key);
            try{
                var enhanced=prepared.get(cache);
                if(enhanced==null){enhanced=effects.pay(source,payment);prepared.put(cache,enhanced);}
                check(ForgeboundApi.traitLevels(level,enhanced).containsKey(trait(key)),"Upgrade does not grant trait "+key);
                record(key,enhanced,ItemStack.EMPTY,Arrays.stream(payment).map(s->BuiltInRegistries.ITEM.getKey(s.getItem())+" ×"+s.getCount()).toList());
            }catch(Exception ex){failures.put("payment/"+key,ex.toString());}
        }
    }
    private void scanFullSets(Set<String> remaining)throws Exception{
        var diagnostics=new TreeMap<String,Object>();
        for(var key:remaining){
            if(witnesses.containsKey(key))continue;
            for(var material:catalog.materialIds()){
                if(!catalog.traits(material).contains(trait(key))||recipes.itemsByMaterial().getOrDefault(material,List.of()).isEmpty())continue;
                for(var row:recipes.assemblies(level)){
                    if(!effects.options(row.output()).contains(path(key)))continue;
                    var inputs=new ArrayList<Object>();
                    var preview=new ArrayList<Object>();
                    for(int slot=0;slot<row.partsBySlot().size();slot++){
                        ItemStack chosen=ItemStack.EMPTY;
                        for(var candidate:row.partsBySlot().get(slot)){
                            var partId=EquipmentContent.partId(candidate);
                            if(partId==null)continue;
                            var part=catalog.parts().get(partId);
                            if(part!=null&&part.material().equals(material)){chosen=candidate;break;}
                        }
                        if(chosen.isEmpty())break;
                        var partId=EquipmentContent.partId(chosen);
                        var input=partInput.invoke(null,resources,chosen,row.tool().kind(),slot);
                        if(input==null)break;
                        inputs.add(input);
                        preview.add(Map.of("part",partId.toString(),"preview",catalog.partTraits(row.id(),slot,partId).orElse(Map.of()).toString()));
                    }
                    if(inputs.size()!=row.partsBySlot().size())continue;
                    var gear=(ItemStack)display.invoke(null,level,row.id(),row.tool().kind(),inputs);
                    if(gear.isEmpty())continue;
                    diagnostics.put(key,Map.of("assembly",row.id().toString(),"material",material.toString(),"slotContributions",preview,
                            "effective",ForgeboundApi.traitLevels(level,gear).toString()));
                    record(key,gear,ItemStack.EMPTY,List.of());
                    if(witnesses.containsKey(key))break;
                }
                if(witnesses.containsKey(key))break;
            }
        }
        w.result.put("fullSetDiagnostics",diagnostics);
    }
    private List<Map<String,Object>> parts(ItemStack item){
        var fit=ForgeboundApi.equipment(item);
        if(fit.isEmpty())return List.of();
        var result=new ArrayList<Map<String,Object>>();
        for(var part:fit.get().installedParts()){
            var materials=new ArrayList<ResourceLocation>();materials.add(part.material());
            var def=MaterialReload.toolParts(resources).get(part.id());
            if(def!=null)def.core().ifPresent(core->materials.add(core.material()));
            var source=new TreeMap<String,Object>();
            for(var material:materials){
                var variants=recipes.variantsByMaterial().getOrDefault(material,List.of());
                source.put(material.toString(),Map.of("items",recipes.itemsByMaterial().getOrDefault(material,List.of()).stream().map(Object::toString).toList(),
                        "variants",variants.stream().limit(4).map(v->v.save(level.registryAccess()).toString()).toList()));
            }
            var forming=recipes.forming().stream().filter(r->part.id().equals(EquipmentContent.partId(r.result()))).limit(3)
                    .map(r->Map.of("recipe",r.id().toString(),"inputs",r.inputs().stream().map(s->BuiltInRegistries.ITEM.getKey(s.getItem()).toString()).toList(),"count",r.count())).toList();
            result.add(Map.of("id",part.id().toString(),"role",part.role(),"model",part.model().toString(),"materials",source,"forming",forming));
        }
        return result;
    }
    private Map<String,Object> probe(String key,Sample sample)throws Exception{
        var gear=matrix.trainedPath(matrix.candidate(sample.gear),path(key),4);
        effects.reset(gear);
        var observed=effects.effect(path(key),gear,4,true,sample.ammo);
        return Map.of("gear",EquipmentContent.gearDefinition(gear).toString(),"parts",parts(gear),"ammoParts",parts(sample.ammo),
                "selected",sample.selected,"paid",sample.payment,"observed",observed);
    }
    void run(String stage,Map<String,List<MatrixChecks.Candidate>> byRoute,List<MatrixChecks.Candidate> all)throws Exception{
        if(stage.endsWith("override")){override(byRoute,all);return;}
        var remaining=new LinkedHashSet<>(TARGETS);
        // Every earlier success is recorded in the per-environment file. Later environments
        // search only the new associations that still lack an actual sample.
        for(var folder:List.of("arts_affinity_r7-1","arts_affinity_r7-2","arts_affinity_r7-3","arts_affinity_r7-4")){
            if(java.nio.file.Path.of("").toAbsolutePath().getFileName().toString().equals(folder))continue;
            var file=java.nio.file.Path.of("..",folder,"world","forgebound-qa","arts_affinity_r7.json");
            if(!java.nio.file.Files.exists(file))continue;
            try(var reader=java.nio.file.Files.newBufferedReader(file)){
                var result=com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                if(result.has("connected"))remaining.removeAll(result.getAsJsonObject("connected").keySet());
            }
        }
        var failures=new TreeMap<String,String>();
        var connected=new TreeMap<String,Object>();
        boolean finalProviders=java.nio.file.Path.of("").toAbsolutePath().getFileName().toString().equals("arts_affinity_r7-4");
        if(finalProviders)remaining.add("row/forgebound:ductile");
        scan(all,remaining,byRoute);scanFullSets(remaining);paid(remaining,all,byRoute,failures);
        for(var key:remaining){
            var sample=witnesses.get(key);
            if(sample==null)continue;
            try{connected.put(key,probe(key,sample));}
            catch(Exception ex){failures.put(key,ex.toString());}
        }
        var sourceStatus=new TreeMap<String,Object>();
        for(var key:remaining){
            if(connected.containsKey(key))continue;
            var stock=new TreeMap<String,List<String>>();
            for(var material:catalog.materialIds()){
                if(!catalog.traits(material).contains(trait(key)))continue;
                var items=recipes.itemsByMaterial().getOrDefault(material,List.of());
                stock.put(material.toString(),items.stream().map(Object::toString).toList());
            }
            sourceStatus.put(key,stock);
        }
        w.result.put("connected",connected);w.result.put("unresolvedSources",sourceStatus);w.result.put("failures",failures);
        if(finalProviders){
            check("forgebound:ductile".equals(witnesses.get("row/forgebound:ductile").selected),"Field handle affinity priority");
            daggerThrow(all);
            var audit=new TreeMap<String,Object>();
            for(var material:List.of("forgebound:stock/excessive_stable_ingot","forgebound:stock/frost_metal","forgebound:stock/er_ludicrite","forgebound:stock/treated_wood")){
                var id=id(material);
                var forming=recipes.forming().stream().filter(row->EquipmentContent.partId(row.result())!=null && catalog.parts().containsKey(EquipmentContent.partId(row.result())))
                        .filter(row->catalog.parts().get(EquipmentContent.partId(row.result())).material().equals(id))
                        .map(row->Map.of("part",EquipmentContent.partId(row.result()).toString(),"recipe",row.id().toString(),"count",row.count())).toList();
                var quote=MaterialReload.get(resources).acquisitionQuote(id).map(q->Map.of(
                        "basis",q.basis(),"tier",q.tier(),"recipe",q.workRecipe().map(Object::toString).orElse(""),
                        "unitCost",q.unitCost().orElse(-1.0))).orElse(Map.of());
                audit.put(material,Map.of("items",recipes.itemsByMaterial().getOrDefault(id,List.of()).stream().map(Object::toString).toList(),
                        "parts",forming,"quote",quote));
            }
            w.result.put("materialAcquisition",audit);
        }
        w.result.put("mods",net.neoforged.fml.ModList.get().getMods().stream().map(m->m.getModId()+":"+m.getVersion()).sorted().toList());
        check(failures.isEmpty(),"Affinity acquisition "+failures);
    }
    private void daggerThrow(List<MatrixChecks.Candidate> all)throws Exception{
        MatrixChecks.Candidate cactus=null;
        for(var candidate:all)if(EquipmentContent.gearKind(candidate.item())==ToolKind.DAGGER &&
                ForgeboundApi.traitLevels(level,candidate.item()).containsKey(id("forgebound:spiny_throw"))){cactus=candidate;break;}
        if(cactus==null){
            for(var row:recipes.assemblies(level)){
                if(row.tool().kind()!=ToolKind.DAGGER)continue;
                for(var head:row.partsBySlot().getFirst()){
                    var part=EquipmentContent.partId(head);
                    if(part==null||!catalog.partTraits(row.id(),0,part).orElse(Map.of()).containsKey(id("forgebound:spiny_throw")))continue;
                    var fitted=fit(row,0,head);if(!fitted.isEmpty()){cactus=matrix.candidate(fitted);break;}
                }
                if(cactus!=null)break;
            }
        }
        check(cactus!=null,"Cactus dagger");
        var gear=matrix.trainedPath(cactus,"drawknife",4);effects.reset(gear);
        var immunity=ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");immunity.setAccessible(true);immunity.setInt(p,0);
        p.setDeltaMovement(Vec3.ZERO);
        float health=p.getHealth();
        var before=new HashSet<>(level.getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class,p.getBoundingBox().inflate(8)));
        check(gear.use(level,p,InteractionHand.MAIN_HAND).getResult().consumesAction(),"Actual dagger use");
        var shot=level.getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class,p.getBoundingBox().inflate(8)).stream()
                .filter(e->!before.contains(e)&&e.getOwner()==p&&e instanceof net.minecraft.world.entity.projectile.ItemSupplier).findFirst().orElseThrow();
        double speed=shot.getDeltaMovement().length();
        float paid=health-p.getHealth();
        check(speed>1.5 && speed<=4.5 && gear.isEmpty() && paid>0 && paid<=8,
                "Dagger launch speed="+speed+" spent="+gear.isEmpty()+" shooterDamage="+paid);
        w.result.put("actualDaggerThrow",Map.of("speed",speed,"shooterDamage",paid,"spentGear",true,
                "parts",parts(((net.minecraft.world.entity.projectile.ItemSupplier)shot).getItem())));
        shot.discard();
    }
    private void override(Map<String,List<MatrixChecks.Candidate>> byRoute,List<MatrixChecks.Candidate> all)throws Exception{
        var goggles=effects.pay(byRoute.get("nightwatch").getFirst().item(),new ItemStack(Items.LANTERN),new ItemStack(Items.GLOWSTONE_DUST));
        check(ForgeboundApi.traitLevels(level,goggles).containsKey(id("forgebound:upgrade_headlight"))&&effects.matched("nightwatch",goggles)==null,"Custom empty affinity list");
        var field=recipes.assemblies(level).stream().filter(row->row.id().equals(id("forgebound_agriculture:field_hoe"))).findFirst().orElseThrow();
        for(var input:field.partsBySlot().get(1)){
            var part=EquipmentContent.partId(input);
            if(part==null)continue;
            var actual=catalog.partTraits(field.id(),1,part).orElse(Map.of());
            check(!actual.containsKey(id("forgebound:ductile")),"Custom field tool handle restrictions overwritten");
        }
        var crossbow=plain("loadout",all,null);
        check(!crossbow.isEmpty(),"Crossbow");
        var bolt=recipes.assemblies(level).stream().map(r->r.output()).filter(s->EquipmentContent.gearKind(s)==ToolKind.BOLT).findFirst().orElseThrow();
        var fins=effects.pay(bolt,new ItemStack(Items.TROPICAL_FISH),new ItemStack(Items.PRISMARINE_CRYSTALS));
        check(effects.matched("loadout",fins)!=null,"Custom bolt affinity");
        var gear=matrix.trainedPath(matrix.candidate(crossbow),"loadout",4);effects.reset(gear);
        matrix.fire(gear,matrix.enemy(3),fins);matrix.waitTicks(801);
        var plan=new WorkshopWork.Ammo(p,gear);NeoForge.EVENT_BUS.post(plan);
        check((boolean)method(WorkshopWork.Ammo.class,"preferred",ItemStack.class).invoke(plan,fins),"Actual paid bolt did not extend loadout");
        w.result.put("override",Map.of("emptyNightwatch",true,"customAgricultureHandles",true,"customBoltAffinity",true));
    }
}
