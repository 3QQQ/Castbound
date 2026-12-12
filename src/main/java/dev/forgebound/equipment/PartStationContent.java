package dev.forgebound.equipment;

import com.mojang.serialization.MapCodec;
import dev.forgebound.Forgebound;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

final class PartStationContent {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Forgebound.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Forgebound.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Forgebound.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Forgebound.MOD_ID);
    private static final DeferredRegister<RecipeType<?>> RECIPES =
            DeferredRegister.create(Registries.RECIPE_TYPE, Forgebound.MOD_ID);
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, Forgebound.MOD_ID);

    static final Supplier<PartStationBlock> STENCIL = station("stencil_table");
    static final Supplier<PartStationBlock> BUILDER = station("part_builder");
    static final Supplier<Item> BLANK = ITEMS.registerSimpleItem("blank_pattern");
    static final Supplier<Item> PAPER_STACK = ITEMS.registerSimpleItem("paper_stack");
    private static final Map<ToolPattern, Supplier<Item>> PATTERNS = new EnumMap<>(ToolPattern.class);

    static final Supplier<BlockEntityType<PartStationBlockEntity>> ENTITY = BLOCK_ENTITIES.register("part_station",
            () -> BlockEntityType.Builder.of(PartStationBlockEntity::new, STENCIL.get(), BUILDER.get()).build(null));
    static final Supplier<MenuType<PartStationMenu>> MENU = MENUS.register("part_station",
            () -> IMenuTypeExtension.create(PartStationMenu::new));
    static final Supplier<RecipeType<PartRecipe>> PART_RECIPE = RECIPES.register("part_building",
            () -> RecipeType.simple(EquipmentContent.id("part_building")));
    static final Supplier<RecipeType<ClassicModifierRecipe>> MODIFIER_RECIPE = RECIPES.register("classic_modifier",
            () -> RecipeType.simple(EquipmentContent.id("classic_modifier")));
    static final Supplier<RecipeSerializer<ClassicModifierRecipe>> MODIFIER_SERIALIZER = SERIALIZERS.register("classic_modifier",
            () -> new RecipeSerializer<ClassicModifierRecipe>() {
                @Override public MapCodec<ClassicModifierRecipe> codec() { return ClassicModifierRecipe.CODEC; }
                @Override public StreamCodec<RegistryFriendlyByteBuf, ClassicModifierRecipe> streamCodec() {
                    return ByteBufCodecs.fromCodecWithRegistries(ClassicModifierRecipe.CODEC.codec());
                }
            });
    static final Supplier<RecipeSerializer<PartRecipe>> PART_SERIALIZER = SERIALIZERS.register("part_building",
            () -> new RecipeSerializer<PartRecipe>() {
                @Override public MapCodec<PartRecipe> codec() { return PartRecipe.CODEC; }
                @Override public StreamCodec<RegistryFriendlyByteBuf, PartRecipe> streamCodec() {
                    return ByteBufCodecs.fromCodecWithRegistries(PartRecipe.CODEC.codec());
                }
            });

    private PartStationContent() {}

    static Item pattern(ToolPattern pattern) { return PATTERNS.get(pattern).get(); }

    private static Supplier<PartStationBlock> station(String id) {
        var block = BLOCKS.register(id, () -> new PartStationBlock(BlockBehaviour.Properties.of().strength(2.5F).sound(SoundType.WOOD).noOcclusion()));
        ITEMS.register(id, () -> new BlockItem(block.get(), new Item.Properties()));
        return block;
    }

    static void register(IEventBus bus) {
        for (var pattern : ToolPattern.values()) {
            PATTERNS.put(pattern, ITEMS.register(pattern.getSerializedName() + "_pattern", () ->
                    new Item(new Item.Properties().stacksTo(1)) {
                        @Override
                        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
                            String cost = pattern.units % 2 == 0 ? Integer.toString(pattern.units / 2)
                                    : pattern.units / 2 + ".5";
                            lines.add(Component.translatable("tooltip.forgebound.pattern_cost", cost));
                        }
                    }));
        }
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        MENUS.register(bus);
        RECIPES.register(bus);
        SERIALIZERS.register(bus);
    }
}
