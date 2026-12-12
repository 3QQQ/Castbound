package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import java.util.*;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;
import static dev.forgebound.material.AcquisitionSpecialSupply.add;

/** Quotes native field work after the server has installed this reload's biomes, tags and world rules. */
final class AcquisitionWorldSources {
    private static final ResourceLocation OCEAN_DECOR = ResourceLocation.parse("mariculture:ocean_decor");
    private static final ResourceLocation SEABED = ResourceLocation.parse("mariculture:seabed");
    private AcquisitionWorldSources() {}

    static AcquisitionRecipes append(MinecraftServer server, AcquisitionRecipes base, AcquisitionRecipes.NativeRules machines,
                                     Map<AcquisitionResource, List<AcquisitionRecipes.Route>> live) {
        var routes = new HashMap<AcquisitionResource,List<AcquisitionRecipes.Route>>();
        live.forEach((resource, recipes) -> routes.put(resource, new ArrayList<>(recipes)));
        var biomes = new TreeSet<ResourceLocation>();
        var features = new java.util.LinkedHashSet<net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?,?>>();
        var terrain = new LinkedHashSet<BlockState>();
        var featuresBySettings = new IdentityHashMap<net.minecraft.world.level.biome.BiomeGenerationSettings,Set<ResourceLocation>>();
        boolean oceanDecor = false;
        boolean rutileSeabed = false;
        var saline = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BIOME, ResourceLocation.parse("mariculture:is_saline"));
        var seabed = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BIOME, ResourceLocation.parse("mariculture:has_limestone_seabed"));
        int fireAge = BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("enderio:grains_of_infinity")) ? minimumFireAge() : -1;
        for (var level : server.getAllLevels()) {
            if (!playerWorld(server, level.dimension().location())) continue;
            if (fireAge >= 0 && hasBedrockFloor(level)) {
                var site = bedrockSite(level.dimension().location());
                add(routes, site.id(), site, List.of(), 1, 1, 1, 2, 0, "accessible_world_bedrock_floor/tracked_fire_over_" + fireAge + "_ticks");
            }
            var generator = level.getChunkSource().getGenerator();
            if (generator instanceof NoiseBasedChunkGenerator noise) {
                var settings = noise.generatorSettings().value();
                terrain.add(settings.defaultBlock());
                var ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
                var encoded = SurfaceRules.RuleSource.CODEC.encodeStart(ops, settings.surfaceRule()).result().orElse(null);
                if (encoded instanceof JsonObject rule) {
                    addGradientTerrain(rule, terrain);
                    if (level.dimension().equals(Level.OVERWORLD)) {
                        var localBiomes = new HashSet<ResourceLocation>();
                        generator.getBiomeSource().possibleBiomes().forEach(biome ->
                                biome.unwrapKey().ifPresent(key -> localBiomes.add(key.location())));
                        addSurfaceTerrain(rule, localBiomes, terrain);
                    }
                }
            } else if (generator instanceof net.minecraft.world.level.levelgen.FlatLevelSource flat) {
                flat.settings().getLayers().stream().filter(Objects::nonNull).forEach(terrain::add);
            }
            for (var biome : generator.getBiomeSource().possibleBiomes()) {
                biome.unwrapKey().ifPresent(key -> biomes.add(key.location()));
                var settings = generator.getBiomeGenerationSettings(biome);
                var types = featuresBySettings.computeIfAbsent(settings, generation -> {
                    var ids = new HashSet<ResourceLocation>();
                    generation.features().stream().flatMap(step -> step.stream()).flatMap(placed -> placed.value().getFeatures())
                            .forEach(feature -> {
                                features.add(feature);
                                ids.add(BuiltInRegistries.FEATURE.getKey(feature.feature()));
                            });
                    return ids;
                });
                oceanDecor |= biome.is(saline) && types.contains(OCEAN_DECOR);
                rutileSeabed |= biome.is(seabed) && types.contains(SEABED);
            }
        }
        if (server.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) {
            var leaves = new TreeMap<ResourceLocation,Block>();
            for (var feature : features) {
                if (feature.config() instanceof TreeConfiguration tree) {
                    if (tree.foliageProvider instanceof SimpleStateProvider simple) {
                        var state = simple.getState(RandomSource.create(0), BlockPos.ZERO);
                        if (state.is(BlockTags.LEAVES)) leaves.put(BuiltInRegistries.BLOCK.getKey(state.getBlock()), state.getBlock());
                    }
                }
            }
            leaves.values().forEach(block -> harvest(server, routes, block, block.asItem().getDefaultInstance(), Items.SHEARS.getDefaultInstance(),
                    List.of(), 1, 1, 1, "generated_tree/shears"));
            if (features.stream().anyMatch(f -> f.feature() == Feature.TWISTING_VINES)) vines(server, routes, Blocks.TWISTING_VINES);
            if (features.stream().anyMatch(f -> f.feature() == Feature.WEEPING_VINES)) vines(server, routes, Blocks.WEEPING_VINES);
            AcquisitionGeneratedOres.append(server, routes, features, terrain);
            if (BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("extendedae:entro_seed"))) buds(server, routes);
            if (rutileSeabed) for (var name : List.of("rutile_ore","limestone")) {
                BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("mariculture",name)).ifPresent(block ->
                        harvest(server, routes, block, block.asItem().getDefaultInstance(), Items.IRON_PICKAXE.getDefaultInstance(),
                                List.of(), 1, 1, 2, "limestone_seabed/generated_vein/player_mining"));
            }
        }
        if (server.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT) && server.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            SigilAcquisitionSites.mobLoot(routes, server.getResourceManager(), server.registryAccess(), biomes, "rabbit", "rabbit_hide",
                    ResourceLocation.withDefaultNamespace("sources/hunt/rabbit"));
            for (var pair : Map.of("cow", "beef", "sheep", "mutton", "chicken", "chicken").entrySet()) {
                var mob = pair.getKey();
                if (SigilAcquisitionSites.canSpawn(server.registryAccess(), biomes, ResourceLocation.withDefaultNamespace(mob))) {
                    mobDrop(server, routes, mob, pair.getValue(), 1, "natural_" + mob + "/cold_kill/no_looting");
                }
            }
            if (SigilAcquisitionSites.canSpawn(server.registryAccess(), biomes, ResourceLocation.withDefaultNamespace("rabbit"))) {
                mobDrop(server, routes, "rabbit", "rabbit_foot", 1, "rabbit/player_defeat/no_looting");
            }
            if (server.overworld().getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL) {
                for (var pair : Map.of("zombie", "rotten_flesh", "creeper", "gunpowder", "skeleton", "bone").entrySet()) {
                    var mob = pair.getKey();
                    SigilAcquisitionSites.mobLoot(routes, server.getResourceManager(), server.registryAccess(), biomes, mob, pair.getValue(),
                            ResourceLocation.withDefaultNamespace("sources/hunt/" + mob));
                }
                if (SigilAcquisitionSites.canSpawn(server.registryAccess(), biomes, ResourceLocation.withDefaultNamespace("spider"))) {
                    mobDrop(server, routes, "spider", "spider_eye", 1, "natural_spider/player_defeat/no_looting");
                }
                AcquisitionBlueSlimeSupply.append(server, routes);
            }
            var wake = item("excessive_utilities:wardens_wake");
            if (biomes.contains(ResourceLocation.withDefaultNamespace("deep_dark")) && BuiltInRegistries.ITEM.containsKey(wake.id())
                    && server.overworld().getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL) {
                add(routes, ResourceLocation.parse("excessive_utilities:depths/warden_digging"), wake, List.of(), 1, 1, 1,
                        4, 0, "accessible_deep_dark/sculk_shrieker_spawn/warden_finishes_burrowing");
            }
            vanillaEquipmentSources(server, routes, biomes);
            chargedHeads(server, routes);
        }
        AcquisitionIndustrialForegoing.append(server, routes, biomes, features);
        AcquisitionWorldConversions.append(server, routes, biomes);
        AcquisitionBuddingCrystals.append(server, routes);
        AcquisitionPlantedTrees.append(server, routes);
        turtleHatch(server, routes);
        if (net.neoforged.fml.ModList.get().isLoaded("aquaculture")) AquacultureSupply.append(server, routes);
        if (net.neoforged.fml.ModList.get().isLoaded("draconicevolution")) DraconicChaosSupply.append(server, routes);
        if (net.neoforged.fml.ModList.get().isLoaded("evolvedmekanism")) EvolvedNoctisSupply.append(server, routes);
        if (net.neoforged.fml.ModList.get().isLoaded("prodigy_tech")) AcquisitionProdigyTech.append(server, routes);
        if (net.neoforged.fml.ModList.get().isLoaded("thaumadds")) AcquisitionThaumcraft.append(server, routes, features);
        TfmgOilSupply.append(server, routes);
        TfmgAirSupply.append(routes);
        AcquisitionCatGifts.append(server, routes);
        MekanismFissionSupply.append(routes);
        stargateBuckets(routes);
        AcquisitionEncounterLoot.append(server, routes);
        if (BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("enderio:soul_vial"))) AcquisitionSoulBinding.nativeCaptures(server, routes, biomes, machines);
        if (BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("mariculture:vat"))) {
            MarineWorkshopSupply.append(routes, server.getResourceManager(), server.registryAccess(), null);
            if (oceanDecor) MarineWorkshopSupply.oceanChest(server, routes);
        }
        if (net.neoforged.fml.ModList.get().isLoaded("apotheosis")) ApotheosisGemSupply.append(server, routes);
        if (net.neoforged.fml.ModList.get().isLoaded("magitech")) MagitechSupply.append(server, routes, features, biomes);
        ExtremeReactorSupply.append(routes);
        return AcquisitionTableRecipes.append(server, base.withAdditions(routes), machines);
    }

    private static void vanillaEquipmentSources(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                          Set<ResourceLocation> biomes) {
        var resources = server.getResourceManager();
        var registries = server.registryAccess();
        if (SigilAcquisitionSites.canSpawn(registries, biomes, ResourceLocation.withDefaultNamespace("turtle"))) {
            var scute = ResourceLocation.withDefaultNamespace("turtle_scute");
            add(routes, scute.withPrefix("sources/"), item(scute), List.of(), 1, 1, 1, 2, 0, "turtle_matures");
        }
        if (SigilAcquisitionSites.canSpawn(registries, biomes, ResourceLocation.withDefaultNamespace("goat"))
                && BuiltInRegistries.BLOCK.getTag(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK,
                ResourceLocation.withDefaultNamespace("snaps_goat_horn"))).filter(blocks -> blocks.size() > 0).isPresent()) {
            var horn = ResourceLocation.withDefaultNamespace("goat_horn");
            add(routes, horn.withPrefix("sources/"), item(horn), List.of(), 1, 1, 1, 2, 0, "natural_goat/ram_horn_breaking_block");
        }
        var structures = GeneratedStructureSites.collect(server, dimension -> true);
        if (structures.stream().anyMatch(site -> site.id().equals(ResourceLocation.withDefaultNamespace("end_city")))
                && server.getStructureManager().get(ResourceLocation.withDefaultNamespace("end_city/ship")).stream()
                .anyMatch(template -> !template.filterBlocks(BlockPos.ZERO, new net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings(),
                        Blocks.DRAGON_WALL_HEAD).isEmpty())) {
            SigilOfferingSupply.surface(routes, resources, ResourceLocation.withDefaultNamespace("dragon_head"), "end_city_ship", 4);
        }
        if (server.overworld().getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) return;
        if (SigilAcquisitionSites.canSpawn(registries, biomes, ResourceLocation.withDefaultNamespace("piglin"))) {
            var crying = ResourceLocation.withDefaultNamespace("crying_obsidian");
            var barter = GlobalLootModifiers.read(resources, ResourceLocation.withDefaultNamespace("gameplay/piglin_bartering"), "loot_table");
            var drop = LootRolls.harvest(barter, crying, net.minecraft.world.item.ItemStack.EMPTY, registries);
            if (drop != null) add(routes, crying.withPrefix("sources/piglin_barter/"), item(crying),
                    List.of(Input.consume(item("minecraft:gold_ingot"), 1)), drop.minimum(), drop.mean(), 1, 3, 0,
                    "adult_piglin/barter");
        }
        if (structures.stream().filter(site -> site.dimension().equals(net.minecraft.world.level.Level.NETHER))
                .flatMap(site -> site.structure().spawnOverrides().values().stream())
                .flatMap(spawns -> spawns.spawns().unwrap().stream())
                .anyMatch(entry -> entry.type == net.minecraft.world.entity.EntityType.WITHER_SKELETON)) {
            mobDrop(server, routes, "wither_skeleton", "wither_skeleton_skull", 3, "nether_fortress/wither_skeleton/no_looting");
        }
        if (netherAccessible(server) && (SigilAcquisitionSites.canSpawn(registries, biomes, ResourceLocation.withDefaultNamespace("blaze"))
                || structures.stream().anyMatch(site -> site.dimension().equals(net.minecraft.world.level.Level.NETHER)
                && site.id().equals(ResourceLocation.withDefaultNamespace("fortress"))))) {
            mobDrop(server, routes, "blaze", "blaze_rod", 3, "nether_fortress/player_defeat/no_looting");
        }
        if (SigilAcquisitionSites.canSpawn(registries, biomes, ResourceLocation.withDefaultNamespace("ghast"))) {
            mobDrop(server, routes, "ghast", "ghast_tear", 3, "nether_ghast/no_looting");
        }
        if (SigilAcquisitionSites.canSpawn(registries, biomes, ResourceLocation.withDefaultNamespace("cow"))) {
            AcquisitionSpecialSupply.summonWither(routes, resources, registries, biomes);
            var cow = item("minecraft:cow").state("live");
            add(routes, cow.id(), cow, List.of(), 1, 1, 1, 1, 0, "natural_cow");
            add(routes, ResourceLocation.withDefaultNamespace("sources/wither_rose"), item("minecraft:wither_rose"),
                    List.of(Input.keep(AcquisitionSpecialSupply.WITHER, 1), Input.consume(cow, 1)),
                    1, 1, 1, 4, 0, "wither_defeats_living_prey");
        }
        if (server.getGameRules().getBoolean(GameRules.RULE_DOINSOMNIA) && server.overworld().dimensionType().hasSkyLight()) {
            mobDrop(server, routes, "phantom", "phantom_membrane", 2, "night/insomnia/phantom/no_looting");
        }
        if (structures.stream().anyMatch(site -> site.id().equals(ResourceLocation.withDefaultNamespace("monument")))) {
            mobDrop(server, routes, "guardian", "prismarine_shard", 2, "ocean_monument/guardian/no_looting");
            mobDrop(server, routes, "guardian", "prismarine_crystals", 2, "ocean_monument/guardian/no_looting");
        }
        if (SigilAcquisitionSites.canSpawn(registries, biomes, ResourceLocation.withDefaultNamespace("drowned"))) {
            var shell = ResourceLocation.withDefaultNamespace("nautilus_shell");
            add(routes, shell.withPrefix("sources/"), item(shell), List.of(), 0,
                    net.minecraft.world.entity.monster.Drowned.NAUTILUS_SHELL_CHANCE, 1, 2, 0, "naturally_spawned_drowned/shell_offhand");
        }
    }

    static boolean playerWorld(MinecraftServer server, ResourceLocation id) {
        if (id.equals(net.minecraft.world.level.Level.NETHER.location())) return netherAccessible(server);
        if (id.getNamespace().equals("excessive_utilities")
                && (id.getPath().equals("quantum_quarry") || id.getPath().startsWith("quantum_quarry_"))) return false;
        return !id.equals(ResourceLocation.parse("mercuryflight:quarry"))
                || server.getRecipeManager().byKey(ResourceLocation.parse("mercuryflight:quarry_permit")).isPresent();
    }

    static boolean netherAccessible(MinecraftServer server) {
        return server.getLevel(net.minecraft.world.level.Level.NETHER) != null
                && (!(server instanceof DedicatedServer dedicated) || dedicated.getProperties().allowNether);
    }

    private static void mobDrop(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                String entity, String drop, int tier, String condition) {
        var id = ResourceLocation.parse(drop);
        var table = GlobalLootModifiers.read(server.getResourceManager(),
                ResourceLocation.parse(entity).withPrefix("entities/"), "loot_table");
        var outcome = LootRolls.playerDefeat(table, id, server.registryAccess());
        if (outcome != null) add(routes, id.withPrefix("sources/"), item(id), List.of(),
                outcome.minimum(), outcome.mean(), 1, tier, 0, condition);
    }

    private static void turtleHatch(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var rules = server.overworld().getGameRules();
        if (!rules.getBoolean(GameRules.RULE_DOMOBLOOT) || rules.getInt(GameRules.RULE_RANDOMTICKING) <= 0) return;
        var sands = BuiltInRegistries.BLOCK.getTag(BlockTags.SAND).stream().flatMap(set -> set.stream())
                .map(block -> block.value().asItem().getDefaultInstance()).filter(stack -> !stack.isEmpty())
                .map(stack -> item(BuiltInRegistries.ITEM.getKey(stack.getItem()))).distinct().sorted().toList();
        if (sands.isEmpty()) return;
        var hatch = ResourceLocation.withDefaultNamespace("sources/turtle_scute/hatch");
        add(routes, hatch, item("minecraft:turtle_scute"),
                List.of(Input.consume(item("minecraft:turtle_egg"), 1), new Input(sands, 1, true)),
                1, 1, 1, 2, 0, "hatch_obtainable_turtle_egg_on_sand/juvenile_matures");
    }

    private static void addGradientTerrain(com.google.gson.JsonObject rule, Set<BlockState> terrain) {
        var type = AcquisitionRecipes.location(rule.get("type"));
        if (ResourceLocation.withDefaultNamespace("sequence").equals(type)
                && rule.get("sequence") instanceof com.google.gson.JsonArray rules) {
            for (var nested : rules) if (nested instanceof com.google.gson.JsonObject entry) addGradientTerrain(entry, terrain);
        }
        if (ResourceLocation.withDefaultNamespace("condition").equals(type)
                && rule.get("if_true") instanceof com.google.gson.JsonObject gradient
                && ResourceLocation.withDefaultNamespace("vertical_gradient").equals(AcquisitionRecipes.location(gradient.get("type")))
                && rule.get("then_run") instanceof com.google.gson.JsonObject outcome
                && ResourceLocation.withDefaultNamespace("block").equals(AcquisitionRecipes.location(outcome.get("type")))
                && outcome.has("result_state")) {
            BlockState.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, outcome.get("result_state")).result().ifPresent(terrain::add);
        }
    }

    private static void addSurfaceTerrain(JsonObject rule, Set<ResourceLocation> biomes, Set<BlockState> terrain) {
        if (biomes.isEmpty()) return;
        var type = AcquisitionRecipes.location(rule.get("type"));
        if (ResourceLocation.parse("terrablender:merged").equals(type)) {
            if (rule.get("sources") instanceof JsonObject sources) {
                for (var source : sources.entrySet()) {
                    if (!(source.getValue() instanceof JsonObject entry)) continue;
                    var namespacedBiomes = new HashSet<>(biomes);
                    namespacedBiomes.removeIf(biome -> !biome.getNamespace().equals(source.getKey()));
                    addSurfaceTerrain(entry, namespacedBiomes, terrain);
                }
            }
            if (rule.get("base") instanceof JsonObject fallback) addSurfaceTerrain(fallback, biomes, terrain);
        } else if (ResourceLocation.withDefaultNamespace("sequence").equals(type) && rule.get("sequence") instanceof JsonArray rules) {
            for (var nested : rules) if (nested instanceof JsonObject entry) addSurfaceTerrain(entry, biomes, terrain);
        } else if (ResourceLocation.withDefaultNamespace("condition").equals(type)
                && rule.get("if_true") instanceof JsonObject test && rule.get("then_run") instanceof JsonObject outcome) {
            addSurfaceTerrain(outcome, surfaceBiomes(test, biomes), terrain);
        } else if (ResourceLocation.withDefaultNamespace("block").equals(type) && rule.has("result_state")) {
            BlockState.CODEC.parse(JsonOps.INSTANCE, rule.get("result_state")).result()
                    .filter(state -> state.is(Blocks.SAND) || state.is(Blocks.DIRT)).ifPresent(terrain::add);
        }
    }

    private static Set<ResourceLocation> surfaceBiomes(JsonObject test, Set<ResourceLocation> biomes) {
        boolean inverted = ResourceLocation.withDefaultNamespace("not").equals(AcquisitionRecipes.location(test.get("type")));
        if (inverted && test.get("invert") instanceof JsonObject inner) test = inner;
        var type = AcquisitionRecipes.location(test.get("type"));
        if (type == null || !type.getNamespace().equals("minecraft")) return Set.of();
        if (type.getPath().equals("biome") && test.get("biome_is") instanceof JsonArray tags) {
            var listed = new HashSet<ResourceLocation>();
            for (var tag : tags) listed.add(AcquisitionRecipes.location(tag));
            var allowed = new HashSet<>(biomes);
            if (inverted) allowed.removeAll(listed);
            else allowed.retainAll(listed);
            return allowed;
        }
        return switch (type.getPath()) {
            case "above_preliminary_surface", "stone_depth", "water", "y_above", "noise_threshold",
                    "steep", "temperature", "hole", "vertical_gradient" -> biomes;
            default -> Set.of();
        };
    }

    private static void stargateBuckets(Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes) {
        for(String name : List.of("liquid_naquadah","heavy_liquid_naquadah")) {
            var id=ResourceLocation.fromNamespaceAndPath("sgjourney",name);
            var fluid=BuiltInRegistries.FLUID.getOptional(id).orElse(null);
            if (fluid==null) continue;
            var bucket=Items.BUCKET.getDefaultInstance();
            var handler=bucket.getCapability(Capabilities.FluidHandler.ITEM);
            if (handler==null || handler.fill(new FluidStack(fluid,1000),IFluidHandler.FluidAction.EXECUTE)!=1000) continue;
            var filled=handler.getContainer();
            if (filled.isEmpty() || filled.is(Items.BUCKET)) continue;
            add(routes,id.withPrefix("sources/bucket/"),item(BuiltInRegistries.ITEM.getKey(filled.getItem())),
                    List.of(Input.consume(item("minecraft:bucket"),1),Input.consume(new AcquisitionResource(AcquisitionResource.Kind.FLUID,id),1000)),
                    1,1,1,3,0,"native_fluid_bucket_fill");
        }
    }

    static AcquisitionResource bedrockSite(ResourceLocation dimension) {
        return new AcquisitionResource(AcquisitionResource.Kind.ITEM_STATE,dimension.withPrefix("sites/bedrock_floor/"));
    }

    private static int minimumFireAge() {
        try {
            var common = Class.forName("com.enderio.enderio.config.base.BaseConfig").getField("COMMON").get(null);
            var infinity = common.getClass().getField("INFINITY").get(common);
            var age = (java.util.function.Supplier<?>)infinity.getClass().getField("FIRE_MIN_AGE").get(infinity);
            return (int)age.get();
        } catch (ReflectiveOperationException | LinkageError unavailable) { return -1; }
    }

    static boolean hasBedrockFloor(net.minecraft.server.level.ServerLevel level) {
        var generator = level.getChunkSource().getGenerator();
        if (generator instanceof net.minecraft.world.level.levelgen.FlatLevelSource flat)
            return flat.settings().getLayers().stream().anyMatch(state -> state != null && state.is(Blocks.BEDROCK));
        if (!(generator instanceof NoiseBasedChunkGenerator noise)) return false;
        var ops = level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
        var root = net.minecraft.world.level.levelgen.SurfaceRules.RuleSource.CODEC.encodeStart(ops,noise.generatorSettings().value().surfaceRule()).result().orElse(null);
        if (!(root instanceof com.google.gson.JsonObject rule)) return false;
        if ("minecraft:sequence".equals(rule.get("type").getAsString()) && rule.get("sequence") instanceof com.google.gson.JsonArray list
                && !list.isEmpty() && list.get(0) instanceof com.google.gson.JsonObject first) rule = first;
        return "minecraft:condition".equals(rule.get("type").getAsString()) && rule.get("if_true") instanceof com.google.gson.JsonObject test
                && "minecraft:vertical_gradient".equals(test.get("type").getAsString())
                && test.get("true_at_and_below") instanceof com.google.gson.JsonObject bottom && bottom.has("above_bottom") && bottom.get("above_bottom").getAsInt()>=0
                && rule.get("then_run") instanceof com.google.gson.JsonObject run && run.get("result_state") instanceof com.google.gson.JsonObject state
                && state.has("Name") && "minecraft:bedrock".equals(state.get("Name").getAsString());
    }

    private static void chargedHeads(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes) {
        var level=server.overworld();
        if (level.getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL || !level.dimensionType().hasSkyLight() || level.dimensionType().hasCeiling()
                || !server.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE) && !level.isThundering()) return;
        var rainy=new HashSet<ResourceLocation>();
        for(var biome:level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes())
            if(biome.value().getPrecipitationAt(new BlockPos(0,level.getSeaLevel(),0))==net.minecraft.world.level.biome.Biome.Precipitation.RAIN)
                biome.unwrapKey().ifPresent(k->rainy.add(k.location()));
        if(!SigilAcquisitionSites.canSpawn(server.registryAccess(),rainy,ResourceLocation.withDefaultNamespace("creeper"))) return;
        var charged=item("minecraft:creeper").state("lightning_charged");
        add(routes,charged.id(),charged,List.of(Input.keep(item("minecraft:lightning_rod"),1)),1,1,1,3,0,
                "thunderstorm/sky_exposed_rod/creeper_within_lightning_strike");
        var heads=Map.of("zombie","zombie_head","creeper","creeper_head","skeleton","skeleton_skull");
        heads.forEach((mob,head)->{
            if (SigilAcquisitionSites.canSpawn(server.registryAccess(),rainy,ResourceLocation.withDefaultNamespace(mob)))
                add(routes, ResourceLocation.withDefaultNamespace("sources/charged_creeper/"+mob),item("minecraft:"+head),
                        List.of(Input.consume(charged,1)),1,1,1,3,0,"kill_"+mob+"/charged_creeper/one_head_per_explosion");
        });
    }

    private static void vines(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes, Block vine) {
        var result = vine.asItem().getDefaultInstance();
        harvest(server, routes, vine, result, ItemStack.EMPTY, List.of(), 1, 1, 2, "nether_vines/hand");
        harvest(server, routes, vine, result, Items.SHEARS.getDefaultInstance(), List.of(), 1, 1, 2, "nether_vines/shears");
    }

    private static void buds(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes) {
        if (server.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) <= 0) return;
        var seed = item("extendedae:entro_seed");
        var substrate = item("ae2:fluix_block");
        var budding = substrate.state("fully_entroized");
        if (!BuiltInRegistries.ITEM.containsKey(substrate.id())) return;
        add(routes, ResourceLocation.parse("extendedae:sources/plant_entro_seed"), budding,
                List.of(Input.consume(seed,1), Input.consume(substrate,1)), 1, 1, 1, 2, 0, "use_seed_on_fluix_block");
        var shardId = ResourceLocation.parse("extendedae:entro_shard");
        var result = BuiltInRegistries.ITEM.get(shardId).getDefaultInstance();
        var bud = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse("extendedae:entro_cluster_small")).orElse(null);
        if (bud == null || result.isEmpty()) return;
        // Harvest each first-stage bud while leaving an open face. Four charge stages, one degradation per ten successful growths on average.
        harvest(server, routes, bud, result, Items.IRON_PICKAXE.getDefaultInstance(), List.of(Input.consume(budding,1)),
                4, 40, 2, "player_mining/first_stage/open_face/random_tick_1_in_3/degrade_1_in_10/four_stages");
    }

    static void harvest(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes, Block block,
                                ItemStack result, ItemStack tool, List<Input> setup, int minimumEvents, int expectedEvents, int tier, String condition) {
        harvest(server,routes,block.defaultBlockState(),result,tool,setup,minimumEvents,expectedEvents,tier,condition);
    }

    static void harvest(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes,
                        net.minecraft.world.level.block.state.BlockState state, ItemStack result, ItemStack tool,
                        List<Input> setup,int minimumEvents,int expectedEvents,int tier,String condition) {
        if (state.requiresCorrectToolForDrops() && !tool.isCorrectToolForDrops(state)) return;
        if (result.isEmpty()) return;
        var block = state.getBlock();
        var id = BuiltInRegistries.BLOCK.getKey(block);
        var output = item(BuiltInRegistries.ITEM.getKey(result.getItem()));
        var table = GlobalLootModifiers.read(server.getResourceManager(), block.getLootTable().location(), "loot_table");
        var yield = LootRolls.harvest(table, output.id(), tool, server.registryAccess(),state);
        if (yield == null) return;
        var inputs = new ArrayList<>(setup);
        String toolName = "hand";
        if (!tool.isEmpty()) {
            var toolId = BuiltInRegistries.ITEM.getKey(tool.getItem());
            inputs.add(Input.keep(item(toolId), 1));
            toolName = toolId.getPath();
        }
        String variant = condition.endsWith("/silk_touch") ? "/silk_touch" : "";
        add(routes, id.withPath("sources/harvest/" + id.getPath() + "/" + toolName + variant), output, inputs,
                yield.minimum() * minimumEvents, yield.mean() * expectedEvents, expectedEvents, tier, 0, condition);
    }
}
