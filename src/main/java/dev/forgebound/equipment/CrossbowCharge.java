package dev.forgebound.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/** Charge belongs to the bolt currently loaded in a crossbow. */
public final class CrossbowCharge {
    private CrossbowCharge() {}

    static boolean loaded(ItemStack stack) {
        return !stack.getOrDefault(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.EMPTY).isEmpty();
    }

    static int points(ItemStack stack) {
        return loaded(stack) ? Math.min(RangedTraitEffects.get(stack).warCapacity(),
                stack.getOrDefault(EquipmentContent.WAR_CHARGE_POINTS.get(),0)) : 0;
    }

    static double velocityFactor(ItemStack stack) {
        return 1 + points(stack) * RangedTraitEffects.get(stack).warRate();
    }

    static void load(LivingEntity shooter, ItemStack stack, ItemStack bolt) {
        clear(stack);
        stack.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(bolt));
        if (apothicEnchanting()) ApothicCrossbow.load(shooter, stack);
    }

    static void fired(ServerLevel level, ItemStack stack) {
        stack.remove(DataComponents.CHARGED_PROJECTILES);
        clear(stack);
        if (apothicEnchanting()) ApothicCrossbow.reload(level, stack);
    }

    static void unload(ItemStack stack) {
        stack.remove(DataComponents.CHARGED_PROJECTILES);
        clear(stack);
        if (apothicEnchanting()) ApothicCrossbow.clear(stack);
    }

    static void markShot(AbstractArrow projectile, ItemStack weapon) {
        if (apothicEnchanting()) ApothicCrossbow.markShot(projectile, weapon);
    }

    private static boolean apothicEnchanting() { return ModList.get().isLoaded("apothic_enchanting"); }

    private static void clear(ItemStack stack) { stack.remove(EquipmentContent.WAR_CHARGE_POINTS.get()); }

    public static void recordBreak(ServerPlayer player,ItemStack stack,BlockPos pos,BlockState broken) {
        if (player.hasInfiniteMaterials() || EquipmentContent.gearKind(stack) != ToolKind.CROSSBOW
                || !EquipmentContent.isWorkingGear(stack) || !loaded(stack) || broken.getDestroySpeed(player.level(),pos) <= 0) return;
        EquipmentTraitStats.refresh(player.serverLevel(),stack);
        int capacity = RangedTraitEffects.get(stack).warCapacity();
        int previous = points(stack);
        if (previous < capacity) stack.set(EquipmentContent.WAR_CHARGE_POINTS.get(),previous+1);
    }
}
