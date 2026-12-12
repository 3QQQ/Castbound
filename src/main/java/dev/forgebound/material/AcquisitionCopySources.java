package dev.forgebound.material;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.structures.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Structure loot and sources for original stock used by copying recipes. Yields are per eligible loot event.
 */
final class AcquisitionCopySources {
    private static final Codec<List<ResourceLocation>> STOCK = ResourceLocation.CODEC.listOf(1, 64).fieldOf("items").codec();

    record Source(ResourceLocation table, String access) {
    }

    private AcquisitionCopySources() {
    }

    static void append(MinecraftServer server, Set<AcquisitionResource> copies,
                       Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        if (!server.getWorldData().worldGenOptions().generateStructures()) return;
        var packs = new PackData(server.getResourceManager());
        var stock = new HashMap<ResourceLocation, List<AcquisitionResource>>();
        packs.read("forgebound/acquisition_structure_stock", STOCK).forEach((table, entry) -> {
            var outputs = entry.value().stream().filter(BuiltInRegistries.ITEM::containsKey).map(AcquisitionResource::item).distinct().toList();
            if (!outputs.isEmpty()) stock.put(table, outputs);
        });
        if (copies.isEmpty() && stock.isEmpty()) return;
        var tables = new HashMap<Source, Integer>();
        var checked = new HashMap<ResourceLocation, Integer>();
        var paths = packs.read("forgebound/acquisition_copy_sites", AcquisitionJigsawLoot.Site.CODEC);
        for (var site : GeneratedStructureSites.collect(server, dimension ->
                dimension == Level.OVERWORLD || dimension == Level.NETHER || dimension == Level.END)) {
            int tier = site.dimension() == Level.END ? 4 : site.dimension() == Level.NETHER ? 3 : 2;
            if (checked.getOrDefault(site.id(), Integer.MAX_VALUE) <= tier) continue;
            checked.put(site.id(), tier);
            for (var table : loot(server, site.structure())) {
                tables.merge(new Source(ResourceLocation.withDefaultNamespace(table), table.startsWith("entities/") ? "mob" : "chest"), tier, Math::min);
            }
            var path = paths.get(site.id());
            if (path != null && site.structure() instanceof JigsawStructure) {
                AcquisitionJigsawLoot.tables(server, site.structure(), path.value()).forEach(s -> tables.merge(s, tier, Math::min));
            }
        }
        var chestIds = tables.keySet().stream().filter(source -> source.access().equals("chest"))
                .filter(source -> stock.containsKey(source.table()) || !copies.isEmpty()).map(Source::table)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        var additions = GlobalLootModifiers.chestAdditions(server.getResourceManager(), chestIds);
        for (var source : tables.entrySet()) {
            var id = source.getKey().table();
            var table = GlobalLootModifiers.read(server.getResourceManager(), id, "loot_table");
            var products = new LinkedHashSet<>(copies);
            products.addAll(stock.getOrDefault(id, List.of()));
            if (products.isEmpty()) continue;
            for (var output : products) {
                if (output.kind() != AcquisitionResource.Kind.ITEM) continue;
                int minimum = 0;
                double expected = 0;
                var nativeDrop = LootRolls.harvest(table, output.id(), ItemStack.EMPTY, server.registryAccess());
                if (nativeDrop != null) {
                    minimum = nativeDrop.minimum();
                    expected = nativeDrop.mean();
                }
                if (source.getKey().access().equals("chest")) {
                    for (var bonus : additions.getOrDefault(id, List.of())) {
                        var drop = LootRolls.harvest(bonus, output.id(), ItemStack.EMPTY, server.registryAccess());
                        if (drop == null) continue;
                        minimum = Math.addExact(minimum, drop.minimum());
                        expected += drop.mean();
                    }
                }
                if (expected <= 0) continue;
                var inputs = source.getKey().access().equals("brush")
                        ? List.of(AcquisitionToolWear.wear(List.of(AcquisitionResource.item("minecraft:brush")), net.minecraft.world.item.Items.BRUSH.getDefaultInstance().getMaxDamage()))
                        : List.<AcquisitionRecipes.Input>of();
                boolean original = copies.contains(output);
                var route = id.withPrefix(original ? "sources/copy_original/" : "sources/structure_loot/");
                var access = (original ? "original_stock/per_" : "structure_loot/per_") + source.getKey().access() + "/" + id;
                AcquisitionSpecialSupply.add(routes, route, output, inputs, minimum, expected, 1, source.getValue(), 0, access);
            }
        }
    }

    private static List<String> loot(MinecraftServer server, net.minecraft.world.level.levelgen.structure.Structure structure) {
        if (structure instanceof DesertPyramidStructure) return List.of("chests/desert_pyramid");
        if (structure instanceof JungleTempleStructure) return List.of("chests/jungle_temple");
        if (structure instanceof BuriedTreasureStructure) return List.of("chests/buried_treasure");
        if (structure instanceof NetherFortressStructure) return List.of("chests/nether_bridge");
        if (structure instanceof StrongholdStructure)
            return List.of("chests/stronghold_library", "chests/stronghold_corridor");
        if (structure instanceof OceanMonumentStructure && server.overworld().getDifficulty() != Difficulty.PEACEFUL
                && server.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT))
            return List.of("entities/elder_guardian");
        if (structure instanceof EndCityStructure && marker(server, "end_city/ship", "Chest", true))
            return List.of("chests/end_city_treasure");
        if (structure instanceof WoodlandMansionStructure && List.of("1x1_a4", "1x1_as1", "1x2_a1").stream()
                .anyMatch(room -> marker(server, "woodland_mansion/" + room, "Chest", false)))
            return List.of("chests/woodland_mansion");
        if (structure instanceof ShipwreckStructure) return List.of("supply", "map", "treasure").stream()
                .filter(type -> marker(server, "shipwreck/rightsideup_full", type + "_chest", true))
                .map(type -> "chests/shipwreck_" + type).toList();
        return List.of();
    }

    private static boolean marker(MinecraftServer server, String piece, String name, boolean chestBelow) {
        var template = server.getStructureManager().get(ResourceLocation.withDefaultNamespace(piece)).orElse(null);
        if (template == null) return false;
        var settings = new StructurePlaceSettings();
        var chests = template.filterBlocks(BlockPos.ZERO, settings, Blocks.CHEST);
        for (var marker : template.filterBlocks(BlockPos.ZERO, settings, Blocks.STRUCTURE_BLOCK)) {
            if (marker.nbt() == null || !"DATA".equalsIgnoreCase(marker.nbt().getString("mode"))
                    || !marker.nbt().getString("metadata").startsWith(name)) continue;
            if (!chestBelow || chests.stream().anyMatch(chest -> chest.pos().equals(marker.pos().below()))) return true;
        }
        return false;
    }
}
