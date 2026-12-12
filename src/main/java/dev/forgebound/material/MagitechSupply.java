package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.NetherForestVegetationConfig;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;
import static dev.forgebound.material.AcquisitionSpecialSupply.add;

/** Supplies the reachable raw stock and stored mana behind the normal machine formats. */
final class MagitechSupply {
    private static final ResourceLocation VESSEL = id("mana_vessel");
    private static final ResourceLocation LEXICON = id("glistening_lexicon");
    static final AcquisitionResource MANA = item(VESSEL).state("machine_mana");
    private static final AcquisitionResource STARTER = item(LEXICON).state("starter_enercrux");
    private static final ResourceLocation COLLECTOR = id("mana_collector");
    private static final ResourceLocation ALTAR = id("infusion_altar");
    private static final List<String> WAND_PARTS = List.of("tool_binding","conductor","light_handle","catalyst");
    private static final List<String> BASE_STOCK = List.of("minecraft:stripped_oak_log","minecraft:iron_ingot",
            "minecraft:copper_ingot","minecraft:stone","magitech:fluorite");
    private record Cut(ResourceLocation recipe, ItemStack part, ItemStack material) {}
    private record Window(int start, int end) {
        boolean contains(int time) { return time >= start && time <= end; }
    }
    private record Pool(Map<AcquisitionResource, Integer> weights, List<Window> windows) {
        boolean active(int time) { return windows.stream().anyMatch(window -> window.contains(time)); }
    }
    private record Strand(double expected, int guaranteed, int time) {}

