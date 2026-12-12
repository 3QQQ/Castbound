package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.processing.RecipeSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Shares the current equipment's upgrade eligibility with both recipe viewer adapters. */
final class ModifierAvailability extends SimpleContainerData {
    private static final StreamCodec<io.netty.buffer.ByteBuf,Map<ResourceLocation,Integer>> OFFERS_CODEC =
            ByteBufCodecs.fromCodec(Codec.unboundedMap(ResourceLocation.CODEC, Codec.INT));
    private ItemStack basis = ItemStack.EMPTY;
    private RecipeSource source;
    private Set<ModifierRepairInputs.Stock> separateStock = Set.of();
    private Map<ResourceLocation,Integer> traits = Map.of();
    private Map<ResourceLocation,Integer> sent = Map.of();
    private ModifierRepairInputs repairInputs = ModifierRepairInputs.EMPTY;
    private ModifierRepairInputs sentRepairInputs = ModifierRepairInputs.EMPTY;
    private ModifierSeparateInputs separateInputs = ModifierSeparateInputs.EMPTY;
    private ModifierSeparateInputs sentSeparateInputs = ModifierSeparateInputs.EMPTY;
    private Optional<Component> servicePreview = Optional.empty();
    private Optional<Component> sentPreview = Optional.empty();

    ModifierAvailability() { super(ClassicModifiers.Configuration.IDS.size()); }

    void refresh(Player player, AssemblyMenu menu, ItemStack tool) {
        if (!(player instanceof ServerPlayer server)) return;
        var current = RecipeSource.current(server.serverLevel());
        var stock = liveStock(server,menu,tool);
        if (current != source || !ItemStack.matches(basis, tool) || !separateStock.equals(stock.keySet())) {
            var offers = ToolMaintenance.modifierOffers(server.serverLevel(),tool,List.copyOf(stock.values()));
            for (int i = 0; i < offers.classic().length; i++) set(i, offers.classic()[i]);
            traits = offers.traits();
            repairInputs = offers.repairInputs();
            separateInputs = offers.separateInputs();
            separateStock = Set.copyOf(stock.keySet());
            basis = tool.copy();
            source = current;
        }
        if (server.containerMenu != menu) return;
        if (server.connection.hasChannel(QualifiedOffers.TYPE)) {
            if (!sent.equals(traits) || !sentRepairInputs.matches(repairInputs) || !sentSeparateInputs.matches(separateInputs)) {
                PacketDistributor.sendToPlayer(server,new QualifiedOffers(menu.containerId,traits,repairInputs,separateInputs));
                sent = traits;
                sentRepairInputs = repairInputs;
                sentSeparateInputs = separateInputs;
            }
        } else if (server.connection.hasChannel(StockOffers.TYPE)) {
            if (!sent.equals(traits) || !sentRepairInputs.matches(repairInputs) || !sentSeparateInputs.matches(separateInputs)) {
                PacketDistributor.sendToPlayer(server,new StockOffers(menu.containerId,traits,repairInputs,separateInputs));
                sent = traits;
                sentRepairInputs = repairInputs;
                sentSeparateInputs = separateInputs;
            }
        } else if (server.connection.hasChannel(RepairOffers.TYPE)) {
            if (!sent.equals(traits) || !sentRepairInputs.matches(repairInputs)) {
                PacketDistributor.sendToPlayer(server,new RepairOffers(menu.containerId,traits,repairInputs));
                sent = traits;
                sentRepairInputs = repairInputs;
            }
        } else if (!sent.equals(traits) && server.connection.hasChannel(Update.TYPE)) {
            PacketDistributor.sendToPlayer(server, new Update(menu.containerId, traits));
            sent = traits;
        }
        if (!sentPreview.equals(servicePreview) && server.connection.hasChannel(Preview.TYPE)) {
            PacketDistributor.sendToPlayer(server,new Preview(menu.containerId,servicePreview));
            sentPreview = servicePreview;
        }
    }

    Optional<Component> servicePreview() { return servicePreview; }

    void setServicePreview(Optional<Component> preview) { servicePreview = preview; }

