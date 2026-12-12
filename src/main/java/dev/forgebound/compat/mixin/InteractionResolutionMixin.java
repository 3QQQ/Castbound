package dev.forgebound.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.equipment.MaterialBlink;
import dev.forgebound.equipment.ResolvedBlockUseEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CommonHooks.class, remap = false)
abstract class InteractionResolutionMixin {
    @Inject(method = "onRightClickBlock", at = @At("RETURN"), require = 1)
    private static void forgebound$useAfterApproval(Player player,InteractionHand hand,BlockPos pos,BlockHitResult hit,
                                                        CallbackInfoReturnable<PlayerInteractEvent.RightClickBlock> callback) {
        var interaction = callback.getReturnValue();
        if (player instanceof ServerPlayer && !player.isSpectator() && !interaction.isCanceled()
                && interaction.getUseItem()!=TriState.FALSE && interaction.getUseBlock()!=TriState.FALSE
                && !interaction.getItemStack().isEmpty()) {
            NeoForge.EVENT_BUS.post(new ResolvedBlockUseEvent(interaction));
        }
    }

    @WrapOperation(method = "onItemRightClick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;"),
            require = 1)
    private static Event forgebound$itemUseAfterApproval(IEventBus bus, Event event, Operation<Event> post) {
        var interaction = (PlayerInteractEvent.RightClickItem) event;
        var held = interaction.getItemStack();
        var resolved = post.call(bus, event);
        if (!interaction.isCanceled() && held == interaction.getItemStack()) {
            var result = MaterialBlink.use(interaction.getEntity(), interaction.getHand());
            if (result != InteractionResult.PASS) {
                interaction.setCancellationResult(result);
                interaction.setCanceled(true);
            }
        }
        return resolved;
    }
}
