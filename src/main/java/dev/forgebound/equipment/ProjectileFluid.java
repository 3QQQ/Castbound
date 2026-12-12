package dev.forgebound.equipment;

import dev.forgebound.material.TraitAction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

final class ProjectileFluid {
    private ProjectileFluid() {}

    static ItemStack prepare(Player player,ItemStack stock) {
        var kind = EquipmentContent.gearKind(stock);
        if (kind == null || !TraitUpgradeDefinition.Target.PROJECTILE.supports(kind)) return stock;
        boolean retained = !kind.hasReserve() && stock.has(EquipmentContent.PROJECTILE_DOSE.get());
        if (!retained && !EquipmentTank.hasFluid(stock)) return stock;
        var round = stock.copyWithCount(1);
        if (kind.hasReserve()) round.remove(EquipmentContent.TANK_FLUID.get());
        if (!(player instanceof ServerPlayer owner) || player.hasInfiniteMaterials()
                || stock.has(DataComponents.INTANGIBLE_PROJECTILE)) {
            round.remove(EquipmentContent.PROJECTILE_DOSE.get());
            return round;
        }
        if (retained) return round;
        // A reserve pays from the carried stack. A dagger travels with its remaining contents.
        var supply = kind.hasReserve() ? stock : round;
        for (var action : TriggeredMaterialTraits.select(owner,supply,TraitAction.Trigger.EQUIPPED)) {
            if (action.rule().kind() != TraitAction.Kind.SMASHING) continue;
            var dose = EquipmentFluidEffects.draw(owner,supply,action);
            if (dose == null) continue;
            round.set(EquipmentContent.PROJECTILE_DOSE.get(),dose);
            return round;
        }
        return round;
    }

    static boolean returnDose(ItemStack stock,ItemStack round,FluidAction operation) {
        var dose = round.get(EquipmentContent.PROJECTILE_DOSE.get());
        if (dose == null) return true;
        return EquipmentTank.returnReserved(stock,dose.contents().copy(),dose.returnLimit(),operation);
    }

    static void returnToCarrier(ItemStack carrier) {
        var type = EquipmentContent.PROJECTILE_DOSE.get();
        var dose = carrier.get(type);
        if (dose == null) return;
        var batch = dose.contents().copy();
        var stored = carrier.getOrDefault(EquipmentContent.TANK_FLUID.get(),SimpleFluidContent.EMPTY);
        long before = (long)stored.getAmount() + batch.getAmount();
        if (before <= Integer.MAX_VALUE && EquipmentTank.returnReserved(carrier,batch,(int)before,FluidAction.EXECUTE)) carrier.remove(type);
    }

    static ItemStack unpack(ItemStack round) {
        var stack = round.copyWithCount(1);
        var dose = stack.remove(EquipmentContent.PROJECTILE_DOSE.get());
        if (dose != null) stack.set(EquipmentContent.TANK_FLUID.get(),dose.contents());
        return stack;
    }
}
