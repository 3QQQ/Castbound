package dev.forgebound.guide;

import dev.forgebound.equipment.ClassicModifierRecipe;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static dev.forgebound.guide.GuideData.Section.*;

/** Reading order and interactive references for the printed volumes. */
final class ManualContents {
    record Topic(String id, List<ResourceLocation> icons, Optional<GuideData.Key> card, Optional<ResourceLocation> process,
                 List<GuideData.Key> references) {
        Component title(GuideData.Volume volume) {
            return id.startsWith("modifier/") ? ClassicModifierRecipe.modifierName(id.substring("modifier/".length()))
                    : text(volume, "topic." + id + ".title");
        }

        Component body(GuideData.Volume volume) {
            return id.startsWith("modifier/") ? Component.translatable("recipe.forgebound.modifier_effect." + id.substring("modifier/".length()))
                    : text(volume, "topic." + id + ".body");
        }
    }

    record Chapter(String id, ResourceLocation icon, String firstTopic) {
        Component title(GuideData.Volume volume) { return text(volume, "chapter." + id); }
    }

    private static final List<String> CLASSIC_MODIFIERS = List.of("redstone", "quartz", "moss", "diamond", "emerald", "reinforced",
            "luck", "autosmelt", "silky", "extra_gold", "extra_apple", "extra_star", "flux", "magnetic", "necrotic", "fiery",
            "knockback", "beheading", "smite", "arthropods");

    private static final List<Topic> BEGINNER_PAGES = List.of(
            topic("getting_started", "blank_pattern stencil_table part_builder", recipe("encyclopedia"), recipe("stencil_table"), recipe("part_builder")),
            card("blank_pattern", "blank_pattern"),
            card("crafting_station", "crafting_station"),
            card("stencil_table", "stencil_table"),
            card("part_builder", "part_builder", part("oak_pickaxe_head")),
            process("cut_first_head", GuideData.ProcessTopic.FORM_PICKAXE_HEAD, recipe("part_builder")),
            card("pattern_chest", "pattern_chest"),
            card("assembly_bench", "assembly_bench"),
            process("first_pickaxe", GuideData.ProcessTopic.ASSEMBLE_PICKAXE,
                    part("oak_pickaxe_head"), part("oak_pickaxe_handle"), part("wooden_tool_binding")),
            topic("stone_and_copper", "minecraft:cobblestone minecraft:raw_copper", part("stone_pickaxe_head"), source("c11000_annealed")),
            topic("workshop_links", "crafting_station pattern_chest assembly_bench", recipe("crafting_station"), recipe("pattern_chest")),
            topic("traveler_gear", "travel_goggles travel_vest travel_boots", recipe("travel_goggles"), recipe("travel_vest"), recipe("travel_boots")),
            card("next_book", "materials_manual", recipe("encyclopedia_copy")));

    private static final List<Topic> MATERIAL_PAGES = materialPages();

