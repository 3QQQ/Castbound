package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.neoforge.common.conditions.ICondition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.forgebound.material.AcquisitionRecipes.location;
import static dev.forgebound.material.AcquisitionResource.item;
import static dev.forgebound.material.AcquisitionSigils.CHARGE_PREFIX;
import static dev.forgebound.material.AcquisitionSigils.INACTIVE;
import static dev.forgebound.material.AcquisitionSigils.INVERTED;
import static dev.forgebound.material.AcquisitionSigils.SIGIL;
import static dev.forgebound.material.AcquisitionSigils.USE;
import static dev.forgebound.material.AcquisitionSigils.defaultUses;
import static dev.forgebound.material.AcquisitionSigils.id;
import static dev.forgebound.material.AcquisitionSigils.inversionKills;
import static dev.forgebound.material.AcquisitionSigils.state;

/** Acquisition prerequisites implemented by the native world handlers rather than by recipes. */
final class SigilAcquisitionSites {
    private static final ResourceLocation GOLDEN = id("golden_lasso");
    private static final ResourceLocation CURSED = id("cursed_lasso");
    private static final ResourceLocation GHAST = vanilla("ghast");
    private static final ResourceLocation WITHER_SKELETON = vanilla("wither_skeleton");
    private static final ResourceLocation DISC_TAG = vanilla("creeper_drop_music_discs");
    private static final ResourceLocation CAPTURE_BLACKLIST = ResourceLocation.parse("c:capturing_not_supported");
    private static final AcquisitionResource POTION = item(vanilla("potion"));
    private static final AcquisitionResource WATER = new AcquisitionResource(AcquisitionResource.Kind.FLUID, vanilla("water"));
    private static final AcquisitionResource DROP_OF_EVIL = item(id("drop_of_evil"));
    private static final List<String> PASSIVE_CAPTURES = List.of("bat", "chicken", "squid");
    private static final List<String> DISTINCT_OFFERINGS = List.of("children_of_fire", "gifts_of_earth", "spices_of_air");
    private static final int OFFERINGS = 12;
    private static final int ACTIVATION_USES = 256;

    private SigilAcquisitionSites() {}

