package dev.forgebound.equipment;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static dev.forgebound.equipment.ClassicModifiers.Kind.AUTOSMELT;
import static dev.forgebound.equipment.ClassicModifiers.Kind.LUCK;
import static dev.forgebound.equipment.ClassicModifiers.Kind.MAGNETIC;
import static dev.forgebound.equipment.ClassicModifiers.Kind.MOSS;
import static dev.forgebound.equipment.ClassicModifiers.Kind.QUARTZ;
import static dev.forgebound.equipment.ClassicModifiers.Kind.REDSTONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClassicModifiersTest {
    @Test
    void ammunitionSlotsAndWindupUseTheirOwnClassicLimits() {
        var partial = new ClassicModifiers(0, 46, 0, 1);
        assertNull(partial.add(QUARTZ, 4, ToolKind.BOLT));
        var full = partial.add(QUARTZ, 2, ToolKind.BOLT);
        assertEquals(1, full.remainingSlots());
        assertEquals(0, full.add(QUARTZ, 1, ToolKind.BOLT).remainingSlots());
        assertEquals(19, RangedStats.windup(26, 50));
        assertEquals(5, RangedStats.windup(16, 99));
        assertEquals(4, RangedStats.windup(4, 50));
    }

    @Test
    void classicPhysicalHitsScaleQuartzOnceAndSeparateArrowSpeed() {
        var stats = new ToolAssemblyStats(180, 1, 0, java.util.OptionalDouble.of(3), 2);
        var hit = new ClassicAttack(5, 1.4F).fitted(stats);
        assertEquals(6, hit.base());
        assertEquals(8, hit.damage(0));
        assertEquals(9, hit.damage(1));
        assertEquals(3, RangedStats.impactDamage(1, 3, 3, true, 0, -1));
        assertEquals(6, RangedStats.impactDamage(2, 3, 3, true, 0, -1));
        assertEquals(9, RangedStats.impactDamage(2, 3, 3, false, 0, -1));
    }
    @Test
    void chargesAtTheStartOfATierAndRejectsOverfill() {
        var previous = new ClassicModifiers(45, 0, 0, 0);
        assertNull(previous.add(REDSTONE, 9));
        var full = previous.add(REDSTONE, 5);
        assertEquals(new ClassicModifiers(50, 0, 0, 0), full);
        assertNull(full.add(REDSTONE, 1));
        assertEquals(new ClassicModifiers(59, 0, 0, 0), full.withRemainingSlots(1).add(REDSTONE, 9));
        assertNull(full.withRemainingSlots(2).add(MOSS, 2));
    }

    @Test
    void preservesTheClassicRedstoneAndQuartzThresholds() {
        var levelOne = new ClassicModifiers(50, 23, 0, 1);
        assertEquals(4.0F, levelOne.miningBonus(ToolKind.PICKAXE), 0.0001F);
        assertEquals(2.4F, levelOne.miningBonus(ToolKind.HAMMER), 0.0001F);
        assertEquals(2.0F, levelOne.miningBonus(ToolKind.LUMBER_AXE), 0.0001F);
        assertEquals(1, levelOne.attackBonus());
        assertEquals(2, levelOne.add(QUARTZ, 1).attackBonus());
        var levelTwo = new ClassicModifiers(100, 72, 0, 1);
        assertEquals(9.0F, levelTwo.miningBonus(ToolKind.PICKAXE), 0.0001F);
        assertEquals(4, levelTwo.attackBonus());
    }

    @Test
    void roundTripsDiskAndNetworkModifiers() {
        var value = new ClassicModifiers(59, 24, 2, 1, new LuckUpgrade(124, 1, 1), true, 3);
        var saved = ClassicModifiers.CODEC.encodeStart(JsonOps.INSTANCE, value).getOrThrow();
        assertEquals(value, ClassicModifiers.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow());
        var buffer = Unpooled.buffer();
        try {
            ClassicModifiers.STREAM_CODEC.encode(buffer, value);
            assertEquals(value, ClassicModifiers.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void validatesDataRulesAndDefaults() {
        var defaults = ClassicModifiers.Configuration.CODEC
                .parse(JsonOps.INSTANCE, JsonParser.parseString("{\"slots\": 3}")).getOrThrow();
        assertEquals(7, defaults.allowed().size());
        assertTrue(defaults.rules().isEmpty());
        var invalid = JsonParser.parseString("""
                {"slots": 3, "rules": {"redstone": {"requires": {"redstone": 1}}}}
                """);
        assertTrue(ClassicModifiers.Configuration.CODEC.parse(JsonOps.INSTANCE, invalid).error().isPresent());
    }

    @Test
    void preservesTheExistingSaveFormatAndLuckUsesOnlyOneSlot() {
        var old = JsonParser.parseString("{\"redstone\": 59, \"quartz\": 24, \"moss\": 2, \"remaining_slots\": 2}");
        var initial = ClassicModifiers.CODEC.parse(JsonOps.INSTANCE, old).getOrThrow();
        assertEquals(LuckUpgrade.EMPTY, initial.luck());
        var modified = initial.add(AUTOSMELT, 1);
        assertNull(modified.add(AUTOSMELT, 1));
        modified = modified.add(LUCK, 99);
        assertEquals(0, modified.remainingSlots());
        assertEquals(0, modified.luck().fortune());
        modified = modified.add(LUCK, 1);
        assertEquals(1, modified.luck().fortune());
        modified = modified.add(LUCK, 200);
        assertEquals(2, modified.luck().fortune());
        assertNull(modified.add(LUCK, 151));
        modified = modified.add(LUCK, 150);
        assertEquals(3, modified.luck().fortune());
        assertNull(modified.add(LUCK, 1));
    }

    @Test
    void magneticSpendsOneSlotPerCompassAndStopsAtFive() {
        var modifiers = ClassicModifiers.EMPTY.withRemainingSlots(6);
        assertNull(modifiers.add(MAGNETIC, 2));
        for (int level = 1; level <= 5; level++) {
            modifiers = modifiers.add(MAGNETIC, 1);
            assertEquals(level, modifiers.magnetic());
            assertEquals(6 - level, modifiers.remainingSlots());
        }
        assertNull(modifiers.add(MAGNETIC, 1));
    }

    @Test
    void fluxCodecKeepsLegacyChargeAndSeparateBatteryCapacity() {
        var legacy = JsonParser.parseString("{\"capacity\":2000,\"charge\":1500}");
        assertEquals(new FluxUpgrade(2000, 1500, 2000, 0L), FluxUpgrade.CODEC.parse(JsonOps.INSTANCE, legacy).getOrThrow());
        var upgrade = new FluxUpgrade(3000, 2000, 2000, 0L);
        var json = FluxUpgrade.CODEC.encodeStart(JsonOps.INSTANCE, upgrade).getOrThrow();
        assertEquals(upgrade, FluxUpgrade.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
        var resized = new FluxUpgrade(1500, 1500, 1000, 500L);
        var saved = FluxUpgrade.CODEC.encodeStart(JsonOps.INSTANCE, resized).getOrThrow();
        var restored = FluxUpgrade.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(resized, restored);
        assertEquals(2000L, restored.totalCharge());
        var excessCharge = JsonParser.parseString("{\"capacity\":1000,\"charge\":1001}");
        assertTrue(FluxUpgrade.CODEC.parse(JsonOps.INSTANCE, excessCharge).error().isPresent());
        var excessBattery = JsonParser.parseString("{\"capacity\":1000,\"charge\":500,\"battery_capacity\":1001}");
        assertTrue(FluxUpgrade.CODEC.parse(JsonOps.INSTANCE, excessBattery).error().isPresent());
    }
}