    private static Map<ModifierRepairInputs.Stock,ItemStack> liveStock(ServerPlayer player,AssemblyMenu menu,ItemStack tool) {
        if (!ToolMaintenance.canService(tool)) return Map.of();
        var catalog = ClassicModifierCatalog.current(player.serverLevel());
        var stock = new LinkedHashMap<ModifierRepairInputs.Stock,ItemStack>();
        collectStock(stock,menu.recipeSupplySlots(),catalog);
        collectStock(stock,menu.maintenancePayments(),catalog);
        return stock;
    }

    private static void collectStock(Map<ModifierRepairInputs.Stock,ItemStack> result,List<Slot> slots,ClassicModifierCatalog catalog) {
        for (var slot : slots) {
            var stack = slot.getItem();
            if (slot.isActive() && !stack.isEmpty() && (ToolPart.roleOf(stack) != null || catalog.acceptsStoredStock(stack)))
                result.putIfAbsent(new ModifierRepairInputs.Stock(stack),stack);
        }
    }

    boolean allows(BrowserRecipe recipe) {
        if (!separateInputs.allows(recipe)) return false;
        return recipe.modifierPayment().map(payment -> {
            int value = allowance(recipe.id(),payment);
            return value >= payment.units() || safeAlternate(recipe,value);
        }).orElse(true);
    }

    List<BrowserRecipe> paymentLayouts(BrowserRecipe recipe) {
        var layouts = separateInputs.paymentLayouts(recipe);
        return repairInputs.knows(recipe.id()) ? layouts.stream().flatMap(layout -> repairInputs.paymentLayouts(layout).stream()).toList() : layouts;
    }

    private boolean safeAlternate(BrowserRecipe recipe,int value) {
        if (value == blocked(WorkshopOperation.Status.REPAIR_FIRST))
            return repairInputs.knows(recipe.id()) && !repairInputs.canRepair(recipe);
        return value == blocked(WorkshopOperation.Status.MODIFIER_DONOR) && separateInputs.allowsSupplemental(recipe)
                && (!repairInputs.knows(recipe.id()) || !repairInputs.canRepair(recipe));
    }

    Optional<Component> warning(BrowserRecipe recipe) {
        return recipe.modifierPayment().flatMap(payment -> {
            int value = allowance(recipe.id(),payment);
            if (value == 0 || value >= payment.units() || safeAlternate(recipe,value)) {
                return separateInputs.allows(recipe) ? Optional.empty() : Optional.of(WorkshopOperation.Status.MODIFIER_DONOR.warning());
            }
            return Optional.of(value < 0 ? WorkshopOperation.Status.byId(-value - 1).warning()
                    : WorkshopOperation.progressLimit(value,payment.units()));
        });
    }

    private int allowance(ResourceLocation recipe,ClassicModifierRecipe.Payment payment) {
        var route = traits.get(recipeOffer(recipe));
        if (route != null) return route;
        var id = TraitUpgrades.id(payment.modifier());
        if (id != null) return traits.getOrDefault(id, blocked(WorkshopOperation.Status.MODIFIER_UNAVAILABLE));
        int index = ClassicModifiers.Configuration.IDS.indexOf(payment.modifier());
        return index < 0 ? blocked(WorkshopOperation.Status.MODIFIER_UNAVAILABLE) : get(index);
    }

    void setTraitOffers(Map<ResourceLocation,Integer> values,ModifierRepairInputs inputs,ModifierSeparateInputs separate) {
        traits = Map.copyOf(values);
        repairInputs = inputs;
        separateInputs = separate;
    }

    record Update(int container, Map<ResourceLocation,Integer> traits) implements CustomPacketPayload {
        static final Type<Update> TYPE = new Type<>(EquipmentContent.id("trait_upgrade_offers"));
        static final StreamCodec<RegistryFriendlyByteBuf, Update> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Update::container,
                OFFERS_CODEC, Update::traits, Update::new);

