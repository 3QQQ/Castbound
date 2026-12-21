package dev.forgebound.verification;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.*;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import java.lang.reflect.*;
import java.util.*;
import static dev.forgebound.verification.ReleaseChecks.check;

/** Finds real fitting materials for each configured affinity and probes the stage-specific effect. */
final class AffinityChecks {
    private final MatrixChecks matrix;
    private final PathChecks books;
    private final WorldChecks w;
    private final ServerPlayer p;
    private final ServerLevel level;
    private final BlockPos pos;
    private final Class<?> technique;
    private final Method choices,match,display,partInput;
    private final Map<ResourceLocation,List<ResourceLocation>> links;
    private final Map<String,Object> paths=new TreeMap<>();
    private final Map<String,Map<ResourceLocation,MatrixChecks.Candidate>> found=new TreeMap<>();
    private final Map<String,MatrixChecks.Candidate> plain=new TreeMap<>();
    private final Map<String,ItemStack> ammo=new TreeMap<>();
    private final Map<String,Map<ResourceLocation,ItemStack>> ammunitionWitnesses=new TreeMap<>();
    private final Map<String,MatrixChecks.Candidate> ammunitionLauncher=new TreeMap<>();
    private final Map<String,ItemStack> fixtures=new HashMap<>();
    private static final Set<String> PRIOR_MASTERY=Set.of("tunnel","marksman","pin","suppress","quickdraw","screening","wall","sentry");
    @SuppressWarnings("unchecked")
    AffinityChecks(MatrixChecks matrix,PathChecks books)throws Exception{
        this.matrix=matrix;this.books=books;w=books.w;p=w.player;level=w.level;pos=w.bench.south(8);
        technique=Class.forName("dev.forgebound.progression.Technique");
        choices=method(technique,"choices",ServerLevel.class,ItemStack.class);
        match=method(technique,"match",ServerLevel.class,Map.class);
        var field=technique.getDeclaredField("LINKS");field.setAccessible(true);
        links=((MaterialReload.Extension<Map<ResourceLocation,List<ResourceLocation>>>)field.get(null)).get(level.getServer().getResourceManager());
        for(var value:technique.getEnumConstants())paths.put(value.toString().toLowerCase(Locale.ROOT),value);
        display=method(Class.forName("dev.forgebound.equipment.ToolAssembly"),"display",ServerLevel.class,ResourceLocation.class,ToolKind.class,List.class);
        partInput=method(Class.forName("dev.forgebound.equipment.ToolPart"),"fromInput",ResourceManager.class,ItemStack.class,ToolKind.class,int.class);
    }
    private static Method method(Class<?> type,String name,Class<?>...types)throws Exception{
        var m=type.getDeclaredMethod(name,types);m.setAccessible(true);return m;
    }
    List<ResourceLocation> candidates(String path){
        return links.getOrDefault(ResourceLocation.parse("forgebound_progression:"+path),List.of());
    }
    ResourceLocation matched(String path,ItemStack gear)throws Exception{
        return (ResourceLocation)match.invoke(paths.get(path),level,ForgeboundApi.traitLevels(level,gear));
    }
    List<String> options(ItemStack gear)throws Exception{
        return ((List<?>)choices.invoke(null,level,gear)).stream().map(x->x.toString().toLowerCase(Locale.ROOT)).toList();
    }
    private void record(MatrixChecks.Candidate c)throws Exception{
        var traits=ForgeboundApi.traitLevels(level,c.item());
        for(var path:options(c.item())){
            var active=(ResourceLocation)match.invoke(paths.get(path),level,traits);
            if(active==null){plain.putIfAbsent(path,c);continue;}
            var map=found.computeIfAbsent(path,k->new LinkedHashMap<>());
            for(var trait:candidates(path))if(traits.getOrDefault(trait,0)>0){
                // Prefer a witness on which this candidate is the actual first match.
                var old=map.get(trait);
                if(old==null || active.equals(trait) && !trait.equals(matched(path,old.item())))map.put(trait,c);
            }
        }
    }
    private boolean needed(List<String> routes,List<ResourceLocation> possible){
        for(var route:routes)for(var trait:possible)
            if(candidates(route).contains(trait) && !found.getOrDefault(route,Map.of()).containsKey(trait)
                    && !ammunitionWitnesses.getOrDefault(route,Map.of()).containsKey(trait))return true;
        return false;
    }
    private void recordAmmo(ItemStack gear,List<MatrixChecks.Candidate> all)throws Exception{
        var kind=EquipmentContent.gearKind(gear);
        var levels=ForgeboundApi.traitLevels(level,gear);
        for(var route:List.of("marksman","pin","rangefinder","flank","suppress")){
            var active=matched(route,gear);
            if(active==null)continue;
            MatrixChecks.Candidate launcher=null;
            for(var candidate:all){
                var launcherKind=EquipmentContent.gearKind(candidate.item());
                if(kind==ToolKind.BOLT?launcherKind!=ToolKind.CROSSBOW:
                        launcherKind!=ToolKind.SHORTBOW&&launcherKind!=ToolKind.LONGBOW)continue;
                if(options(candidate.item()).contains(route)&&matched(route,candidate.item())==null){launcher=candidate;break;}
            }
            if(launcher==null)continue;
            var entries=ammunitionWitnesses.computeIfAbsent(route,key->new LinkedHashMap<>());
            for(var trait:candidates(route))if(levels.getOrDefault(trait,0)>0){
                var old=entries.get(trait);
                if(old==null||trait.equals(active)&&!trait.equals(matched(route,old)))entries.put(trait,gear);
            }
            if(!ammo.containsKey(route)){ammo.put(route,gear);ammunitionLauncher.put(route,launcher);}
        }
    }
    private void discover(List<MatrixChecks.Candidate> all)throws Exception{
        for(var c:all)record(c);
        var resources=level.getServer().getResourceManager();
        var catalog=ForgeboundApi.catalog(level);
        var seen=new HashSet<String>();
        var rows=EffectiveRecipeCatalog.current(level).assemblies(level);
        for(var row:rows){
            var kind=row.tool().kind();
            boolean projectile=kind==ToolKind.ARROW || kind==ToolKind.BOLT;
            var routes=projectile?List.of("marksman","pin","rangefinder","flank","suppress"):options(row.output());
            if(projectile)recordAmmo(row.output(),all);
            if(routes.isEmpty() || row.inputs().size()!=kind.roles().size())continue;
            for(int slot=0;slot<row.partsBySlot().size();slot++){
                for(var input:row.partsBySlot().get(slot)){
                    var definition=EquipmentContent.partId(input);
                    var part=definition==null?null:catalog.parts().get(definition);
                    if(part==null)continue;
                    var possible=catalog.traits(part.material());
                    if(!needed(routes,possible))continue;
                    if(!seen.add(kind+"/"+slot+"/"+definition+"/"+routes))continue;
                    var fitted=new ArrayList<Object>();
                    for(int i=0;i<row.inputs().size();i++){
                        var value=partInput.invoke(null,resources,i==slot?input:row.inputs().get(i),kind,i);
                        if(value==null)break;
                        fitted.add(value);
                    }
                    if(fitted.size()!=row.inputs().size())continue;
                    var gear=(ItemStack)display.invoke(null,level,row.id(),kind,fitted);
                    if(gear.isEmpty())continue;
                    if(!projectile){record(matrix.candidate(gear));continue;}
                    recordAmmo(gear,all);
                }
            }
        }
    }
    private ItemStack upgrade(ItemStack gear,String id)throws Exception{
        ItemStack potion;
        return switch(id){
            case "upgrade_traveler_night_vision" -> {
                potion=PotionContents.createItemStack(Items.POTION,Potions.NIGHT_VISION);
                yield w.modify(gear,new ItemStack(Items.FLINT_AND_STEEL),potion,new ItemStack(Items.GOLDEN_CARROT));
            }
            case "upgrade_traveler_stealth" -> {
                potion=PotionContents.createItemStack(Items.POTION,Potions.INVISIBILITY);
                yield pay(gear,new ItemStack(Items.FERMENTED_SPIDER_EYE),new ItemStack(Items.ENDER_EYE),potion,new ItemStack(Items.GOLDEN_CARROT));
            }
            case "upgrade_traveler_dodge" -> w.modify(gear,new ItemStack(Items.ENDER_EYE),new ItemStack(Items.ENDER_PEARL),new ItemStack(Items.SUGAR));
            case "upgrade_feather_fall" -> w.modify(gear,new ItemStack(Items.SLIME_BLOCK),new ItemStack(Items.ENDER_PEARL),new ItemStack(Items.FEATHER,6));
            case "upgrade_double_jump" -> w.modify(gear,new ItemStack(Items.GHAST_TEAR),new ItemStack(Items.SLIME_BLOCK),new ItemStack(Items.PISTON));
            case "upgrade_waterwalk" -> w.modify(gear,new ItemStack(Items.LILY_PAD,2));
            case "upgrade_feather_falling" -> pay(gear,new ItemStack(Items.FEATHER),new ItemStack(Items.LEATHER));
            case "upgrade_freezing" -> pay(gear,new ItemStack(Items.POWDER_SNOW_BUCKET));
            default -> ItemStack.EMPTY;
        };
    }
    ItemStack pay(ItemStack gear,ItemStack...payment){
        p.getInventory().clearContent();
        var menu=(AssemblyMenu)w.menu(EquipmentContent.gearKind(gear).requiresForge()?w.forge:w.bench);
        check(menu.clickMenuButton(p,2),"Service tab");
        menu.getSlot(0).set(gear.copy());
        var slots=menu.modifierRecipeSlots(payment.length);
        check(slots.size()==payment.length,"Payment layout");
        for(int i=0;i<payment.length;i++)slots.get(i).set(payment[i].copy());
        var result=menu.quickMoveStack(p,AssemblyMenu.RESULT_SLOT);
        check(!result.isEmpty(),"Rejected paid upgrade");
        return result;
    }
    private Set<String> previous(String stage)throws Exception{
        var completed=new HashSet<String>();
        for(var folder:List.of("arts_affinity_core-1","arts_affinity_retry-2","arts_affinity_retry-3","arts_affinity_pack-4","arts_affinity_pack-6","arts_affinity_pack-7","arts_affinity_retry-8","arts_affinity_pack-9","arts_affinity_pack-10")){
            if(java.nio.file.Path.of("").toAbsolutePath().getFileName().toString().equals(folder))continue;
            var key=folder.substring(0,folder.lastIndexOf('-'));
            var file=java.nio.file.Path.of("..",folder,"world","forgebound-qa",key+".json");
            if(!java.nio.file.Files.exists(file))continue;
            try(var reader=java.nio.file.Files.newBufferedReader(file)){
                var report=com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                if(!report.has("effects"))continue;
                for(var route:report.getAsJsonObject("effects").entrySet())for(var value:route.getValue().getAsJsonArray()){
                    var row=value.getAsJsonObject();
                    if(row.getAsJsonObject("observed").has("pendingProbe"))continue;
                    if(route.getKey().equals("landing")&&row.get("linked").getAsBoolean()
                            && !row.get("trait").getAsString().equals("forgebound:upgrade_feather_falling"))continue;
                    completed.add(route.getKey()+"/"+row.get("stage").getAsInt()+"/"+row.get("linked").getAsBoolean());
                }
            }
        }
        return completed;
    }
    private void upgrades(Map<String,List<MatrixChecks.Candidate>> byRoute){
        for(var path:List.of("trail","nightwatch","stealth","swimmer","descent","touchdown","wading","stepper","landing","suppress")){
            var source=byRoute.get(path).getFirst().item();
            var id=candidates(path).stream().filter(x->x.getPath().startsWith("upgrade_")).findFirst().orElseThrow();
            try{
                var key=EquipmentContent.gearDefinition(source)+"/"+id;
                var enhanced=fixtures.get(key);
                if(enhanced==null){enhanced=upgrade(source,id.getPath());fixtures.put(key,enhanced);}
                check(!enhanced.isEmpty() && ForgeboundApi.traitLevels(level,enhanced).getOrDefault(id,0)>0,"Paid upgrade unavailable "+id);
                record(matrix.candidate(enhanced));
            }catch(Exception ex){w.result.put("upgrade/"+path,ex.toString());}
        }
    }
    void run(String stage,Map<String,List<MatrixChecks.Candidate>> byRoute,List<MatrixChecks.Candidate> all)throws Exception{
        if(stage.startsWith("arts_affinity_r7")){new AffinityAcquisitionChecks(this,matrix,books).run(stage,byRoute,all);return;}
        discover(all);upgrades(byRoute);
        try{
            var arrow=EffectiveRecipeCatalog.current(level).assemblies(level).stream().map(r->r.output())
                    .filter(s->EquipmentContent.gearKind(s)==ToolKind.ARROW).findFirst().orElseThrow();
            var fins=pay(arrow,new ItemStack(Items.TROPICAL_FISH),new ItemStack(Items.PRISMARINE_CRYSTALS));
            check(ForgeboundApi.traitLevels(level,fins).containsKey(ResourceLocation.parse("forgebound:upgrade_fins")),"Fins");
            recordAmmo(fins,all);
        }catch(Exception ex){w.result.put("upgrade/fins",ex.toString());}
        var witnesses=new TreeMap<String,Object>();
        var missing=new TreeMap<String,List<String>>();
        var failures=new TreeMap<String,String>();
        int witnessed=0,selected=0;
        for(var path:paths.keySet()){
            var map=found.getOrDefault(path,Map.of());
            var result=new TreeMap<String,Object>();
            var absent=new ArrayList<String>();
            for(var trait:candidates(path)){
                var witness=map.get(trait);
                if(witness==null){
                    var projectile=ammunitionWitnesses.getOrDefault(path,Map.of()).get(trait);
                    if(projectile==null){absent.add(trait.toString());continue;}
                    var active=matched(path,projectile);
                    result.put(trait.toString(),Map.of("gear",EquipmentContent.gearDefinition(projectile).toString(),
                            "parts",ForgeboundApi.equipment(projectile).orElseThrow().installedParts().stream().map(part->part.id().toString()).toList(),
                            "selected",active.toString(),"source","ammunition","level",ForgeboundApi.traitLevels(level,projectile).get(trait)));
                    witnessed++;if(trait.equals(active))selected++;
                    continue;
                }
                var actual=matched(path,witness.item());
                result.put(trait.toString(),Map.of("gear",EquipmentContent.gearDefinition(witness.item()).toString(),"parts",witness.ids(),
                        "selected",actual.toString(),"level",ForgeboundApi.traitLevels(level,witness.item()).get(trait)));
                witnessed++;if(trait.equals(actual))selected++;
            }
            witnesses.put(path,result);if(!absent.isEmpty())missing.put(path,absent);
        }
        w.result.put("witnessedAssociations",witnessed);w.result.put("firstMatchAssociations",selected);
        w.result.put("materialWitnesses",witnesses);w.result.put("unavailableAssociations",missing);
        var results=new TreeMap<String,Object>();
        var already=previous(stage);
        var deferred=new ArrayList<String>();
        for(var path:paths.keySet()){
            var matching=found.getOrDefault(path,Map.of());
            var base=plain.get(path);
            MatrixChecks.Candidate paired=path.equals("landing")?matching.get(ResourceLocation.parse("forgebound:upgrade_feather_falling")):
                    matching.values().stream().findFirst().orElse(null);
            boolean useAmmo=paired==null && ammo.containsKey(path);
            if(useAmmo){paired=ammunitionLauncher.get(path);base=paired;}
            if(paired==null){deferred.add(path);continue;}
            if(base==null)deferred.add(path+"/unlinked");
            var shape=paired.shape();
            var sameShape=byRoute.get(path).stream().filter(c->c.shape().equals(shape)).filter(c->{
                try{return matched(path,c.item())==null;}catch(Exception ex){return false;}
            }).findFirst();
            if(sameShape.isPresent())base=sameShape.get();
            var stages=new ArrayList<Map<String,Object>>();
            for(int tier=0;tier<=4;tier++){
                for(boolean affinity:new boolean[]{false,true}){
                    var sample=affinity?paired:base;
                    if(sample==null || tier==4&&PRIOR_MASTERY.contains(path)
                            || already.contains(path+"/"+tier+"/"+affinity))continue;
                    try{
                        var gear=matrix.trainedPath(sample,path,tier);
                        var ammunition=affinity&&useAmmo?ammo.get(path):ItemStack.EMPTY;
                        reset(gear);
                        var observed=effect(path,gear,tier,affinity,ammunition);
                        stages.add(Map.of("stage",tier,"linked",affinity,"trait",String.valueOf(matched(path,gear)),
                                "gear",EquipmentContent.gearDefinition(gear).toString(),"parts",sample.ids(),"observed",observed));
                    }catch(Exception ex){failures.put(path+"/"+tier+"/"+affinity,ex.toString());}
                }
            }
            if(!stages.isEmpty())results.put(path,stages);
        }
        w.result.put("effects",results);w.result.put("missingPairRoutes",deferred);w.result.put("failures",failures);
        if(java.nio.file.Path.of("").toAbsolutePath().getFileName().toString().equals("arts_affinity_pack-6")){
            var stacked=new TreeMap<String,Object>();
            for(var path:List.of("brace","frenzy","gather","quickdraw","rally","sweep","suppress","rangefinder")){
                var examples=new ArrayList<>(byRoute.get(path));
                examples.addAll(found.getOrDefault(path,Map.of()).values());
                for(var example:examples){
                    var active=ForgeboundApi.traitLevels(level,example.item());
                    var applicable=new TreeMap<String,Integer>();
                    for(var trait:candidates(path))if(active.getOrDefault(trait,0)>0)applicable.put(trait.toString(),active.get(trait));
                    if(applicable.size()<2 && applicable.values().stream().noneMatch(n->n>1))continue;
                    try{
                        var gear=matrix.trainedPath(example,path,4);reset(gear);
                        stacked.put(path,Map.of("parts",example.ids(),"matching",applicable,"selected",String.valueOf(matched(path,gear)),
                                "observed",effect(path,gear,4,true,ItemStack.EMPTY)));
                    }catch(Exception ex){failures.put("stacked/"+path,ex.toString());}
                    break;
                }
            }
            w.result.put("multipleMatchingEffects",stacked);
        }
        var folder=java.nio.file.Path.of("").toAbsolutePath().getFileName().toString();
        if(Set.of("arts_affinity_pack-6","arts_affinity_pack-7","arts_affinity_retry-8").contains(folder))
            individualEffects(failures,results);
        if(folder.equals("arts_affinity_retry-8"))additionalEffects(byRoute,failures);
        if(folder.equals("arts_affinity_pack-9")||folder.equals("arts_affinity_pack-10"))shadowedEffects(folder,failures);
        if(folder.equals("arts_affinity_pack-10")){
            additionalEffects(byRoute,failures);
            var speeds=new TreeMap<String,Object>();
            for(var id:List.of("forgebound:cobalt_momentum","forgebound:brass_moderate")){
                try{
                    var candidate=found.get("tunnel").get(ResourceLocation.parse(id));
                    var gear=matrix.trainedPath(candidate,"tunnel",4);reset(gear);
                    speeds.put(id,effect("tunnel",gear,4,true,ItemStack.EMPTY));
                }catch(Exception ex){failures.put("nativeSpeed/"+id,ex.toString());}
            }
            w.result.put("nativeSpeedCaps",speeds);
        }
        check(failures.isEmpty(),"Affinity effects "+failures);
    }
    private void shadowedEffects(String folder,Map<String,String> failures)throws Exception{
        // The union of actual witnesses exposed these associations only alongside higher-priority
        // candidates. Exercise their real multi-affinity equipment once with no additive reward.
        var remaining=folder.endsWith("-9")?List.of("artisan/forgebound:steeleaf_refill","gather/forgebound:fiery_smelting","stripwood/forgebound:deciduous"):
                List.of("cultivate/forgebound:solar_powered","drive/forgebound:bedrockium_weight","drive/forgebound:heavy",
                        "flock/forgebound:lightweight","lunge/forgebound:charged","pattern/forgebound:reinforced",
                        "sort/forgebound:dense_wear","tending/forgebound:preserved","tunnel/forgebound:aridiculous");
        var result=new TreeMap<String,Object>();
        var executed=new HashMap<String,Map<String,Object>>();
        for(var key:remaining){
            var split=key.split("/",2);
            var path=split[0];var trait=ResourceLocation.parse(split[1]);
            var candidate=found.getOrDefault(path,Map.of()).get(trait);
            try{
                check(candidate!=null,"Missing multi-affinity sample "+key);
                var identity=path+"/"+candidate.ids();
                var row=executed.get(identity);
                if(row==null){
                    var gear=matrix.trainedPath(candidate,path,4);reset(gear);
                    var selected=matched(path,gear);
                    var applicable=new TreeMap<String,Integer>();
                    var levels=ForgeboundApi.traitLevels(level,gear);
                    for(var id:candidates(path))if(levels.getOrDefault(id,0)>0)applicable.put(id.toString(),levels.get(id));
                    check(applicable.size()>1 && applicable.containsKey(trait.toString()),"Not a multi-affinity sample "+applicable);
                    row=Map.of("parts",candidate.ids(),"matching",applicable,"selected",selected.toString(),
                            "observed",effect(path,gear,4,true,ItemStack.EMPTY));
                    executed.put(identity,row);
                }
                result.put(key,row);
            }catch(Exception ex){failures.put("shadowed/"+key,ex.toString());}
        }
        w.result.put("shadowedEffects",result);
        w.result.put("distinctShadowedEffectSamples",executed.size());
    }
    private void individualEffects(Map<String,String> failures,Map<String,Object> current)throws Exception{
        var done=new HashSet<String>();
        done.add("tunnel/forgebound:stonebound");
        for(var folder:List.of("arts_affinity_core-1","arts_affinity_retry-2","arts_affinity_retry-3","arts_affinity_pack-4","arts_affinity_pack-6","arts_affinity_pack-7","arts_matrix_links-2")){
            if(java.nio.file.Path.of("").toAbsolutePath().getFileName().toString().equals(folder))continue;
            var key=folder.substring(0,folder.lastIndexOf('-'));
            var file=java.nio.file.Path.of("..",folder,"world","forgebound-qa",key+".json");
            if(!java.nio.file.Files.exists(file))continue;
            try(var reader=java.nio.file.Files.newBufferedReader(file)){
                var report=com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                if(report.has("individualEffects"))done.addAll(report.getAsJsonObject("individualEffects").keySet());
                if(!report.has("effects"))continue;
                for(var route:report.getAsJsonObject("effects").entrySet()){
                    if(!route.getValue().isJsonArray())continue;
                    for(var value:route.getValue().getAsJsonArray()){
                        var row=value.getAsJsonObject();
                        if(row.has("paired")&&row.get("paired").getAsBoolean())done.add(route.getKey()+"/"+row.get("trait").getAsString());
                        else if(row.has("observed")&&!row.getAsJsonObject("observed").has("pendingProbe")
                                && row.get("stage").getAsInt()==4&&row.get("linked").getAsBoolean())
                            done.add(route.getKey()+"/"+row.get("trait").getAsString());
                    }
                }
            }
        }
        for(var route:current.entrySet())for(var row:(List<?>)route.getValue()){
            var record=(Map<?,?>)row;
            if(record.get("stage").equals(4)&&Boolean.TRUE.equals(record.get("linked")))done.add(route.getKey()+"/"+record.get("trait"));
        }
        var tested=new TreeMap<String,Object>();
        for(var path:paths.keySet())for(var trait:candidates(path)){
            var key=path+"/"+trait;
            if(done.contains(key))continue;
            var witness=found.getOrDefault(path,Map.of()).get(trait);
            var projectile=ItemStack.EMPTY;
            if(witness==null||!trait.equals(matched(path,witness.item()))){
                projectile=ammunitionWitnesses.getOrDefault(path,Map.of()).getOrDefault(trait,ItemStack.EMPTY);
                if(projectile.isEmpty()||!trait.equals(matched(path,projectile)))continue;
                witness=ammunitionLauncher.get(path);
                if(witness==null||matched(path,witness.item())!=null)continue;
                var kind=EquipmentContent.gearKind(projectile);
                if(kind==ToolKind.BOLT&&EquipmentContent.gearKind(witness.item())!=ToolKind.CROSSBOW
                        ||kind==ToolKind.ARROW&&EquipmentContent.gearKind(witness.item())==ToolKind.CROSSBOW)continue;
            }
            try{
                var gear=matrix.trainedPath(witness,path,4);reset(gear);
                tested.put(key,Map.of("parts",witness.ids(),"ammo",EquipmentContent.gearMaterials(projectile).stream().map(Object::toString).toList(),
                        "observed",effect(path,gear,4,true,projectile)));
            }catch(Exception ex){failures.put(key,ex.toString());}
        }
        w.result.put("individualEffects",tested);
    }
    void reset(ItemStack gear){
        books.hold(gear);for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET))p.setItemSlot(slot,ItemStack.EMPTY);
        p.stopUsingItem();p.removeAllEffects();p.setHealth(p.getMaxHealth());p.invulnerableTime=0;p.setOnGround(true);
        p.setShiftKeyDown(false);p.setSprinting(false);p.setDeltaMovement(Vec3.ZERO);p.setYRot(0);p.setXRot(0);w.move(pos);matrix.waitTicks(1000);
    }
    private long travelInterval(EquipmentSlot slot)throws Exception{
        var f=Class.forName("dev.forgebound.progression.TravelPractice").getDeclaredField("JOURNEYS");f.setAccessible(true);
        var state=((Map<?,?>)((Map<?,?>)f.get(null)).get(p)).get(slot);
        var next=state.getClass().getDeclaredField("nextEffect");next.setAccessible(true);
        return Math.max(0,next.getLong(state)-level.getGameTime());
    }
    private void additionalEffects(Map<String,List<MatrixChecks.Candidate>> byRoute,Map<String,String> failures)throws Exception{
        var cases=new TreeMap<String,Object>();
        var prior=new HashSet<String>();
        var previous=java.nio.file.Path.of("..","arts_affinity_retry-8","world","forgebound-qa","arts_affinity_retry.json");
        if(java.nio.file.Files.exists(previous)){
            try(var reader=java.nio.file.Files.newBufferedReader(previous)){
                var report=com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                if(report.has("additionalEffects"))prior.addAll(report.getAsJsonObject("additionalEffects").keySet());
            }
        }
        for(var path:List.of("swimmer","wading","leveling")){
            var linked=found.getOrDefault(path,Map.of()).values().stream().findFirst().orElseThrow();
            var unlinked=plain.get(path);
            for(int tier=0;tier<=4;tier++)for(boolean affinity:new boolean[]{false,true}){
                var candidate=affinity?linked:unlinked;
                var key=path+"/"+tier+"/"+affinity;
                if(prior.contains(key))continue;
                try{
                    var gear=matrix.trainedPath(candidate,path,tier);reset(gear);
                    if(path.equals("leveling")){
                        w.place(pos,"minecraft:dirt");w.move(pos);
                        check(p.gameMode.destroyBlock(pos),"Grade record");
                        long expires=expiry("PathWork","GRADES","expires")-level.getGameTime();
                        check(tier<2?expires<=0:expires==200+(affinity?100:0),"Grade duration "+expires);
                        cases.put(key,Map.of("gradeTicks",Math.max(0,expires)));
                        continue;
                    }
                    equip(gear);
                    var update=method(net.minecraft.world.entity.Entity.class,"updateInWaterStateAndDoFluidPushing");
                    if(path.equals("swimmer")){
                        for(int i=0;i<4;i++){
                            level.setBlockAndUpdate(pos.east(i),Blocks.WATER.defaultBlockState());
                            level.setBlockAndUpdate(pos.east(i).above(),Blocks.WATER.defaultBlockState());
                        }
                        p.setPos(pos.getCenter());update.invoke(p);matrix.frame();
                        p.setSwimming(true);p.setSprinting(true);
                        p.setDeltaMovement(Vec3.ZERO);p.setPos(pos.east().getCenter());update.invoke(p);
                        check(p.isInWater()&&p.isSwimming(),"Actual swimming fixture");
                        matrix.frame();
                        var speed=p.getDeltaMovement().horizontalDistance();
                        var interval=travelInterval(EquipmentSlot.CHEST);
                        check(Math.abs(speed-(tier>=2?.06*tier:0))<.001 &&
                                (tier>=2?interval==(affinity?60:80):interval==0),"Swimming stroke "+speed+" "+interval);
                        cases.put(key,Map.of("stroke",speed,"cooldown",interval));
                    }else{
                        for(int i=0;i<15;i++){
                            level.setBlockAndUpdate(pos.east(i),Blocks.WATER.defaultBlockState());
                            level.setBlockAndUpdate(pos.east(i).above(),Blocks.AIR.defaultBlockState());
                            level.setBlockAndUpdate(pos.east(i).above(2),Blocks.AIR.defaultBlockState());
                        }
                        p.setPos(pos.above().getCenter());update.invoke(p);matrix.frame();
                        int before=books.points(gear);
                        int xp=ForgeboundApi.progression(gear).values().iterator().next().experience();
                        for(int i=1;i<=13;i++){
                            p.setPos(pos.east(i).above().getCenter());update.invoke(p);p.setOnGround(true);
                            check(!p.isInWater(),"Waterwalk fixture wet");
                            matrix.frame();
                        }
                        int delta=books.points(gear)-before;
                        int earned=ForgeboundApi.progression(gear).values().iterator().next().experience()-xp;
                        check(delta==(tier>0&&tier<4&&affinity?2:0)&&earned==(tier>0&&affinity?1:0),"Waterwalk training "+delta+" XP "+earned);
                        cases.put(key,Map.of("practice",delta,"equipmentXp",earned));
                    }
                }catch(Exception ex){failures.put("additional/"+key,ex.toString());}
            }
        }
        w.result.put("additionalEffects",cases);
    }
    private int duration(net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect,net.minecraft.world.entity.LivingEntity target){
        var active=target.getEffect(effect);return active==null?0:active.getDuration();
    }
    private Map<String,Object> durationProbe(int actual,int expected){
        check(actual==expected,"Duration "+actual+" expected "+expected);return Map.of("duration",actual,"expected",expected);
    }
    private void equip(ItemStack gear){
        var slot=switch(EquipmentContent.gearKind(gear)){
            case PLATE_HELMET -> EquipmentSlot.HEAD;case PLATE_CHESTPLATE -> EquipmentSlot.CHEST;
            case PLATE_LEGGINGS -> EquipmentSlot.LEGS;case PLATE_BOOTS -> EquipmentSlot.FEET;
            default -> throw new IllegalArgumentException("Not armor");
        };
        books.hold(ItemStack.EMPTY);p.setItemSlot(slot,gear);
    }
    private void postDamage(Zombie foe){
        var damage=new DamageContainer(p.damageSources().mobAttack(foe),8);damage.setNewDamage(8);
        NeoForge.EVENT_BUS.post(new LivingDamageEvent.Post(p,damage));
    }
    private long expiry(String type,String map,String field)throws Exception{
        var f=Class.forName("dev.forgebound.progression."+type).getDeclaredField(map);f.setAccessible(true);
        var entry=((Map<?,?>)f.get(null)).get(p);
        return entry==null?-1:(long)method(entry.getClass(),field).invoke(entry);
    }
    private Map<String,Object> area(String path,ItemStack gear,int stage,boolean link)throws Exception{
        String block=switch(path){case "leveling"->"minecraft:chest";case "tending"->"minecraft:poppy";case "preserve"->"minecraft:oak_log";default->"minecraft:iron_ore";};
        var at=pos.south();w.place(at,block);
        var ctor=WorkshopWork.Area.class.getDeclaredConstructor(ServerPlayer.class,ItemStack.class,BlockPos.class,BlockState.class);ctor.setAccessible(true);
        var plan=ctor.newInstance(p,gear,pos,Blocks.STONE.defaultBlockState());
        NeoForge.EVENT_BUS.post(plan);
        boolean actual=(boolean)method(WorkshopWork.Area.class,"allows",BlockPos.class).invoke(plan,at);
        int threshold=path.equals("tending")?2:3;
        boolean expected=stage==0 || stage<threshold && !link;
        check(actual==expected,"Area stage "+path+" "+stage+" linked="+link+" allowed="+actual);
        return Map.of("allows",actual,"expected",expected);
    }
    Map<String,Object> effect(String path,ItemStack gear,int tier,boolean link,ItemStack projectile)throws Exception{
        var foe=matrix.enemy(3);
        switch(path){
            case "gather","fell","sort","prospect" -> {
                var kind=EquipmentContent.gearKind(gear);
                var block=path.equals("prospect")?Blocks.COAL_ORE:path.equals("fell")?Blocks.OAK_LOG:switch(kind){
                    case HATCHET,LUMBER_AXE,BATTLEAXE,MATTOCK -> Blocks.OAK_LOG;
                    case SHOVEL,EXCAVATOR -> Blocks.DIRT;
                    case SHEARS,SCYTHE -> Blocks.OAK_LEAVES;
                    case HOE -> Blocks.HAY_BLOCK;
                    default -> Blocks.STONE;
                };
                w.place(pos,net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).toString());
                // The accepted drop callback uses a point between the two collection radii.
                p.setPos(pos.getCenter().add(2+tier,0,0));
                var drop=new net.minecraft.world.entity.item.ItemEntity(level,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,new ItemStack(Items.COBBLESTONE));
                drop.setDeltaMovement(Vec3.ZERO);
                var event=new net.neoforged.neoforge.event.level.BlockDropsEvent(level,pos,block.defaultBlockState(),null,
                        new ArrayList<>(List.of(drop)),p,gear);
                // Invoke the specialization listener on the accepted event, isolating the extra pull
                // from the material engine's own magnetic velocity.
                Class.forName("dev.forgebound.progression.PathWork").getMethod("mined",event.getClass()).invoke(null,event);
                double speed=drop.getDeltaMovement().length();
                boolean expected=link && tier>0 && (!path.equals("prospect")||tier>=2);
                check(Math.abs(speed-(expected?.12*tier:0))<.001,"Pull "+path+" "+speed);
                return Map.of("pull",speed);
            }
            case "row","select","rotate" -> {
                books.plant(pos,false);
                var first=new WorkshopWork.Field(p,gear,pos,true,false);
                NeoForge.EVENT_BUS.post(first);first.complete(1);
                matrix.waitTicks(101+20*tier);
                p.setYRot(90);
                books.plant(pos,true);
                books.plant(pos.east(),false);
                var second=new WorkshopWork.Field(p,gear,pos,true,true);
                var facing=second.direction();
                NeoForge.EVENT_BUS.post(second);
                boolean preserved=switch(path){
                    case "row"->second.direction()!=facing;
                    case "select"->second.allows(pos.east()) && !second.allows(pos);
                    default->!second.allows(pos.east()) && second.allows(pos);
                };
                boolean expected=link && tier>=(path.equals("select")?3:1);
                check(preserved==expected,"Field window "+path+" "+preserved);
                return Map.of("retainedSampleOrRow",preserved);
            }
            case "artisan","pattern","stripwood","cultivate","flock" -> {
                // Use the ordinary successful surface/harvest callback. For cultivate the callback
                // must actually place and consume a seed, and for flock it sees a real adult sheep.
                var task=path.equals("flock")?WorkshopWork.Finish.Task.SHEAR:
                        path.equals("pattern")||EquipmentContent.gearKind(gear)==ToolKind.CHISEL
                                ?WorkshopWork.Finish.Task.CARVE:WorkshopWork.Finish.Task.SURFACE;
                var block=path.equals("cultivate")?Blocks.FARMLAND:path.equals("stripwood")?Blocks.STRIPPED_OAK_LOG:Blocks.STONE;
                w.place(pos,net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).toString());
                level.setBlockAndUpdate(pos.above(),Blocks.AIR.defaultBlockState());
                w.move(pos);
                var ctor=WorkshopWork.Finish.class.getDeclaredConstructor(ServerPlayer.class,ItemStack.class,BlockPos.class,WorkshopWork.Finish.Task.class);
                ctor.setAccessible(true);
                net.minecraft.world.entity.animal.Sheep sheep=null;
                if(path.equals("flock")){
                    sheep=EntityType.SHEEP.create(level);sheep.setPos(p.position().add(1,0,0));level.addFreshEntity(sheep);
                }
                if(path.equals("cultivate"))p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.WHEAT_SEEDS,2));
                NeoForge.EVENT_BUS.post(ctor.newInstance(p,gear,pos,task));
                if(path.equals("artisan")||path.equals("pattern")){
                    matrix.waitTicks(2);NeoForge.EVENT_BUS.post(ctor.newInstance(p,gear,pos,task));
                }
                if(sheep!=null)sheep.discard();
                int expected=switch(path){
                    case "cultivate"->tier>=3?(tier==4?40:20)+(link?10:0):0;
                    case "flock"->tier>=3?10*tier+(link?10:0):0;
                    case "stripwood"->tier==4&&link?30:0;
                    default->tier>0?tier*15+(link?10:0):0;
                };
                return durationProbe(duration(path.equals("cultivate")||path.equals("flock")?MobEffects.MOVEMENT_SPEED:MobEffects.DIG_SPEED,p),expected);
            }
            case "trail","nightwatch","stealth","swimmer","descent","touchdown","wading","stepper" -> {
                equip(gear);
                if(path.equals("nightwatch")){
                    var cave=pos.atY(level.getMinBuildHeight()+1);
                    w.place(cave.below(),"minecraft:stone");w.place(cave,"minecraft:stone");
                    level.setBlockAndUpdate(cave.above(),Blocks.AIR.defaultBlockState());
                    books.hold(w.build(ToolKind.PICKAXE,"copper_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding"));
                    p.setItemSlot(EquipmentSlot.HEAD,gear);
                    p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.TORCH,2));w.move(cave);
                    check(p.gameMode.destroyBlock(cave),"Nightwatch mine");
                    boolean lit=level.getBlockState(cave).is(Blocks.TORCH);
                    check(lit==(tier>=4||tier>=3&&link),"Nightwatch stage "+lit);
                    return Map.of("placedPaidTorch",lit);
                }
                p.setShiftKeyDown(true);p.setOnGround(!path.equals("touchdown")&&!path.equals("descent"));
                if(path.equals("wading")||path.equals("swimmer")){
                    for(int i=0;i<4;i++){
                        level.setBlockAndUpdate(pos.east(i),Blocks.WATER.defaultBlockState());
                        level.setBlockAndUpdate(pos.east(i).above(),Blocks.WATER.defaultBlockState());
                    }
                    var update=method(net.minecraft.world.entity.Entity.class,"updateInWaterStateAndDoFluidPushing");
                    p.setPos(pos.getCenter());update.invoke(p);
                    check(p.isInWater(),"Wet fixture");
                    matrix.frame();
                    level.setBlockAndUpdate(pos.east(5),Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(pos.east(5).above(),Blocks.AIR.defaultBlockState());
                    p.setPos(pos.east(5).getCenter());update.invoke(p);p.setOnGround(true);
                    check(!p.isInWater(),"Dry fixture");
                    matrix.frame();
                    return durationProbe(duration(MobEffects.MOVEMENT_SPEED,p),tier>0?10*tier+(link?10:0):0);
                }
                matrix.frame();
                p.setDeltaMovement(.5,-.6,.5);
                if(path.equals("stealth"))p.setShiftKeyDown(false);
                if(path.equals("touchdown"))p.setOnGround(true);
                if(!path.equals("trail"))p.setPos(p.position().add(1,path.equals("descent")?-.6:path.equals("stepper")?.6:0,0));
                matrix.frame();
                if(path.equals("descent")){
                    double expected=.5*(tier>0?1-Math.min(1,.15*tier+(link?.1:0)):1);
                    check(Math.abs(p.getDeltaMovement().x-expected)<.001,"Descent brake "+p.getDeltaMovement());
                    return Map.of("horizontal",p.getDeltaMovement().x);
                }
                if(path.equals("trail")){
                    var f=Class.forName("dev.forgebound.progression.TravelPractice").getDeclaredField("JOURNEYS");f.setAccessible(true);
                    var state=((Map<?,?>)((Map<?,?>)f.get(null)).get(p)).get(EquipmentSlot.HEAD);
                    var next=state.getClass().getDeclaredField("nextEffect");next.setAccessible(true);
                    long interval=next.getLong(state)-level.getGameTime();
                    check(tier==0?interval<=0:interval==(link?20:30),"Trail interval "+interval);
                    return Map.of("interval",Math.max(0,interval));
                }
                int expected=path.equals("touchdown")?(link&&tier>=3?20:0):tier>0?8*tier+(link?10:0):0;
                return durationProbe(duration(MobEffects.MOVEMENT_SPEED,p),expected);
            }
            case "protect" -> {
                w.move(pos.above(8));
                // The fixture represents a player beyond the normal post-login immunity.
                var spawnImmunity=ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
                spawnImmunity.setAccessible(true);spawnImmunity.setInt(p,0);
                p.setShiftKeyDown(true);p.startUsingItem(InteractionHand.MAIN_HAND);
                for(int i=0;i<8;i++)p.doTick();
                var ally=new ServerPlayer(level.getServer(),level,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"AffinityAlly"),
                        net.minecraft.server.level.ClientInformation.createDefault());
                ally.setPos(p.position().add(2,0,0));
                var team=level.getScoreboard().addPlayerTeam("affinity_guard");
                level.getScoreboard().addPlayerToTeam(p.getScoreboardName(),team);
                level.getScoreboard().addPlayerToTeam(ally.getScoreboardName(),team);
                level.addNewPlayer(p);
                try{
                    var source=ally.damageSources().mobAttack(foe);
                    var first=new LivingDamageEvent.Pre(ally,new DamageContainer(source,40));
                    NeoForge.EVENT_BUS.post(first);
                    var paid=40-first.getNewDamage();
                    check(paid>=0 && paid<=4 && (tier==0?paid==0:paid>0),"Guard payment "+paid
                            +" blocking="+p.isBlocking()+" crouch="+p.isShiftKeyDown()+" sight="+p.hasLineOfSight(ally)
                            +" ally="+ally.isAlliedTo(p)+" found="+level.getEntitiesOfClass(ServerPlayer.class,ally.getBoundingBox().inflate(4)).contains(p)
                            +" removed="+p.isRemoved()+" health="+p.getHealth()+" invulnerable="+p.invulnerableTime+" ticks="+p.getTicksUsingItem());
                    // Advance the actual invulnerability timer along with the fixture clock.
                    p.invulnerableTime=Math.max(0,p.invulnerableTime-16);matrix.waitTicks(16);
                    var second=new LivingDamageEvent.Pre(ally,new DamageContainer(source,40));
                    NeoForge.EVENT_BUS.post(second);
                    boolean shared=second.getNewDamage()<40;
                    check(shared==(tier>0&&link),"Guard cooldown "+shared);
                    return Map.of("paid",paid,"sharedAt16",shared);
                }finally{
                    level.getScoreboard().removePlayerTeam(team);
                    level.removePlayerImmediately(p,net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                    method(net.minecraft.world.entity.Entity.class,"unsetRemoved").invoke(p);
                }
            }
            case "execute" -> {
                foe.setHealth(1);matrix.hit(foe);
                return durationProbe(duration(MobEffects.MOVEMENT_SPEED,p),tier>=2?10*tier+(link?20:0):0);
            }
            case "frenzy" -> {
                p.setHealth(4);foe.setHealth(1);float before=p.getHealth();matrix.hit(foe);
                float healed=p.getHealth()-before;
                check(healed==(tier==4?(link?2:1):0),"Frenzy heal "+healed);
                return Map.of("healed",healed);
            }
            case "breach" -> {
                long before=level.getGameTime();matrix.hit(foe);
                long actual=expiry("PathCombat","COMBO","expiry")-before;
                check(actual==30+(link?15:0),"Breach window "+actual);
                return Map.of("window",actual);
            }
            case "riposte" -> {
                p.startUsingItem(InteractionHand.MAIN_HAND);
                dev.forgebound.api.v1.CoreApi.shieldBlocked(p,gear,4,p.damageSources().mobAttack(foe));
                long actual=expiry("PathCombat","PARRY","expiry")-level.getGameTime();
                if(tier>0)check(actual==10+5*tier+(link?5:0),"Riposte window "+actual);
                else check(actual<0,"Untrained riposte");
                return Map.of("window",Math.max(0,actual));
            }
            case "brace" -> {
                equip(gear);p.setShiftKeyDown(true);
                var event=NeoForge.EVENT_BUS.post(new LivingKnockBackEvent(p,1,1,0));
                double expected=1-tier*(link?.225:.20);
                check(Math.abs(event.getStrength()-expected)<.001,"Brace cap "+event.getStrength()+" "+expected);
                return Map.of("remainingKnockback",event.getStrength());
            }
            case "wall" -> {
                p.setShiftKeyDown(true);p.startUsingItem(InteractionHand.MAIN_HAND);
                for(int i=0;i<8;i++)p.doTick();
                var event=NeoForge.EVENT_BUS.post(new LivingKnockBackEvent(p,1,1,0));
                double expected=1-tier*(link?.225:.20);
                check(Math.abs(event.getStrength()-expected)<.001,"Wall stage "+event.getStrength());
                return Map.of("remainingKnockback",event.getStrength());
            }
            case "marksman","pin","suppress" -> {
                foe=matrix.enemy(path.equals("marksman")?18:3);
                matrix.fire(gear,foe,projectile);
                var effect=path.equals("marksman")?MobEffects.GLOWING:MobEffects.MOVEMENT_SLOWDOWN;
                int expected=tier==0?0:switch(path){
                    case "marksman"->20*tier+(link?20:0);
                    case "pin"->5*tier+(link?5:0);
                    default->8*tier+(link?10:0);
                };
                return durationProbe(duration(effect,foe),expected);
            }
            case "quickdraw" -> {
                matrix.fire(gear,foe,projectile);p.startUsingItem(InteractionHand.MAIN_HAND);
                int draw=EquipmentContent.rangedDrawTicks(gear,p);
                int saved=20-NeoForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Tick(p,gear,20)).getDuration();
                p.stopUsingItem();
                int expected=tier==0?0:Math.min(tier+(link?1:0),draw/4);
                check(saved==expected,"Quickdraw stage "+saved+" expected "+expected);
                return Map.of("draw",draw,"saved",saved);
            }
            case "screening","sentry" -> {
                var arrow=new Arrow(EntityType.ARROW,level);arrow.setOwner(foe);
                var source=p.damageSources().arrow(arrow,foe);
                if(path.equals("screening"))dev.forgebound.api.v1.CoreApi.shieldBlocked(p,gear,4,source);
                else {
                    equip(gear);
                    var damage=new DamageContainer(source,8);damage.setNewDamage(8);
                    NeoForge.EVENT_BUS.post(new LivingDamageEvent.Post(p,damage));
                }
                int expected=path.equals("screening")?(tier>0?10*tier+(link?10:0):0):
                        tier>=3?6*tier+(link?10:0):0;
                return durationProbe(duration(MobEffects.GLOWING,foe),expected);
            }
            case "tunnel" -> {
                var kind=EquipmentContent.gearKind(gear);
                var block=kind==ToolKind.SHOVEL||kind==ToolKind.EXCAVATOR?Blocks.DIRT:Blocks.STONE;
                for(int i=0;i<3;i++){
                    var at=pos.east(i);w.place(at,net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).toString());w.move(at);
                    check(p.gameMode.destroyBlock(at),"Tunnel stage break");
                }
                p.setYRot(90);
                var without=gear.copy();
                var study=net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(
                        ResourceLocation.parse("forgebound_progression:specialization")).orElseThrow();
                without.remove(study);
                without.remove(net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(
                        ResourceLocation.parse("forgebound_progression:training")).orElseThrow());
                p.setItemInHand(InteractionHand.MAIN_HAND,without);
                float baseline=NeoForge.EVENT_BUS.post(new PlayerEvent.BreakSpeed(p,block.defaultBlockState(),10,pos.east(3))).getNewSpeed();
                p.setItemInHand(InteractionHand.MAIN_HAND,gear);
                var event=NeoForge.EVENT_BUS.post(new PlayerEvent.BreakSpeed(p,block.defaultBlockState(),10,pos.east(3)));
                double ratio=event.getNewSpeed()/baseline;
                double expected=tier>=3&&link?1+.15*tier/4:1;
                check(Math.abs(ratio-expected)<.001,"Tunnel turned "+event.getNewSpeed()+" baseline "+baseline);
                return Map.of("speed",event.getNewSpeed(),"nativeSpeed",baseline,"ratio",ratio);
            }
            case "rally","sidestep","escape" -> {
                equip(gear);p.xxa=1;
                postDamage(foe);
                if(path.equals("escape")){matrix.waitTicks(10);postDamage(foe);}
                int expected=switch(path){
                    case "rally"->tier>0?tier*8+(link?10:0):0;
                    case "escape"->tier>0?tier*10+(link?10:0):0;
                    default->tier>=3?10+(link?10:0):0;
                };
                return durationProbe(duration(MobEffects.MOVEMENT_SPEED,p),expected);
            }
            case "landing" -> {
                equip(gear);p.setShiftKeyDown(true);p.setDeltaMovement(.5,-.5,.5);
                NeoForge.EVENT_BUS.post(new LivingFallEvent(p,5,1));
                check(Math.abs(p.getDeltaMovement().y+.5)<.001,"Fall direction");
                return durationProbe(duration(MobEffects.MOVEMENT_SPEED,p),tier>=3?10+(link?10:0):0);
            }
            case "trench","preserve","leveling","tending" -> {return area(path,gear,tier,link);}
            case "rangefinder" -> {
                foe=matrix.enemy(18);matrix.fire(gear,foe,projectile);
                return durationProbe(duration(MobEffects.GLOWING,foe),tier>=3?20+tier*5+(link?10:0):0);
            }
            case "pursuit","flank" -> {
                matrix.fire(gear,foe,projectile);
                matrix.waitTicks(tier*5+20);
                var target=path.equals("pursuit")?foe:matrix.enemy(5);
                matrix.fire(gear,target,projectile);
                return durationProbe(path.equals("pursuit")?duration(MobEffects.MOVEMENT_SLOWDOWN,target):duration(MobEffects.MOVEMENT_SPEED,p),
                        tier>0 && link?(path.equals("pursuit")?tier*6:tier*7):0);
            }
            case "drawknife" -> {
                matrix.fire(gear,foe,projectile);matrix.waitTicks(60+tier*5);
                matrix.hit(foe);
                return durationProbe(duration(MobEffects.MOVEMENT_SLOWDOWN,foe),tier>0&&link?8*tier:0);
            }
            case "duel","retreat" -> {
                matrix.hit(foe);matrix.waitTicks(21+5*tier);p.setShiftKeyDown(true);matrix.hit(foe);
                if(path.equals("duel"))return durationProbe(duration(MobEffects.MOVEMENT_SLOWDOWN,foe),tier>0&&link?6+tier*4:0);
                boolean moved=p.getDeltaMovement().horizontalDistanceSqr()>.001;
                check(moved==(tier>0&&link),"Retreat extended window "+moved);
                return Map.of("retreat",moved);
            }
            case "sweep","lunge","intercept","drive" -> {
                Zombie neighbor=null;
                if(path.equals("sweep")){
                    neighbor=matrix.enemy(2);neighbor.setPos(neighbor.position().add(1,0,0));level.addFreshEntity(neighbor);
                    neighbor.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0);
                }
                p.setSprinting(true);p.setShiftKeyDown(true);foe.setSprinting(true);p.setDeltaMovement(.5,0,.5);
                matrix.hit(foe);
                // The second hit is inside the unlinked cooldown but outside the linked one.
                matrix.waitTicks(19-2*tier);
                p.setSprinting(true);foe.setSprinting(true);p.setDeltaMovement(.5,0,.5);foe.setDeltaMovement(Vec3.ZERO);
                if(neighbor!=null)neighbor.setDeltaMovement(Vec3.ZERO);
                matrix.hit(foe);
                boolean acted=switch(path){
                    case "lunge" -> p.getDeltaMovement().horizontalDistanceSqr()<.49;
                    case "intercept" -> !foe.isSprinting();
                    case "sweep" -> neighbor.getDeltaMovement().horizontalDistanceSqr()>.001;
                    default -> Math.abs(foe.getDeltaMovement().x)>.001;
                };
                if(neighbor!=null)neighbor.discard();
                check(acted==(tier>0&&link),"Cooldown "+path+" "+acted);
                return Map.of("secondEffect",acted);
            }
            case "loadout" -> {
                var bolt=EffectiveRecipeCatalog.current(level).assemblies(level).stream().map(r->r.output())
                        .filter(s->EquipmentContent.gearKind(s)==ToolKind.BOLT).findFirst().orElseThrow();
                matrix.fire(gear,foe,bolt);matrix.waitTicks(tier*200+1);
                var plan=new WorkshopWork.Ammo(p,gear);NeoForge.EVENT_BUS.post(plan);
                boolean prefers=(boolean)method(WorkshopWork.Ammo.class,"preferred",ItemStack.class).invoke(plan,bolt);
                check(prefers==(tier>0&&link),"Loadout extended memory "+prefers);
                return Map.of("preferred",prefers);
            }
            default -> throw new IllegalArgumentException("Missing affinity probe "+path);
        }
    }
}
