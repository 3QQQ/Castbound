package dev.forgebound.engineering;

import dev.forgebound.api.v1.ForgeboundApi;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.function.Supplier;

@Mod(Engineering.ID)
public final class Engineering {
    public static final String ID = "forgebound_engineering";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    private static final DeferredRegister<RecipeType<?>> RECIPES = DeferredRegister.create(Registries.RECIPE_TYPE, ID);
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, ID);
    static final Supplier<MachineBlock> PUMP = machine("metering_pump", MachineBlock.Kind.PUMP);
    static final Supplier<MachineBlock> COLLECTOR = machine("casting_collector", MachineBlock.Kind.COLLECTOR);
    static final Supplier<MachineBlock> PRESS = machine("mechanical_press", MachineBlock.Kind.PRESS);
    static final Supplier<MachineBlock> CASTER = machine("continuous_casting", MachineBlock.Kind.CONTINUOUS_CASTING);
    static final Supplier<Block> GATE = BLOCKS.register("redstone_shutter", () -> new ShutterBlock(
            BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK).noOcclusion()));
    static final Supplier<BlockEntityType<MachineEntity>> ENTITY = ENTITIES.register("machine",
            () -> BlockEntityType.Builder.of(MachineEntity::new, PUMP.get(), COLLECTOR.get(), PRESS.get(), CASTER.get()).build(null));
    static final Supplier<RecipeType<PressRecipe>> PRESSING = RECIPES.register("pressing", () -> RecipeType.simple(id("pressing")));
    static final Supplier<RecipeSerializer<PressRecipe>> PRESS_SERIALIZER = SERIALIZERS.register("pressing", PressRecipe.Serializer::new);

    public Engineering(IEventBus bus) {
        ForgeboundApi.requireCompatible(1, 1);
        ForgeboundApi.registerWorkshopContent(ID, 50);
        ForgeboundApi.registerEquipmentInformation(id("comparator"),
                stack -> signalHint(BuiltInRegistries.ITEM.getKey(stack.getItem())), Engineering::signalHint);
        ITEMS.register("redstone_shutter", () -> new BlockItem(GATE.get(), new Item.Properties()));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        RECIPES.register(bus);
        SERIALIZERS.register(bus);
        bus.addListener(Engineering::capabilities);
    }

    private static Supplier<MachineBlock> machine(String name, MachineBlock.Kind kind) {
        var block = BLOCKS.register(name, () -> new MachineBlock(kind, BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK)));
        ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
        return block;
    }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, ENTITY.get(), (machine, side) -> machine.itemPort());
    }

    private static List<Component> signalHint(ResourceLocation item) {
        if (item == null || !ID.equals(item.getNamespace())) return List.of();
        return switch (item.getPath()) {
            case "metering_pump" -> List.of(Component.translatable(ID + ".pump_signal"));
            case "mechanical_press", "continuous_casting", "casting_collector" ->
                    List.of(Component.translatable(ID + ".output_signal"));
            default -> List.of();
        };
    }

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(ID, path); }
}
