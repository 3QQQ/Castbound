package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.ForgeboundApi;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class WorkshopCreativeTab {
    private static final List<ToolPattern> PATTERN_ORDER = Arrays.stream(ToolPattern.values())
            .sorted(Comparator.comparingInt(pattern -> pattern.originalIndex < 0 ? 100 + ~pattern.originalIndex : pattern.originalIndex))
            .toList();
    private static final List<String> MATERIAL_ORDER = List.of("copper", "gold", "iron", "tin", "aluminum",
            "bronze", "aluminum_brass", "alumite", "cobalt", "ardite", "manyullyn", "pig_iron", "obsidian", "emerald", "blood");
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Forgebound.MOD_ID);
    private static HolderLookup.Provider exampleRegistries;
    private static List<ItemStack> examples = List.of();

    private static final java.util.function.Supplier<CreativeModeTab> WORKSHOP =
        TABS.register("workshop", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.forgebound.workshop"))
                .icon(() -> new ItemStack(EquipmentContent.BENCH.get()))
                .withSearchBar()
                .displayItems((parameters, output) -> {
                    orderedItems().forEach(output::accept);
                    CreativeSlotItem.variants().forEach(output::accept);
                    if (parameters.holders() == exampleRegistries) {
                        examples.forEach(example -> output.accept(example.copy()));
                    }
                })
                .build());

    private WorkshopCreativeTab() {}

    static void refreshExamples(CreativeModeTab.ItemDisplayParameters parameters, List<ItemStack> stacks) {
        exampleRegistries = parameters.holders();
        examples = stacks;
        WORKSHOP.get().buildContents(parameters);
        net.minecraft.world.item.CreativeModeTabs.searchTab().buildContents(parameters);
    }

    static void clearExamples() {
        exampleRegistries = null;
        examples = List.of();
    }

    private static List<Item> orderedItems() {
        var namespaces = ForgeboundApi.workshopNamespaces();
        var included = Set.copyOf(namespaces);
        var remaining = new TreeMap<ResourceLocation, Item>();
        for (var entry : BuiltInRegistries.ITEM.entrySet()) {
            var id = entry.getKey().location();
            var item = entry.getValue();
            // Assembled equipment and data parts need components supplied by their recipes.
            if (included.contains(id.getNamespace())
                    && !(item instanceof ModularEquipment || item instanceof DataToolPartItem || item instanceof CreativeSlotItem)) {
                remaining.put(id,item);
            }
        }
        var order = new ArrayList<Item>(remaining.size());
        append(remaining, order, "encyclopedia", "materials_manual", "smelting_manual", "weaponry_manual", "workshop_notes",
                "crafting_station", "stencil_table", "pattern_chest", "part_builder", "assembly_bench", "tool_forge", "blank_pattern");
        for (var pattern : PATTERN_ORDER) append(remaining, order, pattern.getSerializedName() + "_pattern");
        append(remaining, order, "copper_pickaxe_head", "hardened_copper_pickaxe_head", "oak_pickaxe_handle",
                "resin_pickaxe_handle", "wooden_tool_binding", "paper_tool_binding");
        append(remaining, order, "grout", "seared_brick", "seared_bricks", "seared_melter", "smeltery_controller",
                "seared_tank", "seared_gauge", "smeltery_drain", "seared_faucet", "casting_channel", "casting_table", "casting_basin",
                "ingot_cast", "nugget_cast", "gem_cast");
        for (var pattern : PATTERN_ORDER) append(remaining, order, castName(pattern));
        append(remaining, order, "material_sample", "paper_stack", "slimy_mud", "slime_crystal",
                "blue_slime_ball", "blue_slimy_mud", "blue_slime_crystal", "bacon");
        for (String material : MATERIAL_ORDER) {
            append(remaining, order, material + "_ore", material + "_gravel_ore", material + "_ingot",
                    material + "_block", "molten_" + material + "_bucket");
        }
        append(remaining, order, "necrotic_bone", "nether_star_fragment", "ball_of_moss", "mending_moss", "lava_crystal", "silky_cloth", "silky_jewel",
                "travel_goggles", "travel_vest", "travel_wings", "travel_boots");
        for (String namespace : namespaces) {
            remaining.entrySet().removeIf(entry -> {
                if (!entry.getKey().getNamespace().equals(namespace)) return false;
                order.add(entry.getValue());
                return true;
            });
        }
        return order;
    }

    private static void append(Map<ResourceLocation, Item> remaining, List<Item> order, String... paths) {
        for (String path : paths) {
            var item = remaining.remove(EquipmentContent.id(path));
            if (item != null) order.add(item);
        }
    }

    private static String castName(ToolPattern pattern) {
        String shape = switch (pattern) {
            case PICKAXE, SHOVEL, HATCHET, HAMMER, EXCAVATOR, BROAD_AXE, FRYING_PAN, CHISEL -> pattern.getSerializedName() + "_head";
            case SCYTHE -> "scythe_blade";
            default -> pattern.getSerializedName();
        };
        return shape + "_cast";
    }

    public static void register(IEventBus bus) {
        TABS.register(bus);
    }
}
