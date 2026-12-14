package dev.forgebound.arcana;

import com.mojang.serialization.Codec;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.FlowingFluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

@Mod(Arcana.ID)
public final class Arcana {
    public static final String ID = "forgebound_arcana";
    static final int MAX_MANA = 60;
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    private static final DeferredRegister<FluidType> FLUID_TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, ID);
    private static final DeferredRegister<net.minecraft.world.level.material.Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, ID);
    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, ID);
    static final Supplier<DataComponentType<Integer>> MANA = COMPONENTS.registerComponentType("rune_mana", component ->
            component.persistent(Codec.intRange(0, MAX_MANA)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<Item> ASTRAL = ITEMS.registerSimpleItem("astral_gold_ingot");
    static final Supplier<Item> SOUL_SEAL = ITEMS.registerSimpleItem("soul_seal");
    static final Supplier<Item> RUNE = ITEMS.registerSimpleItem("resonance_rune");
    static final Supplier<Item> DUST = ITEMS.registerSimpleItem("mana_dust");
    static final Supplier<SoulForge> FORGE = BLOCKS.register("soul_forge",
            () -> new SoulForge(BlockBehaviour.Properties.ofFullCopy(Blocks.ENCHANTING_TABLE)));
    static final Supplier<FluidType> ASTRAL_TYPE = FLUID_TYPES.register("molten_astral_gold", () ->
            new FluidType(FluidType.Properties.create().density(3000).viscosity(6000).temperature(1300).lightLevel(10)));
    private static final Supplier<FlowingFluid> SOURCE = FLUIDS.register("molten_astral_gold", () -> new BaseFlowingFluid.Source(properties()));
    private static final Supplier<FlowingFluid> FLOW = FLUIDS.register("flowing_molten_astral_gold", () -> new BaseFlowingFluid.Flowing(properties()));
    private static final Supplier<LiquidBlock> LIQUID = BLOCKS.register("molten_astral_gold",
            () -> new LiquidBlock(SOURCE.get(), BlockBehaviour.Properties.of().noCollission().strength(100).noLootTable().liquid().lightLevel(state -> 10)));
    private static final Supplier<Item> BUCKET = ITEMS.register("molten_astral_gold_bucket",
            () -> new BucketItem(SOURCE.get(), new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));

    public Arcana(IEventBus bus) {
        ForgeboundApi.requireCompatible(1, 3);
        ForgeboundApi.registerWorkshopContent(ID, 60);
        ForgeboundApi.registerEquipmentInformation(id("information"), Arcana::information, Arcana::reference);
        ITEMS.register("soul_forge", () -> new BlockItem(FORGE.get(), new Item.Properties()));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        FLUID_TYPES.register(bus);
        FLUIDS.register(bus);
        COMPONENTS.register(bus);
        ForgeboundApi.registerEquipmentListener(id("rune_mana"), new ForgeboundApi.EquipmentListener() {
            @Override public void afterMining(ForgeboundApi.Mining context) { illuminate(context); }
            @Override public void afterMelee(ForgeboundApi.Melee context) { drainSoul(context); }
        });
        ForgeboundApi.registerPartSprite(id("soulforged_pickaxe_head"), ResourceLocation.withDefaultNamespace("item/echo_shard"));
    }

    private static BaseFlowingFluid.Properties properties() {
        return new BaseFlowingFluid.Properties(ASTRAL_TYPE, SOURCE, FLOW).block(LIQUID).bucket(BUCKET)
                .slopeFindDistance(2).levelDecreasePerBlock(2).tickRate(30);
    }

    static ResourceLocation id(String key) { return ResourceLocation.fromNamespaceAndPath(ID, key); }
    static Component text(String key, Object... args) { return Component.translatable(ID + "." + key, args); }

    private static boolean spend(ServerPlayer player, ItemStack gear, int amount) {
        if (player.hasInfiniteMaterials() || !EquipmentContent.isWorkingGear(gear)) return false;
        var mana = gear.get(MANA.get());
        if (mana == null || mana < amount) return false;
        gear.set(MANA.get(), mana - amount);
        return true;
    }

    private static void illuminate(ForgeboundApi.Mining context) {
        var player = context.player();
        if (player.hasEffect(MobEffects.NIGHT_VISION)) return;
        var held = player.getMainHandItem();
        var type = EquipmentContent.gearDefinition(held);
        if (type != null && type.equals(EquipmentContent.gearDefinition(context.tool())) && spend(player, held, 4)) {
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 600, 0, false, false));
        }
    }

    private static void drainSoul(ForgeboundApi.Melee context) {
        var player = context.player();
        if (player.getHealth() < player.getMaxHealth() && spend(player, context.tool(), 8)) player.heal(1F);
    }

    private static List<Component> information(ItemStack stack) {
        if (stack.is(DUST.get()) || stack.is(FORGE.get().asItem())) return List.of(text("dust_use", SoulForge.MANA_PER_DUST));
        var current = stack.get(MANA.get());
        var gear = stack.is(RUNE.get()) ? id("resonance_rune") : EquipmentContent.gearDefinition(stack);
        if (current == null) return reference(gear);
        var lines = new ArrayList<>(reference(gear));
        lines.add(text("mana", current, MAX_MANA));
        return lines;
    }

    private static List<Component> reference(ResourceLocation gear) {
        if (id("mana_dust").equals(gear) || id("soul_forge").equals(gear)) return List.of(text("dust_use", SoulForge.MANA_PER_DUST));
        return id("soulforged_pickaxe").equals(gear) || id("resonance_rune").equals(gear)
                ? List.of(text("rune_use")) : List.of();
    }
}
