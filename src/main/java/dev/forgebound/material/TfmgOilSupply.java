package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.forgebound.compat.BuiltInCompatibilityPacks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.material.FlowingFluid;

import java.util.List;
import java.util.Map;

/** Prices the native surface pickup when the oil-well feature can appear in an accessible world. */
final class TfmgOilSupply {
    private static final ResourceLocation WELL = ResourceLocation.parse("tfmg:oil_well");
    private static final ResourceLocation CRUDE = ResourceLocation.parse("tfmg:crude_oil");
    private static final ResourceLocation SOURCE = ResourceLocation.parse("tfmg:sources/oil_well_bucket");
    private static final ResourceLocation BOTTOM = ResourceLocation.parse("tfmg:world_bottom");

    private TfmgOilSupply() {}

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        if (!BuiltInCompatibilityPacks.isVersion("tfmg", "1.3.3a-community")) return;
        var placed = server.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(WELL);
        if (placed == null || !WELL.equals(BuiltInRegistries.FEATURE.getKey(placed.feature().value().feature()))) return;
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var described = ConfiguredFeature.DIRECT_CODEC.encodeStart(ops, placed.feature().value()).result().orElse(null);
        if (!(described instanceof JsonObject feature) || !(feature.get("config") instanceof JsonObject config)
                || !CRUDE.toString().equals(string(config.get("fluid"))) || !config.has("discard_chance")
                || IntProvider.CODEC.parse(ops, config.get("discard_chance")).result()
                        .filter(discard -> discard.getMaxValue() > 1).isEmpty()) return;

        var fluid = BuiltInRegistries.FLUID.get(CRUDE);
        if (!(fluid instanceof FlowingFluid)) return;
        var spill = fluid.defaultFluidState().setValue(FlowingFluid.FALLING, true).createLegacyBlock();
        if (!(spill.getBlock() instanceof BucketPickup) || !spill.getFluidState().isSource()) return;

        boolean bottom = false;
        for (var modifier : placed.placement()) {
            var id = BuiltInRegistries.PLACEMENT_MODIFIER_TYPE.getKey(modifier.type());
            if (id == null) return;
            if (id.equals(BOTTOM)) bottom = true;
            switch (id.toString()) {
                case "tfmg:world_bottom", "minecraft:in_square", "minecraft:rarity_filter", "minecraft:biome" -> { }
                case "minecraft:block_predicate_filter" -> {
                    var encoded = PlacementModifier.CODEC.encodeStart(ops, modifier).result().orElse(null);
                    if (!checksBedrock(encoded)) return;
                }
                case "tfmg:config_boolean" -> {
                    if (!TfmgPlacement.configEnabled(modifier)) return;
                }
                default -> { return; }
            }
        }
        if (!bottom) return;

        for (var level : server.getAllLevels()) {
            if (!AcquisitionWorldSources.playerWorld(server, level.dimension().location())
                    || !AcquisitionWorldSources.hasBedrockFloor(level)) continue;
            var generator = level.getChunkSource().getGenerator();
            if (!TfmgPlacement.present(generator, placed)) continue;
            AcquisitionSpecialSupply.add(routes, SOURCE, new AcquisitionResource(AcquisitionResource.Kind.FLUID, CRUDE),
                    List.of(AcquisitionRecipes.Input.keep(AcquisitionResource.item("minecraft:bucket"), 1)),
                    1000, 1000, 1, 2, 0, "native_oil_well/access_surface_source/fill_bucket");
            return;
        }
    }

    private static boolean checksBedrock(JsonElement encoded) {
        if (!(encoded instanceof JsonObject filter) || !(filter.get("predicate") instanceof JsonObject predicate)
                || !"minecraft:matching_blocks".equals(string(predicate.get("type")))) return false;
        var offset = predicate.get("offset");
        if (offset != null && (!offset.isJsonArray() || offset.getAsJsonArray().size() != 3
                || offset.getAsJsonArray().asList().stream().anyMatch(value -> !value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isNumber() || value.getAsInt() != 0))) return false;
        var blocks = predicate.get("blocks");
        if ("minecraft:bedrock".equals(string(blocks))) return true;
        return blocks != null && blocks.isJsonArray() && blocks.getAsJsonArray().asList().stream()
                .anyMatch(block -> "minecraft:bedrock".equals(string(block)));
    }

    private static String string(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }
}
