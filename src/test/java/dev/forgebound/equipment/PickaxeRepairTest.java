package dev.forgebound.equipment;

import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PickaxeRepairTest {
    @Test
    void ammunitionUsesTheUnroundedReserveAndTruncatesAfterAllPenalties() {
        assertEquals(13, PickaxeRepair.restock(24.8, 2, 1, 0, 1, 2));
        assertEquals(9, PickaxeRepair.restock(24.8, 2, 1, 28, 1, 2));
        assertEquals(38, PickaxeRepair.restock(3.4, 2, 1, 25, 0.1F, 1));
    }

    @Test
    void swordRepairUsesTheWeaponCostAfterTheRepairHistoryPenalty() {
        assertEquals(70, PickaxeRepair.restoration(43, 2, 1, 0, ToolKind.BROADSWORD.repairCost(), 3));
        assertEquals(132, PickaxeRepair.restoration(170, 2, 1, 50, ToolKind.RAPIER.repairCost(), 3));
    }

    @Test
    void diamondUpgradePersistsSlotsAndUsesClassicBaseRepairPenalty() {
        var diamond = new DiamondUpgrade(2, true);
        var saved = DiamondUpgrade.CODEC.encodeStart(JsonOps.INSTANCE, diamond).getOrThrow();
        assertEquals(diamond, DiamondUpgrade.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow());
        assertEquals(268, PickaxeRepair.restoration(310, 2, 1, 0, 1, 2));
        assertEquals(262, PickaxeRepair.restoration(310, 2, 1, 2, 1, 2));
    }

    @Test
    void usesClassicMaterialValuesAndRepairHistory() {
        assertEquals(298, PickaxeRepair.restoration(310, 2, 1, 0));
        assertEquals(295, PickaxeRepair.restoration(310, 2, 1, 1));
        assertEquals(149, PickaxeRepair.restoration(310, 2, 1, 50));
        assertEquals(149, PickaxeRepair.restoration(310, 2, 1, 99));
        assertEquals(2282, PickaxeRepair.restoration(310, 18, 1, 0));
    }

    @Test
    void rejectsTheSecondSlotWhenOneMaterialWouldSuffice() {
        int restoration = PickaxeRepair.restoration(310, 4, 2, 0);
        assertEquals(596, restoration);
        assertFalse(PickaxeRepair.acceptsAllInputs(297, restoration, 2));
        assertTrue(PickaxeRepair.acceptsAllInputs(298, restoration, 2));
        assertTrue(PickaxeRepair.acceptsAllInputs(1, 298, 1));
    }

    @Test
    void preservesBrokenStateAndRepairCountAcrossCodecs() {
        var damaged = new PickaxeCondition(7, true);
        var saved = PickaxeCondition.CODEC.encodeStart(JsonOps.INSTANCE, damaged).getOrThrow();
        assertEquals(damaged, PickaxeCondition.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow());
        var buffer = Unpooled.buffer();
        try {
            PickaxeCondition.STREAM_CODEC.encode(buffer, damaged);
            assertEquals(damaged, PickaxeCondition.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        assertEquals(new PickaxeCondition(9, false), damaged.repaired(2));
    }
}