    static int append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                      HolderLookup.Provider registries, ICondition.IContext context,
                      Map<ResourceLocation, Set<ResourceLocation>> itemTags) {
        var biomes = AcquisitionLaserDrill.availableBiomes(resources, registries);
        var biomeTags = AcquisitionLaserDrill.biomeTags(registries, context);
        var entities = AcquisitionRecipes.preparedTags(BuiltInRegistries.ENTITY_TYPE, context);
        var blocks = AcquisitionRecipes.preparedTags(BuiltInRegistries.BLOCK, context);
        boolean overworld = hasBiome(biomes, biomeTags, "is_overworld");
        boolean end = hasBiome(biomes, biomeTags, "is_end");
        var siteBlocks = new java.util.HashSet<>(blocks.getOrDefault(vanilla("dirt"), Set.of()));
        siteBlocks.add(vanilla("sand"));
        for (var tag : DISTINCT_OFFERINGS) siteBlocks.addAll(itemTags.getOrDefault(id(tag), Set.of()));
        SigilOfferingSupply.append(routes, resources, registries, biomes, siteBlocks);
        addLoot(routes, resources, overworld, canSpawn(registries, biomes, WITHER_SKELETON));
        var uninverted = new ArrayList<AcquisitionResource>();
        var defaultUses = defaultUses();
        if (defaultUses != null) {
            uninverted.add(SIGIL);
            if (defaultUses > 0) spendCharges(routes, SIGIL, defaultUses);
        } else {
            put(routes, id("division_sigil/default_inverted"), INVERTED, List.of(input(SIGIL, 1, false)), 1, 1, 0, 1, "default_inverted_sigil");
        }
        if (routes.containsKey(INACTIVE)) uninverted.add(INACTIVE);
        for (var charged : routes.keySet().stream().filter(resource -> resource.kind() == AcquisitionResource.Kind.ITEM_STATE
                && resource.id().getNamespace().equals(SIGIL.id().getNamespace()) && resource.id().getPath().startsWith(CHARGE_PREFIX))
                .sorted().toList()) {
            int uses = Integer.parseInt(charged.id().getPath().substring(CHARGE_PREFIX.length()));
            uninverted.add(charged);
            spendCharges(routes, charged, uses);
        }
        if (overworld) {
            var platform = itemTag(blocks, vanilla("dirt")).stream()
                    .filter(block -> BuiltInRegistries.ITEM.containsKey(block.id())).toList();
            if (!platform.isEmpty() && !uninverted.isEmpty()) {
                var setup = List.of(new AcquisitionRecipes.Input(List.copyOf(uninverted), 1, true),
                        input("enchanting_table", 1, true), input("redstone", 8, true),
                        new AcquisitionRecipes.Input(platform, 121, true));
                var site = id("division_sigil/activate");
                var conditions = "overworld_biome/open_sky/light_at_most_7/time_17500_to_18500/player_kill_within_10x3x10";
                put(routes, site, USE, setup, ACTIVATION_USES, ACTIVATION_USES, 1, 2, conditions);
            }
        }
        for (String name : PASSIVE_CAPTURES) capture(routes, registries, biomes, entities, GOLDEN, vanilla(name), false);
        capture(routes, registries, biomes, entities, CURSED, GHAST, true);
        mobLoot(routes, resources, registries, biomes, "spider", "string");
        mobLoot(routes, resources, registries, biomes, "squid", "ink_sac");
        mobLoot(routes, resources, registries, biomes, "chicken", "feather");
        int kills = end ? inversionKills() : 0;
        if (kills > 0 && !uninverted.isEmpty()) addInversion(routes, resources, registries, biomes, itemTags, entities, List.copyOf(uninverted), kills);
        return kills;
    }

    private static void spendCharges(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionResource source, int uses) {
        put(routes, id("division_sigil/stored_charges/" + uses), USE, List.of(input(source, 1, false)), uses, uses, 0, 1, "sigil_charges_already_present");
    }

    private static void addInversion(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                                     HolderLookup.Provider registries, Set<ResourceLocation> biomes,
                                     Map<ResourceLocation, Set<ResourceLocation>> itemTags,
                                     Map<ResourceLocation, Set<ResourceLocation>> entityTags, List<AcquisitionResource> uninverted, int kills) {
        var sacrifice = entityTags.getOrDefault(id("inversion_ritual_sacrifice"), Set.of()).stream()
                .filter(entity -> entity.equals(vanilla("iron_golem")) || canSpawn(registries, biomes, entity)).sorted().toList();
        if (sacrifice.isEmpty()) return;
        var setup = new ArrayList<>(List.of(new AcquisitionRecipes.Input(uninverted, 1, false),
                input("beacon", 1, true), input("chest", 4, true), input("redstone", 40, true), input("string", 40, true)));
        for (var tag : DISTINCT_OFFERINGS) {
            var offerings = itemTag(itemTags, id(tag));
            if (offerings.size() < OFFERINGS) return;
            setup.add(AcquisitionRecipes.Input.distinctSetup(offerings, OFFERINGS));
        }
        var water = itemTag(itemTags, id("descendants_of_water"));
        if (water.isEmpty()) return;
        setup.add(new AcquisitionRecipes.Input(water, OFFERINGS, true));
        if (water.contains(POTION)) put(routes, id("division_sigil/fill_water_bottle"), POTION,
                List.of(input("glass_bottle", 1, false), input(WATER, 1000, true)), 1, 1, 0, 1, "water_source");
        addDiscs(routes, resources, registries, biomes, itemTags, entityTags);
        String condition = "end_biome/beacon_and_four_cardinal_chests/three_sets_of_12_distinct_items/12_water_offerings/"
                + sacrifice + "/" + kills + "_ritual_kills";
        // The starting sacrifice is separate from the actor's kill quota.
        int operations = (int) Math.min(Integer.MAX_VALUE, kills + 1L);
        put(routes, id("division_sigil/invert"), INVERTED, setup, 1, 1, operations, 4, condition);
    }

    private static void addLoot(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                                boolean overworld, boolean witherSkeleton) {
        for (var modifier : GlobalLootModifiers.enabled(resources)) {
            var data = GlobalLootModifiers.read(resources, modifier, "loot_modifiers");
            if (data == null || !ResourceLocation.parse("neoforge:add_table").equals(location(data.get("type")))
                    || !(data.get("conditions") instanceof JsonArray conditions) || conditions.size() != 1
                    || !(conditions.get(0) instanceof JsonObject condition)) continue;
            var tableId = location(data.get("table"));
            if (tableId == null) continue;
            try {
                var type = location(condition.get("condition"));
                var target = location(condition.get("loot_table_id"));
                if (overworld && ResourceLocation.parse("neoforge:loot_table_id").equals(type) && target != null
                        && target.getPath().startsWith("chests/") && GlobalLootModifiers.read(resources, target, "loot_table") != null) {
                    var table = GlobalLootModifiers.read(resources, tableId, "loot_table");
                    if (table != null) loot(routes, modifier, SIGIL, table, 3, "chest/" + target);
                } else if (witherSkeleton && vanilla("entity_properties").equals(type)
                        && vanilla("this").equals(location(condition.get("entity")))
                        && condition.get("predicate") instanceof JsonObject predicate && predicate.size() == 1
                        && WITHER_SKELETON.equals(location(predicate.get("type")))) {
                    var table = GlobalLootModifiers.read(resources, tableId, "loot_table");
                    if (table != null) loot(routes, modifier, DROP_OF_EVIL, table, 3, "wither_skeleton_loot");
                }
            } catch (RuntimeException ignored) {
                // A replacement can use conditions or entry types the cost model cannot evaluate.
            }
        }
    }

    private static void loot(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceLocation modifier,
                             AcquisitionResource item, JsonObject table, int tier, String condition) {
        double yield = LootRolls.weightedItem(table, item.id());
        if (yield > 0) put(routes, modifier, item, List.of(), 0, yield, 1, tier, condition);
    }

    private static void addDiscs(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                                 HolderLookup.Provider registries, Set<ResourceLocation> biomes,
                                 Map<ResourceLocation, Set<ResourceLocation>> itemTags, Map<ResourceLocation, Set<ResourceLocation>> entityTags) {
        if (!canSpawn(registries, biomes, vanilla("creeper")) || entityTags.getOrDefault(vanilla("skeletons"), Set.of()).stream()
                .noneMatch(type -> canSpawn(registries, biomes, type))) return;
        var table = GlobalLootModifiers.read(resources, vanilla("entities/creeper"), "loot_table");
        if (table == null || !LootRolls.unmodified(table) || !(table.get("pools") instanceof JsonArray pools)) return;
        var discs = itemTag(itemTags, DISC_TAG);
        if (discs.isEmpty()) return;
        var offerings = itemTags.getOrDefault(id("spices_of_air"), Set.of());
        for (var raw : pools) {
            if (!(raw instanceof JsonObject pool) || !(pool.get("conditions") instanceof JsonArray conditions) || conditions.size() != 1
                    || !(conditions.get(0) instanceof JsonObject condition) || !vanilla("entity_properties").equals(location(condition.get("condition")))
                    || !vanilla("attacker").equals(location(condition.get("entity")))
                    || !(condition.get("predicate") instanceof JsonObject predicate) || predicate.size() != 1
                    || predicate.get("type") == null || !("#minecraft:skeletons").equals(predicate.get("type").getAsString())
                    || pool.has("functions") || !LootRolls.withoutLuck(pool)
                    || !(pool.get("entries") instanceof JsonArray entries) || entries.size() != 1
                    || !(entries.get(0) instanceof JsonObject row) || !vanilla("tag").equals(location(row.get("type")))
                    || !DISC_TAG.equals(location(row.get("name"))) || !LootRolls.unmodified(row)
                    || !row.has("expand") || !row.get("expand").getAsBoolean()) continue;
            double yield = LootRolls.expectedCount(pool.get("rolls")) / discs.size();
            if (yield > 0 && Double.isFinite(yield)) for (var disc : discs) if (offerings.contains(disc.id())) {
                put(routes, id("division_sigil/disc/" + disc.id().getNamespace() + "/" + disc.id().getPath()),
                        disc, List.of(), 0, yield, 1, 2, "creeper_killed_by_skeleton");
            }
        }
    }

    static List<AcquisitionResource> capturedIngredient(JsonElement ingredient) {
        if (!(ingredient instanceof JsonObject row) || !ResourceLocation.parse("neoforge:components").equals(location(row.get("type")))
                || row.has("strict") && row.get("strict").getAsBoolean()
                || !(row.get("components") instanceof JsonObject components) || components.size() != 1) return List.of();
        var lasso = location(row.get("items"));
        var mob = location(components.get("excessive_utilities:entity_type"));
        if (mob == null || !(GOLDEN.equals(lasso) && mob.getNamespace().equals("minecraft") && PASSIVE_CAPTURES.contains(mob.getPath())
                || CURSED.equals(lasso) && GHAST.equals(mob))) return List.of();
        return List.of(captureState(lasso, mob));
    }

    private static void capture(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, HolderLookup.Provider registries,
                                Set<ResourceLocation> biomes, Map<ResourceLocation, Set<ResourceLocation>> entityTags,
                                ResourceLocation lasso, ResourceLocation mob, boolean hostile) {
        if (!BuiltInRegistries.ITEM.containsKey(lasso) || entityTags.getOrDefault(CAPTURE_BLACKLIST, Set.of()).contains(mob)) return;
        var state = captureState(lasso, mob);
        var tool = input(item(lasso), 1, false);
        var condition = "capture/" + mob + (hostile ? "/at_most_half_health" : "");
        if (canSpawn(registries, biomes, mob)) {
            put(routes, state.id(), state, List.of(tool), 1, 1, 1, hostile ? 3 : 2, condition);
        }
        var entity = BuiltInRegistries.ENTITY_TYPE.getOptional(mob).orElse(null);
        var egg = entity == null ? null : SpawnEggItem.byId(entity);
        if (egg != null) {
            var fromEgg = new ArrayList<>(List.of(tool, input(item(BuiltInRegistries.ITEM.getKey(egg)), 1, false)));
            if (mob.equals(vanilla("squid"))) fromEgg.add(input(WATER, 1000, true));
            put(routes, state.id().withSuffix("/spawn_egg"), state, fromEgg, 1, 1, 1, hostile ? 3 : 2, condition + "/spawn_egg");
        }
    }

    static void mobLoot(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                                HolderLookup.Provider registries, Set<ResourceLocation> biomes, String mob, String drop) {
        mobLoot(routes, resources, registries, biomes, mob, drop, id("division_sigil/mob_drop/" + mob));
    }

    static void mobLoot(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                        HolderLookup.Provider registries, Set<ResourceLocation> biomes, String mob, String drop, ResourceLocation site) {
        var table = GlobalLootModifiers.read(resources, vanilla("entities/" + mob), "loot_table");
        if (table == null) return;
        try {
            var yield = LootRolls.baseMobDrop(table, vanilla(drop));
            if (yield == null || !(yield.mean() > 0)) return;
            var product = item(vanilla(drop));
            if (canSpawn(registries, biomes, vanilla(mob))) put(routes, site, product, List.of(),
                    yield.minimum(), yield.mean(), 1, 1, "mob_loot/" + mob + "/no_looting");
            var type = BuiltInRegistries.ENTITY_TYPE.getOptional(vanilla(mob)).orElse(null);
            var egg = type == null ? null : SpawnEggItem.byId(type);
            if (egg != null) {
                var supplies = new ArrayList<>(List.of(input(item(BuiltInRegistries.ITEM.getKey(egg)), 1, false)));
                if (mob.equals("squid")) supplies.add(input(WATER, 1000, true));
                put(routes, site.withSuffix("/spawn_egg"), product, supplies, yield.minimum(), yield.mean(), 1, 1,
                        "mob_loot/" + mob + "/spawn_egg/no_looting");
            }
        } catch (RuntimeException ignored) {
            // A bespoke drop can still be supplied by the pack's own acquisition rules.
        }
    }

    private static AcquisitionResource captureState(ResourceLocation lasso, ResourceLocation entity) {
        return state(item(lasso), "capture/" + entity.getNamespace() + "/" + entity.getPath());
    }

    static boolean canSpawn(HolderLookup.Provider registries, Set<ResourceLocation> biomes, ResourceLocation entity) {
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(entity).orElse(null);
        if (type == null) return false;
        boolean biomeSpawn = registries.lookup(Registries.BIOME).stream().flatMap(registry -> registry.listElements())
                .filter(biome -> biomes.contains(biome.key().location())).anyMatch(biome -> {
                    var settings = biome.value().getMobSettings();
                    for (var category : MobCategory.values()) for (var entry : settings.getMobs(category).unwrap()) {
                        if (entry.type == type) return true;
                    }
                    return false;
                });
        if (biomeSpawn) return true;
        // Fortress spawns and other structure overrides are separate from biome spawn lists.
        return registries.lookup(Registries.STRUCTURE).stream().flatMap(registry -> registry.listElements()).map(holder -> holder.value())
                .filter(structure -> structure.biomes().stream().anyMatch(biome -> biome.unwrapKey()
                        .map(key -> biomes.contains(key.location())).orElse(false)))
                .flatMap(structure -> structure.spawnOverrides().values().stream())
                .flatMap(spawn -> spawn.spawns().unwrap().stream()).anyMatch(spawn -> spawn.type == type);
    }

    private static boolean hasBiome(Set<ResourceLocation> biomes, Map<ResourceLocation, Set<ResourceLocation>> tags, String tag) {
        var id = ResourceLocation.fromNamespaceAndPath("c", tag);
        return biomes.stream().anyMatch(biome -> tags.getOrDefault(biome, Set.of()).contains(id));
    }

    private static List<AcquisitionResource> itemTag(Map<ResourceLocation, Set<ResourceLocation>> tags, ResourceLocation id) {
        return tags.getOrDefault(id, Set.of()).stream().sorted().map(AcquisitionResource::item).toList();
    }

    private static AcquisitionRecipes.Input input(String item, int quantity, boolean retained) {
        return input(item(vanilla(item)), quantity, retained);
    }

    private static AcquisitionRecipes.Input input(AcquisitionResource item, int quantity, boolean retained) {
        return new AcquisitionRecipes.Input(List.of(item), quantity, retained);
    }

    static void put(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceLocation id, AcquisitionResource out,
                            List<AcquisitionRecipes.Input> input, int minimum, double expected, int operations, int tier, String conditions) {
        var route = new AcquisitionRecipes.Route(id, List.copyOf(input), 0, minimum, true, Set.of(out), 0, tier, expected, operations, conditions);
        routes.computeIfAbsent(out, unused -> new ArrayList<>()).add(route);
    }

    private static ResourceLocation vanilla(String path) { return ResourceLocation.withDefaultNamespace(path); }
}
