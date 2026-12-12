package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.shadowsoffire.apotheosis.loot.modifiers.GemLootModifier.GemTableEntry;
import dev.shadowsoffire.apotheosis.socket.gem.Gem;
import dev.shadowsoffire.apotheosis.socket.gem.GemRegistry;
import dev.shadowsoffire.apotheosis.socket.gem.Purity;
import dev.shadowsoffire.apotheosis.tiers.GenContext;
import dev.shadowsoffire.apotheosis.tiers.WorldTier;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static dev.forgebound.material.AcquisitionSpecialSupply.add;

/** Values the family and purity from weighted Apotheosis loot in valid world contexts. */
final class ApotheosisGemSupply {
    private record Site(ResourceKey<Level> dimension, ResourceLocation structure, ResourceLocation table, int tier) {}
    private record MonsterSite(ResourceKey<Level> dimension, ResourceLocation mob, int tier) {}
    private record Rule(ResourceLocation id, List<GemTableEntry> entries) {}
    private record Roll(ResourceLocation id, float chance, List<WeightedGem> gems) {}
    record WeightedGem(Gem gem, int weight) {}

    private static final ResourceLocation GEM_MODIFIER = ResourceLocation.parse("apotheosis:gems");
    private static final JsonObject MONSTER = JsonParser.parseString("""
            {"condition":"minecraft:entity_properties","entity":"this",
             "predicate":{"type_specific":{"type":"apotheosis:is_monster"}}}
            """).getAsJsonObject();
    private static final JsonObject PLAYER_KILL = JsonParser.parseString("""
            {"condition":"minecraft:killed_by_player"}
            """).getAsJsonObject();
    private static final JsonObject REAL_PLAYER_KILL = JsonParser.parseString("""
            {"condition":"apotheosis:killed_by_real_player"}
            """).getAsJsonObject();
    private static final List<Site> SITES = List.of(
            new Site(Level.OVERWORLD, minecraft("mineshaft"), minecraft("chests/abandoned_mineshaft"), 2),
            new Site(Level.NETHER, minecraft("fortress"), minecraft("chests/nether_bridge"), 3),
            new Site(Level.END, minecraft("end_city"), minecraft("chests/end_city_treasure"), 4));
    private static final List<MonsterSite> MONSTERS = List.of(
            new MonsterSite(Level.OVERWORLD, minecraft("drowned"), 2),
            new MonsterSite(Level.OVERWORLD, minecraft("zombie"), 2),
            new MonsterSite(Level.NETHER, minecraft("zombified_piglin"), 3),
            new MonsterSite(Level.END, minecraft("enderman"), 4));

    private ApotheosisGemSupply() {}

    private static ResourceLocation minecraft(String path) { return ResourceLocation.withDefaultNamespace(path); }

