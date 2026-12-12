package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Prices declared encounters against their generated sites and current server loot tables. */
final class AcquisitionEncounterLoot {
    private AcquisitionEncounterLoot() {}

    private record Site(ResourceLocation structure, ResourceLocation template,
                        Optional<ResourceLocation> pool, Optional<ResourceLocation> rootPool,
                        Optional<ResourceLocation> block, Optional<String> marker) {
        private static final Codec<Site> CODEC = RecordCodecBuilder.<Site>create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("structure").forGetter(Site::structure),
                ResourceLocation.CODEC.fieldOf("template").forGetter(Site::template),
                ResourceLocation.CODEC.optionalFieldOf("pool").forGetter(Site::pool),
                ResourceLocation.CODEC.optionalFieldOf("root_pool").forGetter(Site::rootPool),
                ResourceLocation.CODEC.optionalFieldOf("block").forGetter(Site::block),
                Codec.STRING.optionalFieldOf("marker").forGetter(Site::marker)
        ).apply(fields,Site::new)).validate(site ->
                site.block().isPresent() && site.marker().isPresent() || site.marker().filter(String::isBlank).isPresent()
                        ? DataResult.error(() -> "An encounter site can name one block or one nonempty data marker")
                        : DataResult.success(site));
    }

    private record Encounter(Site site, List<ResourceLocation> drops, Map<ResourceLocation,Integer> consumed,
                             Optional<ResourceLocation> lootTable,int tier,boolean enabled) {
        private static final Codec<Encounter> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Site.CODEC.fieldOf("site").forGetter(Encounter::site),
                ResourceLocation.CODEC.listOf(1,16).fieldOf("drops").forGetter(Encounter::drops),
                Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(1,64)).optionalFieldOf("consumed",Map.of()).forGetter(Encounter::consumed),
                ResourceLocation.CODEC.optionalFieldOf("loot_table").forGetter(Encounter::lootTable),
                Codec.intRange(1,5).fieldOf("tier").forGetter(Encounter::tier),
                Codec.BOOL.optionalFieldOf("enabled",true).forGetter(Encounter::enabled)
        ).apply(fields,Encounter::new));
    }

    static void append(MinecraftServer server, Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes) {
        if (server.overworld().getDifficulty() == Difficulty.PEACEFUL
                || !server.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)
                || !server.getWorldData().worldGenOptions().generateStructures()) return;
        var encounters = new PackData(server.getResourceManager()).read("forgebound/acquisition_encounters",Encounter.CODEC);
        var active = encounters.entrySet().stream()
                .filter(entry -> entry.getValue().value().enabled() && BuiltInRegistries.ENTITY_TYPE.containsKey(entry.getKey())).toList();
        if (active.isEmpty()) return;
        var structures = GeneratedStructureSites.collect(server, dimension -> true);
        var registries = server.registryAccess();
        var ops = registries.createSerializationContext(JsonOps.INSTANCE);
        for (var row : active) {
            var entity = row.getKey();
            var encounter = row.getValue().value();
            var site = encounter.site();
            if (encounter.consumed().keySet().stream().anyMatch(id -> !BuiltInRegistries.ITEM.containsKey(id))
                    || structures.stream().noneMatch(found -> found.id().equals(site.structure()) && rootMatches(found,site,ops))
                    || !hasAnchor(server,site,entity)) continue;
            var key = encounter.lootTable().orElseGet(() -> entity.withPrefix("entities/"));
            var table = server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,key));
            var encoded = LootTable.DIRECT_CODEC.encodeStart(ops,table).result().filter(JsonElement::isJsonObject).orElse(null);
            if (encoded == null) continue;
            var costs = encounter.consumed().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .map(input -> AcquisitionRecipes.Input.consume(AcquisitionResource.item(input.getKey()),input.getValue())).toList();
            for (var drop : encounter.drops().stream().filter(BuiltInRegistries.ITEM::containsKey).distinct().toList()) {
                var amount = LootRolls.playerDefeat(encoded.getAsJsonObject(),drop,registries);
                if (amount == null) continue;
                AcquisitionSpecialSupply.add(routes,entity.withPrefix("sources/encounter/"),AcquisitionResource.item(drop),costs,
                        amount.minimum(),amount.mean(),1,encounter.tier(),0,"structure_encounter/"+site.structure()+"/"+entity);
            }
        }
    }

    private static boolean rootMatches(GeneratedStructureSites.Site found,Site site,DynamicOps<JsonElement> ops) {
        if (site.rootPool().isEmpty()) return true;
        return Structure.DIRECT_CODEC.encodeStart(ops,found.structure()).result().filter(JsonElement::isJsonObject)
                .map(json -> site.rootPool().orElseThrow().equals(AcquisitionRecipes.location(json.getAsJsonObject().get("start_pool"))))
                .orElse(false);
    }

    private static boolean hasAnchor(MinecraftServer server,Site site,ResourceLocation entity) {
        if (site.pool().isPresent() && !AcquisitionJigsawLoot.containsTemplate(server,site.pool().orElseThrow(),site.template())) return false;
        var template = server.getStructureManager().get(site.template()).orElse(null);
        if (template == null) return false;
        var settings = new StructurePlaceSettings();
        if (site.block().isPresent()) {
            return BuiltInRegistries.BLOCK.getOptional(site.block().orElseThrow())
                    .filter(block -> !template.filterBlocks(BlockPos.ZERO,settings,block).isEmpty()).isPresent();
        }
        if (site.marker().isPresent()) {
            return template.filterBlocks(BlockPos.ZERO,settings,Blocks.STRUCTURE_BLOCK).stream()
                    .anyMatch(block -> block.nbt() != null && "DATA".equalsIgnoreCase(block.nbt().getString("mode"))
                            && site.marker().orElseThrow().equals(block.nbt().getString("metadata")));
        }
        var tag = template.save(new CompoundTag());
        return tag.getList("entities",Tag.TAG_COMPOUND).stream().map(CompoundTag.class::cast)
                .anyMatch(entry -> entity.toString().equals(entry.getCompound("nbt").getString("id")));
    }
}
