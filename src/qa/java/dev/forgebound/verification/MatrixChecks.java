package dev.forgebound.verification;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.*;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.lang.reflect.*;
import java.util.*;
import static dev.forgebound.verification.ReleaseChecks.check;

/** Material strata from the live server's accepted assembly catalogue. All operations use fitted items. */
final class MatrixChecks {
    private final PathChecks books;
    private final WorldChecks w;
    private final ServerPlayer p;
    private final ServerLevel level;
    private final MaterialCatalog materials;
    private final BlockPos pos;
    private final Method choices;
    private final Method partInput;
    private final Method display;
    private final Constructor<GearShotEvent> shot;
    private final Class<?> technique;
    private final Map<ResourceLocation,ForgeboundApi.Part> parts;
    record Candidate(ItemStack item, String shape, List<Integer> bands,double tier,int spread,List<String> ids) {}

    @SuppressWarnings("unchecked")
    MatrixChecks(PathChecks books)throws Exception{
        this.books=books;w=books.w;p=w.player;level=w.level;pos=w.bench.south(6);
        materials=MaterialReload.get(level.getServer().getResourceManager());
        parts=ForgeboundApi.catalog(level).parts();
        technique=Class.forName("dev.forgebound.progression.Technique");
        choices=technique.getDeclaredMethod("choices",ServerLevel.class,ItemStack.class);choices.setAccessible(true);
        partInput=Class.forName("dev.forgebound.equipment.ToolPart").getDeclaredMethod("fromInput",ResourceManager.class,ItemStack.class,ToolKind.class,int.class);
        partInput.setAccessible(true);
        display=Class.forName("dev.forgebound.equipment.ToolAssembly").getDeclaredMethod("display",ServerLevel.class,ResourceLocation.class,ToolKind.class,List.class);
        display.setAccessible(true);
        shot=GearShotEvent.class.getDeclaredConstructor(net.minecraft.world.entity.player.Player.class,ItemStack.class,AbstractArrow.class,ItemStack.class);
        shot.setAccessible(true);
    }

    private int band(ResourceLocation id){return materials.acquisitionTier(id).orElse(1);}
    private int partBand(ItemStack item){
        var id=EquipmentContent.partId(item);
        var part=id==null?null:parts.get(id);
        return part==null?1:band(part.material());
    }
    Candidate candidate(ItemStack item){
        var gear=ForgeboundApi.equipment(item).orElseThrow();
        var bands=gear.installedParts().stream().map(part->band(part.material())).toList();
        double sum=0,weight=0;
        for(int i=0;i<bands.size();i++){
            var role=gear.installedParts().get(i).role();
            int n=role.equals("head")||role.equals("plate")?2:1;
            sum+=bands.get(i)*n;weight+=n;
        }
        int max=bands.stream().mapToInt(i->i).max().orElse(1),min=bands.stream().mapToInt(i->i).min().orElse(1);
        return new Candidate(item,gear.type(),bands,weight==0?1:(sum/weight+max)/2,max-min,
                gear.installedParts().stream().map(part->part.id().toString()).toList());
    }

    private List<Candidate> samples()throws Exception{
        var rows=EffectiveRecipeCatalog.current(level).assemblies(level);
        var result=new ArrayList<Candidate>();
        var seen=new HashSet<String>();
        for(var row:rows){
            var kind=row.tool().kind();
            if(kind==ToolKind.ARROW || kind==ToolKind.BOLT)continue;
            add(result,seen,row.output());
            if(row.partsBySlot().size()!=kind.roles().size())continue;
            // Keep the selected set small. Each choice is from an actual server recipe slot.
            var options=new ArrayList<List<ItemStack>>();
            for(var slot:row.partsBySlot()){
                var byBand=new TreeMap<Integer,ItemStack>();
                for(var stack:slot)byBand.putIfAbsent(partBand(stack),stack);
                options.add(new ArrayList<>(byBand.values()));
            }
            if(options.stream().anyMatch(List::isEmpty))continue;
            for(int variant=0;variant<4;variant++){
                var inputs=new ArrayList<Object>();
                for(int i=0;i<options.size();i++){
                    var slot=options.get(i);
                    int index=switch(variant){case 0->0;case 1->slot.size()/2;case 2->slot.size()-1;
                        default -> (kind.roles().get(i).name().equals("HEAD")||kind.roles().get(i).name().equals("PLATE"))?slot.size()-1:0;};
                    var part=partInput.invoke(null,level.getServer().getResourceManager(),slot.get(index),kind,i);
                    if(part==null)break;
                    inputs.add(part);
                }
                if(inputs.size()!=kind.roles().size())continue;
                var item=(ItemStack)display.invoke(null,level,row.id(),kind,inputs);
                add(result,seen,item);
            }
        }
        for(var gear:CatalogChecks.creative(p))add(result,seen,gear);
        for(var id:List.of("travel_goggles","travel_vest","travel_wings","travel_boots"))add(result,seen,WorldChecks.item("forgebound:"+id));
        return result;
    }

    private void add(List<Candidate> list,Set<String> seen,ItemStack item){
        if(!EquipmentContent.isWorkingGear(item))return;
        var type=EquipmentContent.gearKind(item);
        if(type==ToolKind.BOLT || type==ToolKind.ARROW)return;
        var sample=candidate(item);
        var key=EquipmentContent.gearDefinition(item)+sample.ids.toString();
        if(seen.add(key))list.add(sample);
    }