    private static List<Topic> materialPages() {
        var pages = new ArrayList<>(List.of(
            topic("part_roles", "pickaxe_pattern rod_pattern binding_pattern", part("copper_pickaxe_head"), part("oak_pickaxe_handle"), part("paper_tool_binding")),
            topic("shovel", "shovel_pattern rod_pattern", assembly("iron_shovel")),
            topic("hatchet", "hatchet_pattern rod_pattern", part("oak_hatchet_head")),
            topic("mattock", "hatchet_pattern shovel_pattern rod_pattern", assembly("mattock")),
            topic("basic_tools", "hoe_pattern shear_blade_pattern", assembly("iron_hoe"), assembly("iron_shears")),
            topic("hammer", "hammer_pattern tough_rod_pattern large_plate_pattern", assembly("hammer")),
            topic("lumberaxe", "broad_axe_pattern tough_rod_pattern tough_binding_pattern", assembly("lumberaxe")),
            topic("excavator", "excavator_pattern large_plate_pattern tough_binding_pattern", assembly("excavator")),
            topic("scythe", "scythe_pattern tough_rod_pattern tough_binding_pattern", assembly("scythe")),
            topic("swords_and_guards", "sword_blade_pattern wide_guard_pattern hand_guard_pattern", assembly("broadsword"), assembly("longsword"), assembly("rapier")),
            topic("close_combat", "knife_blade_pattern large_blade_pattern broad_axe_pattern", assembly("dagger"), assembly("cleaver"), assembly("battleaxe")),
            topic("heavy_weapons", "small_blade_pattern hammer_pattern sign_head_pattern", assembly("spear"), assembly("warhammer"), assembly("battlesign")),
            topic("early_materials", "minecraft:oak_planks minecraft:cobblestone minecraft:flint", material("oak_white_12pct"), material("stone"), material("flint")),
            topic("metal_choices", "minecraft:copper_ingot bronze_ingot manyullyn_ingot", material("c11000_annealed"), material("bronze"), material("manyullyn")),
            topic("stonebound_and_jagged", "minecraft:cobblestone minecraft:netherrack minecraft:cactus", material("stone"), material("ardite"), material("cactus")),
            topic("slime_crystals", "slime_crystal blue_slime_ball blue_slime_crystal",
                    recipe("blue_slimy_mud"), recipe("blue_slime_crystal"), source("blue_slime_crystal")),
            topic("pig_iron", "pig_iron_ingot bacon", material("pig_iron"), recipe("metallurgy/alloy_pig_iron")),
            process("swap_and_repair", GuideData.ProcessTopic.REPAIR_PICKAXE, source("c11000_annealed"), assembly("modular_pickaxe")),
            process("replace_pickaxe_head", GuideData.ProcessTopic.REPLACE_PICKAXE_HEAD, assembly("modular_pickaxe")),
            topic("speed_damage_and_moss", "minecraft:redstone minecraft:quartz ball_of_moss mending_moss", modifier("redstone"), modifier("quartz"),
                    modifier("moss"), recipe("trait_upgrades/mending_moss")),
            topic("durability_and_slots", "minecraft:diamond minecraft:emerald paper_stack", modifier("diamond"), modifier("emerald"), modifier("reinforced")),
            topic("loot_and_silk", "minecraft:lapis_lazuli lava_crystal silky_jewel", modifier("luck"), modifier("autosmelt"), modifier("silky")),
            topic("extra_slots", "minecraft:gold_block minecraft:enchanted_golden_apple minecraft:nether_star", modifier("extra_gold"), modifier("extra_apple"), modifier("extra_star")),
            topic("power_and_magnets", "minecraft:compass", modifier("flux"), modifier("magnetic")),
            topic("combat_modifiers", "necrotic_bone minecraft:blaze_powder minecraft:piston", modifier("necrotic"), modifier("fiery"), modifier("knockback"))));
        for (var modifier : CLASSIC_MODIFIERS) {
            var card = GuideData.modifierCard(modifier);
            pages.add(new Topic(card.getPath(), List.of(), Optional.empty(), Optional.of(card), List.of()));
        }
        pages.add(card("next_book", "smelting_manual", recipe("materials_manual_copy")));
        return List.copyOf(pages);
    }

    private static final List<Topic> SMELTING_PAGES = List.of(
            card("grout", "grout"),
            card("firing", "seared_brick", recipe("seared_bricks")),
            card("melter", "seared_melter", recipe("seared_gauge"), recipe("seared_tank")),
            process("melting_copper", GuideData.ProcessTopic.MELT_COPPER),
            card("casting_table", "casting_table", recipe("casting_basin"), recipe("seared_faucet"), recipe("casting_channel")),
            card("controller", "smeltery_controller", recipe("smeltery_drain"), recipe("seared_tank")),
            topic("building", "seared_bricks smeltery_controller smeltery_drain", recipe("smeltery_controller"), recipe("smeltery_drain"), recipe("seared_tank")),
            topic("floor_plan", "seared_bricks smeltery_controller seared_tank"),
            topic("loading_and_readout", "smeltery_controller smeltery_drain minecraft:comparator",
                    recipe("smeltery_controller"), recipe("smeltery_drain")),
            topic("casting_flow", "seared_faucet casting_channel casting_table casting_basin", recipe("seared_faucet"), recipe("casting_channel"),
                    recipe("metallurgy/casting_copper_ingot"), recipe("metallurgy/casting_copper_block")),
            card("casting_channel", "casting_channel", recipe("seared_faucet"), recipe("casting_table")),
            process("pouring_ingot", GuideData.ProcessTopic.CAST_COPPER),
            topic("making_casts", "ingot_cast pickaxe_head_cast gem_cast", recipe("metallurgy/pickaxe_head_cast"), recipe("metallurgy/pickaxe_head_cast_aluminum_brass"), recipe("metallurgy/casting_copper_pickaxe_head")),
            process("bronze_and_alubrass", GuideData.ProcessTopic.ALLOY_BRONZE, recipe("metallurgy/alloy_aluminum_brass"), recipe("metallurgy/alloy_alumite")),
            topic("nether_alloys", "cobalt_ingot ardite_ingot manyullyn_ingot", source("cobalt_element_reference"), recipe("metallurgy/alloy_manyullyn"), recipe("metallurgy/alloy_pig_iron")),
            card("tool_forge", "tool_forge", assembly("hammer")),
            card("next_book", "weaponry_manual", recipe("smelting_manual_copy")));