        @Override public Type<Update> type() { return TYPE; }
    }

    record RepairOffers(int container,Map<ResourceLocation,Integer> traits,ModifierRepairInputs inputs) implements CustomPacketPayload {
        static final Type<RepairOffers> TYPE = new Type<>(EquipmentContent.id("trait_upgrade_repair_inputs"));
        static final StreamCodec<RegistryFriendlyByteBuf,RepairOffers> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, RepairOffers::container,
                OFFERS_CODEC, RepairOffers::traits,
                ModifierRepairInputs.CODEC, RepairOffers::inputs, RepairOffers::new);

        @Override public Type<RepairOffers> type() { return TYPE; }
    }

    record StockOffers(int container,Map<ResourceLocation,Integer> traits,ModifierRepairInputs repairs,
                       ModifierSeparateInputs separate) implements CustomPacketPayload {
        static final Type<StockOffers> TYPE = new Type<>(EquipmentContent.id("trait_upgrade_stock_inputs"));
        static final StreamCodec<RegistryFriendlyByteBuf,StockOffers> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, StockOffers::container,
                OFFERS_CODEC, StockOffers::traits,
                ModifierRepairInputs.CODEC, StockOffers::repairs,
                ModifierSeparateInputs.CODEC, StockOffers::separate, StockOffers::new);

        @Override public Type<StockOffers> type() { return TYPE; }
    }

    record QualifiedOffers(int container,Map<ResourceLocation,Integer> traits,ModifierRepairInputs repairs,
                           ModifierSeparateInputs separate) implements CustomPacketPayload {
        static final Type<QualifiedOffers> TYPE = new Type<>(EquipmentContent.id("trait_upgrade_qualified_inputs"));
        static final StreamCodec<RegistryFriendlyByteBuf,QualifiedOffers> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, QualifiedOffers::container,
                OFFERS_CODEC, QualifiedOffers::traits,
                ModifierRepairInputs.CODEC, QualifiedOffers::repairs,
                ModifierSeparateInputs.QUALIFIED_CODEC, QualifiedOffers::separate, QualifiedOffers::new);

        @Override public Type<QualifiedOffers> type() { return TYPE; }
    }

    record Preview(int container, Optional<Component> description) implements CustomPacketPayload {
        static final Type<Preview> TYPE = new Type<>(EquipmentContent.id("workshop_service_preview"));
        static final StreamCodec<RegistryFriendlyByteBuf,Preview> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Preview::container,
                ByteBufCodecs.optional(ComponentSerialization.STREAM_CODEC),Preview::description,Preview::new);

        @Override public Type<Preview> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("10").optional();
        registrar.playToClient(Update.TYPE, Update.CODEC, (update, context) -> {
            receive(context.player().containerMenu,update.container(),update.traits(),ModifierRepairInputs.EMPTY);
        });
        registrar.playToClient(RepairOffers.TYPE,RepairOffers.CODEC,(update,context) ->
                receive(context.player().containerMenu,update.container(),update.traits(),update.inputs()));
        registrar.playToClient(StockOffers.TYPE,StockOffers.CODEC,(update,context) ->
                receive(context.player().containerMenu,update.container(),update.traits(),update.repairs(),update.separate()));
        registrar.playToClient(QualifiedOffers.TYPE,QualifiedOffers.CODEC,(update,context) ->
                receive(context.player().containerMenu,update.container(),update.traits(),update.repairs(),update.separate()));
        registrar.playToClient(Preview.TYPE,Preview.CODEC,(preview,context) -> {
            var menu = context.player().containerMenu;
            if (menu.containerId != preview.container()) return;
            if (menu instanceof AssemblyMenu assembly) assembly.setServicePreview(preview.description());
        });
    }

    private static void receive(AbstractContainerMenu menu,int container,Map<ResourceLocation,Integer> traits,ModifierRepairInputs inputs) {
        receive(menu,container,traits,inputs,ModifierSeparateInputs.EMPTY);
    }

    private static void receive(AbstractContainerMenu menu,int container,Map<ResourceLocation,Integer> traits,ModifierRepairInputs inputs,
                                ModifierSeparateInputs separate) {
        if (menu.containerId != container) return;
        if (menu instanceof AssemblyMenu assembly) assembly.setTraitUpgradeOffers(traits,inputs,separate);
    }

    static int blocked(WorkshopOperation.Status status) { return -status.ordinal() - 1; }

    static ResourceLocation recipeOffer(ResourceLocation recipe) {
        return EquipmentContent.id("recipe_offers/"+recipe.getNamespace()+"/"+recipe.getPath());
    }
}