    private ItemStack prepare(ItemStack gear,int points){
        var def=EquipmentContent.gearDefinition(gear);
        if(def.getNamespace().equals("forgebound_agriculture")){
            var tag=(CompoundTag)gear.save(level.registryAccess());
            tag.getCompound("components").putInt("forgebound_agriculture:crop_practice",4);
            gear=ItemStack.parse(level.registryAccess(),tag).orElseThrow();
        }
        return books.trained(gear,points);
    }

    void run(String stage)throws Exception{
        var byRoute=new TreeMap<String,List<Candidate>>();
        var all=samples();
        for(var sample:all){
            for(var route:(List<?>)choices.invoke(null,level,sample.item)){
                String name=route.toString().toLowerCase(Locale.ROOT);
                byRoute.computeIfAbsent(name,key->new ArrayList<>()).add(sample);
            }
        }
        check(byRoute.size()==53,"Routes "+byRoute.keySet());
        if(stage.startsWith("arts_affinity_")){new AffinityChecks(this,books).run(stage,byRoute,all);return;}
        if(stage.equals("arts_matrix_stacked")){stacked(all);return;}
        if(stage.equals("arts_matrix_links")){linkedEffects(byRoute);return;}
        if(stage.equals("arts_matrix_mixedarmor")){mixedArmor(byRoute);return;}
        if(stage.equals("arts_matrix_ceiling")){ceiling(byRoute);return;}
        var results=new TreeMap<String,Object>();
        var failures=new LinkedHashMap<String,String>();
        int count=0;int fixed=0;
        for(var entry:byRoute.entrySet()){
            String route=entry.getKey();
            if(stage.equals("arts_matrix_sweep") && !List.of("sweep","lunge","retreat").contains(route))continue;
            String focus=focus(route);
            if(stage.equals("arts_matrix_melee") && !focus.equals("combat")
                    || stage.equals("arts_matrix_work") && !focus.equals("miner")
                    || stage.equals("arts_matrix_defense") && !focus.equals("defense"))continue;
            var groups=new TreeMap<String,List<Candidate>>();
            for(var sample:entry.getValue())groups.computeIfAbsent(shapeKey(sample),key->new ArrayList<>()).add(sample);
            // Always compare the same actual shape. Choose the largest tier range and then most variation.
            var candidates=groups.values().stream().max(Comparator.<List<Candidate>>comparingDouble(g->
                    g.stream().mapToDouble(Candidate::tier).max().orElse(1)-g.stream().mapToDouble(Candidate::tier).min().orElse(1))
                    .thenComparingInt(List::size)).orElseThrow();
            candidates.sort(Comparator.comparingDouble(Candidate::tier).thenComparingInt(Candidate::spread));
            var low=candidates.getFirst();var high=candidates.getLast();double midpoint=(low.tier+high.tier)/2;
            var mid=candidates.stream().min(Comparator.comparingDouble(x->Math.abs(x.tier-midpoint))).orElseThrow();
            var mixed=candidates.stream().max(Comparator.comparingInt(Candidate::spread)).orElseThrow();
            var strata=new LinkedHashMap<String,Candidate>();
            strata.put("low",low);strata.put("mid",mid);strata.put("high",high);strata.put("mixed",mixed);
            var rows=new LinkedHashMap<String,Object>();
            var repeated=new HashMap<String,Map<String,Object>>();
            for(var pair:strata.entrySet()){
                var sample=pair.getValue();
                var key=EquipmentContent.gearDefinition(sample.item)+sample.ids.toString();
                var tested=repeated.get(key);
                if(tested!=null){rows.put(pair.getKey(),Map.of("sameCombination",tested.get("stratum"),"tier",sample.tier));continue;}
                try{
                    var row=exercise(route,focus,pair.getKey(),sample);
                    repeated.put(key,row);rows.put(pair.getKey(),row);count++;
                }catch(Exception error){
                    failures.put(route+"/"+pair.getKey(),error.toString());
                    var row=new LinkedHashMap<String,Object>();
                    row.put("stratum",pair.getKey());row.put("parts",sample.ids);row.put("error",error.toString());
                    repeated.put(key,row);rows.put(pair.getKey(),row);
                }
            }
            if(repeated.size()==1)fixed++;
            var lowGoal=repeated.get(EquipmentContent.gearDefinition(low.item)+low.ids.toString()).get("goal");
            var highGoal=repeated.get(EquipmentContent.gearDefinition(high.item)+high.ids.toString()).get("goal");
            if(!stage.equals("arts_matrix_curve") && !stage.equals("arts_matrix_sweep")
                    && lowGoal instanceof Integer first && highGoal instanceof Integer last && last<first)
                failures.put(route+"/cost","Tier floor reversed "+first+" "+last);
            results.put(route,rows);
        }
        check(!results.isEmpty(),"No cases");
        w.result.put("candidateAssemblies",all.size());
        w.result.put("routeCount",results.size());
        w.result.put("actualDistinctCases",count);
        w.result.put("fixedEquipmentRoutes",fixed);
        w.result.put("routes",results);
        w.result.put("failures",failures);
        check(failures.isEmpty(),"Matrix failures "+failures);
    }

