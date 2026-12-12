package dev.forgebound.integration.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentActions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Lets the provider's normal soul exposure handler recognize an actual modular weapon hit. */
@Pseudo
@Mixin(targets = "com.sammy.malum.core.handlers.SoulDataHandler",remap = false)
abstract class MalumSoulExposureMixin {
    @Unique private static final ResourceLocation forgebound$soulReaping =
            ResourceLocation.fromNamespaceAndPath("forgebound_integration","soul_reaping");

    @WrapOperation(method = "exposeSoul",at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/tags/TagKey;)Z"),require = 0)
    private static boolean forgebound$exposeWithScythe(ItemStack stack,TagKey<Item> tag,Operation<Boolean> original,
                                                      LivingDamageEvent.Post event) {
        if (original.call(stack,tag)) return true;
        if (event.getNewDamage() <= 0) return false;
        var attack = EquipmentActions.playerAttack(event.getSource());
        if (attack == null || attack.ranged() || attack.gear().isEmpty()) return false;
        var player = (ServerPlayer)attack.attacker();
        return !player.hasInfiniteMaterials() && ForgeboundApi.traitLevels(player.serverLevel(),attack.gear()).containsKey(forgebound$soulReaping);
    }
}
