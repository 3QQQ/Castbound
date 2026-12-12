package dev.forgebound.material;

import com.google.gson.JsonArray;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.treedecorators.BeehiveDecorator;

/** Naturally occurring ingredients needed to bootstrap the sea, deep and End shelf tiers. */
final class InfusionShelfSupply {
    private InfusionShelfSupply() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources, HolderLookup.Provider registries) {
        var biomes = AcquisitionLaserDrill.availableBiomes(resources, registries, id -> !id.getPath().startsWith("quantum_quarry_"));
        var features = registries.lookup(Registries.BIOME).stream().flatMap(lookup -> lookup.listElements())
                .filter(biome -> biomes.contains(biome.key().location())).flatMap(biome -> biome.value().getGenerationSettings().features().stream())
                .flatMap(group -> group.stream()).flatMap(holder -> holder.unwrapKey().stream())
                .map(ResourceKey::location).collect(Collectors.toSet());
        if (features.contains(vanilla("glowstone_extra")) || features.contains(vanilla("glowstone"))) {
            SigilOfferingSupply.surface(routes, resources, vanilla("glowstone"), "nether_glowstone_cluster");
        }
        if (features.contains(vanilla("amethyst_geode"))) {
            SigilOfferingSupply.surface(routes, resources, vanilla("amethyst_cluster"), "geode/final_growth_stage");
            SigilOfferingSupply.surface(routes, resources, vanilla("amethyst_block"), "geode");
        }
        var deep = biomes.contains(vanilla("deep_dark"));
        if (deep) {
            SigilOfferingSupply.surface(routes, resources, vanilla("sculk"), "deep_dark/sculk", 3);
            var table = GlobalLootModifiers.read(resources, vanilla("entities/warden"), "loot_table");
            if (table != null) {
                double amount = LootRolls.weightedItem(table, vanilla("sculk_catalyst"));
                if (amount > 0) drop(routes, "minecraft:sculk_catalyst", amount, "warden_drop", 4);
            }
            for (var key : GlobalLootModifiers.enabled(resources)) {
                var modifier = GlobalLootModifiers.read(resources, key, "loot_modifiers");
                if (modifier != null && ResourceLocation.parse("apothic_enchanting:warden_tendril").equals(AcquisitionRecipes.location(modifier.get("type")))
                        && modifier.get("conditions") instanceof JsonArray conditions && conditions.isEmpty()) {
                    drop(routes, "apothic_enchanting:warden_tendril", 1.1, "warden_tendril/no_looting", 4);
                    break;
                }
            }
        }
        if (hasStructure(registries, biomes, "monument")) {
            SigilOfferingSupply.surface(routes, resources, vanilla("prismarine_bricks"), "ocean_monument", 3);
            var guardian = GlobalLootModifiers.read(resources, vanilla("entities/guardian"), "loot_table");
            if (guardian != null) {
                var shards = LootRolls.baseMobDrop(guardian, vanilla("prismarine_shard"));
                if (shards != null) drop(routes, "minecraft:prismarine_shard", shards.mean(), "guardian/no_looting", 2);
            }
        }
        SigilAcquisitionSites.mobLoot(routes, resources, registries, biomes, "pufferfish", "pufferfish");
        if (SigilAcquisitionSites.canSpawn(registries, biomes, vanilla("drowned"))) {
            drop(routes, "minecraft:nautilus_shell", net.minecraft.world.entity.monster.Drowned.NAUTILUS_SHELL_CHANCE, "naturally_spawned_drowned/shell_offhand", 2);
        }
        if (hasStructure(registries, biomes, "end_city") && resources.getResource(vanilla("structure/end_city/ship.nbt")).isPresent()) {
            SigilOfferingSupply.surface(routes, resources, vanilla("dragon_head"), "end_city_ship", 4);
        }
        if (hasStructure(registries, biomes, "buried_treasure")) {
            var table = GlobalLootModifiers.read(resources, vanilla("chests/buried_treasure"), "loot_table");
            var reward = table == null ? null : LootRolls.baseMobDrop(table, vanilla("heart_of_the_sea"));
            if (reward != null) drop(routes, "minecraft:heart_of_the_sea", reward.mean(), "buried_treasure/chest", 3);
        }
        honey(routes, registries, biomes);
    }

    private static void honey(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, HolderLookup.Provider registries, Set<ResourceLocation> biomes) {
        boolean occupiedNests = registries.lookup(Registries.BIOME).stream().flatMap(registry -> registry.listElements())
                .filter(biome -> biomes.contains(biome.key().location())).flatMap(biome -> biome.value().getGenerationSettings().features().stream())
                .flatMap(set -> set.stream()).distinct().flatMap(placement -> placement.value().getFeatures()).distinct()
                .anyMatch(feature -> feature.config() instanceof TreeConfiguration tree && tree.decorators.stream().anyMatch(decorator ->
                        decorator instanceof BeehiveDecorator bees && BeehiveDecorator.CODEC.codec().encodeStart(com.mojang.serialization.JsonOps.INSTANCE, bees)
                                .result().filter(value -> value.getAsJsonObject().get("probability").getAsFloat() > 0).isPresent()));
        if (!occupiedNests) return;
        var site = AcquisitionResource.item("minecraft:bee_nest").state("occupied_with_flowers");
        var flowers = registries.lookup(Registries.ITEM).flatMap(lookup -> lookup.get(net.minecraft.tags.ItemTags.FLOWERS))
                .stream().flatMap(set -> set.stream()).flatMap(holder -> holder.unwrapKey().stream())
                .map(key -> AcquisitionResource.item(key.location())).sorted().toList();
        if (flowers.isEmpty()) return;
        AcquisitionSpecialSupply.add(routes, site.id(), site, List.of(new AcquisitionRecipes.Input(flowers, 1, true)),
                1, 1, 1, 2, 0, "naturally_occupied_nest/foraging_flowers/honey_level_5");
        var shears = AcquisitionResource.item("minecraft:shears");
        int durability = net.minecraft.world.item.Items.SHEARS.getDefaultInstance().getMaxDamage();
        AcquisitionSpecialSupply.add(routes, vanilla("sources/shear_ripe_nest"), AcquisitionResource.item("minecraft:honeycomb"),
                List.of(AcquisitionRecipes.Input.keep(site, 1), new AcquisitionRecipes.Input(List.of(shears), 1, false, 1d / durability)),
                3, 3, 1, 2, 0, "honey_level_5/shears");
        AcquisitionSpecialSupply.add(routes, vanilla("sources/bottle_ripe_nest"), AcquisitionResource.item("minecraft:honey_bottle"),
                List.of(AcquisitionRecipes.Input.keep(site, 1), AcquisitionRecipes.Input.consume(AcquisitionResource.item("minecraft:glass_bottle"), 1)),
                1, 1, 1, 2, 0, "honey_level_5/glass_bottle");
    }

    private static boolean hasStructure(HolderLookup.Provider registries, Set<ResourceLocation> biomes, String structure) {
        return registries.lookup(Registries.STRUCTURE).flatMap(lookup -> lookup.get(ResourceKey.create(Registries.STRUCTURE, vanilla(structure))))
                .stream().flatMap(holder -> holder.value().biomes().stream()).flatMap(holder -> holder.unwrapKey().stream())
                .anyMatch(key -> biomes.contains(key.location()));
    }

    private static void drop(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, String name, double amount, String condition, int tier) {
        var out = AcquisitionResource.item(name);
        AcquisitionSpecialSupply.add(routes, out.id().withPrefix("sources/infusion/"), out, List.of(), 0, amount, 1, tier, 0, condition);
    }

    private static ResourceLocation vanilla(String name) { return ResourceLocation.withDefaultNamespace(name); }
}
