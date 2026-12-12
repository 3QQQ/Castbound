package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static dev.forgebound.material.AcquisitionRecipes.Input.consume;
import static dev.forgebound.material.AcquisitionRecipes.Input.keep;
import static dev.forgebound.material.AcquisitionResource.item;
import static dev.forgebound.material.AcquisitionSpecialSupply.add;

/** Supplies Industrial Foregoing processes implemented by the native machines and world interactions. */
final class AcquisitionIndustrialForegoing {
    private static final AcquisitionResource PROCESSOR = item("industrialforegoing:latex_processing_unit");
    private static final AcquisitionResource GATHERER = item("industrialforegoing:plant_gatherer");
    private static final AcquisitionResource SLAUGHTER = item("industrialforegoing:mob_slaughter_factory");
    private static final AcquisitionResource COW = item("minecraft:cow").state("live");
    private static final ResourceLocation COW_ID = ResourceLocation.withDefaultNamespace("cow");
    private static final ResourceLocation DEEP_DARK = ResourceLocation.withDefaultNamespace("deep_dark");
    private static final ResourceLocation SAND = ResourceLocation.withDefaultNamespace("sand");

    private AcquisitionIndustrialForegoing() {}

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                       Set<ResourceLocation> biomes, Set<ConfiguredFeature<?, ?>> features) {
        if (BuiltInRegistries.ITEM.containsKey(PROCESSOR.id())) latex(routes);
        if (BuiltInRegistries.ITEM.containsKey(GATHERER.id()) && server.overworld().dimensionType().hasSkyLight()
                && server.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) > 0) {
            add(routes, GATHERER.id().withPrefix("sources/"), fluid("industrialforegoing:sludge"),
                    List.of(keep(GATHERER,1),keep(item("minecraft:wheat_seeds"),1)),
                    10,10,1,3,0,"plant_gatherer/mature_wheat/harvest_and_replant");
        }
        if (!BuiltInRegistries.ITEM.containsKey(AcquisitionSpecialSupply.STASIS.id())) return;
        sand(server,routes);
        boolean spawn = server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING);
        if (spawn && biomes.contains(DEEP_DARK) && features.stream().anyMatch(feature -> feature.feature()==Feature.SCULK_PATCH)
                && server.overworld().getDifficulty()!=Difficulty.PEACEFUL) {
            add(routes, AcquisitionSpecialSupply.WARDEN.id(), AcquisitionSpecialSupply.WARDEN, List.of(),
                    1,1,1,4,0,"deep_dark/naturally_generated_sculk_shrieker");
        }
        boolean cow = spawn && SigilAcquisitionSites.canSpawn(server.registryAccess(),biomes,COW_ID);
        if (cow) {
            add(routes, COW_ID.withPrefix("sources/").withSuffix("/live"), COW, List.of(),1,1,1,1,0,"natural_cow");
            if (BuiltInRegistries.ITEM.containsKey(SLAUGHTER.id())) {
                int yield = (int)(DefaultAttributes.getSupplier(EntityType.COW).getValue(Attributes.MAX_HEALTH)*20);
                if (yield>0) add(routes, SLAUGHTER.id().withPrefix("sources/"), fluid("industrialforegoing:pink_slime"),
                        List.of(keep(SLAUGHTER,1),consume(COW,1)),yield,yield,1,3,0,"mob_slaughter_factory/healthy_cow");
            }
        }
        if (server.overworld().getDifficulty()==Difficulty.PEACEFUL) return;
        if (cow) {
            add(routes, ResourceLocation.withDefaultNamespace("sources/wither_rose"), item("minecraft:wither_rose"),
                    List.of(keep(AcquisitionSpecialSupply.WITHER,1),consume(COW,1)),1,1,1,4,0,"wither_defeats_living_prey");
        }
        if (!spawn || !server.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return;
        if (GeneratedStructureSites.collect(server, Level.NETHER::equals).stream().anyMatch(site ->
                site.structure().spawnOverrides().values().stream().flatMap(entry -> entry.spawns().unwrap().stream())
                        .anyMatch(entry -> entry.type==EntityType.WITHER_SKELETON))) {
            defeat(server,routes,ResourceLocation.withDefaultNamespace("wither_skeleton"),AcquisitionSpecialSupply.WITHER_SKULL,3,
                    "nether_fortress/wither_skeleton/no_looting");
        }
        var nether=server.getLevel(Level.NETHER);
        if (nether!=null && nether.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().stream()
                .anyMatch(biome -> biome.value().getMobSettings().getMobs(MobCategory.MONSTER).unwrap().stream()
                        .anyMatch(entry -> entry.type==EntityType.GHAST))) {
            defeat(server,routes,ResourceLocation.withDefaultNamespace("ghast"),ResourceLocation.withDefaultNamespace("ghast_tear"),
                    3,"nether_ghast/no_looting");
        }
        if (GeneratedStructureSites.collect(server,Level.OVERWORLD::equals).stream().anyMatch(site ->
                site.id().getNamespace().equals("minecraft") && site.id().getPath().startsWith("village_"))) {
            defeat(server,routes,ResourceLocation.withDefaultNamespace("iron_golem"),ResourceLocation.withDefaultNamespace("poppy"),
                    2,"village_iron_golem/no_looting");
        }
    }

    private static void sand(MinecraftServer server,Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes) {
        if (!(server.overworld().getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator noise)
                || noise.getBiomeSource().possibleBiomes().stream().noneMatch(biome -> biome.unwrapKey()
                        .map(key -> key.location().getNamespace().equals("minecraft")
                                && Set.of("beach","desert").contains(key.location().getPath())).orElse(false))) return;
        var ops=server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var rules=SurfaceRules.RuleSource.CODEC.encodeStart(ops,noise.generatorSettings().value().surfaceRule()).result().orElse(null);
        if (placesSand(rules)) SigilOfferingSupply.surface(routes,server.getResourceManager(),SAND,"sand_surface/mining");
    }

    private static boolean placesSand(JsonElement rule) {
        if (rule instanceof JsonObject object) {
            if (object.get("result_state") instanceof JsonObject state && SAND.equals(AcquisitionRecipes.location(state.get("Name")))) return true;
            for(var child : object.asMap().values()) if(placesSand(child)) return true;
        } else if(rule instanceof com.google.gson.JsonArray sequence) {
            for(var child : sequence) if(placesSand(child)) return true;
        }
        return false;
    }

    private static void latex(Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes) {
        try {
            var tile=Class.forName("com.buuz135.industrial.block.core.tile.LatexProcessingUnitTile");
            var core=Class.forName("com.buuz135.industrial.module.ModuleCore");
            var output=(Supplier<?>)core.getField("DRY_RUBBER").get(null);
            var rubber=item(BuiltInRegistries.ITEM.getKey((Item)output.get()));
            var latexField=tile.getDeclaredField("AMOUNT_LATEX");
            var waterField=tile.getDeclaredField("AMOUNT_WATER");
            latexField.setAccessible(true);
            waterField.setAccessible(true);
            int latex=latexField.getInt(null),water=waterField.getInt(null);
            if(latex<1 || water<1) return;
            add(routes, PROCESSOR.id().withPrefix("sources/"), rubber,
                    List.of(keep(PROCESSOR,1),consume(fluid("industrialforegoing:latex"),latex),consume(fluid("minecraft:water"),water)),
                    1,1,1,2,0,"latex_processing_unit/native_batch");
        } catch(ReflectiveOperationException | LinkageError unavailable) {
            // The optional machine may expose a different batch format.
        }
    }

    private static void defeat(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes,
                               ResourceLocation entity,ResourceLocation drop,int tier,String condition) {
        var key=ResourceKey.create(Registries.LOOT_TABLE,entity.withPrefix("entities/"));
        var table=server.reloadableRegistries().getLootTable(key);
        var ops=server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var encoded=LootTable.DIRECT_CODEC.encodeStart(ops,table).result().filter(JsonObject.class::isInstance)
                .map(JsonObject.class::cast).orElse(null);
        if(encoded==null)return;
        var amount=LootRolls.playerDefeat(encoded,drop,server.registryAccess());
        if(amount!=null) add(routes,drop.withPrefix("sources/"),item(drop),List.of(),amount.minimum(),amount.mean(),1,tier,0,condition);
    }

    private static AcquisitionResource fluid(String name) {
        return new AcquisitionResource(AcquisitionResource.Kind.FLUID,ResourceLocation.parse(name));
    }
}
