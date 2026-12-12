package dev.forgebound.equipment;

import dev.forgebound.material.MaterialCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ToolAssemblyFormulaTest {
    @Test
    void longbowBackingAndCrossbowBodyContributeHandleMultipliers() {
        var top = Map.of("durability", stat(180));
        var lower = Map.of("durability", stat(97));
        var string = Map.of("durability_multiplier", stat(1.0));
        var support = Map.of("durability", stat(999), "handle_multiplier", stat(1.3));
        assertEquals(357, ToolAssemblyStats.calculate(ToolKind.LONGBOW, List.of(top,string,lower,support)).durability());
        assertEquals(234, ToolAssemblyStats.calculate(ToolKind.CROSSBOW, List.of(top,support,string,lower)).durability());
    }
    @Test
    void bowsWeighFletchingErrorAndKeepTheVanillaArrowSpread() {
        var arrow = new RangedStats(0, 0, 3, 0.2F, 0.05F, 2.5F);
        assertEquals(1.8F, RangedStats.bowSpread(ToolKind.SHORTBOW, 0.5F, arrow), 0.0001);
        assertEquals(4.66333F, RangedStats.bowSpread(ToolKind.LONGBOW, 1F, arrow), 0.0001);
        assertEquals(6.74833F, RangedStats.bowSpread(ToolKind.LONGBOW, 0.5F, arrow), 0.0001);
        assertEquals(1F, RangedStats.bowSpread(ToolKind.LONGBOW, 1F, null));
    }

    @Test
    void mixedAmmunitionUsesClassicHeadRolesAndIntermediateRounding() {
        var oak = Map.of("handle_multiplier", stat(1));
        var copper = Map.of("handle_multiplier", stat(1.15));
        var head = Map.of("durability", stat(179));
        assertEquals(3.4, ToolAssemblyStats.rangedCapacity(ToolKind.JAVELIN, List.of(head, oak, copper)), 1e-5);
        assertEquals(4.0, ToolAssemblyStats.rangedCapacity(ToolKind.JAVELIN, List.of(head, copper, oak)), 1e-5);
        assertEquals(44.7, ToolAssemblyStats.rangedCapacity(ToolKind.SHURIKEN, List.of(head,head,head,Map.of("durability",stat(181)))), 1e-5);
    }
    @Test
    void oneHandleScalesBothHeadsAndTruncatesTheResult() {
        assertEquals(180, pickaxe(180, 2, Map.of("handle_multiplier", stat(1))).durability());
        var cobalt = Map.of("handle_multiplier", stat(1.75), "durability", stat(500));
        assertEquals(315, pickaxe(180, 2, cobalt).durability());
        assertEquals(437, pickaxe(250, 2, cobalt).durability());
        assertEquals(300, pickaxe(180, 2, Map.of("durability", stat(120))).durability());
    }

    @Test
    void optedInAttackConsumesHeadStatAndLegacyDefinitionKeepsItsValue() {
        var optIn = new ToolDefinition.Attack(5, Optional.of(3F));
        var handle = Map.of("handle_multiplier", stat(1));
        assertEquals(3, optIn.modifier(pickaxe(180, 0, handle)), 1e-9);
        assertEquals(5, optIn.modifier(pickaxe(180, 2, handle)), 1e-9);
        assertEquals(7.5, optIn.modifier(pickaxe(180, 4.5, handle)), 1e-9);
        assertEquals(5, new ToolDefinition.Attack(5, Optional.empty()).modifier(pickaxe(180, 4.5, handle)), 1e-9);
    }

    @Test
    void rangedWindupTruncatesAtTheClassicIntermediateStages() {
        assertEquals(34, RangedStats.bowDrawTicks(ToolKind.LONGBOW, (18 + 21) / 2F));
        assertEquals(102, RangedStats.crossbowDrawTicks(55));
    }

    private static ToolAssemblyStats pickaxe(int durability, double attack, Map<String, MaterialCatalog.Calculation> handle) {
        return ToolAssemblyStats.calculate(ToolKind.PICKAXE, List.of(
                Map.of("durability", stat(durability), "mining_speed", stat(5), "attack", stat(attack)), handle, Map.of()));
    }

    private static MaterialCatalog.Calculation stat(double value) {
        return new MaterialCatalog.Calculation("test", value, List.of(), value, 1, value, Optional.empty(), Optional.empty(), value);
    }
}