    private static final List<Topic> WEAPON_PAGES = List.of(
            topic("getting_started", "shuriken_pattern classic_bow_limb_pattern arrowhead_pattern", assembly("shuriken"), assembly("shortbow"), assembly("arrow")),
            topic("throwing", "shuriken_pattern arrowhead_pattern knife_blade_pattern", assembly("shuriken"), assembly("javelin"), assembly("throwing_knife")),
            topic("short_and_longbow", "classic_bow_limb_pattern bowstring_pattern large_plate_pattern", assembly("shortbow"), assembly("longbow"), part("string_bowstring")),
            topic("crossbow_and_bolts", "crossbow_limb_pattern crossbow_body_pattern tough_binding_pattern", assembly("crossbow"), recipe("metallurgy/casting_copper_oak_bolt_core"), assembly("bolt")),
            topic("arrows", "arrowhead_pattern rod_pattern fletching_pattern", assembly("arrow"), part("flint_arrowhead"), part("feather_fletching")),
            topic("armor", "helmet_plating_pattern chestplate_plating_pattern maille_pattern", assembly("plate_helmet"), assembly("plate_chestplate"), part("leather_maille"), recipe("trait_upgrades/armor_embellishment")),
            topic("shields", "shield_core_pattern leather_shield_face", assembly("travelers_shield"), recipe("metallurgy/casting_copper_plate_shield"), recipe("metallurgy/replating_iron_plate_shield")),
            topic("traveler_gear", "travel_goggles travel_wings travel_boots", recipe("travel_goggles"), recipe("travel_wings"), recipe("travel_boots")),
            card("next_book", "workshop_notes", recipe("weaponry_manual_copy")));

    private static final List<Topic> NOTES_PAGES = List.of(
            topic("read_a_material", "material_sample minecraft:copper_ingot", material("c11000_annealed"), material("c11000_half_hard"), source("c11000_annealed")),
            topic("read_a_part", "pickaxe_pattern bowstring_pattern maille_pattern", part("copper_pickaxe_head"), part("string_bowstring"), part("leather_maille")),
            topic("compare_builds", "assembly_bench tool_forge", assembly("modular_pickaxe"), assembly("longbow"), assembly("plate_chestplate")),
            topic("alloy_notebook", "tin_ingot bronze_ingot aluminum_brass_ingot", recipe("metallurgy/alloy_bronze"), material("bronze"), key(ELEMENTS, "element/cu")),
            topic("pack_rules", "materials_manual workshop_notes", material("iron_element_reference"), source("iron_element_reference")),
            topic("instructions_in_world", "material_sample", material("c11000_annealed"), part("copper_pickaxe_head")),
            topic("advanced_metallurgy", "forgebound_metallurgy:high_oven forgebound_metallurgy:refining_furnace forgebound_metallurgy:deep_tank_controller",
                    recipe("forgebound_metallurgy:high_oven"), recipe("forgebound_metallurgy:refining_furnace"), recipe("forgebound_metallurgy:deep_tank_controller")),
            topic("automation", "forgebound_engineering:metering_pump forgebound_engineering:casting_collector forgebound_engineering:mechanical_press forgebound_engineering:continuous_casting",
                    recipe("forgebound_engineering:metering_pump"), recipe("forgebound_engineering:casting_collector"), recipe("forgebound_engineering:mechanical_press"),
                    recipe("forgebound_engineering:continuous_casting")),
            topic("specialization", "forgebound_arsenal:field_manual",
                    recipe("forgebound_arsenal:field_manual"), recipe("forgebound_arsenal:assembly/halberd"), recipe("forgebound_arsenal:casting_tower_shield")),
            topic("flux", "forgebound_integration:material_analyzer forgebound_integration:flux_cell minecraft:redstone",
                    recipe("forgebound_integration:material_analyzer"), recipe("forgebound_integration:flux_cell"), recipe("forgebound_integration:assembly/flux_pickaxe")),
            topic("runes", "forgebound_arcana:soul_forge forgebound_arcana:resonance_rune forgebound_arcana:mana_dust",
                    recipe("forgebound_arcana:soul_forge"), recipe("forgebound_arcana:resonance_rune"), recipe("forgebound_arcana:mana_dust")),
            topic("survey", "forgebound_expedition:survey_compass forgebound_expedition:climbing_boots forgebound_expedition:travel_glider",
                    recipe("forgebound_expedition:survey_compass"), recipe("forgebound_expedition:climbing_boots"), recipe("forgebound_expedition:travel_glider")),
            topic("harvesting", "minecraft:iron_hoe minecraft:carrot minecraft:wheat",
                    recipe("forgebound_agriculture:assembly/field_hoe"), recipe("forgebound_agriculture:assembly/harvest_sickle"), recipe("forgebound_agriculture:field_hoe_head")),
            card("start_again", "encyclopedia", recipe("weaponry_manual")));

