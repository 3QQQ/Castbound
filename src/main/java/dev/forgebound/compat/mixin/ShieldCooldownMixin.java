package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.DefenseCombat;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Player.class)
abstract class ShieldCooldownMixin {
    @ModifyArg(method = "disableShield", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemCooldowns;addCooldown(Lnet/minecraft/world/item/Item;I)V"), index = 1, require = 1)
    private int forgebound$applyShieldRecovery(int duration) {
        return DefenseCombat.shieldDisableCooldown((Player) (Object) this, duration);
    }
}
