package dev.forgebound.equipment;

import dev.forgebound.api.v1.CoreApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Map;

/** Stores only the portion of each orb left for the player after vanilla item mending. */
public final class MendingMoss {
    public static final ResourceLocation EXPERIENCE = EquipmentContent.id("moss_xp");
    private static final Map<ResourceLocation,Integer> EXPERIENCE_COST = Map.of(EXPERIENCE,1);

    private MendingMoss() {}

    public static int capture(Player recipient,int experience) {
        if (!(recipient instanceof ServerPlayer player) || player.hasInfiniteMaterials() || experience <= 0) return experience;
        var rules = MaterialReload.traitRules(player.server.getResourceManager());
        int left = experience;
        for (var gear : player.getAllSlots()) {
            if (!equipped(player,gear)) continue;
            var moss = TriggeredMaterialTraits.select(player,gear,TraitAction.Trigger.TICK).stream()
                    .filter(action -> action.rule().kind() == TraitAction.Kind.MOSS_XP).toList();
            if (moss.isEmpty()) continue;
            var parts = EquipmentContent.traitParts(gear);
            int cap = moss.stream().mapToInt(action -> action.rule().mossCapacity(action.rank(),EquipmentActions.actionStat(
                            rules,gear,parts,action.id().orElseThrow(),action.rule().reserve().capacityStat())))
                    .max().orElse(0);
            int old = stored(gear);
            int accepted = Math.min(left,Math.max(0,cap-old));
            if (accepted > 0) {
                write(gear,old+accepted);
                left -= accepted;
                if (left == 0) break;
            }
        }
        return left;
    }

    static int stored(ItemStack gear) { return gear.getOrDefault(EquipmentContent.MOSS_XP.get(),0); }

    static void tick(ServerPlayer player,MaterialTraits rules) {
        long time = player.serverLevel().getGameTime();
        var inventory = player.getInventory();
        for (int slot=0; slot<Inventory.getSelectionSize(); slot++) repairStored(player,inventory.getItem(slot),time,false,rules);
        repairStored(player,player.getOffhandItem(),time,false,rules);
        for (var armor : player.getArmorSlots()) repairStored(player,armor,time,true,rules);
    }

    private static void repairStored(ServerPlayer player,ItemStack gear,long time,boolean worn,MaterialTraits rules) {
        int old = stored(gear);
        int wear = gear.getDamageValue();
        if (wear<=0 || (old<=0 && AttachedUpgradeItems.upgrades(gear).isEmpty()) || !MaterialWearActions.canRecover(gear)
                || worn != EquipmentContent.gearKind(gear).isPlateArmor()) return;
        var timing = RepairTiming.get(gear);
        var parts = EquipmentContent.traitParts(gear);
        int repair = 0;
        for (var action : TriggeredMaterialTraits.select(player,gear,TraitAction.Trigger.TICK)) {
            var rule = action.rule();
            if (rule.kind() != TraitAction.Kind.MOSS_XP) continue;
            var id = action.id().orElseThrow();
            int interval = rule.fittedInterval(EquipmentActions.actionStat(rules,gear,parts,id,rule.scope().intervalStat()));
            if (!RepairTiming.ready(time,timing.mossTick(),time,interval)) continue;
            var amount = EquipmentActions.actionStat(rules,gear,parts,id,rule.scope().amountStat());
            repair = Math.max(repair,MaterialWearActions.recoveryPoints(rule,action.rank(),amount));
        }
        if (repair <= 0) return;
        int restored = Math.min(EquipmentWear.automaticRepairRoom(player.serverLevel(),gear),repair);
        if (restored<=0 || (old<=0 && !payWithAttachment(player,gear,restored,rules))) return;
        int applied = EquipmentWear.restoreAutomatically(player.serverLevel(),gear,restored);
        if (old>0 && applied>0) write(gear,old-1);
        RepairTiming.get(gear).recordMoss(gear, time);
    }

    private static boolean payWithAttachment(ServerPlayer player,ItemStack gear,int restored,MaterialTraits rules) {
        var active = TraitUpgrades.activeLevels(rules,gear);
        for (var upgrade : AttachedUpgradeItems.upgrades(gear).stream().sorted().toList()) {
            if (active.containsKey(upgrade) && CoreApi.tryPayForRepair(upgrade,player,gear,restored,EXPERIENCE_COST)) return true;
        }
        return false;
    }

    private static boolean equipped(ServerPlayer player,ItemStack gear) {
        if (!EquipmentContent.isWorkingGear(gear)) return false;
        var kind = EquipmentContent.gearKind(gear);
        boolean held = gear == player.getMainHandItem() || gear == player.getOffhandItem();
        return held != kind.isPlateArmor();
    }

    private static void write(ItemStack gear,int experience) {
        var type = EquipmentContent.MOSS_XP.get();
        if (experience == 0) gear.remove(type);
        else gear.set(type,experience);
    }
}
