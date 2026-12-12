package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.*;

/**
 * Checks a short path through the active pools and reads the actual container or brushable-block loot assignment.
 */
final class AcquisitionJigsawLoot {
    record Step(ResourceLocation pool, ResourceLocation template) {
        static final Codec<Step> CODEC = RecordCodecBuilder.create(i -> i.group(ResourceLocation.CODEC.fieldOf("pool").forGetter(Step::pool),
                ResourceLocation.CODEC.fieldOf("template").forGetter(Step::template)).apply(i, Step::new));
    }

    record Site(List<List<Step>> paths, List<ResourceLocation> containers, boolean terrainProjection) {
        static final Codec<Site> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Step.CODEC.listOf(1, 21).listOf().fieldOf("paths").forGetter(Site::paths),
                ResourceLocation.CODEC.listOf(0, 32).optionalFieldOf("containers", List.of()).forGetter(Site::containers),
                Codec.BOOL.optionalFieldOf("terrain_projection", false).forGetter(Site::terrainProjection)
        ).apply(fields, Site::new));
    }

    private static final List<Block> CHESTS = List.of(Blocks.CHEST, Blocks.TRAPPED_CHEST, Blocks.BARREL);

    private record Member(StructurePoolElement element, JsonObject declaration) {
    }
    private record Placed(Member member, BlockPos origin, Rotation rotation, BoundingBox box, int space) {}

    private AcquisitionJigsawLoot() {
    }

    static Set<AcquisitionCopySources.Source> tables(MinecraftServer server, Structure structure, Site site) {
        var result = new HashSet<AcquisitionCopySources.Source>();
        if (site == null || site.paths().isEmpty()) return result;
        var containers = new LinkedHashSet<>(CHESTS);
        site.containers().forEach(id -> BuiltInRegistries.BLOCK.getOptional(id).ifPresent(containers::add));
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var data = Structure.DIRECT_CODEC.encodeStart(ops, structure).result().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject).orElse(null);
        if (data == null || !data.has("size")) return result;
        var start = AcquisitionRecipes.location(data.get("start_pool"));
        for (var path : site.paths()) {
            if (!path.getFirst().pool().equals(start) || path.size() - 1 > data.get("size").getAsInt()) continue;
            var chain = new ArrayList<List<Member>>();
            for (var step : path) {
                var pool = server.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL).getOptional(step.pool()).orElse(null);
                if (pool == null) break;
                var options = new ArrayList<Member>();
                var seen = Collections.newSetFromMap(new IdentityHashMap<StructurePoolElement, Boolean>());
                for (var element : pool.getShuffledTemplates(RandomSource.create(0)))
                    if (seen.add(element)) {
                        var encoded = StructurePoolElement.CODEC.encodeStart(ops, element).result().orElse(null);
                        var match = declaration(encoded, step.template());
                        if (match != null) options.add(new Member(element, match));
                    }
                if (options.isEmpty()) break;
                chain.add(options);
            }
            if (chain.size() != path.size()) continue;
            for (var terminal : chain.getLast()) {
                var reachable = chain.size() == 1 || connected(server, path, chain, new ArrayList<>(), terminal,
                        data.get("max_distance_from_center").getAsInt(), site.terrainProjection());
                if (!reachable) continue;
                var template = server.getStructureManager().get(path.getLast().template()).orElse(null);
                if (template == null) continue;
                var processors = processors(server, terminal.declaration().get("processors"));
                if (processors == null) continue;
                for (var block : containers) {
                    if (!keepsContainer(processors, block)) continue;
                    for (var entry : template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), block)) {
                        if (entry.nbt() != null && entry.nbt().contains("LootTable", net.minecraft.nbt.Tag.TAG_STRING)) {
                            var table = ResourceLocation.tryParse(entry.nbt().getString("LootTable"));
                            if (table != null) result.add(new AcquisitionCopySources.Source(table, CHESTS.contains(block) ? "chest" : "container"));
                        }
                    }
                }
                archaeology(processors, template, result);
            }
        }
        return result;
    }

    static boolean containsTemplate(MinecraftServer server, ResourceLocation pool, ResourceLocation template) {
        var registered = server.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL).getOptional(pool);
        if (registered.isEmpty()) return false;
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        return registered.orElseThrow().getShuffledTemplates(RandomSource.create(0)).stream().distinct()
                .map(element -> StructurePoolElement.CODEC.encodeStart(ops,element).result().orElse(null))
                .anyMatch(encoded -> declaration(encoded,template) != null);
    }

    private static JsonObject declaration(JsonElement encoded, ResourceLocation template) {
        if (!(encoded instanceof JsonObject e)) return null;
        var type = String.valueOf(AcquisitionRecipes.location(e.get("element_type")));
        if ((type.equals("minecraft:single_pool_element") || type.equals("minecraft:legacy_single_pool_element"))
                && template.equals(AcquisitionRecipes.location(e.get("location")))) return e;
        // The final element in a composite is placed last and determines its overlaid containers.
        if (type.equals("minecraft:list_pool_element") && e.get("elements") instanceof com.google.gson.JsonArray elements && !elements.isEmpty())
            return declaration(elements.get(elements.size() - 1), template);
        return null;
    }

    private static boolean connected(MinecraftServer server, List<Step> path, List<List<Member>> chain, List<Placed> placed, Member last,
                                     int range, boolean terrainProjection) {
        int index = placed.size();
        var manager = server.getStructureManager();
        for (var node : chain.get(index)) {
            if (index == chain.size() - 1 && node != last) continue;
            if (placed.isEmpty()) {
                placed.add(new Placed(node,BlockPos.ZERO,Rotation.NONE,node.element().getBoundingBox(manager,BlockPos.ZERO,Rotation.NONE),-1));
                if (connected(server,path,chain,placed,last,range,terrainProjection)) return true;
                placed.removeLast();
                continue;
            }
            var parent = placed.getLast();
            boolean projected = terrainProjection && (parent.member().element().getProjection() == StructureTemplatePool.Projection.TERRAIN_MATCHING
                    || node.element().getProjection() == StructureTemplatePool.Projection.TERRAIN_MATCHING);
            var exits = parent.member().element().getShuffledJigsawBlocks(manager,parent.origin(),parent.rotation(),RandomSource.create(0));
            for (var turn : Rotation.values()) {
                var entrances = node.element().getShuffledJigsawBlocks(manager,BlockPos.ZERO,turn,RandomSource.create(0));
                for (var exit : exits) {
                    if (exit.nbt()==null || !path.get(index).pool().toString().equals(exit.nbt().getString("pool"))) continue;
                    var target=exit.pos().relative(JigsawBlock.getFrontFacing(exit.state()));
                    int space=parent.box().isInside(target)?index-1:parent.space();
                    for(var in:entrances) if(JigsawBlock.canAttach(exit,in)) {
                        var origin=target.subtract(in.pos());
                        var box=node.element().getBoundingBox(manager,origin,turn);
                        var center=placed.getFirst().box().getCenter();
                        if(box.minX()<center.getX()-range || box.maxX()>center.getX()+range
                                || box.minZ()<center.getZ()-range || box.maxZ()>center.getZ()+range)continue;
                        if(!projected && space>=0 && (!placed.get(space).box().isInside(box.minX(),box.minY(),box.minZ())
                                || !placed.get(space).box().isInside(box.maxX(),box.maxY(),box.maxZ())))continue;
                        if(!projected && placed.stream().anyMatch(previous->previous.space()==space && previous.box().intersects(box)))continue;
                        if(index+1==chain.size())return true;
                        placed.add(new Placed(node,origin,turn,box,space));
                        if(connected(server,path,chain,placed,last,range,terrainProjection))return true;
                        placed.removeLast();
                    }
                }
            }
        }
        return false;
    }

    private static com.google.gson.JsonArray processors(MinecraftServer server, JsonElement raw) {
        var id = AcquisitionRecipes.location(raw);
        JsonObject definition = raw instanceof JsonObject object ? object : null;
        if (id != null) {
            var list = server.registryAccess().registryOrThrow(Registries.PROCESSOR_LIST).getOptional(id).orElse(null);
            if (list == null) return null;
            var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            var decoded = net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType.DIRECT_CODEC.encodeStart(ops, list).result().orElse(null);
            if (decoded instanceof com.google.gson.JsonArray array) return array;
            definition = decoded instanceof JsonObject obj ? obj : null;
        }
        return definition != null && definition.get("processors") instanceof com.google.gson.JsonArray array ? array : null;
    }

    private static boolean keepsContainer(com.google.gson.JsonArray processors, Block block) {
        for (var raw : processors) {
            if (!(raw instanceof JsonObject p)) return false;
            var type = String.valueOf(AcquisitionRecipes.location(p.get("processor_type")));
            if (type.equals("minecraft:block_rot")) {
                if (!p.has("integrity") || p.get("integrity").getAsDouble() <= 0) return false;
                continue;
            }
            if (type.equals("minecraft:protected_blocks")) continue;
            if (!type.equals("minecraft:rule") || !(p.get("rules") instanceof com.google.gson.JsonArray rules))
                return false;
            for (var rule : rules)
                if (rule instanceof JsonObject r && canReplace(r.get("input_predicate"), block)) return false;
        }
        return true;
    }

    private static boolean canReplace(JsonElement test, Block block) {
        if (!(test instanceof JsonObject predicate)) return true;
        return switch (String.valueOf(AcquisitionRecipes.location(predicate.get("predicate_type")))) {
            case "minecraft:block_match", "minecraft:random_block_match" ->
                    BuiltInRegistries.BLOCK.getKey(block).equals(AcquisitionRecipes.location(predicate.get("block")));
            case "minecraft:tag_match" -> {
                var id = AcquisitionRecipes.location(predicate.get("tag"));
                yield id == null || block.defaultBlockState().is(net.minecraft.tags.TagKey.create(Registries.BLOCK, id));
            }
            default -> true;
        };
    }

    private static void archaeology(com.google.gson.JsonArray processors, StructureTemplate template, Set<AcquisitionCopySources.Source> sources) {
        for (var raw : processors) {
            if (!(raw instanceof JsonObject capped) || !ResourceLocation.withDefaultNamespace("capped").equals(AcquisitionRecipes.location(capped.get("processor_type")))
                    || !(capped.get("limit") instanceof com.google.gson.JsonPrimitive limit) || !limit.isNumber() || limit.getAsInt() <= 0
                    || !(capped.get("delegate") instanceof JsonObject ruleProcessor) || !(ruleProcessor.get("rules") instanceof com.google.gson.JsonArray rules))
                continue;
            for (var rawRule : rules) {
                if (!(rawRule instanceof JsonObject r) || !(r.get("block_entity_modifier") instanceof JsonObject modifier)
                        || !ResourceLocation.withDefaultNamespace("append_loot").equals(AcquisitionRecipes.location(modifier.get("type")))
                        || !(r.get("output_state") instanceof JsonObject state) || !ResourceLocation.withDefaultNamespace("suspicious_gravel").equals(AcquisitionRecipes.location(state.get("Name")))
                        || !(r.get("input_predicate") instanceof JsonObject input) || !(r.get("location_predicate") instanceof JsonObject location)
                        || !ResourceLocation.withDefaultNamespace("always_true").equals(AcquisitionRecipes.location(location.get("predicate_type"))))
                    continue;
                var table = AcquisitionRecipes.location(modifier.get("loot_table"));
                if (table == null || !Set.of("minecraft:tag_match", "minecraft:block_match").contains(String.valueOf(AcquisitionRecipes.location(input.get("predicate_type")))))
                    continue;
                if (List.of(Blocks.GRAVEL, Blocks.DIRT, Blocks.COARSE_DIRT).stream().anyMatch(block -> canReplace(input, block)
                        && !template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), block).isEmpty()))
                    sources.add(new AcquisitionCopySources.Source(table, "brush"));
            }
        }
    }
}
