package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredRegister;

final class WorkshopStations {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Forgebound.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Forgebound.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Forgebound.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Forgebound.MOD_ID);
    private static final TagKey<Item> CASTS = TagKey.create(Registries.ITEM, EquipmentContent.id("casts"));

    static final int PATTERN_SLOTS = 30;
    static final java.util.function.Supplier<WorkshopStorageBlock> CRAFTING = block("crafting_station");
    static final java.util.function.Supplier<WorkshopStorageBlock> PATTERN_CHEST = block("pattern_chest");
    static final java.util.function.Supplier<BlockEntityType<WorkshopStorage>> STORAGE = ENTITIES.register("workshop_storage",
            () -> BlockEntityType.Builder.of(WorkshopStorage::new, CRAFTING.get(), PATTERN_CHEST.get()).build(null));
    static final java.util.function.Supplier<MenuType<WorkshopCraftingMenu>> CRAFTING_MENU =
            MENUS.register("crafting_station", () -> IMenuTypeExtension.create(WorkshopCraftingMenu::new));
    static final java.util.function.Supplier<MenuType<PatternChestMenu>> PATTERN_MENU =
            MENUS.register("pattern_chest", () -> new MenuType<>(PatternChestMenu::new,
                    net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS));

    private WorkshopStations() {}

    private static java.util.function.Supplier<WorkshopStorageBlock> block(String name) {
        var block = BLOCKS.register(name, () -> new WorkshopStorageBlock(BlockBehaviour.Properties.of()
                .strength(2F).sound(SoundType.WOOD).noOcclusion()));
        ITEMS.registerSimpleBlockItem(name, block);
        return block;
    }

    static boolean isPattern(ItemStack stack) {
        return stack.is(PartStationContent.BLANK.get()) || ToolPattern.of(stack) != null || stack.is(CASTS);
    }

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        MENUS.register(bus);
    }
}
