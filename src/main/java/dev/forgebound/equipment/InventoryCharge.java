package dev.forgebound.equipment;

import dev.forgebound.material.TraitAction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.Optional;

/** Routes energy from a confirmed tool action to the first other item able to accept it. */
final class InventoryCharge {
    private InventoryCharge() {}

    static void onUse(ServerPlayer player, ItemStack tool) {
        int amount = TriggeredMaterialTraits.select(player,tool,TraitAction.Trigger.USE).stream()
                .filter(action -> action.rule().kind() == TraitAction.Kind.INVENTORY_CHARGE)
                .mapToInt(action -> (int)action.amount()).sum();
        if (amount == 0) return;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (slot != inventory.selected && receive(inventory.getItem(slot),tool,amount)) {
                inventory.setChanged();
                return;
            }
        }
        var accessories = CuriosAccess.equipped(player);
        if (accessories == null) return;
        for (int slot = 0; slot < accessories.getSlots(); slot++) {
            if (receive(accessories.getStackInSlot(slot),tool,amount)) return;
        }
    }

    private static boolean receive(ItemStack target, ItemStack tool, int amount) {
        if (target.isEmpty() || target == tool) return false;
        var storage = target.getCapability(Capabilities.EnergyStorage.ITEM);
        return storage != null && storage.canReceive() && storage.receiveEnergy(amount,false) > 0;
    }

    private record CuriosAccess(Method inventory, Method equipped) {
        private static final CuriosAccess API = load();

        private static CuriosAccess load() {
            if (!ModList.get().isLoaded("curios")) return null;
            try {
                var api = Class.forName("top.theillusivec4.curios.api.CuriosApi");
                var handler = Class.forName("top.theillusivec4.curios.api.type.capability.ICuriosItemHandler");
                return new CuriosAccess(api.getMethod("getCuriosInventory",LivingEntity.class),handler.getMethod("getEquippedCurios"));
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }

        private static IItemHandler equipped(ServerPlayer player) {
            if (API == null) return null;
            try {
                var inventory = (Optional<?>)API.inventory.invoke(null,player);
                return inventory.isPresent() ? (IItemHandler)API.equipped.invoke(inventory.get()) : null;
            } catch (ReflectiveOperationException unavailable) {
                return null;
            }
        }
    }
}
