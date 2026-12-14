package dev.forgebound.highoven;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.metallurgy.DeepTankBlock;
import dev.forgebound.metallurgy.DeepTankBlockEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.function.Supplier;

@Mod(Metallurgy.ID)
public final class Metallurgy {
    public static final String ID = "forgebound_metallurgy";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, ID);
    private static final DeferredRegister<RecipeType<?>> RECIPES = DeferredRegister.create(Registries.RECIPE_TYPE, ID);
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, ID);
    private static final DeferredRegister<net.neoforged.neoforge.fluids.FluidType> FLUID_TYPES =
            DeferredRegister.create(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.FLUID_TYPES, ID);
    private static final DeferredRegister<net.minecraft.world.level.material.Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, ID);
    static final dev.forgebound.metallurgy.MetallurgyContent.Metals SUPERALLOY = new dev.forgebound.metallurgy.MetallurgyContent.Metals(
            "cobalt_superalloy", "iron", FLUID_TYPES, FLUIDS, BLOCKS, ITEMS);

    static final Supplier<HighOvenBlock> OVEN = BLOCKS.register("high_oven", () ->
            new HighOvenBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BLAST_FURNACE)
                    .lightLevel(state -> state.getValue(BlockStateProperties.LIT) ? 13 : 0)));
    static final Supplier<HighOvenBlock> REFINING_FURNACE = BLOCKS.register("refining_furnace", () ->
            new HighOvenBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BLAST_FURNACE)));
    static final Supplier<DeepTankBlock> DEEP_TANK = BLOCKS.register("deep_tank_controller", () ->
            new DeepTankBlock(BlockBehaviour.Properties.of().strength(3F, 6F).requiresCorrectToolForDrops(), Metallurgy::deepTankEntity));
    static final Supplier<BlockEntityType<DeepTankBlockEntity>> DEEP_TANK_ENTITY = ENTITIES.register("deep_tank",
            () -> BlockEntityType.Builder.of(DeepTankBlockEntity::new, DEEP_TANK.get()).build(null));
    static final Supplier<BlockEntityType<HighOvenEntity>> OVEN_ENTITY = ENTITIES.register("high_oven",
            () -> BlockEntityType.Builder.of(HighOvenEntity::new, OVEN.get(), REFINING_FURNACE.get()).build(null));
    static final Supplier<MenuType<HighOvenMenu>> OVEN_MENU = MENUS.register("high_oven",
            () -> new MenuType<>(HighOvenMenu::new, FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<MenuType<HighOvenMenu>> REFINING_MENU = MENUS.register("refining_furnace",
            () -> new MenuType<>(HighOvenMenu::refiningClient, FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<RecipeType<HeatingRecipe>> HEATING = RECIPES.register("heating", () -> RecipeType.simple(id("heating")));
    static final Supplier<RecipeSerializer<HeatingRecipe>> HEATING_SERIALIZER = SERIALIZERS.register("heating", HeatingRecipe.Serializer::new);

    public Metallurgy(IEventBus bus) {
        ForgeboundApi.requireCompatible(1, 1);
        ForgeboundApi.registerWorkshopContent(ID, 20);
        ForgeboundApi.registerEquipmentInformation(id("comparator"),
                stack -> signalHint(BuiltInRegistries.ITEM.getKey(stack.getItem())), Metallurgy::signalHint);
        ITEMS.register("high_oven", () -> new BlockItem(OVEN.get(), new Item.Properties()));
        ITEMS.register("refining_furnace", () -> new BlockItem(REFINING_FURNACE.get(), new Item.Properties()));
        ITEMS.register("deep_tank_controller", () -> new BlockItem(DEEP_TANK.get(), new Item.Properties()));
        for (String part : List.of("refined_iron", "steel_charge", "steel_ingot", "quench_charge", "quenched_steel",
                "case_charge", "case_hardened_steel", "superalloy_charge", "cobalt_superalloy",
                "tempered_steel", "anneal_charge", "annealed_steel", "copper_cladding_charge", "copper_clad_steel",
                "heated_steel_pickaxe_head", "packed_steel_pickaxe_head")) ITEMS.registerSimpleItem(part);
        FLUID_TYPES.register(bus);
        FLUIDS.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        MENUS.register(bus);
        RECIPES.register(bus);
        SERIALIZERS.register(bus);
    }

    private static BlockEntityType<DeepTankBlockEntity> deepTankEntity() { return DEEP_TANK_ENTITY.get(); }

    private static List<Component> signalHint(ResourceLocation item) {
        if (item == null || !ID.equals(item.getNamespace())) return List.of();
        return switch (item.getPath()) {
            case "refining_furnace", "high_oven" -> List.of(Component.translatable(ID + ".output_signal"));
            default -> List.of();
        };
    }

    static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath(ID, name); }
}