    static void append(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes) {
        var resources = server.getResourceManager();
        var registry = server.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        var ops = RegistryOps.create(JsonOps.INSTANCE,server.registryAccess());
        var dimensions = new ArrayList<Map.Entry<Site,List<Holder<Biome>>>>();
        for (var site : server.getWorldData().worldGenOptions().generateStructures() ? SITES : List.<Site>of()) {
            var level = server.getLevel(site.dimension());
            var structure = registry.get(ResourceKey.create(Registries.STRUCTURE,site.structure()));
            if (level == null || structure.isEmpty() || resources.getResource(site.table().withPath(path -> "loot_table/" + path + ".json")).isEmpty()) continue;
            boolean generated = level.getChunkSource().getGeneratorState().possibleStructureSets().stream()
                    .flatMap(set -> set.value().structures().stream()).anyMatch(entry -> entry.structure().equals(structure.get()));
            if (!generated) continue;
            var possible = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
            var biomes = structure.get().value().biomes().stream().filter(possible::contains)
                    .sorted(Comparator.comparing(biome -> biome.unwrapKey().orElseThrow().location())).toList();
            if (!biomes.isEmpty()) dimensions.add(Map.entry(site,biomes));
        }
        var killRules = new ArrayList<Rule>();
        for (var id : GlobalLootModifiers.enabled(resources)) {
            var data = GlobalLootModifiers.read(resources,id,"loot_modifiers");
            if (data == null || !GEM_MODIFIER.equals(AcquisitionRecipes.location(data.get("type")))
                    || !(data.get("conditions") instanceof JsonArray conditions)
                    || !(data.get("entries") instanceof JsonArray)) continue;
            var entries = GemTableEntry.CODEC.listOf().parse(ops,data.get("entries")).result().orElse(List.of());
            if (conditions.size()==2 && conditions.contains(MONSTER)
                    && (conditions.contains(PLAYER_KILL) || conditions.contains(REAL_PLAYER_KILL))) {
                killRules.add(new Rule(id,entries));
                continue;
            }
            if (!conditions.isEmpty()) continue;
            for (var candidate : dimensions) {
                var site = candidate.getKey();
                var entry = entries.stream().filter(option -> option.pattern().matches(site.table())).findFirst().orElse(null);
                if (entry == null || entry.chance() <= 0) continue;
                for (var tier : WorldTier.values()) {
                    if (InfusionAdventureSupply.accessible(tier,resources)) {
                        quote(routes,id,site,candidate.getValue(),entry,tier);
                    }
                }
            }
        }
        if (!killRules.isEmpty()) monsters(server,routes,killRules);
    }

    private static void monsters(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes,
                                 List<Rule> rules) {
        if (!server.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)
                || !server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        var resources = server.getResourceManager();
        for (var site : MONSTERS) {
            var level = server.getLevel(site.dimension());
            var type = BuiltInRegistries.ENTITY_TYPE.getOptional(site.mob());
            var table = site.mob().withPrefix("entities/");
            if (level==null || type.isEmpty() || level.getDifficulty()==Difficulty.PEACEFUL
                    || resources.getResource(table.withPath(path -> "loot_table/" + path + ".json")).isEmpty()) continue;
            var entries = new ArrayList<Map.Entry<ResourceLocation,GemTableEntry>>();
            for (var rule : rules) rule.entries().stream().filter(entry -> entry.pattern().matches(table)).findFirst()
                    .filter(entry -> entry.chance()>0).ifPresent(entry -> entries.add(Map.entry(rule.id(),entry)));
            if (entries.isEmpty()) continue;
            var biomes = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().stream()
                    .filter(biome -> biome.value().getMobSettings().getMobs(MobCategory.MONSTER).unwrap().stream()
                            .anyMatch(spawn -> spawn.type==type.get()))
                    .sorted(Comparator.comparing(biome -> biome.unwrapKey().orElseThrow().location())).toList();
            for (var tier : WorldTier.values()) {
                if (!InfusionAdventureSupply.accessible(tier,resources)) continue;
                var seen = new HashSet<List<Roll>>();
                var gradeRates = entries.stream().map(entry -> purities(entry.getValue().purities(),tier)).toList();
                for (var biome : biomes) {
                    var context = new GenContext(RandomSource.create(1),tier,0,site.dimension(),biome,Set.of());
                    var rolls = entries.stream().map(entry -> new Roll(entry.getKey(),entry.getValue().chance(),
                            gems(entry.getValue(),context))).toList();
                    if (!seen.add(rolls)) continue;
                    var totals = new TreeMap<ResourceLocation,EnumMap<Purity,Double>>();
                    for (int i=0; i<rolls.size(); i++) {
                        var roll = rolls.get(i);
                        long total = roll.gems().stream().mapToLong(WeightedGem::weight).sum();
                        for (var gem : roll.gems()) {
                            var amounts = totals.computeIfAbsent(gem.gem().getId(),ignored -> new EnumMap<>(Purity.class));
                            accumulate(amounts,gem,roll.chance()/ (double)total,gradeRates.get(i));
                        }
                    }
                    var evidence = "real_player_kills/" + site.mob() + "/dimension_" + site.dimension().location()
                            + "/biome_" + biome.unwrapKey().orElseThrow().location() + "/luck_0/active_tier_" + tier.getSerializedName()
                            + "/unlock_" + tier.getUnlockAdvancement() + "/rolls_" + rolls.size();
                    int access = Math.max(site.tier(),tier.ordinal()+1);
                    totals.forEach((gem, amounts) -> emit(routes,rolls.getFirst().id(),gem,amounts,access,evidence));
                }
            }
        }
    }