    private static final Set<GuideData.Key> CARDS = Arrays.stream(GuideData.Volume.values())
            .flatMap(volume -> topics(volume).stream()).flatMap(topic -> topic.card().stream()).collect(Collectors.toUnmodifiableSet());

    private ManualContents() {}

    static List<Topic> topics(GuideData.Volume volume) {
        return switch (volume) {
            case BEGINNER -> BEGINNER_PAGES;
            case MATERIALS -> MATERIAL_PAGES;
            case SMELTING -> SMELTING_PAGES;
            case WEAPONRY -> WEAPON_PAGES;
            case NOTES -> NOTES_PAGES;
        };
    }

    static boolean hasRecipeCard(GuideData.Key key) { return CARDS.contains(key); }
    static boolean classicModifierListed(String id) { return CLASSIC_MODIFIERS.contains(id); }

    static List<Chapter> chapters(GuideData.Volume volume) {
        return switch (volume) {
            case BEGINNER -> List.of(chapter("start", "minecraft:oak_sapling", "getting_started"),
                    chapter("recipes", "minecraft:crafting_table", "blank_pattern"),
                    chapter("traveler", "travel_vest", "traveler_gear"));
            case MATERIALS -> List.of(chapter("tools", "minecraft:iron_pickaxe", "part_roles"),
                    chapter("materials", "minecraft:oak_planks", "early_materials"),
                    chapter("modifiers", "lava_crystal", "speed_damage_and_moss"),
                    chapter("modifier_recipes", "minecraft:redstone", "modifier/redstone"));
            case SMELTING -> List.of(chapter("intro", "smelting_manual", "grout"),
                    chapter("building", "smeltery_controller", "building"),
                    chapter("casting", "casting_table", "casting_flow"),
                    chapter("alloys", "bronze_ingot", "bronze_and_alubrass"),
                    chapter("recipes", "ingot_cast", "tool_forge"));
            case WEAPONRY -> List.of(chapter("intro", "weaponry_manual", "getting_started"),
                    chapter("throwing", "shuriken_pattern", "throwing"),
                    chapter("launchers", "classic_bow_limb_pattern", "short_and_longbow"),
                    chapter("projectiles", "arrowhead_pattern", "arrows"),
                    chapter("defense", "shield_core_pattern", "armor"));
            case NOTES -> List.of();
        };
    }

    private static Chapter chapter(String name, String icon, String first) { return new Chapter(name, id(icon), first); }

    static Component text(GuideData.Volume volume, String key) {
        return Component.translatable("guide.forgebound.book." + volume.chapter + "." + key);
    }

    private static Topic topic(String id, String icons, GuideData.Key... references) {
        return new Topic(id, Arrays.stream(icons.split(" ")).map(ManualContents::id).toList(), Optional.empty(), Optional.empty(), List.of(references));
    }

    private static Topic card(String id, String recipe, GuideData.Key... references) {
        return new Topic(id, List.of(), Optional.of(recipe(recipe)), Optional.empty(), List.of(references));
    }

    private static Topic process(String id, GuideData.ProcessTopic process, GuideData.Key... references) {
        return new Topic(id, List.of(), Optional.empty(), Optional.of(process.key()), List.of(references));
    }

    private static ResourceLocation id(String path) {
        return path.contains(":") ? ResourceLocation.parse(path) : ResourceLocation.fromNamespaceAndPath("forgebound", path);
    }

    private static GuideData.Key key(GuideData.Section section, String path) { return new GuideData.Key(section, id(path)); }
    private static GuideData.Key material(String path) { return key(MATERIALS, path); }
    private static GuideData.Key part(String path) { return key(PARTS, path); }
    private static GuideData.Key source(String path) { return key(ACQUISITION, path); }
    private static GuideData.Key recipe(String path) { return key(RECIPES, path); }
    private static GuideData.Key assembly(String path) { return recipe("assembly/" + path); }
    private static GuideData.Key modifier(String path) { return recipe("classic_modifiers/" + path); }
}
