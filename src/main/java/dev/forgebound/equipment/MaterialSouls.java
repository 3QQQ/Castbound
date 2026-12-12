package dev.forgebound.equipment;

import dev.forgebound.material.TraitAction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class MaterialSouls {
    private MaterialSouls() {}

    static boolean collect(ServerPlayer player, ItemStack gear, List<TriggeredMaterialTraits.Applied> actions, double luck) {
        int collected = 0;
        int capacity = 0;
        var automatic = new ArrayList<TriggeredMaterialTraits.Applied>();
        for (var action : actions) {
            if (action.rule().kind() != TraitAction.Kind.SOUL_COLLECT) continue;
            var reserve = action.rule().reserve();
            capacity = Math.max(capacity,reserve.capacity());
            if (!action.rolls(player,luck)) continue;
            collected += (int)action.amount();
            if (reserve.repairBatch() > 0) automatic.add(action);
        }
        if (collected <= 0) return false;
        var type = EquipmentContent.MATERIAL_SOULS.get();
        int existing = gear.getOrDefault(type,0);
        int stored = Math.max(existing,Math.min(capacity,existing + collected));
        int damage = gear.getDamageValue();
        if (damage > 0 && !automatic.isEmpty()) {
            var ready = automatic.stream().filter(action -> action.rule().reserve().repairBatch() <= stored)
                    .max(Comparator.comparingInt(action -> restoration(action,damage))).orElse(null);
            if (ready != null) {
                gear.setDamageValue(damage - restoration(ready,damage));
                updateCount(gear,stored - ready.rule().reserve().repairBatch());
                return true;
            }
        }
        if (stored == existing) return false;
        updateCount(gear,stored);
        return true;
    }

    private static int restoration(TriggeredMaterialTraits.Applied action, int damage) {
        return Math.min(damage,action.rule().reserve().repairPoints() * action.rank());
    }

    private static void updateCount(ItemStack gear, int souls) {
        var type = EquipmentContent.MATERIAL_SOULS.get();
        if (souls == 0) gear.remove(type);
        else gear.set(type,souls);
    }

    static WorkshopOperation repair(ServerLevel level, ItemStack gear) {
        var type = EquipmentContent.MATERIAL_SOULS.get();
        int souls = gear.getOrDefault(type,0);
        int damage = gear.getDamageValue();
        if (souls <= 0 || damage <= 0 || EquipmentContent.gearKind(gear).hasReserve())
            return WorkshopOperation.blocked(WorkshopOperation.Status.INPUT);
        int restoration = 0;
        // A broken tool remains eligible for maintenance, even though it can't collect from combat.
        var traits = dev.forgebound.api.v1.ForgeboundApi.traitLevels(level,gear);
        var rules = dev.forgebound.material.MaterialReload.traitRules(level.getServer().getResourceManager());
        for (var entry : traits.entrySet()) {
            var rule = rules.action(entry.getKey()).orElse(null);
            if (rule != null && rule.kind() == TraitAction.Kind.SOUL_COLLECT && rule.reserve().repairBatch() == 0) {
                int rank = Math.min(entry.getValue(),rule.levelCap());
                restoration = Math.max(restoration,rule.reserve().repairPoints()*rank);
            }
        }
        if (restoration <= 0) return WorkshopOperation.blocked(WorkshopOperation.Status.INPUT);
        var output = gear.copy();
        restoration = Math.min(damage,restoration);
        output.setDamageValue(damage-restoration);
        updateCount(output,souls-1);
        output.set(EquipmentContent.PICKAXE_CONDITION.get(),PickaxeCondition.get(gear).repaired(0));
        output.remove(EquipmentContent.MATERIAL_COOLING.get());
        return new WorkshopOperation(output,ItemStack.EMPTY,WorkshopOperation.Status.READY,restoration);
    }
}