    private void linkedEffects(Map<String,List<Candidate>> byRoute)throws Exception {
        var results=new TreeMap<String,Object>();
        var match=technique.getDeclaredMethod("match",ServerLevel.class,Map.class);match.setAccessible(true);
        for(String route:List.of("marksman","pin","suppress","quickdraw","screening","wall","sentry")){
            Object routeValue=Arrays.stream(technique.getEnumConstants()).filter(v->v.toString().equalsIgnoreCase(route)).findFirst().orElseThrow();
            var group=byRoute.get(route);
            if(route.equals("wall"))group=group.stream().filter(c->EquipmentContent.gearKind(c.item).isShield()).toList();
            var matches=new LinkedHashMap<Candidate,ResourceLocation>();
            Candidate plain=null;
            for(var sample:group){
                var trait=(ResourceLocation)match.invoke(routeValue,level,ForgeboundApi.traitLevels(level,sample.item));
                if(trait==null){if(plain==null || sample.tier>plain.tier)plain=sample;}
                else matches.put(sample,trait);
            }
            ItemStack linkedAmmo=ItemStack.EMPTY;
            if(matches.isEmpty() && plain!=null && (route.equals("marksman")||route.equals("pin"))){
                var ammoKind=EquipmentContent.gearKind(plain.item)==ToolKind.CROSSBOW?ToolKind.BOLT:ToolKind.ARROW;
                linkedAmmo=affinityAmmo(routeValue,match,ammoKind);
                if(!linkedAmmo.isEmpty()){
                    var trait=(ResourceLocation)match.invoke(routeValue,level,ForgeboundApi.traitLevels(level,linkedAmmo));
                    // Same launcher, actual linked ammunition distinguished by the shot snapshot.
                    matches.put(plain,trait);
                }
            }
            if(matches.isEmpty()||plain==null){
                results.put(route,Map.of("availableLinked",matches.size(),"plainPresent",plain!=null));
                continue;
            }
            var linked=matches.keySet().stream().max(Comparator.comparingDouble(Candidate::tier)).orElseThrow();
            var records=new ArrayList<Map<String,Object>>();
            int variant=0;
            for(var selected:List.of(plain,linked)){
                var raw=prepare(selected.item,0);
                int goal=(int)CatalogChecks.get(books.open(raw),"goal");
                var item=prepare(selected.item,goal);
                check(books.choose(books.open(item),route),"Learn link "+route);
                boolean paired=variant++==1;
                ItemStack ammo=paired?linkedAmmo:ItemStack.EMPTY;
                books.hold(item);p.removeAllEffects();p.setHealth(p.getMaxHealth());w.move(pos);waitTicks(130);
                var foe=enemy(route.equals("marksman")?18:4);
                double actual=0,expected=0;
                if(route.equals("marksman")||route.equals("pin")||route.equals("suppress")){
                    fire(item,foe,ammo);
                    var effect=foe.getEffect(route.equals("marksman")?MobEffects.GLOWING:MobEffects.MOVEMENT_SLOWDOWN);
                    check(effect!=null,"Link effect "+route);
                    actual=effect.getDuration();
                    expected=switch(route){case "marksman" -> 80+(paired?20:0);case "pin" -> 20+(paired?5:0);
                        default -> 32+(paired?10:0);};
                    // Material effects may legitimately retain a longer original status.
                    check(actual>=expected,"Missing linked duration "+route+" "+actual+" "+expected);
                }else if(route.equals("quickdraw")){
                    fire(item,foe,ItemStack.EMPTY);
                    p.startUsingItem(InteractionHand.MAIN_HAND);
                    int draw=EquipmentContent.rangedDrawTicks(item,p);
                    actual=20-NeoForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Tick(p,item,20)).getDuration();
                    p.stopUsingItem();expected=Math.min(4+(paired?1:0),draw/4);
                    check(actual==expected,"Linked draw budget");
                }else if(route.equals("wall")){
                    if(!EquipmentContent.gearKind(item).isShield())continue;
                    p.setShiftKeyDown(true);p.startUsingItem(InteractionHand.MAIN_HAND);
                    for(int i=0;i<8;i++)p.doTick();
                    var event=NeoForge.EVENT_BUS.post(new LivingKnockBackEvent(p,1,1,0));
                    p.stopUsingItem();actual=event.getStrength();expected=paired?.10:.20;
                    check(actual<=expected+.001,"Knockback budget "+actual);
                }else if(route.equals("screening")){
                    var arrow=new Arrow(EntityType.ARROW,level);arrow.setOwner(foe);
                    dev.forgebound.api.v1.CoreApi.shieldBlocked(p,item,4,p.damageSources().arrow(arrow,foe));
                    var effect=foe.getEffect(MobEffects.GLOWING);check(effect!=null,"Screening link");
                    actual=effect.getDuration();expected=40+(paired?10:0);
                    check(actual>=expected,"Screening duration");
                }else{
                    books.hold(ItemStack.EMPTY);p.setItemSlot(EquipmentSlot.HEAD,item);
                    var arrow=new Arrow(EntityType.ARROW,level);arrow.setOwner(foe);
                    var damage=new DamageContainer(p.damageSources().arrow(arrow,foe),6);
                    damage.setNewDamage(6);
                    NeoForge.EVENT_BUS.post(new LivingDamageEvent.Post(p,damage));
                    var effect=foe.getEffect(MobEffects.GLOWING);
                    check(effect!=null,"Sentry link");actual=effect.getDuration();expected=24+(paired?10:0);
                    check(actual>=expected,"Sentry duration");
                }
                records.add(Map.of("paired",paired,"trait",paired?matches.get(selected).toString():"none",
                        "parts",selected.ids,"ammoMaterials",EquipmentContent.gearMaterials(ammo).stream().map(Object::toString).toList(),
                        "tier",selected.tier,"actual",actual,"expected",expected));
            }
            results.put(route,records);
        }
        long pairs=results.values().stream().filter(value->value instanceof List<?> list && list.size()==2).count();
        check(pairs>=5,"Need real linked/plain pairs "+results);
        w.result.put("pairs",pairs);w.result.put("effects",results);
    }

    private ItemStack affinityAmmo(Object route,Method match,ToolKind kind)throws Exception{
        var resources=level.getServer().getResourceManager();
        for(var row:EffectiveRecipeCatalog.current(level).assemblies(level)){
            if(row.tool().kind()!=kind)continue;
            if(match.invoke(route,level,ForgeboundApi.traitLevels(level,row.output()))!=null)return row.output();
            for(int slot=0;slot<row.partsBySlot().size();slot++){
                for(var candidate:row.partsBySlot().get(slot)){
                    var part=partInput.invoke(null,resources,candidate,kind,slot);
                    if(part==null)continue;
                    var material=part.getClass().getDeclaredMethod("material");
                    material.setAccessible(true);
                    var id=(ResourceLocation)material.invoke(part);
                    var potential=new HashMap<ResourceLocation,Integer>();
                    for(var trait:ForgeboundApi.catalog(level).traits(id))potential.put(trait,1);
                    if(match.invoke(route,level,potential)==null)continue;
                    var fitted=new ArrayList<Object>();
                    for(int i=0;i<row.inputs().size();i++){
                        var input=partInput.invoke(null,resources,i==slot?candidate:row.inputs().get(i),kind,i);
                        if(input==null)break;
                        fitted.add(input);
                    }
                    if(fitted.size()!=row.inputs().size())continue;
                    var item=(ItemStack)display.invoke(null,level,row.id(),kind,fitted);
                    if(!item.isEmpty() && match.invoke(route,level,ForgeboundApi.traitLevels(level,item))!=null)return item;
                }
            }
        }
        return ItemStack.EMPTY;
    }

    private void ceiling(Map<String,List<Candidate>> byRoute)throws Exception{
        var field=Class.forName("dev.forgebound.progression.Progression").getDeclaredField("FOCUS");
        field.setAccessible(true);
        var rules=field.get(null);
        var method=rules.getClass().getDeclaredMethod("techniqueGoal",int.class);method.setAccessible(true);
        check((int)method.invoke(rules,100000000)==4096,"Extreme training ceiling");
        check((int)method.invoke(rules,1766)==1390,"Ordinary curve changed");
        var capped=new ArrayList<Map<String,Object>>();
        for(var sample:byRoute.get("tunnel")){
            var item=prepare(sample.item,0);var offer=books.open(item);
            if(offer==null || (int)CatalogChecks.get(offer,"goal")!=4096)continue;
            item=prepare(sample.item,4096);
            check(books.choose(books.open(item),"tunnel"),"Capped high equipment");
            var second=books.open(item);
            check((int)CatalogChecks.get(second,"cost")==30 && (int)CatalogChecks.get(second,"retained")==2048,
                    "Capped quote");
            capped.add(Map.of("parts",sample.ids,"tier",sample.tier,"goal",4096,"kept",2048));
            if(capped.size()>=3)break;
        }
        check(!capped.isEmpty(),"No actual high equipment hit ceiling");
        w.result.put("actualCapped",capped);
        w.result.put("extremeBase",100000000);w.result.put("extremeGoal",4096);
    }

    ItemStack trainedPath(Candidate sample,String path,int tier)throws Exception {
        var item=prepare(sample.item,0);
        int goal=(int)CatalogChecks.get(books.open(item),"goal");
        item=prepare(sample.item,(goal*tier+3)/4);
        check(books.choose(books.open(item),path),"Select "+path);
        return item;
    }

    private void mixedArmor(Map<String,List<Candidate>> byRoute)throws Exception{
        var match=technique.getDeclaredMethod("match",ServerLevel.class,Map.class);match.setAccessible(true);
        var brace=Arrays.stream(technique.getEnumConstants()).filter(v->v.toString().equals("BRACE")).findFirst().orElseThrow();
        Candidate plain=null,paired=null;
        for(var s:byRoute.get("brace")){
            var kind=EquipmentContent.gearKind(s.item);
            var link=match.invoke(brace,level,ForgeboundApi.traitLevels(level,s.item));
            if(kind==ToolKind.PLATE_CHESTPLATE && link==null && (plain==null||s.tier>plain.tier))plain=s;
            if((kind==ToolKind.PLATE_LEGGINGS || kind==ToolKind.PLATE_BOOTS) && link!=null
                    && (paired==null||s.tier>paired.tier))paired=s;
        }
        if(paired==null)for(var kind:List.of(ToolKind.PLATE_LEGGINGS,ToolKind.PLATE_BOOTS)){
            var linked=affinityAmmo(brace,match,kind);
            if(!linked.isEmpty()){paired=candidate(linked);break;}
        }
        check(plain!=null && paired!=null,"Mixed armor fixtures");
        var chest=trainedPath(plain,"brace",4);
        var legs=trainedPath(paired,"brace",1);
        var travel=books.specialize(WorldChecks.item("forgebound:travel_goggles"),"trail");
        var slot=EquipmentContent.gearKind(legs)==ToolKind.PLATE_BOOTS?EquipmentSlot.FEET:EquipmentSlot.LEGS;
        books.hold(ItemStack.EMPTY);p.setItemSlot(EquipmentSlot.CHEST,chest);p.setItemSlot(slot,legs);
        p.setItemSlot(EquipmentSlot.HEAD,travel);p.setShiftKeyDown(true);
        var event=new LivingKnockBackEvent(p,1,1,0);
        var handler=Class.forName("dev.forgebound.progression.PathCombat").getMethod("steady",LivingKnockBackEvent.class);
        handler.invoke(null,event);
        check(Math.abs(event.getStrength()-.20)<.001,"Lower linked piece borrowed mastery "+event.getStrength());
        // Train the available armor only; travel must never occupy the combat practice rotation.
        chest=prepare(chest,books.points(chest)-8);
        p.setItemSlot(EquipmentSlot.CHEST,chest);
        int startChest=books.points(chest),startLegs=books.points(legs),startTravel=books.points(travel);
        var foe=enemy(2);
        for(int i=0;i<4;i++){
            waitTicks(10);
            var damage=new DamageContainer(p.damageSources().mobAttack(foe),6);
            damage.setNewDamage(6);
            NeoForge.EVENT_BUS.post(new LivingDamageEvent.Post(p,damage));
        }
        check(books.points(chest)-startChest==4 && books.points(legs)-startLegs==4
                && books.points(travel)==startTravel,"Armor rotation "+books.points(chest)+" "+books.points(legs));
        w.result.put("knockbackRemaining",event.getStrength());
        w.result.put("chestTier",plain.tier);w.result.put("legsTier",paired.tier);
        w.result.put("chestPractice",4);w.result.put("legsPractice",4);w.result.put("travelPractice",0);
    }

    private void stacked(List<Candidate> all)throws Exception {
        var tested=new ArrayList<Map<String,Object>>();
        var swords=all.stream().filter(c->EquipmentContent.gearKind(c.item)==ToolKind.BROADSWORD).toList();
        var byPower=Comparator.<Candidate>comparingDouble(c->EquipmentContent.baseWeaponDamage(c.item));
        var highest=swords.stream().max(byPower).orElseThrow();
        var mixed=swords.stream().filter(c->c.spread>=2).max(byPower).orElseThrow();
        var cheap=swords.stream().filter(c->c.tier==1).max(byPower).orElseThrow();
        for(var sample:List.of(cheap,highest,mixed)){
            var sword=w.modify(sample.item,new ItemStack(Items.QUARTZ));
            var manual=WorldChecks.item("forgebound_arsenal:field_manual");
            books.hold(manual);p.setItemInHand(InteractionHand.OFF_HAND,sword);
            manual.use(level,p,InteractionHand.MAIN_HAND);
            check(manual.isEmpty(),"Arsenal training");
            boolean apoth=net.neoforged.fml.ModList.get().isLoaded("apotheosis");
            if(apoth && sample==highest){
                sword=AffixChecks.socket(w,sword);
                p.experienceLevel=0;
                AffixChecks.verify(sword);
            }
            var clean=books.trained(sword,0);
            var offer=books.open(clean);
            int goal=(int)CatalogChecks.get(offer,"goal");
            var selected=books.trained(sword,goal);
            check(books.choose(books.open(selected),"execute"),"High mastery");
            var target=enemy(1);
            target.setHealth(4);
            float power=(float)Math.max(2,EquipmentContent.baseWeaponDamage(sword));
            check(Float.isFinite(power),"Weapon power");
            float base=damage(sword,target,power),enhanced=damage(selected,target,power);
            check(Float.isFinite(base) && Float.isFinite(enhanced) && enhanced<=base*1.25/1.12+.05,
                    "Budget exceeded "+sample.ids+" "+power+" "+base+" -> "+enhanced);
            var reinforced=w.modify(selected,new ItemStack(Items.QUARTZ));
            check(books.path(reinforced).equals("execute") && books.points(reinforced)==goal,"High modifier lost practice");
            if(apoth && sample==highest)AffixChecks.verify(reinforced);
            tested.add(Map.of("parts",sample.ids,"tier",sample.tier,"goal",goal,"inputDamage",power,
                    "arsenalQuartz",base,"withExecute",enhanced,"affixAndGem",apoth && sample==highest,
                    "traits",ForgeboundApi.traitLevels(level,sword).keySet().stream().map(Object::toString).sorted().toList()));
        }
        var bows=all.stream().filter(c->EquipmentContent.gearKind(c.item)==ToolKind.SHORTBOW).toList();
        var fast=bows.stream().min(Comparator.comparingInt(c->EquipmentContent.rangedDrawTicks(c.item,p))).orElseThrow();
        var bow=w.modify(fast.item,new ItemStack(Items.REDSTONE));
        var quote=books.open(prepare(bow,0));
        int goal=(int)CatalogChecks.get(quote,"goal");
        var trained=prepare(bow,goal);
        check(books.choose(books.open(trained),"quickdraw"),"High bow");
        books.hold(trained);fire(trained,enemy(4),ItemStack.EMPTY);
        p.startUsingItem(InteractionHand.MAIN_HAND);
        int ticks=EquipmentContent.rangedDrawTicks(trained,p);
        int remaining=NeoForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Tick(p,trained,20)).getDuration();
        p.stopUsingItem();
        check(20-remaining<=ticks/4 && remaining<=20,"High draw cap");
        w.result.put("stackedWeapons",tested);
        w.result.put("fastBow",Map.of("parts",fast.ids,"tier",fast.tier,"draw",ticks,"saved",20-remaining));
        w.result.put("candidates",all.size());
    }

    private float damage(ItemStack gear,Zombie target,float amount){
        books.hold(gear);
        return NeoForge.EVENT_BUS.post(new LivingIncomingDamageEvent(target,new DamageContainer(p.damageSources().playerAttack(p),amount))).getAmount();
    }

    private String shapeKey(Candidate c){
        var d=EquipmentContent.gearDefinition(c.item);
        if(d.getNamespace().equals("forgebound_agriculture")||d.getPath().startsWith("travel_"))return d.toString();
        return c.shape;
    }
    private String focus(String route)throws Exception{
        var value=java.util.Arrays.stream(technique.getEnumConstants()).filter(v->v.toString().equalsIgnoreCase(route)).findFirst().orElseThrow();
        var field=technique.getDeclaredField("focus");field.setAccessible(true);
        return field.get(value).toString().toLowerCase(Locale.ROOT);
    }

    private Map<String,Object> exercise(String path,String focus,String stratum,Candidate sample)throws Exception{
        var gear=prepare(sample.item,0);
        var offer=books.open(gear);
        check(offer!=null,"Locked sample "+path+" "+w.lastMessage);
        int goal=(int)CatalogChecks.get(offer,"goal");
        int initial=Math.max(0,goal-12);
        gear=prepare(sample.item,initial);
        var selection=books.open(gear);
        check(books.choose(selection,path),"Study "+path);
        var traits=ForgeboundApi.traitLevels(level,gear);
        var linked=CatalogChecks.get(selection,"linked").toString();
        var initialXp=ForgeboundApi.progression(gear).values().iterator().next().experience();
        books.hold(gear);p.removeAllEffects();p.setHealth(p.getMaxHealth());p.invulnerableTime=0;
        w.move(pos);p.setYRot(0);p.setXRot(0);p.setOnGround(true);
        waitTicks(130);
        String action=switch(focus){
            case "miner" -> work(path,gear);
            case "combat" -> combat(path,gear);
            default -> defense(path,gear);
        };
        int after=books.points(gear);
        int delta=after-initial;
        check(delta>0 && delta<=12,"No effective practice "+path+" "+stratum+" "+sample.ids+" "+initial+" -> "+after+" "+action);
        var row=new LinkedHashMap<String,Object>();
        row.put("stratum",stratum);row.put("type",sample.shape);row.put("gear",EquipmentContent.gearDefinition(gear).toString());
        row.put("parts",sample.ids);row.put("tiers",sample.bands);row.put("tier",sample.tier);row.put("goal",goal);
        row.put("practice",delta);row.put("equipmentXp",ForgeboundApi.progression(gear).values().iterator().next().experience()-initialXp);
        row.put("traits",traits.keySet().stream().map(Object::toString).sorted().toList());
        row.put("links",linked);row.put("action",action);
        return row;
    }

    void waitTicks(int ticks){level.getServer().getWorldData().overworldData().setGameTime(level.getGameTime()+ticks);}

    private String work(String path,ItemStack gear)throws Exception{
        var kind=EquipmentContent.gearKind(gear);
        if(List.of("row","select","rotate").contains(path)){
            var pos=w.bench.south(5);
            books.plant(pos,false);books.harvest(gear,false,0);
            books.plant(pos,true);books.plant(pos.east(),true);books.plant(pos.north(),false);
            books.harvest(gear,true,0);
            check(books.age(pos)==0,"Crop centre");
            return "actual mature harvest and replant";
        }
        if(path.equals("flock")){
            var sheep=EntityType.SHEEP.create(level);
            sheep.setPos(p.position());
            check(gear.interactLivingEntity(p,sheep,InteractionHand.MAIN_HAND).consumesAction() && sheep.isSheared(),"Shearing");
            return "actual shear";
        }
        if(path.equals("artisan")||path.equals("pattern")||path.equals("stripwood")||path.equals("cultivate")){
            var block=kind==ToolKind.CHISEL?Blocks.STONE:path.equals("cultivate")||kind==ToolKind.SHOVEL||kind==ToolKind.MATTOCK
                    ?Blocks.DIRT:Blocks.OAK_LOG;
            w.place(pos,BuiltInRegistries.BLOCK.getKey(block).toString());
            level.setBlockAndUpdate(pos.above(),Blocks.AIR.defaultBlockState());
            w.move(pos.above());p.setXRot(90);
            if(kind==ToolKind.CHISEL){
                gear.finishUsingItem(level,p);
                check(level.getBlockState(pos).is(Blocks.STONE_BRICKS),"Carving "+path);
            }else{
                var hit=new BlockHitResult(pos.getCenter().add(0,.5,0),Direction.UP,pos,false);
                check(p.gameMode.useItemOn(p,level,gear,InteractionHand.MAIN_HAND,hit).consumesAction()
                        && !level.getBlockState(pos).is(block),"Surface action "+path+" "+kind);
            }
            return "actual "+kind.typeId().getPath()+" surface work";
        }
        var block=path.equals("prospect")?Blocks.COAL_ORE:switch(kind){
            case HATCHET,LUMBER_AXE,BATTLEAXE,MATTOCK -> Blocks.OAK_LOG;
            case SHOVEL,EXCAVATOR -> Blocks.DIRT;
            case HOE,SHEARS,SCYTHE -> Blocks.OAK_LEAVES;
            default -> Blocks.STONE;
        };
        if(path.equals("fell"))block=Blocks.OAK_LOG;
        if(kind==ToolKind.SCYTHE)block=Blocks.WHEAT;
        if(kind==ToolKind.HOE)block=Blocks.HAY_BLOCK;
        w.move(pos.above());p.setXRot(90);
        for(int i=0;i<3;i++){
            var at=pos.east(i);
            if(block==Blocks.WHEAT){
                w.place(at.below(),"minecraft:farmland");
                level.setBlockAndUpdate(at,Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE,7));
            }else w.place(at,BuiltInRegistries.BLOCK.getKey(block).toString());
            w.move(at.above());
            check(p.gameMode.destroyBlock(at),"Break "+kind+" "+path+" "+block);
        }
        if(path.equals("tunnel")){
            var speed=NeoForge.EVENT_BUS.post(new PlayerEvent.BreakSpeed(p,block.defaultBlockState(),10,pos.east(3)));
            check(speed.getNewSpeed()>10 && speed.getNewSpeed()<=11.501,"Tunnel budget "+speed.getNewSpeed());
        }
        if(List.of("sort","trench","preserve","leveling","tending").contains(path)){
            // The real area plan is constrained before core's normal per-cell execution.
            var ctor=WorkshopWork.Area.class.getDeclaredConstructor(ServerPlayer.class,ItemStack.class,BlockPos.class,BlockState.class);
            ctor.setAccessible(true);
            var plan=ctor.newInstance(p,gear,pos,Blocks.STONE.defaultBlockState());
            NeoForge.EVENT_BUS.post(plan);
            var checkPos=path.equals("tending")?pos.east():path.equals("leveling")?pos.above():pos.east();
            w.place(checkPos,path.equals("tending")?"minecraft:poppy":"minecraft:iron_ore");
            var allowed=WorkshopWork.Area.class.getDeclaredMethod("allows",BlockPos.class);allowed.setAccessible(true);
            check(!(boolean)allowed.invoke(plan,checkPos),"Area filter "+path);
        }
        return "actual legal block breaks; bounded extra filtering";
    }

    Zombie enemy(double range) {
        var foe=new Zombie(level);
        foe.setPos(p.position().add(0,0,range));
        return foe;
    }
    void hit(Zombie target){
        target.invulnerableTime=0;
        check(target.hurt(p.damageSources().playerAttack(p),2),"Melee damage");
    }
    void fire(ItemStack gear,Zombie target,ItemStack ammo)throws Exception{
        var arrow=new Arrow(EntityType.ARROW,level);
        arrow.setOwner(p);
        NeoForge.EVENT_BUS.post(shot.newInstance(p,gear,arrow,ammo));
        target.invulnerableTime=0;
        check(target.hurt(p.damageSources().arrow(arrow,p),2),"Projectile hit");
        waitTicks(3);
    }
    private String combat(String path,ItemStack gear)throws Exception{
        if(List.of("marksman","pin","quickdraw","rangefinder","pursuit","flank","drawknife","suppress","loadout").contains(path)){
            var victim=enemy(path.equals("marksman")||path.equals("rangefinder")?18:4);
            ItemStack ammo=ItemStack.EMPTY;
            if(path.equals("loadout")){
                ammo=EffectiveRecipeCatalog.current(level).assemblies(level).stream().map(r->r.output())
                        .filter(s->EquipmentContent.gearKind(s)==ToolKind.BOLT).findFirst().orElseThrow();
            }
            int before=books.points(gear);
            fire(gear,victim,ammo);
            check(books.points(gear)>before,"Projectile practice "+path);
            if(path.equals("marksman")||path.equals("rangefinder"))check(victim.hasEffect(MobEffects.GLOWING),"Range mark "+path);
            if(path.equals("pin")||path.equals("suppress"))check(victim.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Slow "+path);
            if(path.equals("pursuit")){
                if(victim.isAlive()){fire(gear,victim,ammo);check(victim.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Pursuit");}
            }
            if(path.equals("flank")){
                fire(gear,enemy(5),ammo);check(p.hasEffect(MobEffects.MOVEMENT_SPEED),"Switch target");
            }
            if(path.equals("quickdraw")) {
                p.startUsingItem(InteractionHand.MAIN_HAND);
                int draw=EquipmentContent.rangedDrawTicks(gear,p);
                int remaining=NeoForge.EVENT_BUS.post(new LivingEntityUseItemEvent.Tick(p,gear,20)).getDuration();
                p.stopUsingItem();
                check(20-remaining<=draw/4 && remaining<=20,"Draw budget");
            }
            return "successful launch event + actual hit";
        }
        var victim=enemy(1);
        p.setOnGround(true);
        if(path.equals("execute"))victim.setHealth(4);
        if(path.equals("frenzy"))p.setHealth(p.getMaxHealth()*.2f);
        if(path.equals("lunge")){p.setSprinting(true);p.setDeltaMovement(0,.2,.6);}
        if(path.equals("intercept"))victim.setSprinting(true);
        if(path.equals("drive")||path.equals("retreat"))p.setShiftKeyDown(true);
        Zombie side=null;
        if(path.equals("sweep")){
            side=enemy(1);side.setPos(side.position().add(1,0,0));level.addFreshEntity(side);
            var resistance=side.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE);
            if(resistance!=null)resistance.setBaseValue(0);
            victim.setHealth(1); // killing a primary target still needs to clear the nearby formation
        }
        hit(victim);
        if(path.equals("lunge"))check(p.getDeltaMovement().z<.3,"Brake");
        if(path.equals("intercept"))check(!victim.isSprinting(),"Rush stopped");
        if(path.equals("drive"))check(Math.abs(victim.getDeltaMovement().x)>.01,"Side push");
        if(side!=null){check(side.getDeltaMovement().horizontalDistanceSqr()>0,
                "Sweep primaryAlive="+victim.isAlive()+" resistance="+side.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE)
                        +" visible="+p.hasLineOfSight(side)+" velocity="+side.getDeltaMovement());side.discard();}
        if(List.of("retreat","duel","breach").contains(path) && victim.isAlive()){
            waitTicks(6);hit(victim);
            if(path.equals("retreat"))check(p.getDeltaMovement().horizontalDistanceSqr()>.01,"Retreat");
            if(path.equals("duel"))check(victim.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),"Duel slow");
        }
        p.setHealth(p.getMaxHealth());p.setShiftKeyDown(false);p.setSprinting(false);
        return "actual melee damage and conditional follow-through";
    }

    private String defense(String path,ItemStack gear)throws Exception{
        if(List.of("trail","nightwatch","stealth","swimmer","descent","touchdown","wading","stepper").contains(path))
            return travel(path,gear);
        var kind=EquipmentContent.gearKind(gear);
        var victim=enemy(3);
        var arrow=new Arrow(EntityType.ARROW,level);
        arrow.setOwner(victim);
        var source=path.equals("screening")||path.equals("sentry")?p.damageSources().arrow(arrow,victim):p.damageSources().mobAttack(victim);
        if(kind.isShield()||kind==ToolKind.BATTLESIGN){
            p.setShiftKeyDown(true);p.startUsingItem(InteractionHand.MAIN_HAND);
            var event=NeoForge.EVENT_BUS.post(new LivingShieldBlockEvent(p,new DamageContainer(source,10),true));
            check(event.getBlockedDamage()<=10.001,"Block ceiling");
            dev.forgebound.api.v1.CoreApi.shieldBlocked(p,gear,4,source);
            if(path.equals("screening"))check(victim.hasEffect(MobEffects.GLOWING),"Screen marker");
            p.stopUsingItem();p.setShiftKeyDown(false);
            return "shield final-block callback";
        }
        var slot=switch(kind){case PLATE_HELMET->EquipmentSlot.HEAD;case PLATE_CHESTPLATE->EquipmentSlot.CHEST;
            case PLATE_LEGGINGS->EquipmentSlot.LEGS;default->EquipmentSlot.FEET;};
        books.hold(ItemStack.EMPTY);p.setItemSlot(slot,gear);
        p.setShiftKeyDown(true);p.setOnGround(true);p.xxa=1;
        var incoming=NeoForge.EVENT_BUS.post(new LivingIncomingDamageEvent(p,new DamageContainer(source,10)));
        check(incoming.getAmount()>=0 && Float.isFinite(incoming.getAmount()),"Damage finite");
        // The actual post-damage listeners consume an accepted positive amount, independent of health of the QA player.
        var paid=new DamageContainer(source,6);paid.setNewDamage(6);
        NeoForge.EVENT_BUS.post(new LivingDamageEvent.Post(p,paid));
        if(path.equals("sentry"))check(victim.hasEffect(MobEffects.GLOWING),"Sentry");
        p.setShiftKeyDown(false);
        return "positive post-damage event and actual equipped traits";
    }

    void frame(){
        long now=level.getGameTime();
        level.getServer().getWorldData().overworldData().setGameTime(now/10*10+10);
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
    }

    private String travel(String path,ItemStack gear){
        var id=EquipmentContent.gearDefinition(gear).getPath();
        var slot=switch(id){case "travel_goggles"->EquipmentSlot.HEAD;case "travel_vest"->EquipmentSlot.CHEST;
            case "travel_wings"->EquipmentSlot.LEGS;default->EquipmentSlot.FEET;};
        books.hold(ItemStack.EMPTY);p.setItemSlot(slot,gear);
        if(path.equals("nightwatch"))p.setPos(pos.getX()+.5,level.getMinBuildHeight()+1,pos.getZ()+.5);
        else p.setPos(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
        if(path.equals("swimmer")||path.equals("wading")){
            for(int i=0;i<17;i++){
                level.setBlockAndUpdate(pos.east(i),Blocks.WATER.defaultBlockState());
                level.setBlockAndUpdate(pos.east(i).above(),Blocks.WATER.defaultBlockState());
            }
            p.doTick();
        }
        p.setOnGround(!path.equals("descent"));p.setShiftKeyDown(true);frame();
        int before=books.points(gear);
        for(int i=1;i<=60 && books.points(gear)==before;i++){
            if(path.equals("nightwatch")){
                var at=BlockPos.containing(p.position()).east();
                level.setBlockAndUpdate(at,Blocks.AIR.defaultBlockState());
                p.setPos(at.getX()+.5,at.getY(),at.getZ()+.5);
            }else if(path.equals("swimmer")||path.equals("wading")){
                int offset=Math.min(i,15);
                p.setPos(pos.getX()+.5+offset,pos.getY(),pos.getZ()+.5);
                p.doTick();
            }else{
                double dy=path.equals("descent")?-.6:path.equals("stepper")?.6:0;
                p.setOnGround(!path.equals("descent")&&(!path.equals("touchdown")||i%2==0));
                p.setPos(p.position().add(1,dy,0));
            }
            frame();
        }
        p.setShiftKeyDown(false);
        return "equipped movement samples via normal player tick event";
    }
}
