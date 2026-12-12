package dev.forgebound.equipment;

import dev.shadowsoffire.apothic_enchanting.Ench;
import dev.shadowsoffire.apothic_enchanting.enchantments.CrescendoHooks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;

final class ApothicCrossbow {
    private ApothicCrossbow() {}

    static void load(LivingEntity shooter, ItemStack weapon) {
        clear(weapon);
        CrescendoHooks.prepareCrescendoShots(shooter, weapon);
        var spare = weapon.get(Ench.Components.CRESCENDO_PROJECTILES);
        if (spare != null && spare.getItems().stream().anyMatch(item -> item.has(EquipmentContent.PROJECTILE_DOSE.get()))) {
            // The paid coating belongs to the shot that was physically loaded.
            weapon.set(Ench.Components.CRESCENDO_PROJECTILES, ChargedProjectiles.of(spare.getItems().stream().map(item -> {
                var copy = item.copy();
                copy.remove(EquipmentContent.PROJECTILE_DOSE.get());
                return copy;
            }).toList()));
        }
    }

    static void reload(ServerLevel level, ItemStack weapon) {
        var spare = weapon.get(Ench.Components.CRESCENDO_PROJECTILES);
        if (spare == null || spare.isEmpty()) clear(weapon);
        else CrescendoHooks.reloadFromCrescendoCharge(level, weapon);
    }

    static void clear(ItemStack weapon) {
        weapon.remove(Ench.Components.CRESCENDO_SHOTS);
        weapon.remove(Ench.Components.CRESCENDO_PROJECTILES);
    }

    static void markShot(AbstractArrow projectile, ItemStack weapon) {
        CrescendoHooks.markGeneratedArrows(projectile, weapon);
    }
}
