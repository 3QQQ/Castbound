package dev.forgebound.equipment;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PickaxePartsTest {
    private static final String LEGACY = """
            {"head":"forgebound:copper_pickaxe_head","handle":"forgebound:oak_pickaxe_handle"}
            """;
    private static final ResourceLocation HEAD = ResourceLocation.parse("forgebound:copper_pickaxe_head");
    private static final ResourceLocation HANDLE = ResourceLocation.parse("forgebound:oak_pickaxe_handle");
    private static final ResourceLocation WOOD_BINDING = ResourceLocation.parse("forgebound:wooden_tool_binding");
    private static final ResourceLocation PAPER_BINDING = ResourceLocation.parse("forgebound:paper_tool_binding");
    private static final PickaxeParts LEGACY_PARTS = new PickaxeParts(1, HEAD, HANDLE, Optional.empty());
    private static final PickaxeParts PARTS = new PickaxeParts(HEAD, HANDLE, WOOD_BINDING);

    @Test
    void retainsPartIdsAcrossPersistentAndNetworkCodecs() {
        var saved = PickaxeParts.CODEC.encodeStart(JsonOps.INSTANCE, PARTS).getOrThrow();
        assertEquals(2, saved.getAsJsonObject().get("version").getAsInt());
        assertEquals(WOOD_BINDING.toString(), saved.getAsJsonObject().get("binding").getAsString());
        assertEquals(PARTS, PickaxeParts.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow());
        var buffer = Unpooled.buffer();
        try {
            PickaxeParts.STREAM_CODEC.encode(buffer, PARTS);
            PickaxeParts.STREAM_CODEC.encode(buffer, LEGACY_PARTS);
            assertEquals(PARTS, PickaxeParts.STREAM_CODEC.decode(buffer));
            assertEquals(LEGACY_PARTS, PickaxeParts.STREAM_CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void acceptsAnOmittedVersionAndRejectsUnsupportedVersions() {
        assertEquals(LEGACY_PARTS, PickaxeParts.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(LEGACY)).getOrThrow());
        var invalid = JsonParser.parseString(LEGACY).getAsJsonObject();
        invalid.addProperty("version", 2);
        assertTrue(PickaxeParts.CODEC.parse(JsonOps.INSTANCE, invalid).error().isPresent());
        invalid.addProperty("binding", WOOD_BINDING.toString());
        assertEquals(PARTS, PickaxeParts.CODEC.parse(JsonOps.INSTANCE, invalid).getOrThrow());
        invalid.addProperty("version", 1);
        assertTrue(PickaxeParts.CODEC.parse(JsonOps.INSTANCE, invalid).error().isPresent());
        invalid.addProperty("version", 3);
        assertTrue(PickaxeParts.CODEC.parse(JsonOps.INSTANCE, invalid).error().isPresent());
    }

    @Test
    void identifiesDisplacedBindingAndDistinguishesLegacyInstallation() {
        assertEquals(Optional.empty(), LEGACY_PARTS.displacedBy(PARTS));
        assertEquals(Optional.of(WOOD_BINDING), PARTS.displacedBy(new PickaxeParts(HEAD, HANDLE, PAPER_BINDING)));
        assertEquals(Optional.empty(), PARTS.displacedBy(PARTS));
    }

    @Test
    void persistsDataPartMetadataIndependentlyFromTheLiveDefinition() {
        var id = ResourceLocation.parse("example:head");
        var definition = new ToolPartDefinition(ToolPartDefinition.Role.HEAD,
                ResourceLocation.parse("forgebound:c11000_annealed"), ResourceLocation.parse("forgebound:pickaxe_head"));
        var expected = Map.of(id, definition);
        var saved = ToolPartDefinition.INSTALLED.encodeStart(JsonOps.INSTANCE, expected).getOrThrow();
        assertEquals(expected, ToolPartDefinition.INSTALLED.parse(JsonOps.INSTANCE, saved).getOrThrow());
    }

    @Test
    void keepsLegacyReceiptsAndCompoundReceiptsInTheSameSavedSlots() {
        var legacy = CastCharge.CODEC.parse(JsonOps.INSTANCE,
                JsonParser.parseString("{\"fluid\":\"forgebound:molten_iron\",\"amount\":144}")).getOrThrow();
        assertEquals(new CastCharge(ResourceLocation.parse("forgebound:molten_iron"), 144), legacy);
        var composite = new CastCharge(ResourceLocation.parse("productivemetalworks:molten_iron"), 90,
                Optional.of(new CastCharge.Core(ResourceLocation.parse("createmetallurgy:molten_bronze"), 45)));
        var fitted = Map.of("0", legacy, "1", composite);
        var saved = CastCharge.FITTED.encodeStart(JsonOps.INSTANCE, fitted).getOrThrow();
        assertEquals(fitted, CastCharge.FITTED.parse(JsonOps.INSTANCE, saved).getOrThrow());
    }

    @Test
    void savesModernTwoPartToolsWithTheirOwnComponent() {
        var shovel = new TwoPartToolParts(ResourceLocation.parse("example:shovel_head"), HANDLE);
        var saved = TwoPartToolParts.CODEC.encodeStart(JsonOps.INSTANCE, shovel).getOrThrow();
        assertEquals(shovel, TwoPartToolParts.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow());
        var buffer = Unpooled.buffer();
        try {
            TwoPartToolParts.STREAM_CODEC.encode(buffer, shovel);
            assertEquals(shovel, TwoPartToolParts.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void savesAWeaponGuardSeparatelyFromItsBladeAndHandle() {
        var blade = ResourceLocation.parse("forgebound:copper_sword_blade");
        var guard = ResourceLocation.parse("forgebound:oak_hand_guard");
        var sword = new GuardedToolParts(blade, HANDLE, guard);
        var saved = GuardedToolParts.CODEC.encodeStart(JsonOps.INSTANCE, sword).getOrThrow();
        assertEquals(guard.toString(), saved.getAsJsonObject().get("guard").getAsString());
        assertEquals(sword, GuardedToolParts.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow());
        var buffer = Unpooled.buffer();
        try {
            GuardedToolParts.STREAM_CODEC.encode(buffer, sword);
            assertEquals(sword, GuardedToolParts.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void preservesTwoHeadsAndOptionalHandleAcrossBothCodecs() {
        var mattock = new DoubleHeadParts(ResourceLocation.parse("forgebound:oak_hatchet_head"),
                ResourceLocation.parse("forgebound:copper_shovel_head"), Optional.of(HANDLE));
        var blade = ResourceLocation.parse("forgebound:iron_shear_blade");
        var shears = new DoubleHeadParts(blade, blade, Optional.empty());
        for (var tool : java.util.List.of(mattock, shears)) {
            var saved = DoubleHeadParts.CODEC.encodeStart(JsonOps.INSTANCE, tool).getOrThrow();
            assertEquals(tool, DoubleHeadParts.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow());
            var buffer = Unpooled.buffer();
            try {
                DoubleHeadParts.STREAM_CODEC.encode(buffer, tool);
                assertEquals(tool, DoubleHeadParts.STREAM_CODEC.decode(buffer));
            } finally {
                buffer.release();
            }
        }
    }
}
