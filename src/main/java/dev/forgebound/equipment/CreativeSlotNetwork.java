package dev.forgebound.equipment;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Optional;
import java.util.function.Predicate;

/** Routes clicks from the creative inventory to the same service used by ordinary menus. */
final class CreativeSlotNetwork {
    static Predicate<Player> creativeInventoryOpen = player -> false;

    private CreativeSlotNetwork() {}

    record Request(int slot, CreativeSlotItem.Kind kind, ItemStack gear, boolean grant) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(EquipmentContent.id("creative_slot_request"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Request::slot,
                ByteBufCodecs.fromCodec(CreativeSlotItem.Kind.CODEC),Request::kind,
                ItemStack.STREAM_CODEC,Request::gear,
                ByteBufCodecs.BOOL,Request::grant,Request::new);
        @Override public Type<Request> type() { return TYPE; }
    }

    record Update(Request request,ItemStack output) implements CustomPacketPayload {
        static final Type<Update> TYPE = new Type<>(EquipmentContent.id("creative_slot_update"));
        static final StreamCodec<RegistryFriendlyByteBuf,Update> CODEC = StreamCodec.composite(
                Request.CODEC,Update::request,ItemStack.STREAM_CODEC,Update::output,Update::new);
        @Override public Type<Update> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Request.TYPE,Request.CODEC,(request,context) -> {
            if (context.player() instanceof ServerPlayer player) {
                process(player,request).ifPresent(update -> PacketDistributor.sendToPlayer(player,update));
            }
        }).playToClient(Update.TYPE,Update.CODEC,(update,context) -> {
            var player = context.player();
            if (player.isCreative() && creativeInventoryOpen.test(player)) applyUpdate(player,update);
        });
    }

    static void send(Player player,int slot,CreativeSlotItem.Kind kind,ItemStack gear,boolean grant) {
        if (player.isCreative() && creativeInventoryOpen.test(player) && inventorySlot(player.inventoryMenu,slot)) {
            PacketDistributor.sendToServer(new Request(slot,kind,gear.copy(),grant));
        }
    }

    static Optional<Update> process(ServerPlayer player,Request request) {
        var inventory = player.inventoryMenu;
        if (!player.isCreative() || player.containerMenu != inventory || !inventorySlot(inventory,request.slot())) return Optional.empty();
        var slot = inventory.getSlot(request.slot());
        if (!slot.mayPickup(player) || !ToolMaintenance.canService(request.gear())) return Optional.empty();
        var gear = request.gear();
        if (request.grant()) {
            gear = slot.getItem();
            if (!sameInput(player.level().registryAccess(),gear,request.gear()) || !slot.mayPlace(gear)) return Optional.empty();
        } else if (!tokenMatches(slot.getItem(),request.kind())) return Optional.empty();
        var result = CreativeSlotItem.change(player,request.kind(),gear,request.grant());
        if (result.isEmpty()) return Optional.empty();
        if (request.grant()) {
            if (!slot.mayPlace(result)) return Optional.empty();
            slot.setByPlayer(result);
            inventory.broadcastChanges();
        }
        return Optional.of(new Update(request,result));
    }

    static boolean applyUpdate(Player player,Update update) {
        var inventory = player.inventoryMenu;
        var request = update.request();
        if (!inventorySlot(inventory,request.slot())) return false;
        var slot = inventory.getSlot(request.slot());
        var regs = player.level().registryAccess();
        if (request.grant()) {
            if (!sameInput(regs,slot.getItem(),request.gear())) return false;
            slot.set(update.output());
        } else {
            if (!tokenMatches(slot.getItem(),request.kind()) || !sameInput(regs,inventory.getCarried(),request.gear())) return false;
            inventory.setCarried(update.output());
        }
        return true;
    }

    private static boolean inventorySlot(InventoryMenu menu,int index) {
        return index >= 5 && index < menu.slots.size();
    }

    private static boolean tokenMatches(ItemStack stack,CreativeSlotItem.Kind kind) {
        return stack.getItem() instanceof CreativeSlotItem && CreativeSlotItem.kind(stack) == kind;
    }

    private static boolean sameInput(RegistryAccess registries,ItemStack current,ItemStack expected) {
        return ItemStack.matches(current,expected) || !current.isEmpty() && !expected.isEmpty()
                && current.is(expected.getItem()) && current.getCount() == expected.getCount()
                && current.save(registries).equals(expected.save(registries));
    }
}