    private MagitechSupply() {}
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("magitech",path); }

    static void append(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes,
                       Set<ConfiguredFeature<?,?>> features, Set<ResourceLocation> biomes) {
        var manager = server.getRecipeManager();
        var items = BuiltInRegistries.ITEM;
        if (items.containsKey(LEXICON) && items.containsKey(VESSEL)) {
            add(routes,id("sources/first_login_enercrux"),STARTER,List.of(),1,1,1,1,0,"starter_lexicon_enercrux");
            if (starterWand(server,routes)) {
                add(routes,id("sources/enercrux_mana"),MANA,List.of(Input.keep(STARTER,1),
                                Input.keep(item("magitech:wand"),1),Input.keep(item(ALTAR),1)),
                        10000,10000,1,2,0,"enercrux_hits_an_infuser_with_storage_space");
            }
            if (items.containsKey(id("mana_charged_fluorite"))) {
                add(routes,id("sources/charged_fluorite_mana"),MANA,List.of(Input.consume(item("magitech:mana_charged_fluorite"),1),
                                Input.keep(item(ALTAR),1)),40000,40000,1,2,0,"charged_fluorite_on_machine_with_storage_space");
            }
            if (items.containsKey(COLLECTOR) && manager.byKey(id("crafting/mana_collector")).isPresent()) {
                add(routes,id("sources/ambient_mana"),MANA,List.of(Input.keep(item(COLLECTOR),1)),
                        250,250,1,3,0,"unpowered_collector/no_adjacent_collectors/per_tick");
            }
        }
        if (server.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) {
            mineOres(server,routes,features);
            berries(server,routes,features);
            vanillaStocks(server, routes, features);
        }
        if (server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                && server.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) {
            SigilAcquisitionSites.mobLoot(routes, server.getResourceManager(), server.registryAccess(), biomes,
                    "glow_squid", "glow_ink_sac", ResourceLocation.withDefaultNamespace("sources/hunt/glow_squid"));
            if (server.overworld().getDifficulty() != Difficulty.PEACEFUL) {
                SigilAcquisitionSites.mobLoot(routes, server.getResourceManager(), server.registryAccess(), biomes,
                        "creeper", "gunpowder", ResourceLocation.withDefaultNamespace("sources/hunt/creeper"));
                strands(server,routes);
            }
        }
    }

    private static void vanillaStocks(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes,
                                      Set<ConfiguredFeature<?,?>> features) {
        var barkless = AxeItem.getAxeStrippingState(Blocks.OAK_LOG.defaultBlockState());
        if (barkless != null) {
            var strippedLog = item(BuiltInRegistries.ITEM.getKey(barkless.getBlock().asItem()));
            add(routes, ResourceLocation.withDefaultNamespace("sources/strip_oak_log"), strippedLog,
                    List.of(Input.consume(item("minecraft:oak_log"),1),Input.keep(item("minecraft:wooden_axe"),1)),
                    1,1,1,1,0,"axe_strip_oak_log");
        }
        if (features.stream().anyMatch(feature -> feature.feature() == Feature.GLOWSTONE_BLOB)) {
            AcquisitionWorldSources.harvest(server,routes,Blocks.GLOWSTONE,Items.GLOWSTONE_DUST.getDefaultInstance(),
                    ItemStack.EMPTY,List.of(),1,1,2,"generated_glowstone_blob");
        }
        if (features.stream().anyMatch(feature -> hasWarpedFungus(server, feature))) {
            AcquisitionWorldSources.harvest(server,routes,Blocks.WARPED_FUNGUS,Items.WARPED_FUNGUS.getDefaultInstance(),
                    ItemStack.EMPTY,List.of(),1,1,2,"generated_nether_vegetation");
        }
    }

    private static boolean hasWarpedFungus(MinecraftServer server, ConfiguredFeature<?,?> feature) {
        if (!(feature.config() instanceof NetherForestVegetationConfig nether)) return false;
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var encoded = BlockStateProvider.CODEC.encodeStart(ops, nether.stateProvider).result().orElse(null);
        if (!(encoded instanceof JsonObject provider)) return false;
        if (isWarpedFungus(provider.getAsJsonObject("state"))) return true;
        if (!(provider.get("entries") instanceof JsonArray entries)) return false;
        for (var entry : entries) {
            if (entry instanceof JsonObject weighted && isWarpedFungus(weighted.getAsJsonObject("data"))) return true;
        }
        return false;
    }

    private static boolean isWarpedFungus(JsonObject state) {
        return state != null && ResourceLocation.withDefaultNamespace("warped_fungus").equals(AcquisitionRecipes.location(state.get("Name")));
    }

    private static boolean starterWand(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes) {
        var manager = server.getRecipeManager();
        var nativeWand = manager.byKey(id("tool_assemble/wand"));
        if (nativeWand.isEmpty() || !BuiltInRegistries.ITEM.containsKey(id("engineering_workbench"))
                || !BuiltInRegistries.ITEM.containsKey(id("assembly_workbench"))) return false;
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var candidates = new ArrayList<List<Cut>>();
        for (var piece : WAND_PARTS) {
            var recipe = manager.byKey(id("part_cutting/" + piece + "_part_cutting"));
            if (recipe.isEmpty()) return false;
            var encoded = Recipe.CODEC.encodeStart(ops,recipe.get().value()).result().orElse(null);
            if (!(encoded instanceof JsonObject json)) return false;
            int count = AcquisitionRecipes.count(json,"input_count",1,64);
            if (count<1) return false;
            var choices = new ArrayList<Cut>();
            for (var name : BASE_STOCK) {
                var raw = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(name)).orElse(null);
                if (raw == null) continue;
                var stack = new ItemStack(raw,count);
                var input = new SingleRecipeInput(stack);
                if (!matches(recipe.get().value(),input,server)) continue;
                var part = assemble(recipe.get().value(),input,server);
                if (!part.isEmpty() && BuiltInRegistries.ITEM.getKey(part.getItem()).equals(id(piece))) {
                    choices.add(new Cut(recipe.get().id(),part,stack));
                }
            }
            if (choices.isEmpty()) return false;
            candidates.add(choices);
        }
        try {
            var inputType = Class.forName("net.stln.magitech.content.recipe.input.MultiStackRecipeInput");
            var constructor = inputType.getConstructor(List.class);
            var chosen = new ArrayList<Cut>();
            if (!fitsWand(server,nativeWand.get().value(),constructor,candidates,chosen)) return false;
            for (var cut : chosen) {
                var material = item(BuiltInRegistries.ITEM.getKey(cut.material().getItem()));
                var output = item(BuiltInRegistries.ITEM.getKey(cut.part().getItem()));
                add(routes,cut.recipe(),output,List.of(Input.consume(material,cut.material().getCount()),Input.keep(item("magitech:engineering_workbench"),1)),
                        cut.part().getCount(),cut.part().getCount(),1,2,0,"native_wand_part_material");
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean fitsWand(MinecraftServer server, Recipe<?> wand, java.lang.reflect.Constructor<?> constructor,
                                    List<List<Cut>> options,List<Cut> chosen) throws ReflectiveOperationException {
        if (chosen.size()==options.size()) {
            var input = (RecipeInput)constructor.newInstance(chosen.stream().map(Cut::part).toList());
            return matches(wand,input,server) && !assemble(wand,input,server).isEmpty();
        }
        for (var part : options.get(chosen.size())) {
            chosen.add(part);
            if (fitsWand(server,wand,constructor,options,chosen)) return true;
            chosen.removeLast();
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static boolean matches(Recipe<?> recipe,RecipeInput input,MinecraftServer server) {
        return ((Recipe<RecipeInput>)recipe).matches(input,server.overworld());
    }

    @SuppressWarnings("unchecked")
    private static ItemStack assemble(Recipe<?> recipe,RecipeInput input,MinecraftServer server) {
        return ((Recipe<RecipeInput>)recipe).assemble(input,server.registryAccess());
    }

    private static void mineOres(MinecraftServer server,Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes,
                                  Set<ConfiguredFeature<?,?>> features) {
        var zinc = TagKey.create(Registries.BLOCK,ResourceLocation.parse("c:ores/zinc"));
        var wanted = Set.of(id("fluorite_ore"),id("deepslate_fluorite_ore"),id("tourmaline_ore"),id("deepslate_tourmaline_ore"));
        var found = new HashSet<Block>();
        for (var feature : features) if (feature.config() instanceof OreConfiguration ore) {
            for (var target : ore.targetStates) {
                var block = target.state.getBlock();
                if (wanted.contains(BuiltInRegistries.BLOCK.getKey(block)) || target.state.is(zinc)) found.add(block);
            }
        }
        for (var ore : found.stream().sorted(java.util.Comparator.comparing(BuiltInRegistries.BLOCK::getKey)).toList()) {
            var id = BuiltInRegistries.BLOCK.getKey(ore);
            var products = new ArrayList<ItemStack>();
            if (wanted.contains(id)) {
                var gem = id.getPath().contains("fluorite") ? id("fluorite") : id("tourmaline");
                BuiltInRegistries.ITEM.getOptional(gem).ifPresent(item -> products.add(item.getDefaultInstance()));
            } else {
                var rawZinc = TagKey.create(Registries.ITEM,ResourceLocation.parse("c:raw_materials/zinc"));
                BuiltInRegistries.ITEM.getTag(rawZinc).ifPresent(values -> values.forEach(item -> products.add(item.value().getDefaultInstance())));
            }
            for (var product : products) AcquisitionWorldSources.harvest(server,routes,ore,product,
                    Items.IRON_PICKAXE.getDefaultInstance(),List.of(),1,1,2,"generated_ore/native_iron_pickaxe");
        }
    }

    private static void berries(MinecraftServer server,Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes,
                                 Set<ConfiguredFeature<?,?>> features) {
        var nativeFeature = server.registryAccess().lookupOrThrow(Registries.CONFIGURED_FEATURE)
                .get(ResourceKey.create(Registries.CONFIGURED_FEATURE,id("mana_berry_bush")));
        if (nativeFeature.isEmpty() || !features.contains(nativeFeature.get().value())) return;
        var bush = BuiltInRegistries.BLOCK.getOptional(id("mana_berry_bush")).orElse(null);
        if (bush==null || !bush.defaultBlockState().hasProperty(BlockStateProperties.AGE_3)) return;
        var state = bush.defaultBlockState().setValue(BlockStateProperties.AGE_3,3);
        BuiltInRegistries.ITEM.getOptional(id("mana_berries")).ifPresent(berries ->
                AcquisitionWorldSources.harvest(server,routes,state,berries.getDefaultInstance(),ItemStack.EMPTY,
                        List.of(),1,1,2,"generated_mature_mana_berry_bush"));
    }

    private static void strands(MinecraftServer server,Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes) {
        var level = server.overworld();
        if (level.getDifficulty()==Difficulty.PEACEFUL) return;
        var weaver = id("weaver");
        var biomes = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().stream()
                .flatMap(holder -> holder.unwrapKey().stream()).map(ResourceKey::location).collect(java.util.stream.Collectors.toSet());
        if (!SigilAcquisitionSites.canSpawn(server.registryAccess(),biomes,weaver)) return;
        var table = weaver.withPrefix("entities/");
        var data = GlobalLootModifiers.read(server.getResourceManager(),table,"loot_table");
        if (data==null || !(data.get("pools") instanceof JsonArray entries)) return;
        var pools = new ArrayList<Pool>();
        var times = new java.util.TreeSet<Integer>();
        times.add((int)Math.floorMod(level.getDayTime(),24000));
        for (var element : entries) if (element instanceof JsonObject json) {
            var pool = pool(json);
            if (pool==null) continue;
            pools.add(pool);
            if (level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) {
                for (var window : pool.windows()) times.add(window.start());
            }
        }
        var best = new TreeMap<AcquisitionResource, Strand>();
        for (int time : times) {
            var totals = new TreeMap<AcquisitionResource, Strand>();
            for (var pool : pools) if (pool.active(time)) {
                long total = pool.weights().values().stream().mapToLong(Integer::longValue).sum();
                pool.weights().forEach((item, weight) -> totals.merge(item,
                        new Strand(weight/(double)total,weight==total ? 1 : 0,time),
                        (first,next) -> new Strand(first.expected()+next.expected(),first.guaranteed()+next.guaranteed(),time)));
            }
            totals.forEach((item, amount) -> best.merge(item,amount,(first,next) -> next.expected()>first.expected() ? next : first));
        }
        best.forEach((strand, amount) -> add(routes,table,strand,List.of(),amount.guaranteed(),amount.expected(),1,2,0,
                "player_kills/" + weaver + "/looting_0/world_time_" + amount.time()));
    }

    private static Pool pool(JsonObject json) {
        if (!json.has("rolls") || !json.get("rolls").isJsonPrimitive() || json.get("rolls").getAsDouble()!=1
                || !(json.get("entries") instanceof JsonArray entries)) return null;
        if (json.get("bonus_rolls")!=null && (!json.get("bonus_rolls").isJsonPrimitive() || json.get("bonus_rolls").getAsDouble()!=0)) return null;
        if (json.get("functions") instanceof JsonArray functions) {
            for (var element : functions) {
                if (!(element instanceof JsonObject call) || !ResourceLocation.withDefaultNamespace("enchanted_count_increase")
                        .equals(AcquisitionRecipes.location(call.get("function")))
                        || !ResourceLocation.withDefaultNamespace("looting").equals(AcquisitionRecipes.location(call.get("enchantment")))
                        || call.has("conditions")) return null;
            }
        }
        var windows = List.of(new Window(0, 23999));
        if (json.get("conditions") instanceof JsonArray gates && !gates.isEmpty()) {
            if (gates.size()!=1 || !(gates.get(0) instanceof JsonObject gate)) return null;
            windows = timeWindows(gate);
            if (windows.isEmpty()) return null;
        }
        var weights = new TreeMap<AcquisitionResource,Integer>();
        for (var element : entries) {
            if (!(element instanceof JsonObject entry) || !ResourceLocation.withDefaultNamespace("item").equals(AcquisitionRecipes.location(entry.get("type")))
                    || entry.has("conditions") || entry.has("functions")) return null;
            var name = AcquisitionRecipes.location(entry.get("name"));
            int weight = AcquisitionRecipes.count(entry,"weight",1,1_000_000);
            if (name==null || weight<=0 || !BuiltInRegistries.ITEM.containsKey(name)) return null;
            weights.merge(item(name),weight,Integer::sum);
        }
        return weights.isEmpty() ? null : new Pool(Map.copyOf(weights),windows);
    }

    private static List<Window> timeWindows(JsonObject gate) {
        if (ResourceLocation.withDefaultNamespace("any_of").equals(AcquisitionRecipes.location(gate.get("condition")))
                && gate.get("terms") instanceof JsonArray terms) {
            var windows = new ArrayList<Window>();
            for (var term : terms) {
                if (!(term instanceof JsonObject rule)) return List.of();
                var window = timeWindow(rule);
                if (window == null) return List.of();
                windows.add(window);
            }
            return windows;
        }
        var window = timeWindow(gate);
        return window == null ? List.of() : List.of(window);
    }

    private static Window timeWindow(JsonObject gate) {
        if (!ResourceLocation.withDefaultNamespace("time_check").equals(AcquisitionRecipes.location(gate.get("condition")))
                || AcquisitionRecipes.count(gate,"period",0,24000)!=24000
                || !(gate.get("value") instanceof JsonObject range)) return null;
        int start = AcquisitionRecipes.count(range,"min",0,24000);
        int end = Math.min(23999,AcquisitionRecipes.count(range,"max",23999,24000));
        return start <= end ? new Window(start, end) : null;
    }
}
