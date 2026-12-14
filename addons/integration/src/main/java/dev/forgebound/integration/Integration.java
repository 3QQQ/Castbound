package dev.forgebound.integration;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialInput;
import dev.forgebound.material.PackData;
import net.minecraft.Util;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

@Mod(Integration.ID)
@EventBusSubscriber(modid = Integration.ID)
public final class Integration {
    public static final String ID = "forgebound_integration";
    private static final int CAPACITY = 100_000;
    private static final int RATE = 1000;
    private static final int MANUAL_FE = 250;
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, ID);
    private static final Supplier<DataComponentType<Integer>> CHARGE = COMPONENTS.registerComponentType("charge",
            builder -> builder.persistent(Codec.intRange(0, CAPACITY)).networkSynchronized(ByteBufCodecs.VAR_INT));
    private static final Supplier<DataComponentType<Stamp>> STAMP = COMPONENTS.registerComponentType("material_trait",
            builder -> builder.persistent(Stamp.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(Stamp.CODEC)));
    private static final Supplier<Item> CELL = ITEMS.register("flux_cell", () -> new Cell(new Item.Properties().stacksTo(1)));
    private static final Supplier<Item> ANALYZER = ITEMS.register("material_analyzer", () -> new Analyzer(new Item.Properties().stacksTo(1)));
    private static final MaterialReload.Extension<List<PackData.Entry<Alias>>> ALIASES = MaterialReload.registerData(id("material_aliases"),
            (packs, catalog) -> {
                var values = PackData.byTarget(packs.read("forgebound_integration/material_aliases", Alias.CODEC).values(), Alias::itemTag).values();
                for (var entry : values) {
                    var alias = entry.value();
                    if (!catalog.materialIds().contains(alias.material()) || !catalog.materialIds().containsAll(alias.partMaterials())) {
                        throw new IllegalArgumentException("Alias " + entry + " refers to an unknown DME material");
                    }
                }
                return List.copyOf(values);
            });

    public Integration(IEventBus bus) {
        ForgeboundApi.requireCompatible(1, 4);
        ForgeboundApi.registerWorkshopContent(ID, 40);
        ForgeboundApi.registerEquipmentInformation(id("information"), Integration::information, Integration::reference);
        ITEMS.register(bus);
        COMPONENTS.register(bus);
        bus.addListener(Integration::capabilities);
        ThaumcraftVision.register(bus);
        ThaumicRepair.register(bus);
        WornAttributeRules.register();
        ArsManaArmor.register(bus);
        ArsSpellDiscount.register(bus);
        CreateEquipment.register(bus);
        ImmersiveEquipment.register(bus);
        EmbersInflictorSocket.register(bus);
        BotaniaManaRepair.register(bus);
        SpectrumKnowledgeSocket.register(bus);
        IronOrbArmor.register();
        IronSpellImbuement.register();
        for (String trait : List.of("soul_ward","malignant_conversion","soul_reaping","spirit")) {
            ForgeboundApi.registerTrait(id(trait),new ForgeboundApi.Trait() {});
        }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(ID, path); }

    static net.minecraft.server.level.ServerLevel nativeCraftingLevel() {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread() ? server.overworld() : null;
    }
    private static Component text(String key, Object... args) { return Component.translatable(ID + "." + key, args); }

    private static void capabilities(RegisterCapabilitiesEvent event) {
        event.registerItem(Capabilities.EnergyStorage.ITEM, (stack, context) -> new CellStorage(stack), CELL.get());
    }

    enum Trait implements StringRepresentable {
        NONE, CONDUCTIVE, HARDENED;
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    record Stamp(ResourceLocation material, Trait trait) {
        static final Codec<Stamp> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("material").forGetter(Stamp::material),
                StringRepresentable.fromEnum(Trait::values).fieldOf("trait").forGetter(Stamp::trait)
        ).apply(instance, Stamp::new));
    }

    record Alias(ResourceLocation itemTag, ResourceLocation material, List<ResourceLocation> partMaterials, Trait trait) {
        static final Codec<Alias> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("item_tag").forGetter(Alias::itemTag),
                ResourceLocation.CODEC.fieldOf("material").forGetter(Alias::material),
                ResourceLocation.CODEC.listOf().optionalFieldOf("part_materials", List.of()).forGetter(Alias::partMaterials),
                StringRepresentable.fromEnum(Trait::values).optionalFieldOf("trait", Trait.NONE).forGetter(Alias::trait)
        ).apply(instance, Alias::new));

        boolean matches(ItemStack item) { return item.is(TagKey.create(Registries.ITEM, itemTag)); }
    }

    private static InteractionHand opposite(InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    private static class Analyzer extends Item {
        Analyzer(Properties properties) { super(properties); }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            var analyzer = player.getItemInHand(hand);
            var target = player.getItemInHand(opposite(hand));
            if (target.isEmpty()) return InteractionResultHolder.pass(analyzer);
            if (player instanceof ServerPlayer server) {
                var resources = server.server.getResourceManager();
                var data = ALIASES.get(resources);
                if (EquipmentContent.isWorkingGear(target)) {
                    var parts = EquipmentContent.gearMaterials(target);
                    var match = data.stream().map(PackData.Entry::value).filter(alias -> alias.trait != Trait.NONE)
                            .flatMap(alias -> parts.stream().filter(alias.partMaterials::contains)
                                    .map(material -> new Stamp(material, alias.trait))).findFirst();
                    if (match.isPresent()) {
                        var stamp = match.orElseThrow();
                        if (!player.isShiftKeyDown()) target.set(STAMP.get(), stamp);
                        player.displayClientMessage(text(player.isShiftKeyDown() ? "trait_preview" : "recognized_trait",
                                text("trait." + stamp.trait.getSerializedName()), materialName(stamp.material)), true);
                    } else player.displayClientMessage(text("unknown_trait"), true);
                } else {
                    var core = ForgeboundApi.identify(server.serverLevel(), target);
                    var matches = core;
                    if (MaterialReload.inputMatches(resources, target).stream().noneMatch(MaterialInput::custom)) {
                        var local = data.stream().filter(alias -> alias.value().matches(target)).toList();
                        if (!local.isEmpty()) {
                            int highest = local.getFirst().priority();
                            var aliases = local.stream().filter(alias -> alias.priority() == highest)
                                    .map(alias -> alias.value().material());
                            matches = local.getFirst().source().startsWith("mod/")
                                    ? java.util.stream.Stream.concat(core.stream(), aliases).distinct().toList()
                                    : aliases.distinct().toList();
                        }
                    }
                    player.displayClientMessage(matches.size() == 1 ? text("recognized", materialName(matches.getFirst()))
                            : text(matches.isEmpty() ? "unmapped" : "ambiguous"), true);
                }
            }
            return InteractionResultHolder.sidedSuccess(analyzer, level.isClientSide);
        }
    }

    static Component materialName(ResourceLocation id) {
        return Component.translatableWithFallback(Util.makeDescriptionId("material", id), id.toString());
    }

    private static final class Cell extends Item {
        Cell(Properties properties) { super(properties); }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            var cell = player.getItemInHand(hand);
            var other = player.getItemInHand(opposite(hand));
            var storage = new CellStorage(cell);
            if (other.is(Items.REDSTONE)) {
                int requested = player.isShiftKeyDown() ? Math.min(other.getCount(), RATE / MANUAL_FE) : 1;
                int doses = storage.receiveEnergy(requested * MANUAL_FE, true) / MANUAL_FE;
                if (doses == 0) {
                    if (!level.isClientSide) player.displayClientMessage(text("no_room", MANUAL_FE), true);
                    return InteractionResultHolder.fail(cell);
                }
                if (!level.isClientSide) {
                    int stored = storage.receiveEnergy(doses * MANUAL_FE, false);
                    other.consume(doses, player);
                    player.displayClientMessage(text("charged", stored, storage.getEnergyStored(), CAPACITY), true);
                }
            } else {
                var destination = other.getCapability(Capabilities.EnergyStorage.ITEM);
                if (destination == null || !destination.canReceive()) return InteractionResultHolder.pass(cell);
                int available = storage.extractEnergy(RATE, true);
                int accepted = Math.clamp(destination.receiveEnergy(available, true), 0, available);
                if (!level.isClientSide && accepted > 0) {
                    int moved = storage.extractEnergy(Math.clamp(destination.receiveEnergy(accepted, false), 0, accepted), false);
                    player.displayClientMessage(text("transferred", moved, storage.getEnergyStored(), CAPACITY), true);
                }
            }
            return InteractionResultHolder.sidedSuccess(cell, level.isClientSide);
        }
    }

    private record CellStorage(ItemStack stack) implements IEnergyStorage {
        @Override public int receiveEnergy(int max, boolean simulate) {
            int amount = Math.clamp(max, 0, Math.min(RATE, CAPACITY - getEnergyStored()));
            if (!simulate && amount > 0) stack.set(CHARGE.get(), getEnergyStored() + amount);
            return amount;
        }
        @Override public int extractEnergy(int max, boolean simulate) {
            int amount = Math.clamp(max, 0, Math.min(RATE, getEnergyStored()));
            if (!simulate && amount > 0) stack.set(CHARGE.get(), getEnergyStored() - amount);
            return amount;
        }
        @Override public int getEnergyStored() { return stack.getOrDefault(CHARGE.get(), 0); }
        @Override public int getMaxEnergyStored() { return CAPACITY; }
        @Override public boolean canExtract() { return true; }
        @Override public boolean canReceive() { return true; }
    }

    private static Trait trait(ItemStack stack) {
        var stamp = stack.get(STAMP.get());
        return stamp != null && EquipmentContent.isWorkingGear(stack) && EquipmentContent.gearMaterials(stack).contains(stamp.material)
                ? stamp.trait : Trait.NONE;
    }

    @SubscribeEvent
    public static void durabilityTrait(ItemAttributeModifierEvent event) {
        if (trait(event.getItemStack()) == Trait.HARDENED) {
            var kind = EquipmentContent.gearKind(event.getItemStack());
            if (!kind.isPlateArmor() && !kind.isRanged() && !kind.isShield()) {
                event.addModifier(Attributes.ATTACK_DAMAGE, new AttributeModifier(id("hardened"), 0.5,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
            }
        }
    }

    @SubscribeEvent
    public static void poweredTool(PlayerEvent.BreakSpeed event) {
        var stack = event.getEntity().getMainHandItem();
        if (trait(stack) == Trait.CONDUCTIVE) {
            var storage = stack.getCapability(Capabilities.EnergyStorage.ITEM);
            if (storage != null && storage.getEnergyStored() > 0) event.setNewSpeed(event.getNewSpeed() * 1.1F);
        }
    }

    private static List<Component> information(ItemStack stack) {
        if (stack.is(CELL.get())) return List.of(text("charge", new CellStorage(stack).getEnergyStored(), CAPACITY), text("cell_use"));
        if (stack.is(ANALYZER.get())) return reference(id("material_analyzer"));
        var trait = trait(stack);
        return trait == Trait.NONE ? List.of() : List.of(text("trait." + trait.getSerializedName()));
    }

    private static List<Component> reference(ResourceLocation item) {
        if (id("flux_cell").equals(item)) return List.of(text("cell_use"));
        if (id("material_analyzer").equals(item)) return List.of(text("analyzer_use"));
        return List.of();
    }
}