    private static void quote(Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes, ResourceLocation modifier,
                              Site site, List<Holder<Biome>> biomes, GemTableEntry entry, WorldTier tier) {
        var seen = new HashSet<List<WeightedGem>>();
        var purityRates = purities(entry.purities(), tier);
        for (var biome : biomes) {
            var context = new GenContext(RandomSource.create(1),tier,0,site.dimension(),biome,Set.of());
            var gems = gems(entry,context);
            if (gems.isEmpty() || !seen.add(gems)) continue;
            long total = gems.stream().mapToLong(WeightedGem::weight).sum();
            int access = Math.max(site.tier(),tier.ordinal()+1);
            var location = "player_opens/" + site.table() + "/dimension_" + site.dimension().location()
                    + "/biome_" + biome.unwrapKey().orElseThrow().location() + "/luck_0/active_tier_" + tier.getSerializedName()
                    + "/unlock_" + tier.getUnlockAdvancement();
            for (var candidate : gems) {
                var gem = candidate.gem();
                var conditions = location + "/weight_" + candidate.weight() + "_of_" + total;
                var realized = new EnumMap<Purity,Double>(Purity.class);
                accumulate(realized,candidate,entry.chance()/ (double)total,purityRates);
                emit(routes,modifier,gem.getId(),realized,access,conditions);
            }
        }
    }

    private static void accumulate(EnumMap<Purity,Double> realized, WeightedGem gem, double perWeight, Map<Purity,Double> gradeRates) {
        double rate = gem.weight()*perWeight;
        gradeRates.forEach((purity,chance) -> realized.merge(Purity.max(purity,gem.gem().getMinPurity()),rate*chance,Double::sum));
    }

    private static void emit(Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes, ResourceLocation modifier,
                             ResourceLocation gem, EnumMap<Purity,Double> realized, int access, String conditions) {
        var minimum = realized.keySet().iterator().next();
        double familyYield = realized.values().stream().mapToDouble(Double::doubleValue).sum();
        add(routes,modifier,ApotheosisGemInputs.familyStock(gem),List.of(),0,familyYield,1,access,0,
                conditions + "/min_purity_" + minimum.getSerializedName());
        realized.forEach((purity,chance) -> add(routes,modifier,ApotheosisGemInputs.purityStock(gem,purity),
                List.of(),0,chance,1,access,0,conditions + "/purity_" + purity.getSerializedName()));
    }

    static List<WeightedGem> gems(GemTableEntry entry, GenContext context) {
        Stream<Gem> choices = entry.gems().isEmpty()
                ? GemRegistry.INSTANCE.getValues().stream().filter(gem -> gem.constraints().test(context))
                : entry.gems().stream().filter(DynamicHolder::isBound).map(DynamicHolder::get);
        return choices.map(gem -> new WeightedGem(gem,gem.weights().getWeight(context.tier(),context.luck())))
                .filter(gem -> gem.weight()>0).sorted(Comparator.comparing(gem -> gem.gem().getId())).toList();
    }

    private static Map<Purity,Double> purities(Collection<Purity> allowed, WorldTier tier) {
        var choices = allowed.isEmpty() ? Purity.ALL_PURITIES : allowed;
        var total = choices.stream().mapToLong(purity -> Math.max(0,purity.weights().getWeight(tier,0))).sum();
        var weights = new EnumMap<Purity,Double>(Purity.class);
        for (var purity : choices) {
            double chance = total == 0 ? 1d/choices.size() : (double)Math.max(0,purity.weights().getWeight(tier,0))/total;
            if (chance>0) weights.put(purity,chance);
        }
        return weights;
    }
}
