package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.AssemblyMenu;
import dev.forgebound.equipment.WorkshopCraftingMenu;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Use the menu's native state ID before committing a workshop result. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class WorkshopResultClickMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleContainerClick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;suppressRemoteUpdates()V"),
            cancellable = true, require = 1)
    private void forgebound$checkWorkshopResult(ServerboundContainerClickPacket packet, CallbackInfo callback) {
        int slot = packet.getSlotNum();
        int state = packet.getStateId();
        boolean accepted = switch (player.containerMenu) {
            case AssemblyMenu assembly when slot == AssemblyMenu.RESULT_SLOT -> assembly.acceptsResultClick(state);
            case WorkshopCraftingMenu crafting when slot == WorkshopCraftingMenu.RESULT_SLOT -> crafting.acceptsResultClick(state);
            default -> true;
        };
        if (!accepted) callback.cancel();
    }
}
