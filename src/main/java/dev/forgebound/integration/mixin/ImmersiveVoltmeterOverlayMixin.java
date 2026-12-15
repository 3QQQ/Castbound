package dev.forgebound.integration.mixin;

import dev.forgebound.integration.ImmersiveEquipment;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.client.ItemOverlayUtils",remap=false)
abstract class ImmersiveVoltmeterOverlayMixin {
    @Shadow
    private static void renderVoltmeterOverlay(GuiGraphics graphics,Player player,int width,int height) {
        throw new AssertionError();
    }

    @Inject(method="renderItemOverlays",at=@At("TAIL"),require=1)
    private static void forgebound$equipmentVoltmeter(GuiGraphics graphics,DeltaTracker delta,CallbackInfo callback) {
        var client = Minecraft.getInstance();
        if (client.player == null || !ImmersiveEquipment.needsVoltmeterOverlay(client.player)) return;
        var window = client.getWindow();
        renderVoltmeterOverlay(graphics,client.player,window.getGuiScaledWidth(),window.getGuiScaledHeight());
    }
}
