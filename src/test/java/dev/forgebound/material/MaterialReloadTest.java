package dev.forgebound.material;

import com.google.gson.JsonParser;
import dev.forgebound.material.MaterialData.Evidence;
import dev.forgebound.material.MaterialData.PropertyGroup;
import io.netty.buffer.Unpooled;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialReloadTest {
    private static final ResourceLocation COPPER = id("c11000_annealed");
    private static final ResourceLocation HARD_COPPER = id("c11000_half_hard");
    private static final ResourceLocation BRASS = id("c26000_annealed");
    private static final ResourceLocation HEAD = id("pickaxe_head");
    private static final ResourceLocation HANDLE = id("handle");

    @TempDir
    Path pack;

    @Test
    void chineseGuideAndSampleNamesCoverTheSameElementTable() throws Exception {
        var resource = MaterialReloadTest.class.getResourceAsStream("/assets/forgebound/lang/zh_cn.json");
        assertNotNull(resource);
        try (var reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
            var names = JsonParser.parseReader(reader).getAsJsonObject();
            var seen = new HashSet<String>();
            for (var element : load().elements()) {
                String symbol = element.symbol().toLowerCase(Locale.ROOT);
                String title = "element.forgebound." + symbol;
                String sample = "material.forgebound.element_sample." + symbol;
                assertTrue(names.has(title) && names.has(sample), element.symbol());
                String name = names.get(title).getAsString();
                assertTrue(seen.add(name) && name.codePoints().allMatch(Character::isIdeographic)
                        && !name.isBlank(), title);
                assertEquals(name + "样品", names.get(sample).getAsString(), sample);
            }
            assertEquals(118, seen.size());
        }
    }

    @Test
    void loadsTheCompleteElementIndexAndPreservesSourceWeightNotation() throws Exception {
        MaterialCatalog catalog = load();
        assertEquals(118, catalog.elementCount());
        assertEquals("[1.00784,1.00811]", catalog.element("H").orElseThrow().standardAtomicWeight().orElseThrow());
        assertTrue(catalog.element("Tc").orElseThrow().standardAtomicWeight().isEmpty());
        assertEquals(98, catalog.element("Tc").orElseThrow().representativeIsotopeMassNumber().orElseThrow());
        assertEquals(118, catalog.element("Og").orElseThrow().atomicNumber());
        assertTrue(catalog.element("Og").orElseThrow().standardAtomicWeight().isEmpty());
    }

    @Test
    void loadsScanAsReferencesWithoutCreatingMaterialsOrEffects() throws Exception {
        try (var resources = openPacks()) {
            var catalog = MaterialReload.load(resources, MaterialServerConfig.EMPTY);
            var survey = MaterialReload.loadSurveys(resources, catalog).get(id("pack_scan"));
            assertEquals(1401, survey.materials().size());
            assertEquals(163, survey.terms().size());
            assertEquals(683, survey.materials().stream().filter(MaterialSurvey.Candidate::languageOnly).count());
            var nickel = survey.materials().stream().filter(entry -> entry.id().equals("nickel")).findFirst().orElseThrow();
            assertEquals("Ni", nickel.element().orElseThrow());
            assertTrue(nickel.references().contains(id("nickel_200_annealed_sheet")));
            assertTrue(!catalog.materialIds().contains(id("nickel")));
            var cobalt = catalog.calculate(id("cobalt_element_reference"), id("classic_handle")).get("handle_multiplier");
            assertEquals(1.75, cobalt.automatic(), 1e-9);
            assertEquals(3, cobalt.acquisitionTier().orElseThrow());
            assertEquals(1.75 * cobalt.acquisitionMultiplier(), cobalt.result(), 1e-9);
            assertEquals(2, catalog.calculate(COPPER, HEAD).get("attack").result(), 1e-9);
        }
    }

    @Test
    void calculatesCompositionAndOnlyPreviewsHeadsWithTheRequiredObservations() throws Exception {
        write("example/materials/isotope_only.json", """
                {"category":"element","state":"reference","nominal_mass_fractions":{"Tc":1}}
                """);
        var catalog = load(pack);
        var nickel = catalog.composition(id("nickel_element_reference")).orElseThrow();
        assertEquals(58.6934, nickel.meanMolarMass().lower(), 1e-8);
        assertEquals(1, nickel.atomicFractions().get("Ni").lower(), 1e-12);
        var invar = catalog.composition(id("invar_36_annealed")).orElseThrow();
        assertTrue(invar.meanMolarMass().lower() < invar.meanMolarMass().upper());
        assertTrue(invar.atomicFractions().get("Ni").upper() < 0.36);
        assertTrue(catalog.composition(other("isotope_only")).isEmpty());
        var preview = catalog.calculate(id("nickel_200_annealed_sheet"), HEAD);
        assertTrue(preview.get("durability").result() > catalog.calculate(COPPER, HEAD).get("durability").result());
        assertThrows(IllegalArgumentException.class, () -> catalog.calculate(id("nickel_element_reference"), HEAD));
    }

    @Test
    void combinesTraitsByPartAndOnlyUsesScopedEvidence() throws Exception {
        var catalog = load();
        var tracked = other("tracked");
        var density = other("dense");
        var fire = other("fire");
        var one = new MaterialTraits.Binding(tracked, 2, List.of("head"), List.of(), Optional.of(MaterialTraits.Merge.SUM));
        var two = new MaterialTraits.Binding(tracked, 3, List.of("handle"), List.of(1), Optional.of(MaterialTraits.Merge.SUM));
        var material = new MaterialTraits.MaterialBinding(COPPER, List.of(), List.of(one, two));
        var chooseDensity = new MaterialTraits.EvidenceRule(MaterialTraits.Binding.legacy(density), id("density"), Optional.of(5000D),
                Optional.empty(), List.of(), false);
        var chooseFire = new MaterialTraits.EvidenceRule(MaterialTraits.Binding.legacy(fire), id("fire_affinity"), Optional.of(.5),
                Optional.empty(), List.of(), true);
        var traits = new MaterialTraits(catalog, List.of(material), List.of(chooseDensity, chooseFire), Set.of(tracked, density, fire));
        var head = new dev.forgebound.api.v1.ForgeboundApi.Part(other("head"), "head", COPPER, HEAD);
        var handle = new dev.forgebound.api.v1.ForgeboundApi.Part(other("handle"), "handle", COPPER, HANDLE);
        var resin = new dev.forgebound.api.v1.ForgeboundApi.Part(other("resin"), "handle", id("sample_resin"), HANDLE);
        var rune = new dev.forgebound.api.v1.ForgeboundApi.Part(other("rune"), "head", id("sample_runic_crystal"), HEAD);
        assertEquals(Map.of(tracked, 5, density, 1), traits.resolve(List.of(head, handle)));
        assertEquals(2, traits.resolve(List.of(handle, head)).get(tracked));
        assertEquals(Map.of(), traits.resolve(List.of(resin)));
        assertEquals(Map.of(fire, 1), traits.resolve(List.of(rune)));
        org.junit.jupiter.api.Assertions.assertSame(traits.resolve(List.of(head, handle)), traits.resolve(List.of(head, handle)));
        org.junit.jupiter.api.Assertions.assertSame(catalog.calculate(COPPER, HEAD), catalog.calculate(COPPER, HEAD));
    }

    @Test
    void registersTheBuiltInPropertyGroupsWithDistinctHardnessScales() throws Exception {
        var catalog = load();
        EnumSet<PropertyGroup> groups = EnumSet.noneOf(PropertyGroup.class);
        for (var property : catalog.propertyIds()) {
            groups.add(catalog.propertyDefinition(property).group());
        }
        assertEquals(EnumSet.complementOf(EnumSet.of(PropertyGroup.OTHER)), groups);
        assertEquals("GPa", catalog.propertyDefinition(id("hardness_vickers")).unit());
        assertEquals("Mohs", catalog.propertyDefinition(id("hardness_mohs")).unit());
        assertEquals("N", catalog.propertyDefinition(id("hardness_janka")).unit());
        assertEquals("mm/year", catalog.propertyDefinition(id("corrosion_rate")).unit());
        assertEquals("S/m", catalog.propertyDefinition(id("electrical_conductivity")).unit());
    }

    @Test
    void everyBuiltInPhysicalReferenceHasSourceAndLocatorWhileGameDataStaysMarked() throws Exception {
        var catalog = load();
        int sourced = 0;
        var populated = new HashSet<ResourceLocation>();
        for (var material : catalog.materialIds()) {
            String category = catalog.materialDefinition(material).data().category();
            boolean authored = category.equals("fictional") || category.equals("magic");
            var observations = catalog.observations(material);
            populated.addAll(observations.keySet());
            for (var observation : observations.values()) {
                var provenance = observation.measurement().provenance().orElseThrow();
                if (provenance.evidence() == Evidence.GAME) {
                    if (observation.measurement().source().equals("Tinkers' Construct 1.7.10 tool material registration")) {
                        assertTrue(provenance.sourceUrl().orElseThrow().startsWith("https://github.com/SlimeKnights/TinkersConstruct/"));
                        assertTrue(provenance.locator().orElseThrow().startsWith("registerMaterials, MaterialID."));
                    } else {
                        provenance.sourceUrl().ifPresent(url -> {
                            assertTrue(url.startsWith("https://"));
                            assertTrue(provenance.locator().isPresent());
                        });
                    }
                } else {
                    assertTrue(!authored);
                    assertTrue(provenance.sourceUrl().orElseThrow().startsWith("https://"));
                    assertTrue(provenance.locator().isPresent());
                    sourced++;
                }
            }
        }
        assertEquals(catalog.propertyIds(), populated);
        assertTrue(sourced >= 80);
    }

    @Test
    void preservesReportedTemperatureUncertaintyAndMissingValues() throws Exception {
        var catalog = load();
        var alumina = catalog.observations(id("alumina_alpha_sintered")).get(id("density")).measurement();
        var aluminaSource = alumina.provenance().orElseThrow();
        assertEquals(3984, alumina.value(), 1e-9);
        assertEquals(293.15, aluminaSource.temperatureK().orElseThrow(), 1e-9);
        assertEquals(2, aluminaSource.standardUncertainty().orElseThrow(), 1e-9);
        assertEquals(Evidence.REFERENCE, aluminaSource.evidence());
        var aluminium = catalog.observations(id("aluminium_6061_t6"));
        var fittedHeat = aluminium.get(id("specific_heat")).measurement();
        assertEquals(943, fittedHeat.value(), 1e-9);
        assertEquals(Evidence.FIT, fittedHeat.provenance().orElseThrow().evidence());
        assertTrue(fittedHeat.provenance().orElseThrow().standardUncertainty().isEmpty());
        assertEquals(855.15, aluminium.get(id("solidus_temperature")).measurement().value(), 1e-9);
        assertEquals(925.15, aluminium.get(id("liquidus_temperature")).measurement().value(), 1e-9);
        var oak = catalog.observations(id("oak_white_12pct"));
        assertEquals(105, oak.get(id("flexural_strength")).measurement().value(), 1e-9);
        assertTrue(!oak.containsKey(id("tensile_strength")));
    }

    @Test
    void evaluatesADataPackModelUsingAnExpandedMeasuredProperty() throws Exception {
        write("example/part_models/thermal.json", """
                {"stats":{"energy_efficiency":{"base":5,"min":1,"max":100,"terms":[
                    {"property":"forgebound:thermal_conductivity","weight":2,"reference":33}]}}}
                """);
        var catalog = load(pack);
        var trace = catalog.calculate(id("alumina_alpha_sintered"), other("thermal")).get("energy_efficiency");
        assertEquals(7, trace.result(), 1e-9);
        assertEquals(Evidence.REFERENCE, trace.terms().getFirst().observed().orElseThrow()
                .measurement().provenance().orElseThrow().evidence());
    }

    @Test
    void rejectsInvalidStructuredProvenanceButAcceptsLegacyMeasurementRecords() throws Exception {
        String definition = """
                {"category":"alloy","state":"test","properties":{
                 "forgebound:density":{"value":8000,"unit":"kg/m3","source":"test","conditions":"test"%s}}}
                """;
        write("example/materials/provenance.json", definition.formatted(""));
        assertTrue(load(pack).observations(other("provenance")).get(id("density"))
                .measurement().provenance().isEmpty());
        var invalid = Map.of(
                "\"temperature_k\":-5", "invalid temperature in kelvin",
                "\"pressure_pa\":-2", "invalid pressure in pascals",
                "\"standard_uncertainty\":-1", "invalid standard uncertainty",
                "\"source_url\":\"relative/path\"", "source URL must be an absolute HTTP(S) URL");
        for (var entry : invalid.entrySet()) {
            String metadata = ",\"provenance\":{\"evidence\":\"reference\"," + entry.getKey() + "}";
            write("example/materials/provenance.json", definition.formatted(metadata));
            var error = assertThrows(IllegalArgumentException.class, () -> load(pack));
            assertTrue(error.getMessage().contains(entry.getValue()), error::getMessage);
        }
    }

    @Test
    void weightsTheSameMeasurementDifferentlyForDifferentParts() throws Exception {
        MaterialCatalog catalog = load();
        assertEquals(212, catalog.calculate(COPPER, HEAD).get("durability").result(), 1e-9);
        assertEquals(155, catalog.calculate(COPPER, HANDLE).get("durability").result(), 1e-9);
        assertEquals(4, catalog.calculate(COPPER, HEAD).get("mining_speed").result(), 1e-9);
    }

    @Test
    void woodenHandleUsesBendingAndCompressionInsteadOfTensileEstimates() throws Exception {
        var catalog = load();
        var wood = id("oak_white_12pct");
        var model = id("wooden_handle");
        var durability = catalog.calculate(wood, model).get("durability");
        assertEquals(120, durability.result(), 1e-9);
        assertEquals(List.of(id("flexural_strength"), id("compressive_strength")),
                durability.terms().stream().map(MaterialCatalog.Contribution::property).toList());
        assertTrue(catalog.blocker(wood, model, ignored -> false).isEmpty());
        assertEquals(MaterialCatalog.Restriction.CATEGORY,
                catalog.blocker(COPPER, model, ignored -> true).orElseThrow().restriction());
    }

    @Test
    void bindingChecksMaterialsWithoutContributingNumericStats() throws Exception {
        var catalog = load();
        assertTrue(catalog.blocker(id("paper"), id("binding"), ignored -> false).isEmpty());
        assertTrue(catalog.calculate(id("paper"), id("binding")).isEmpty());
        assertTrue(catalog.calculate(id("oak_white_12pct"), id("binding")).isEmpty());
        assertEquals(MaterialCatalog.Restriction.CATEGORY,
                catalog.blocker(COPPER, id("binding"), ignored -> true).orElseThrow().restriction());
    }

    @Test
    void selectsTheFiveGameplayPresetsThroughTheSameMaterialCatalog() throws Exception {
        Path config = pack.resolve(MaterialServerConfig.FILE_NAME);
        var expected = Map.of("classic", 220.0, "hybrid", 212.0, "scientific", 220.0,
                "expert", 190.0, "custom", 212.0);
        for (var preset : expected.entrySet()) {
            Files.writeString(config, "{\"preset\":\"forgebound:" + preset.getKey() + "\"}");
            var catalog = loadWithConfig(MaterialServerConfig.read(config));
            assertEquals(id(preset.getKey()), catalog.preset());
            assertEquals(preset.getValue(), catalog.calculate(COPPER, HEAD).get("durability").result(), 1e-9);
            assertEquals(preset.getKey().equals("expert"), catalog.blocker(COPPER, HEAD, ignored -> false).isPresent());
            assertTrue(catalog.blocker(COPPER, HEAD, ignored -> true).isEmpty());
            if (preset.getKey().equals("scientific")) {
                assertEquals("power 0.6", catalog.calculate(COPPER, HEAD).get("durability")
                        .terms().getFirst().mapping().description());
            }
        }
        assertEquals(id("hybrid"), load().preset());
    }

    @Test
    void supportsPackDefinedPresetsAndGivesExplicitServerModelsPriority() throws Exception {
        write("example/presets/profile.json", """
                {"part_models":{"forgebound:pickaxe_head":{
                    "stats":{"durability":{"base":20,"min":1,"max":100,"terms":[]}}}}}
                """);
        Path config = pack.resolve(MaterialServerConfig.FILE_NAME);
        Files.writeString(config, "{\"preset\":\"example:profile\"}");
        var selected = loadWithConfig(MaterialServerConfig.read(config), pack);
        assertEquals(20, selected.calculate(COPPER, HEAD).get("durability").result(), 1e-9);
        assertTrue(selected.calculate(COPPER, HEAD).get("durability").model().contains("preset example:profile"));
        Files.writeString(config, """
                {"preset":"example:profile","part_models":{"forgebound:pickaxe_head":{
                     "stats":{"durability":{"base":80,"min":1,"max":100,"terms":[]}}}}}
                """);
        var override = loadWithConfig(MaterialServerConfig.read(config), pack);
        assertEquals(80, override.calculate(COPPER, HEAD).get("durability").result(), 1e-9);
        Files.writeString(config, "{\"preset\":\"example:missing\"}");
        var error = assertThrows(IllegalArgumentException.class, () -> loadWithConfig(MaterialServerConfig.read(config), pack));
        assertTrue(error.getMessage().contains("Unknown Forgebound gameplay preset example:missing"));
    }

    @Test
    void retainsStateSpecificMeasurementsAndTraceForInheritedValues() throws Exception {
        MaterialCatalog catalog = load();
        var handle = catalog.calculate(HARD_COPPER, HANDLE);
        var durability = handle.get("durability");
        assertEquals(15 + 60 * (283.0 / 235) + 80 * (0.14 / 0.45), durability.automatic(), 1e-9);
        assertEquals(2, durability.acquisitionTier().orElseThrow());
        assertTrue(durability.result() > durability.automatic());
        assertEquals(0.42, handle.get("weight").result(), 1e-9);
        assertEquals("forgebound:c11000_annealed [mod/forgebound]",
                handle.get("weight").terms().getFirst().observed().orElseThrow().origin());
        assertEquals("half_hard_h02", catalog.materialDefinition(HARD_COPPER).data().state());
    }

    @Test
    void pricesSeparateTheThreeCommonMetalHeadStats() throws Exception {
        var catalog = load();
        var model = id("common_metal_head");
        var steel = catalog.calculate(id("steel"), model);
        var obsidian = catalog.calculate(id("stock/refined_obsidian"), model);
        var atm = catalog.calculate(id("stock/allthemodium"), model);
        for (String stat : List.of("durability", "mining_speed", "attack")) {
            assertEquals(2, steel.get(stat).acquisitionTier().orElseThrow());
            assertEquals(3, obsidian.get(stat).acquisitionTier().orElseThrow());
            assertEquals(5, atm.get(stat).acquisitionTier().orElseThrow());
            assertTrue(steel.get(stat).result() < obsidian.get(stat).result(), stat);
            assertTrue(obsidian.get(stat).result() < atm.get(stat).result(), stat);
        }
        assertTrue(atm.get("durability").automatic() < steel.get("durability").automatic());
        assertTrue(atm.get("durability").result() >= 5000);
    }

    @Test
    void separatesSameTierMaterialsWithSharedPhysicalDefaults() throws Exception {
        var catalog = load();
        var model = id("common_metal_head");
        var atm = catalog.calculate(id("stock/allthemodium"), model);
        var vibranium = catalog.calculate(id("stock/vibranium"), model);
        var unobtainium = catalog.calculate(id("stock/unobtainium"), model);
        for (String stat : List.of("durability", "mining_speed", "attack")) {
            assertEquals(atm.get(stat).automatic(), vibranium.get(stat).automatic());
            assertTrue(atm.get(stat).result() < vibranium.get(stat).result(), stat);
        }
        assertTrue(vibranium.get("mining_speed").result() > unobtainium.get("mining_speed").result());
        assertTrue(vibranium.get("attack").result() < unobtainium.get("attack").result());
        assertTrue(vibranium.get("durability").result() < unobtainium.get("durability").result());
        assertTrue(unobtainium.get("durability").result() > 10000);

        var quartz = catalog.calculate(id("stock/certus_quartz"), id("common_tool_head")).get("attack");
        var charged = catalog.calculate(id("stock/charged_certus_quartz"), id("common_tool_head")).get("attack");
        var fluix = catalog.calculate(id("stock/fluix"), id("common_tool_head")).get("attack");
        assertTrue(quartz.result() > 3);
        assertTrue(quartz.result() < charged.result());
        assertTrue(charged.result() < fluix.result());
    }

    @Test
    void genericPlatingUsesTheSharedDurabilityBandOnceAtItsSlotScale() throws Exception {
        var material = id("stock/netherite");
        var catalog = load();
        double head = catalog.calculate(material, id("common_tool_head")).get("durability").result();
        for (var slot : Map.of("helmet", .66, "chestplate", .96, "leggings", .9, "boots", .78).entrySet()) {
            var plate = catalog.calculate(material, id("workshop_plating/" + slot.getKey())).get("durability");
            assertEquals(Math.min(10000, head * slot.getValue()), plate.result(), 1e-6);
        }
        write("example/overrides/netherite_chest.json", """
                {"material":"forgebound:stock/netherite","part":"forgebound:workshop_plating/chestplate",
                 "fixed":{"durability":75}}
                """);
        assertEquals(75, load(pack).calculate(material, id("workshop_plating/chestplate")).get("durability").result());
    }

    @Test
    void aPerStatOverrideCanImproveBowDrawWithoutChangingPowerOrDefense() throws Exception {
        String path = "forgebound/acquisition_costs/stock/vibranium.json";
        String profile = """
                {"tier":5,"position":0.4,"stat_positions":{"draw_ticks":%s,"projectile_velocity":0.5,
                  "projectile_damage":0.55,"armor_toughness":0.75}}
                """;
        var material = id("stock/vibranium");
        var bow = id("workshop_bow_limb");
        var arrow = id("workshop_ammunition");
        var armor = id("workshop_plating/chestplate");
        write(path, profile.formatted("0.2"));
        var slower = load(pack);
        write(path, profile.formatted("0.9"));
        var faster = load(pack);
        assertTrue(faster.calculate(material, bow).get("draw_ticks").result()
                < slower.calculate(material, bow).get("draw_ticks").result());
        assertEquals(slower.calculate(material, bow).get("projectile_velocity").result(),
                faster.calculate(material, bow).get("projectile_velocity").result());
        assertEquals(slower.calculate(material, arrow).get("projectile_damage").result(),
                faster.calculate(material, arrow).get("projectile_damage").result());
        var toughness = faster.calculate(material, armor).get("armor_toughness");
        assertTrue(toughness.result() > 0);
        assertEquals(toughness.result(), slower.calculate(material, armor).get("armor_toughness").result());
        assertEquals(0.9, faster.calculate(material, bow).get("draw_ticks").acquisitionPosition().orElseThrow(), 1e-9);
    }

    @Test
    void packCostPositionOverridesTheBuiltInProgression() throws Exception {
        var material = id("stock/allthemodium");
        var model = id("common_metal_head");
        double fallback = load().calculate(material, model).get("durability").result();
        write("forgebound/acquisition_costs/stock/allthemodium.json", """
                {"tier":5,"basis":"pack_gate","position":0.8}
                """);
        var stat = load(pack).calculate(material, model).get("durability");
        assertEquals(0.8, stat.acquisitionPosition().orElseThrow(), 1e-9);
        assertEquals("pack_gate", stat.acquisitionBasis().orElseThrow());
        assertTrue(stat.result() > fallback);
    }

    @Test
    void stockDurabilityProfilesAddIndependentVariationAndYieldToPackSettings() throws Exception {
        var model = id("common_tool_head");
        var lapis = id("stock/lapis");
        var emerald = id("stock/emerald");
        var catalog = load();
        var fragile = catalog.calculate(lapis, model);
        var gem = catalog.calculate(emerald, model);
        assertEquals(gem.get("durability").automatic(), fragile.get("durability").automatic());
        assertEquals(3, fragile.get("durability").acquisitionTier().orElseThrow());
        assertEquals(3, gem.get("durability").acquisitionTier().orElseThrow());
        assertTrue(fragile.get("durability").result() < gem.get("durability").result());
        assertTrue(gem.get("durability").acquisitionBasis().orElseThrow().endsWith("/stock_profile/tool_gem"));
        assertEquals("material_baseline", gem.get("attack").acquisitionBasis().orElseThrow());
        assertEquals(fragile.get("mining_speed").result(), gem.get("mining_speed").result());
        assertEquals(fragile.get("attack").result(), gem.get("attack").result());

        write("forgebound/acquisition_costs/stock/lapis.json", """
                {"tier":3,"basis":"pack_cost","stat_positions":{"durability":0.9}}
                """);
        var override = load(pack).calculate(lapis, model);
        assertEquals("pack_cost", override.get("durability").acquisitionBasis().orElseThrow());
        assertEquals(0.9, override.get("durability").acquisitionPosition().orElseThrow());
        assertTrue(override.get("durability").result() > gem.get("durability").result());
        assertEquals(fragile.get("attack").result(), override.get("attack").result());
    }

    @Test
    void durabilityPositionCanLowerStockAndPreserveVerifiedAcquisitionSteps() throws Exception {
        var catalog = load();
        var head = id("common_tool_head");
        var crude = catalog.calculate(id("stock/crude_air"), head).get("durability");
        var fine = catalog.calculate(id("stock/fine_air"), head).get("durability");
        var pristine = catalog.calculate(id("stock/pristine_air"), head).get("durability");
        assertEquals(List.of(3, 3, 4), List.of(crude, fine, pristine).stream()
                .map(value -> value.acquisitionTier().orElseThrow()).toList());
        assertTrue(crude.result() < fine.result() && fine.result() < pristine.result());

        var steel = catalog.calculate(id("stock/crude_steel"), id("common_metal_head")).get("durability");
        assertEquals(2, steel.acquisitionTier().orElseThrow());
        assertTrue(steel.result() < steel.automatic());
        var runefused = catalog.calculate(id("stock/runefused"), head).get("durability");
        var netherfused = catalog.calculate(id("stock/netherfused"), head).get("durability");
        assertTrue(runefused.result() < netherfused.result());
    }

    @Test
    void automaticRepricingBlendsMiningSpeedAndAttackWhileExplicitCostsTakePriority() throws Exception {
        var material = id("stock/fine_air");
        var model = id("common_tool_head");
        var adjusted = load().calculate(material, model);
        String path = "forgebound/acquisition_costs/stock/fine_air.json";
        String cost = """
                {"tier":%d,"basis":"pack_cost","stat_positions":{"durability":0.51}}
                """;
        write(path, cost.formatted(4));
        var baseline = load(pack).calculate(material, model);
        write(path, cost.formatted(3));
        var packTuned = load(pack).calculate(material, model);
        for (String stat : List.of("mining_speed", "attack")) {
            var result = adjusted.get(stat);
            assertEquals(3, result.acquisitionTier().orElseThrow());
            assertTrue(result.acquisitionBasis().orElseThrow().endsWith("/blend_from_tier_4"));
            assertTrue(packTuned.get(stat).result() < result.result());
            assertTrue(result.result() < baseline.get(stat).result());
            assertEquals("pack_cost", packTuned.get(stat).acquisitionBasis().orElseThrow());
        }
        assertEquals(packTuned.get("durability").result(), adjusted.get("durability").result(), 1e-9);
        var steel = load().calculate(id("steel"), id("common_metal_head"));
        var crudeSteel = load().calculate(id("stock/crude_steel"), id("common_metal_head"));
        assertTrue(crudeSteel.get("attack").result() < steel.get("attack").result());
    }

    @Test
    void materialWearFactorsAffectOnlyDurabilityAndYieldToPackOverrides() throws Exception {
        var material = id("stock/netherfused");
        var model = id("common_tool_head");
        var defaults = load().calculate(material, model);
        write("forgebound/acquisition_costs/stock/netherfused.json", """
                {"tier":4,"basis":"pack_cost","stat_positions":{"durability":0.35}}
                """);
        var authored = load(pack).calculate(material, model);
        assertEquals(authored.get("durability").result() * 0.64, defaults.get("durability").result(), 1e-9);
        assertEquals(authored.get("durability").acquisitionTier(), defaults.get("durability").acquisitionTier());
        for (String stat : List.of("attack", "mining_speed", "harvest_level")) {
            assertEquals(authored.get(stat).result(), defaults.get(stat).result());
        }

        write("example/overrides/netherfused.json", """
                {"material":"forgebound:stock/netherfused","part":"forgebound:common_tool_head",
                 "fixed":{"durability":1600}}
                """);
        assertEquals(1600, load(pack).calculate(material, model).get("durability").result());
    }

    @Test
    void authoredCompatiblePartsAndToolsKeepTheWorkshopCraftingPlan() throws Exception {
        var material = id("stock/emerald");
        var head = dev.forgebound.equipment.WorkshopDefaults.partId("pickaxe", material);
        var workshopTool = id("workshop/forgebound/iron_pickaxe");
        var authoredModel = other("compatible_head");
        write("example/part_models/compatible_head.json", """
                {"stats":{"durability":{"base":760,"min":1,"max":1000,"terms":[]},
                  "mining_speed":{"base":5,"min":1,"max":10,"terms":[]}}}
                """);
        write("forgebound/tool_parts/" + head.getPath() + ".json", """
                {"role":"head","material":"forgebound:stock/emerald","model":"example:compatible_head"}
                """);
        var profile = dev.forgebound.equipment.WorkshopDefaults.Profile.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE,
                com.google.gson.JsonParser.parseString("""
                        {"materials":["forgebound:stock/emerald"],"model":"forgebound:common_tool_head",
                         "templates":[{"pattern":"pickaxe","chassis":["forgebound:iron_pickaxe"]}]}
                        """)).getOrThrow();
        var profiles = Map.of(other("workshop_override"), profile);
        try (var resources = openPacks(pack)) {
            var catalog = MaterialReload.load(resources, MaterialServerConfig.EMPTY);
            var originalTools = MaterialReload.loadTools(resources);
            var authored = MaterialReload.loadToolParts(resources, catalog, ignored -> false);
            var automatic = dev.forgebound.equipment.WorkshopDefaults.generate(catalog, profiles, originalTools, authored,
                    ignored -> false, ignored -> false, Set.of());
            var generated = automatic.plans().get(head);
            assertEquals(authoredModel, generated.definition().model());
            assertEquals(1, generated.count());
            var tool = automatic.tools().get(workshopTool);
            assertTrue(tool.acceptsPart(head, authored.get(head), 0));

            var withAuthoredTool = new java.util.HashMap<>(originalTools);
            withAuthoredTool.put(workshopTool, tool);
            var reused = dev.forgebound.equipment.WorkshopDefaults.generate(catalog, profiles, withAuthoredTool, authored,
                    ignored -> false, ignored -> false, Set.of());
            assertEquals(tool, reused.tools().get(workshopTool));
            assertEquals(generated, reused.plans().get(head));
        }
    }

    @Test
    void usesAlloyMeasurementsIndependentlyOfDeclaredComposition() throws Exception {
        MaterialCatalog catalog = load();
        var tensile = catalog.calculate(BRASS, HEAD).get("mining_speed").terms().getFirst();
        assertEquals(365, tensile.observed().orElseThrow().measurement().value(), 1e-9);
        assertEquals(0.3, catalog.materialDefinition(BRASS).data().nominalMassFractions().get("Zn"), 1e-9);
    }

    @Test
    void usesAnExplicitMissingValueFallbackAndReportsIt() throws Exception {
        MaterialCatalog catalog = load();
        var trace = catalog.calculate(id("sample_resin"), HEAD).get("durability");
        assertEquals(20 + 160 * 55.0 / 235 + 32 * 0.6, trace.result(), 1e-9);
        assertTrue(trace.terms().get(1).observed().isEmpty());
        assertEquals(0.6, trace.terms().get(1).ratio(), 1e-9);
    }

    @Test
    void rejectsMissingRequiredInputsAtCalculation() throws Exception {
        write("example/materials/no_data.json", """
                {"category":"fictional","state":"cured"}
                """);
        MaterialCatalog catalog = load(pack);
        var failure = assertThrows(IllegalArgumentException.class, () -> catalog.calculate(other("no_data"), HEAD));
        assertTrue(failure.getMessage().contains("missing forgebound:tensile_strength"));
    }

    @Test
    void appliesMeasurementMultiplierAndFixedOverridesInOrder() throws Exception {
        MaterialCatalog catalog = load(Path.of("examples/balance-pack"));
        var result = catalog.calculate(COPPER, HEAD);
        double automatic = 20 + 160 * (300.0 / 235) + 32;
        var durability = result.get("durability");
        assertEquals(automatic, durability.automatic(), 1e-9);
        assertEquals(automatic * 1.25, durability.result(), 1e-9);
        assertEquals("example:copper_pickaxe_head [datapack]",
                durability.terms().getFirst().observed().orElseThrow().origin());
        assertEquals(6, result.get("mining_speed").result(), 1e-9);
        assertEquals(155, catalog.calculate(COPPER, HANDLE).get("durability").result(), 1e-9);
    }

    @Test
    void appliesGlobalPropertiesToAllPartsBeforeLocalOverridesWithoutChangingInheritedBaseline() throws Exception {
        write("example/global_overrides/copper.json", """
                {"material":"forgebound:c11000_annealed","properties":{
                    "forgebound:density":{"value":9000,"unit":"kg/m3","source":"test","conditions":"balanced"}}}
                """);
        write("example/overrides/head.json", """
                {"material":"forgebound:c11000_annealed","part":"forgebound:pickaxe_head","properties":{
                    "forgebound:density":{"value":8000,"unit":"kg/m3","source":"test","conditions":"local"}}}
                """);
        var catalog = load(pack);
        var handle = catalog.calculate(COPPER, HANDLE).get("weight").terms().getFirst().observed().orElseThrow();
        assertEquals(9000, handle.measurement().value(), 1e-9);
        assertEquals("example:copper [datapack]", handle.origin());
        var head = catalog.calculate(COPPER, HEAD).get("weight").terms().getFirst().observed().orElseThrow();
        assertEquals(8000, head.measurement().value(), 1e-9);
        assertEquals("example:head [datapack]", head.origin());
        assertEquals(0.42, catalog.calculate(HARD_COPPER, HANDLE).get("weight").result(), 1e-9);
    }

    @Test
    void rejectsConflictingGlobalOverridesForOneMaterial() throws Exception {
        String patch = """
                {"material":"forgebound:c11000_annealed","properties":{}}
                """;
        write("example/global_overrides/first.json", patch);
        write("example/global_overrides/second.json", patch);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> load(pack))
                .getMessage().contains("duplicate global override target forgebound:c11000_annealed"));
    }

    @Test
    void classifiesMaterialAndAdvancementBlockersInRuleOrder() throws Exception {
        var catalog = load(Path.of("examples/balance-pack"));
        ResourceLocation precision = other("precision_head");
        assertEquals(MaterialCatalog.Restriction.BLACKLISTED,
                catalog.blocker(HARD_COPPER, precision, id -> true).orElseThrow().restriction());
        assertEquals(MaterialCatalog.Restriction.OUTSIDE_WHITELIST,
                catalog.blocker(id("sample_resin"), precision, id -> true).orElseThrow().restriction());
        assertEquals(MaterialCatalog.Restriction.PROPERTY_RANGE,
                catalog.blocker(COPPER, precision, id -> true).orElseThrow().restriction());
        assertEquals(new MaterialCatalog.Blocker(MaterialCatalog.Restriction.ADVANCEMENT, "minecraft:story/smelt_iron"),
                catalog.blocker(BRASS, precision, id -> false).orElseThrow());
        assertTrue(catalog.blocker(BRASS, precision, ResourceLocation.parse("minecraft:story/smelt_iron")::equals).isEmpty());
        assertTrue(catalog.blocker(HARD_COPPER, HEAD, id -> false).isEmpty());
    }

    @Test
    void missingMeasurementsAndEmptyWhitelistsRemainExplicit() throws Exception {
        write("example/part_models/strict.json", """
                {"rules":{"allowed_categories":["fictional"],"required_properties":{"forgebound:elongation":{"min":0.1}}},
                 "stats":{"durability":{"base":12,"min":1,"max":100,"terms":[
                    {"property":"forgebound:elongation","weight":1,"reference":1,"missing_ratio":0.2}]}}}
                """);
        write("example/part_models/closed.json", """
                {"rules":{"material_whitelist":[]},"stats":{"durability":{"base":12,"min":1,"max":100,"terms":[]}}}
                """);
        var catalog = load(pack);
        assertEquals(MaterialCatalog.Restriction.MISSING_PROPERTY,
                catalog.blocker(id("sample_resin"), other("strict"), id -> true).orElseThrow().restriction());
        assertEquals(12.2, catalog.calculate(id("sample_resin"), other("strict")).get("durability").result(), 1e-9);
        assertEquals(MaterialCatalog.Restriction.CATEGORY,
                catalog.blocker(BRASS, other("strict"), id -> true).orElseThrow().restriction());
        assertEquals(MaterialCatalog.Restriction.OUTSIDE_WHITELIST,
                catalog.blocker(COPPER, other("closed"), id -> true).orElseThrow().restriction());
    }

    @Test
    void rejectsInvalidPropertyRangesInRules() throws Exception {
        write("example/part_models/invalid_rule.json", """
                {"rules":{"required_properties":{"forgebound:elongation":{"min":0.3,"max":0.2}}},
                 "stats":{"durability":{"base":12,"min":1,"max":100,"terms":[]}}}
                """);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> load(pack))
                .getMessage().contains("requirement for forgebound:elongation: invalid numeric range"));
    }

    @Test
    void roundTripsTheServerManifestAndPreviewPayloads() throws Exception {
        var catalog = load(Path.of("examples/balance-pack"));
        var manifest = MaterialSync.createManifest(catalog);
        assertNotEquals(manifest.revision(), MaterialSync.createManifest(catalog).revision());
        assertEquals(118, manifest.elementCount());
        assertEquals(id("hybrid"), manifest.preset());
        assertEquals(catalog.materialIds().size(), manifest.materials().size());
        assertTrue(manifest.parts().contains(other("precision_head")));

        var request = new MaterialSync.PreviewRequest(manifest.revision(), BRASS, other("precision_head"));
        var preview = MaterialSync.createPreview(catalog, request, id -> false);
        assertEquals(Optional.of("ADVANCEMENT minecraft:story/smelt_iron"), preview.note());
        assertEquals(Map.of("durability", 240.0), preview.stats());
        assertTrue(MaterialSync.createPreview(catalog, request, id -> true).note().isEmpty());
        var buffer = Unpooled.buffer();
        try {
            MaterialSync.Manifest.CODEC.encode(buffer, manifest);
            MaterialSync.PreviewRequest.CODEC.encode(buffer, request);
            MaterialSync.Preview.CODEC.encode(buffer, preview);
            assertEquals(manifest, MaterialSync.Manifest.CODEC.decode(buffer));
            assertEquals(request, MaterialSync.PreviewRequest.CODEC.decode(buffer));
            assertEquals(preview, MaterialSync.Preview.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void appliesSignedPowersToMeasurementsAndExplicitFallbacks() throws Exception {
        write("example/properties/polarity.json", """
                {"unit":"1","min":-100,"max":100}
                """);
        write("example/materials/negative.json", """
                {"category":"fictional","state":"charged","properties":{
                    "example:polarity":{"value":-4,"unit":"1","source":"test","conditions":"charged"}}}
                """);
        write("example/part_models/power.json", """
                {"stats":{"durability":{"base":10,"min":1,"max":100,"terms":[
                    {"property":"example:polarity","weight":3,"reference":1,"missing_ratio":4,
                     "transform":{"type":"power","exponent":0.5}}]}}}
                """);
        var catalog = load(pack);
        var measured = catalog.calculate(other("negative"), other("power")).get("durability");
        var fallback = catalog.calculate(COPPER, other("power")).get("durability");
        assertEquals(4, measured.result(), 1e-9);
        assertEquals(-2, measured.terms().getFirst().mapping().value(), 1e-9);
        assertEquals("power 0.5", measured.terms().getFirst().mapping().description());
        assertEquals(16, fallback.result(), 1e-9);
        assertEquals(4, fallback.terms().getFirst().ratio(), 1e-9);
        assertTrue(fallback.terms().getFirst().observed().isEmpty());
    }

    @Test
    void interpolatesWithinTheCurveAndHoldsEndpointsOutsideIt() {
        var curve = new TermTransform.Piecewise(List.of(
                new TermTransform.Point(0, 0),
                new TermTransform.Point(2, 4),
                new TermTransform.Point(3, 5)));
        assertEquals(0, curve.map(-10).value(), 1e-9);
        assertEquals(2, curve.map(1).value(), 1e-9);
        assertEquals(4, curve.map(2).value(), 1e-9);
        assertEquals(4.5, curve.map(2.5).value(), 1e-9);
        assertEquals(5, curve.map(100).value(), 1e-9);
        assertTrue(curve.map(1).description().contains("0.0..2.0"));
    }

    @Test
    void rejectsBadTransformsDuringDataLoading() throws Exception {
        String model = """
                {"stats":{"durability":{"base":10,"min":1,"max":100,"terms":[
                    {"property":"forgebound:density","weight":1,"reference":1,"transform":%s}]}}}
                """;
        var invalid = Map.of(
                "{\"type\":\"unknown\"}", "Unknown term transform",
                "{\"type\":\"power\",\"exponent\":0}", "Power exponent",
                "{\"type\":\"piecewise\",\"points\":[{\"input\":1,\"output\":2},{\"input\":1,\"output\":3}]}",
                "Piecewise input points must increase");
        for (var entry : invalid.entrySet()) {
            write("example/part_models/bad_transform.json", model.formatted(entry.getKey()));
            var failure = assertThrows(IllegalArgumentException.class, () -> load(pack));
            assertTrue(failure.getMessage().contains("bad_transform.json"));
            assertTrue(failure.getCause().getMessage().contains(entry.getValue()), failure.getCause()::getMessage);
        }
    }

    @Test
    void rejectsAnOverflowingResultFromANonlinearTerm() throws Exception {
        write("example/part_models/overflow.json", """
                {"stats":{"durability":{"base":10,"min":1,"max":100,"terms":[
                    {"property":"forgebound:density","weight":1,"reference":1e-150,
                     "transform":{"type":"power","exponent":8}}]}}}
                """);
        var catalog = load(pack);
        var failure = assertThrows(IllegalArgumentException.class, () -> catalog.calculate(COPPER, other("overflow")));
        assertTrue(failure.getMessage().contains("non-finite power 8.0 contribution"));
    }

    @Test
    void loadsTheServerExampleAtHigherPriorityThanDatapacks() throws Exception {
        Path datapack = Path.of("examples/balance-pack");
        var configured = MaterialServerConfig.read(Path.of("examples/server-config/forgebound-materials.json"));
        var catalog = loadWithConfig(configured, datapack);
        var result = catalog.calculate(BRASS, other("curve_head"));
        var durability = result.get("durability");
        var speed = result.get("mining_speed");
        assertEquals(265, durability.automatic(), 1e-9);
        assertEquals(318, durability.result(), 1e-9);
        assertEquals(8, speed.automatic(), 1e-9);
        assertEquals(9, speed.result(), 1e-9);
        assertEquals("example:brass [config/forgebound-materials.json]",
                durability.terms().getFirst().observed().orElseThrow().origin());
        assertEquals("example:curve_head [config/forgebound-materials.json]", durability.model());
        assertEquals(390, load(datapack).calculate(BRASS, HEAD).get("mining_speed").terms().getFirst()
                .observed().orElseThrow().measurement().value(), 1e-9);
    }

    @Test
    void treatsAnAbsentConfigAsEmptyAndRejectsUnknownSections() throws Exception {
        Path config = pack.resolve(MaterialServerConfig.FILE_NAME);
        assertEquals(MaterialServerConfig.EMPTY, MaterialServerConfig.read(config));
        Files.writeString(config, "{\"part_model\":{}}");
        var failure = assertThrows(IllegalArgumentException.class, () -> MaterialServerConfig.read(config));
        assertTrue(failure.getMessage().contains("Unknown section part_model"));
        Files.writeString(config, "{\"overrides\":null}");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> MaterialServerConfig.read(config))
                .getMessage().contains("Section overrides must be a JSON object"));
    }

    @Test
    void rejectsConfigAndDatapackRecordsWithDifferentIdsForTheSameTarget() throws Exception {
        Path config = pack.resolve(MaterialServerConfig.FILE_NAME);
        Files.writeString(config, """
                {"global_overrides":{"example:another_brass":{
                    "material":"forgebound:c26000_annealed","properties":{}}}}
                """);
        var configured = MaterialServerConfig.read(config);
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> loadWithConfig(configured, Path.of("examples/balance-pack")))
                .getMessage().contains("duplicate global override target forgebound:c26000_annealed"));
    }

    @Test
    void prefersTheHigherPriorityModelWithTheSameId() throws Exception {
        write("forgebound/part_models/pickaxe_head.json", """
                {"stats":{"durability":{"base":10,"min":1,"max":100,"terms":[]}}}
                """);
        MaterialCatalog catalog = load(pack);
        var trace = catalog.calculate(COPPER, HEAD).get("durability");
        assertEquals(10, trace.result(), 1e-9);
        assertEquals("forgebound:pickaxe_head [datapack]", trace.model());
    }

    @Test
    void loadsAThirdPartyDefinedPropertyMaterialAndModel() throws Exception {
        write("example/properties/mana.json", """
                {"unit":"1","min":0,"max":50}
                """);
        write("example/materials/crystal.json", """
                {"category":"magic","state":"charged","properties":{
                    "example:mana":{"value":10,"unit":"1","source":"test","conditions":"charged"}}}
                """);
        write("example/part_models/focus.json", """
                {"stats":{"energy_efficiency":{"base":1,"min":0,"max":10,
                    "terms":[{"property":"example:mana","weight":2,"reference":10}]}}}
                """);
        assertEquals(3, load(pack).calculate(other("crystal"), other("focus")).get("energy_efficiency").result(), 1e-9);
    }

    @Test
    void rejectsWrongUnitsEvenWhenThePropertyIsNotUsedByEveryModel() throws Exception {
        write("example/materials/invalid.json", """
                {"category":"metal","state":"cast","properties":{
                    "forgebound:density":{"value":9,"unit":"g/cm3","source":"test","conditions":"cast"}}}
                """);
        var failure = assertThrows(IllegalArgumentException.class, () -> load(pack));
        assertTrue(failure.getMessage().contains("requires unit kg/m3"));
    }

    @Test
    void rejectsUnknownCompositionElementsAndMissingParentReferences() throws Exception {
        write("example/materials/invalid.json", """
                {"category":"alloy","state":"cast","nominal_mass_fractions":{"Xx":1}}
                """);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> load(pack))
                .getMessage().contains("invalid nominal mass fraction"));
        write("example/materials/invalid.json", """
                {"category":"alloy","state":"cast","parent":"example:missing"}
                """);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> load(pack))
                .getMessage().contains("Unknown material parent example:missing"));
    }

    @Test
    void rejectsCyclicInheritance() throws Exception {
        write("example/materials/one.json", """
                {"category":"metal","state":"cast","parent":"example:two"}
                """);
        write("example/materials/two.json", """
                {"category":"metal","state":"cast","parent":"example:one"}
                """);
        var failure = assertThrows(IllegalArgumentException.class, () -> load(pack));
        assertTrue(failure.getMessage().contains("inheritance cycle"));
    }

    @Test
    void rejectsFixedResultsOutsideTheModelsBounds() throws Exception {
        write("example/overrides/invalid.json", """
                {"material":"forgebound:c11000_annealed","part":"forgebound:pickaxe_head","fixed":{"mining_speed":101}}
                """);
        var failure = assertThrows(IllegalArgumentException.class, () -> load(pack));
        assertTrue(failure.getMessage().contains("invalid fixed value"));
    }

    @Test
    void rejectsCalculatedResultsOutsideTheModelsBounds() throws Exception {
        write("example/part_models/invalid.json", """
                {"stats":{"durability":{"base":4,"min":1,"max":3,"terms":[]}}}
                """);
        MaterialCatalog catalog = load(pack);
        var failure = assertThrows(IllegalArgumentException.class, () -> catalog.calculate(COPPER, other("invalid")));
        assertTrue(failure.getMessage().contains("outside [1.0, 3.0]"));
    }

    @Test
    void rejectsMalformedJsonWithFileAndPackInTheError() throws Exception {
        write("example/materials/invalid.json", "{");
        var failure = assertThrows(IllegalArgumentException.class, () -> load(pack));
        assertTrue(failure.getMessage().contains("example:forgebound/materials/invalid.json [datapack]"));
    }

    @Test
    void loadsCompatibleToolDefinitionsAndAppliesDataPackOverrides() throws Exception {
        var pickaxe = id("modular_pickaxe");
        try (var resources = openPacks()) {
            var tools = MaterialReload.loadTools(resources);
            var definition = tools.get(pickaxe);
            assertEquals(List.of(id("binding")), definition.bindingModels());
            assertEquals(2.0F, definition.attackDamageModifier());
            var catalog = MaterialReload.load(resources, MaterialServerConfig.EMPTY);
            var parts = MaterialReload.loadToolParts(resources, catalog, id -> false);
            var routing = MaterialReload.validateTools(catalog, tools, Set.of(pickaxe), parts);
            assertEquals(Map.of(HEAD, pickaxe), routing.models());
            assertEquals(id("wooden_pickaxe"), routing.parts().get(id("oak_pickaxe_head")));
            assertEquals(id("wooden_shovel"), routing.parts().get(id("oak_shovel_head")));
            assertEquals(id("copper_shovel"), routing.parts().get(id("copper_shovel_head")));
        }
        write("forgebound/tool_definitions/modular_pickaxe.json", toolJson("forgebound:pickaxe_head", 3));
        try (var resources = openPacks(pack)) {
            assertEquals(3.0F, MaterialReload.loadTools(resources).get(pickaxe).attackDamageModifier());
        }
    }

    @Test
    void selectsMeleeWeaponsByTheirOriginalGuardAndSecondaryHead() throws Exception {
        try (var resources = openPacks()) {
            var catalog = MaterialReload.load(resources, MaterialServerConfig.EMPTY);
            var parts = MaterialReload.loadToolParts(resources, catalog, id -> false);
            var tools = MaterialReload.loadTools(resources);
            var routes = MaterialReload.validateTools(catalog, tools, Set.of(id("modular_pickaxe")), parts);
            assertEquals(id("broadsword"), routes.parts().get(id("copper_sword_blade")));
            for (var route : Map.of("oak_wide_guard", "broadsword", "oak_hand_guard", "longsword",
                    "copper_crossbar", "rapier").entrySet()) {
                assertEquals(id(route.getValue()), routes.pairs().get(
                        new MaterialReload.PartPair(id("copper_sword_blade"), id(route.getKey()))));
            }
            assertEquals(id("lumberaxe"), routes.parts().get(id("copper_broad_axe_head")));
            assertEquals(id("battleaxe"), routes.pairs().get(
                    new MaterialReload.PartPair(id("copper_broad_axe_head"), id("oak_broad_axe_head"))));
            assertEquals(id("hammer"), routes.parts().get(id("copper_hammer_head")));
            assertEquals(id("warhammer"), routes.warhammers().get(id("copper_hammer_head")));
        }
    }

    @Test
    void rejectsUnknownAndAmbiguousHeadModelsInToolDefinitions() throws Exception {
        var pickaxe = id("modular_pickaxe");
        var second = other("second");
        try (var resources = openPacks()) {
            var catalog = MaterialReload.load(resources, MaterialServerConfig.EMPTY);
            var definition = MaterialReload.loadTools(resources).get(pickaxe);
            var error = assertThrows(IllegalArgumentException.class, () ->
                    MaterialReload.validateTools(catalog, Map.of(pickaxe, definition, second, definition),
                            Set.of(pickaxe, second), Map.of()));
            assertTrue(error.getMessage().contains("Ambiguous tool head model"));
        }
        write("forgebound/tool_definitions/modular_pickaxe.json", toolJson("example:missing", 2));
        try (var resources = openPacks(pack)) {
            var catalog = MaterialReload.load(resources, MaterialServerConfig.EMPTY);
            var tools = MaterialReload.loadTools(resources);
            var parts = MaterialReload.loadToolParts(resources, catalog, id -> false);
            var error = assertThrows(IllegalArgumentException.class, () ->
                    MaterialReload.validateTools(catalog, tools, Set.of(pickaxe), parts));
            assertTrue(error.getMessage().contains("example:missing"));
        }
    }

    @Test
    void routesDataPickaxesByPartIdentityWhileReusingTheNativeModel() throws Exception {
        var head = other("head");
        var pickaxe = id("modular_pickaxe");
        var variant = other("pickaxe");
        write("example/tool_parts/head.json", """
                {"role":"head","material":"forgebound:c11000_annealed","model":"forgebound:pickaxe_head"}
                """);
        write("example/tool_definitions/pickaxe.json", toolJson("forgebound:pickaxe_head", 2)
                .replace("{\"head_models\"", "{\"type\":\"forgebound:pickaxe\",\"assembly_heads\":[\"example:head\"],\"head_models\""));
        try (var resources = openPacks(pack)) {
            var catalog = MaterialReload.load(resources, MaterialServerConfig.EMPTY);
            var parts = MaterialReload.loadToolParts(resources, catalog, id -> false);
            var tools = MaterialReload.loadTools(resources);
            var routes = MaterialReload.validateTools(catalog, tools, Set.of(pickaxe), parts);
            assertEquals(pickaxe, routes.models().get(HEAD));
            assertEquals(variant, routes.parts().get(head));
            assertThrows(IllegalArgumentException.class, () ->
                    MaterialReload.validateTools(catalog, tools, Set.of(pickaxe), Map.of()));
            assertThrows(IllegalArgumentException.class, () ->
                    MaterialReload.loadToolParts(resources, catalog, head::equals));
        }
    }

    @Test
    void validatesShovelAndPickaxeBindingRequirementsSeparately() throws Exception {
        String noBinding = toolJson("forgebound:pickaxe_head", 2)
                .replace("\"binding_models\":[\"forgebound:binding\"],", "");
        var shovel = noBinding.replace("{\"head_models\"",
                "{\"type\":\"forgebound:shovel\",\"assembly_heads\":[\"example:shovel_head\"],\"head_models\"");
        write("example/tool_parts/shovel_head.json", """
                {"role":"head","material":"forgebound:c11000_annealed","model":"forgebound:pickaxe_head"}
                """);
        write("example/tool_definitions/shovel.json", shovel);
        try (var resources = openPacks(pack)) {
            var catalog = MaterialReload.load(resources, MaterialServerConfig.EMPTY);
            var parts = MaterialReload.loadToolParts(resources, catalog, id -> false);
            var tools = MaterialReload.loadTools(resources);
            assertTrue(tools.get(other("shovel")).bindingModels().isEmpty());
            var routes = MaterialReload.validateTools(catalog, tools, Set.of(id("modular_pickaxe")), parts);
            assertEquals(other("shovel"), routes.parts().get(other("shovel_head")));
            assertEquals(id("modular_pickaxe"), routes.models().get(HEAD));
        }
        write("example/tool_definitions/shovel.json", shovel.replace("\"handle_models\"",
                "\"binding_models\":[\"forgebound:binding\"],\"handle_models\""));
        try (var resources = openPacks(pack)) {
            assertThrows(IllegalArgumentException.class, () -> MaterialReload.loadTools(resources));
        }
        write("example/tool_definitions/shovel.json", noBinding);
        try (var resources = openPacks(pack)) {
            assertThrows(IllegalArgumentException.class, () -> MaterialReload.loadTools(resources));
        }
    }

    @Test
    void routesStockAndExampleLargeToolsWithoutAmbiguousParts() throws Exception {
        var example = Path.of("examples/data-defined-large-tools");
        var copperHammerHead = "copper_hammer_head";
        var recipe = id("recipe/part_building/oak_tough_rod.json");
        try (var resources = openPacks(example)) {
            var catalog = MaterialReload.load(resources, MaterialServerConfig.EMPTY);
            var parts = MaterialReload.loadToolParts(resources, catalog, id -> false);
            var tools = MaterialReload.loadTools(resources);
            var routing = MaterialReload.validateTools(catalog, tools, Set.of(id("modular_pickaxe")), parts);
            assertEquals(id("hammer"), routing.parts().get(id(copperHammerHead)));
            assertEquals(id("wooden_hammer"), routing.parts().get(id("oak_hammer_head")));
            assertEquals(ResourceLocation.parse("forgebound_large_demo:hammer"),
                    routing.parts().get(ResourceLocation.parse("forgebound_large_demo:" + copperHammerHead)));
            var sampleRod = parts.get(ResourceLocation.parse("forgebound_large_demo:oak_tough_rod"));
            assertEquals(id("wood_tough_multiplier"), sampleRod.model());
            assertTrue(tools.get(id("hammer")).handleModels().contains(sampleRod.model()));
            assertEquals("datapack", resources.getResource(recipe).orElseThrow().sourcePackId());
            assertTrue(resources.getResource(ResourceLocation.parse(
                    "forgebound_large_demo:recipe/part_building/oak_tough_rod.json")).isEmpty());
        }
    }

    @Test
    void sharesAnAxeHeadBetweenItsStandaloneToolAndFourMattockCombinations() throws Exception {
        try (var resources = openPacks()) {
            var catalog = MaterialReload.load(resources, MaterialServerConfig.EMPTY);
            var parts = MaterialReload.loadToolParts(resources, catalog, id -> false);
            var tools = MaterialReload.loadTools(resources);
            var routing = MaterialReload.validateTools(catalog, tools, Set.of(id("modular_pickaxe")), parts);
            var oakAxe = id("oak_hatchet_head");
            var copperAxe = id("copper_hatchet_head");
            var oakShovel = id("oak_shovel_head");
            var copperShovel = id("copper_shovel_head");
            assertEquals(id("wooden_hatchet"), routing.parts().get(oakAxe));
            assertEquals(id("hatchet"), routing.parts().get(copperAxe));
            assertEquals(id("wooden_mattock"), routing.pairs().get(new MaterialReload.PartPair(oakAxe, oakShovel)));
            assertEquals(id("mattock"), routing.pairs().get(new MaterialReload.PartPair(copperAxe, copperShovel)));
            assertEquals(id("oak_axe_copper_shovel_mattock"), routing.pairs().get(new MaterialReload.PartPair(oakAxe, copperShovel)));
            assertEquals(id("copper_axe_oak_shovel_mattock"), routing.pairs().get(new MaterialReload.PartPair(copperAxe, oakShovel)));
            assertTrue(!routing.pairs().containsKey(new MaterialReload.PartPair(oakAxe, id("oak_pickaxe_head"))));
        }
    }

    private static String toolJson(String head, int attackDamage) {
        return """
                {"head_models":["%s"],"handle_models":["forgebound:wooden_handle"],"binding_models":["forgebound:binding"],
                 "mineable":"minecraft:mineable/pickaxe","incorrect_for_drops":"minecraft:incorrect_for_stone_tool",
                 "default_mining_speed":1,"wear_per_block":1,"attack_damage_modifier":%d,"attack_speed_modifier":-2.8}
                """.formatted(head, attackDamage);
    }

    private static MaterialCatalog load(Path... additions) throws URISyntaxException {
        return loadWithConfig(MaterialServerConfig.EMPTY, additions);
    }

    private static MaterialCatalog loadWithConfig(MaterialServerConfig config, Path... additions) throws URISyntaxException {
        try (var resources = openPacks(additions)) {
            return MaterialReload.load(resources, config);
        }
    }

    private static MultiPackResourceManager openPacks(Path... additions) throws URISyntaxException {
        Path builtIn = Path.of(MaterialReload.class.getResource("/data/forgebound/forgebound/elements.json").toURI())
                .getParent().getParent().getParent().getParent();
        var packs = additions.length == 0
                ? List.of(mount(builtIn, "mod/forgebound"))
                : List.of(mount(builtIn, "mod/forgebound"), mount(additions[0], "datapack"));
        return new MultiPackResourceManager(PackType.SERVER_DATA, List.copyOf(packs));
    }

    private static PathPackResources mount(Path path, String id) {
        return new PathPackResources(new PackLocationInfo(id, Component.literal(id), PackSource.DEFAULT, Optional.empty()), path);
    }

    private void write(String relative, String json) throws IOException {
        String[] path = relative.split("/", 2);
        Path file = pack.resolve("data").resolve(path[0]).resolve("forgebound").resolve(path[1]);
        Files.createDirectories(file.getParent());
        Files.writeString(file, json);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("forgebound", path);
    }

    private static ResourceLocation other(String path) {
        return ResourceLocation.fromNamespaceAndPath("example", path);
    }
}
