package dev.forgebound.equipment;

import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

final class MaterialLuck {
    private static final String SHOT_LUCK = "ForgeboundMaterialLuck";
    private MaterialLuck() {}

    static double equipped(ServerPlayer player) {
        return EquippedMaterialTraits.active(player,TraitAction.Kind.LUCK,stack -> {
            var kind = EquipmentContent.gearKind(stack);
            return kind != null && !kind.hasReserve();
        }).mapToDouble(TriggeredMaterialTraits.Applied::equippedAmount).max().orElse(0);
    }

    static double stack(ServerLevel level, ItemStack gear) {
        if (!EquipmentContent.isWorkingGear(gear)) return 0;
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var parts = EquipmentContent.traitParts(gear);
        return stack(rules,gear,EquipmentActions.equipmentTraits(rules,gear,parts,false));
    }

    static double stack(MaterialTraits rules,ItemStack gear,Map<ResourceLocation,Integer> levels) {
        return TriggeredMaterialTraits.strongestEquippedAmount(rules,gear,levels,TraitAction.Kind.LUCK);
    }

    static void launch(ServerPlayer player,MaterialTraits rules,ItemStack launcher,Map<ResourceLocation,Integer> launcherLevels,
                       ItemStack ammo,Map<ResourceLocation,Integer> ammoLevels,Projectile projectile) {
        double sourceLuck = Math.max(stack(rules,launcher,launcherLevels),stack(rules,ammo,ammoLevels));
        double luck = Math.max(equipped(player),sourceLuck);
        if (luck > 0) projectile.getPersistentData().putDouble(SHOT_LUCK,luck);
    }

    static double attack(ServerPlayer player, Projectile projectile) {
        return projectile == null ? equipped(player) : Math.clamp(projectile.getPersistentData().getDouble(SHOT_LUCK),0,1);
    }

    static double chance(double baseline, double luck) {
        return baseline + luck*baseline*(1-baseline);
    }

    static boolean roll(ServerPlayer player, double probability) {
        return probability >= 1 || probability > 0 && roll(player.getRandom(),probability,equipped(player));
    }

    static boolean roll(RandomSource random, double probability, double luck) {
        return probability >= 1 || probability > 0 && random.nextDouble() < chance(probability,luck);
    }
}
