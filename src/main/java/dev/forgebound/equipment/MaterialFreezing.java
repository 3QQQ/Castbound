package dev.forgebound.equipment;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

final class MaterialFreezing {
    private MaterialFreezing() {}

    static boolean apply(LivingEntity target,TriggeredMaterialTraits.Applied action) {
        if (!target.isAlive() || !target.canFreeze()) return false;
        int minimum = Math.min(12000,action.durationTicks());
        int maximum = action.rule().freezeDurationUpperBound(minimum);
        int extra = minimum == maximum ? minimum : minimum+target.getRandom().nextInt(maximum-minimum+1);
        int frozen = target.getTicksRequiredToFreeze()+extra;
        if (frozen <= target.getTicksFrozen()) return false;
        target.setTicksFrozen(frozen);
        return true;
    }

    static boolean counter(ServerPlayer defender,LivingEntity attacker,ItemStack gear,TriggeredMaterialTraits.Applied action) {
        var rule = action.rule();
        double chance = action.resolvedChance().orElseGet(() -> rule.counterFreezeChance(action.rank()));
        if (defender.hasInfiniteMaterials() || !EquipmentActions.canAffect(defender,attacker)
                || !attacker.canFreeze() || !EquipmentContent.isWorkingGear(gear)
                || !MaterialLuck.roll(defender,chance)
                || !apply(attacker,action)) return false;
        EquipmentWear.apply(gear,defender,rule.combat().freezing().durability());
        return true;
    }
}
