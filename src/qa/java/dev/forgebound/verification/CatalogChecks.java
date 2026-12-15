package dev.forgebound.verification;

import com.mojang.logging.LogUtils;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.compat.recipes.BrowserSync;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.EffectiveRecipeCatalog;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.equipment.WorkshopShowcase;
import dev.forgebound.material.MaterialReload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static dev.forgebound.verification.ReleaseChecks.check;
import static dev.forgebound.verification.WorldChecks.id;

/** Records cold construction separately from hot queries. Data toggles are confined to the test copy. */
final class CatalogChecks {
    private static final String PACK = "forgebound-test-coverage";
    private final MinecraftServer server;
    private final WorldChecks context;
    private final Map<String,Object> report;
    private final List<String> original;
    private CompletableFuture<Void> pending;
    private int phase;
    private long start;
    private long processCpu;
    private ForgeboundApi.Catalog pinned;

    CatalogChecks(WorldChecks context) {
        this.context = context;
        this.server = context.level.getServer();
        this.report = context.result;
        original = server.getPackRepository().getSelectedIds().stream().filter(name -> !name.equals("file/"+PACK)).toList();
        check(server.getPackRepository().getSelectedIds().size()==original.size(),"QA override is already active");
    }

    boolean advance() throws Exception {
        if (pending!=null && !pending.isDone()) return false;
        if (pending!=null) {
            pending.join();
            report.put(phase==1?"enable_ms":"withdraw_ms",elapsed(start));
            report.put(phase==1?"enable_cpu_ms":"withdraw_cpu_ms",(cpu()-processCpu)/1_000_000.0);
            check(!pinned.revision().equals(MaterialReload.revision(server.getResourceManager())),"Catalog revision was reused");
        }
        Map<String,Object> data = new LinkedHashMap<>();
        report.put(List.of("initial","override","restored").get(phase),data);
        LogUtils.getLogger().info("QA PHASE {} catalog",phase);
        var level=context.level;
        var catalog=MaterialReload.get(server.getResourceManager());
        var revision=MaterialReload.revision(server.getResourceManager());
        data.put("materials",catalog.materialIds().size());
        data.put("models",catalog.partIds().size());
        data.put("revision",revision.toString());
        var time=System.nanoTime();
        var recipes=EffectiveRecipeCatalog.current(level);
        data.put("effective_ms",elapsed(time));
        time=System.nanoTime();
        var assemblies=recipes.assemblies(level);
        data.put("assemblies_ms",elapsed(time));
        data.put("assemblies",assemblies.size());
        time=System.nanoTime();
        var samples=creative(context.player);
        data.put("creative_ms",elapsed(time));
        data.put("creative_count",samples.size());
        var pick=samples.stream().filter(stack->EquipmentContent.gearKind(stack)==ToolKind.PICKAXE).findFirst().orElseThrow();
        data.put("creative_pick",EquipmentContent.gearPartIds(pick).stream().map(Object::toString).toList());
        time=System.nanoTime();
        var chunks=browser(server,revision);
        data.put("browser_ms",elapsed(time));
        var rows=new ArrayList<BrowserRecipe>();
        for (Object chunk:chunks) for (var row:(List<?>)get(chunk,"recipes")) rows.add((BrowserRecipe)row);
        data.put("browser_rows",rows.size());
        time=System.nanoTime();
        data.put("browser_bytes",networkSize(chunks));
        data.put("browser_encode_ms",elapsed(time));
        time=System.nanoTime();
        var guide=guide(server);
        data.put("guide_ms",elapsed(time));
        var entries=(List<?>)get(get(guide,"index"),"entries");
        data.put("guide_entries",entries.size());
        time=System.nanoTime();
        data.put("guide_bytes",networkSize((List<?>)get(guide,"chunks"))+networkSize(List.of(get(guide,"handbookCards"))));
        data.put("guide_encode_ms",elapsed(time));
        time=System.nanoTime();
        for(int i=0;i<8;i++) check(ForgeboundApi.catalog(level).parts().size()>0,"Empty public catalog");
        data.put("api_8_reads_ms",elapsed(time));
        var current=ForgeboundApi.catalog(level);
        if (pinned!=null) check(head(pinned)==(phase==1?131:145),"Pinned catalog changed after a reload");
        if (report.get("stage").equals("after")) {
            check(current==ForgeboundApi.catalog(level) && current.parts()==current.parts() && current.assemblies()==current.assemblies(),
                    "The public projection was rebuilt in the same revision");
            verifyTraits(current,phase==1);
            if (pinned!=null) verifyTraits(pinned,phase==2);
            verifyStarter(guide,rows,pick,data);
        }
        pinned=current;
        var values=new LinkedHashMap<String,Object>();
        data.put("head_values",values);
        time=System.nanoTime();
        var targets=Map.of("stone","common_tool_head","obsidian_chaiten","common_tool_head",
            "stock/netherite","common_metal_head","iron_element_reference","common_metal_head",
            "manyullyn","common_metal_head","oak_white_12pct","wooden_tool_head");
        for (var entry:targets.entrySet()) {
            var material=id(entry.getKey());
            var stats=catalog.calculate(material,id(entry.getValue()));
            var row=new LinkedHashMap<String,Object>();
            for(var stat:List.of("durability","mining_speed","harvest_level","attack")) {
                var calc=stats.get(stat);
                if(calc!=null) row.put(stat,Map.of("raw",calc.base(),"auto",calc.automatic(),"effective",calc.result(),
                        "multiplier",calc.multiplier(),"fixed",calc.fixed().isPresent()));
            }
            var quote=catalog.acquisitionQuote(material).orElseThrow();
            row.put("tier",quote.tier());
            row.put("power_tier",quote.powerTier().orElse(-1));
            row.put("basis",quote.basis());
            row.put("unit_cost",quote.unitCost().orElse(-1.0));
            values.put(entry.getKey(),row);
        }
        data.put("quotes_ms",elapsed(time));
        // Resolve the effective tiers, including production and overrides. Exact unit
        // estimates have a separate stress case and must not run on the main tick.
        var tiers=new TreeMap<String,Integer>();
        for (var material:catalog.materialIds()) catalog.acquisitionTier(material).ifPresent(tier->tiers.put(material.toString(),tier));
        data.put("tier_count",tiers.size());
        data.put("tiers",tiers);
        var price=catalog.acquisitionQuote(id("stone")).orElseThrow();
        check(head(current)==(phase==1?145:131) && price.tier()==(phase==1?2:1), "Wrong stone calculation " + values.get("stone"));
        if (phase==1) check(price.unitCost().orElseThrow()==0.25,"Custom amount lost");
        data.put("epoch_ms",System.currentTimeMillis());
        LogUtils.getLogger().info("QA PHASE {} catalog done, {} entries, {} browser, {} guide ms",phase,entries.size(),rows.size(),data.get("guide_ms"));
        if (phase==2) return true;
        var selected=new ArrayList<>(original);
        if (phase==0) {
            var path=server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK);
            var root=path.resolve("data/forgebound/forgebound");
            Files.createDirectories(root.resolve("acquisition_costs"));
            Files.createDirectories(root.resolve("overrides"));
            Files.writeString(path.resolve("pack.mcmeta"),"""
                {"pack":{"pack_format":48,"description":"Temporary Forgebound regression data"}}
                """);
            Files.writeString(root.resolve("acquisition_costs/stone.json"),"""
                {"tier":2,"unit_cost":0.25,"basis":"qa_override"}
                """);
            Files.writeString(root.resolve("overrides/qa_stone.json"),"""
                {"material":"forgebound:stone","part":"forgebound:common_tool_head","fixed":{"durability":145}}
                """);
            var traits=path.resolve("data/checks/forgebound/material_traits");
            Files.createDirectories(traits);
            Files.writeString(traits.resolve("copper.json"),"""
                {"material":"forgebound:c11000_annealed","custom":true,"bindings":[]}
                """);
            Files.writeString(traits.resolve("oak.json"),"""
                {"material":"forgebound:oak_white_12pct","custom":true,"bindings":[
                  {"trait":"forgebound:lightweight","roles":["bolt_core"],"slots":[2],"models":["forgebound:oak_bolt_insert"]}]}
                """);
            server.getPackRepository().reload();
            selected.add("file/"+PACK);
        }
        phase++;
        LogUtils.getLogger().info("QA PHASE {} reload",phase);
        processCpu=cpu();
        start=System.nanoTime();
        pending=server.reloadResources(selected);
        return false;
    }

    private static long cpu() {
        return java.lang.management.ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os
                ? os.getProcessCpuTime() : 0;
    }

    private static void verifyTraits(ForgeboundApi.Catalog view,boolean custom) {
        var id=id("modular_pickaxe");
        var copper=id("copper_pickaxe_head");
        var levels=view.partTraits(id,0,copper).orElseThrow();
        check(levels.containsKey(id("conductive"))!=custom,"Copper contribution in wrong revision "+levels);
        check(view.partTraits(id,-1,copper).isEmpty() && view.partTraits(id,1,copper).isEmpty()
                && view.partTraits(id,3,copper).isEmpty() && view.partTraits(id,0,id("unknown_test_part")).isEmpty(),
                "Invalid part accepted");
        var bolt=view.partTraits(id("bolt"),0,id("copper_oak_bolt_core")).orElseThrow();
        check(bolt.containsKey(id("lightweight"))==custom,"Incorrect bolt insert "+bolt);
        check(!view.partTraits(id("wooden_pickaxe"),1,id("oak_pickaxe_handle")).orElseThrow()
                .containsKey(id("lightweight")),"Insert trait leaked to the handle");
    }

    private static void verifyStarter(Object guide,List<BrowserRecipe> rows,ItemStack pick,Map<String,Object> data) throws Exception {
        var topics = new TreeMap<String,BrowserRecipe>();
        for(var card : (List<?>)get(get(guide,"processCards"),"cards"))
            topics.put(get(card,"topic").toString(),(BrowserRecipe)get(card,"diagram"));
        var parts=List.of(id("oak_pickaxe_head"),id("oak_pickaxe_handle"),id("wooden_tool_binding"));
        check(EquipmentContent.gearPartIds(pick).equals(parts),"Creative starter disagrees with handbook "+pick);
        for(String name:List.of("ASSEMBLE_PICKAXE","REPAIR_PICKAXE","REPLACE_PICKAXE_HEAD")) {
            var card=Objects.requireNonNull(topics.get(name),"Missing card "+name);
            var shown=rows.stream().filter(r->r.id().equals(card.id())).findFirst().orElseThrow();
            check(ItemStack.matches(shown.outputs().getFirst().items().getFirst(),card.outputs().getFirst().items().getFirst()),"Different browser and guide outputs "+name);
            var sample=name.equals("ASSEMBLE_PICKAXE")?card.outputs():card.inputs();
            check(EquipmentContent.gearPartIds(sample.getFirst().items().getFirst()).equals(parts),"Wrong equipment "+name);
        }
        var replacement=topics.get("REPLACE_PICKAXE_HEAD").outputs().getFirst().items().getFirst();
        data.put("replacement",EquipmentContent.gearPartIds(replacement).stream().map(Object::toString).toList());
        check(EquipmentContent.gearPartIds(replacement).getFirst().equals(id("copper_pickaxe_head")),"Starter copper route missing");
        data.put("checked_starter_and_slot_traits",true);
    }

    private static double head(ForgeboundApi.Catalog catalog) {
        return catalog.evaluate(id("stone"),id("common_tool_head"),ignored->true).stats().get("durability").result();
    }

    private static double elapsed(long start){return Math.round((System.nanoTime()-start)/1000.0)/1000.0;}

    @SuppressWarnings("unchecked")
    static List<ItemStack> creative(ServerPlayer player)throws Exception {
        var method=WorkshopShowcase.class.getDeclaredMethod("build",ServerPlayer.class);
        method.setAccessible(true);
        return (List<ItemStack>)method.invoke(null,player);
    }

    static Object get(Object obj,String key) throws Exception {
        var method=obj.getClass().getDeclaredMethod(key);
        method.setAccessible(true);
        return method.invoke(obj);
    }

    private static List<?> browser(MinecraftServer server,UUID revision)throws Exception {
        var method=BrowserSync.class.getDeclaredMethod("bundle",MinecraftServer.class,UUID.class);
        method.setAccessible(true);
        return (List<?>)get(method.invoke(null,server,revision),"chunks");
    }

    /** Resolve each integrated notebook link through the actual server catalog. */
    static void verifyMerged(MinecraftServer server, Map<String,Object> report) throws Exception {
        var blocks = List.of("forgebound:seared_faucet", "forgebound_engineering:metering_pump",
                "forgebound_engineering:casting_collector", "forgebound_engineering:mechanical_press",
                "forgebound_engineering:continuous_casting", "forgebound_engineering:redstone_shutter",
                "forgebound_arcana:soul_forge");
        for (var block : blocks) check(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(block))
                .defaultBlockState().is(BlockTags.MINEABLE_WITH_PICKAXE), "Missing pickaxe tag for " + block);
        check(WorldChecks.item("forgebound_integration:flux_cell").is(TagKey.create(Registries.ITEM,
                ResourceLocation.parse("forgebound:modifiers/flux_batteries"))), "Missing flux cell tag");
        report.put("pickaxe_tag", blocks);
        report.put("flux_battery", true);

        var catalog = guide(server);
        var entries = (List<?>)get(get(catalog, "index"), "entries");
        var keys = new HashSet<>();
        for (var entry : entries) keys.add(get(entry, "key"));
        var volume = Class.forName("dev.forgebound.guide.GuideData$Volume").getDeclaredField("NOTES");
        volume.setAccessible(true);
        var topics = Class.forName("dev.forgebound.guide.ManualContents").getDeclaredMethod("topics", volume.getType());
        topics.setAccessible(true);
        var included = Set.of("automation", "specialization", "flux", "runes", "survey", "harvesting");
        var links = new TreeMap<String,Integer>();
        var missing = new ArrayList<>();
        for (var topic : (List<?>)topics.invoke(null, volume.get(null))) {
            String name = (String)get(topic, "id");
            if (!included.contains(name)) continue;
            for (var icon : (List<?>)get(topic, "icons"))
                check(BuiltInRegistries.ITEM.containsKey((ResourceLocation)icon), "Unknown notebook item " + icon);
            var refs = (List<?>)get(topic, "references");
            for (var ref : refs) if (!keys.contains(ref)) missing.add(ref);
            links.put(name, refs.size());
        }
        check(missing.isEmpty(), "Missing notebook links " + missing);
        check(links.keySet().equals(included) && !links.containsValue(0), "Missing notebook pages " + links);
        report.put("guide_entries", entries.size());
        report.put("notebook_links", links);
        var ars = net.neoforged.fml.ModList.get().isLoaded("ars_nouveau");
        var shield = ResourceLocation.parse("forgebound_integration:trait_upgrades/ars_enchanter_shield");
        check(server.getRecipeManager().byKey(shield).isPresent() == ars, "Incorrect Ars Nouveau pack activation");
        report.put("ars_shield_recipe", ars);
    }

    private static Object guide(MinecraftServer server)throws Exception {
        var method=Class.forName("dev.forgebound.guide.Encyclopedia").getDeclaredMethod("catalog",MinecraftServer.class);
        method.setAccessible(true);
        return method.invoke(null,server);
    }

    @SuppressWarnings("unchecked")
    private int networkSize(List<?> chunks)throws Exception {
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),server.registryAccess());
        int total=0;
        try {
            for (Object chunk:chunks) {
                var field=chunk.getClass().getDeclaredField("CODEC");
                field.setAccessible(true);
                var codec=(StreamCodec<RegistryFriendlyByteBuf,Object>)field.get(null);
                buf.clear();
                codec.encode(buf,chunk);
                total+=buf.writerIndex();
                codec.decode(buf);
                check(!buf.isReadable(),"Incomplete payload decode");
            }
        } finally {buf.release();}
        return total;
    }
}
