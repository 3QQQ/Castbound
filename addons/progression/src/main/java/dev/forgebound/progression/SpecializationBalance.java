package dev.forgebound.progression;

import dev.forgebound.arsenal.Arsenal;
import dev.forgebound.equipment.EquipmentActions;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** Bound the training layer separately from the equipment's already calculated stats and traits. */
final class SpecializationBalance {
    private static final ResourceLocation DISCIPLINE=ResourceLocation.parse("forgebound_arsenal:discipline");
    private SpecializationBalance() {}

    private static boolean trained(ItemStack item,String discipline) {
        if(!EquipmentContent.isWorkingGear(item))return false;
        var type=BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(DISCIPLINE).orElse(null);
        return type!=null && item.get(type) instanceof StringRepresentable value
                && value.getSerializedName().equals(discipline);
    }

    static double arsenalOffense(ItemStack weapon,boolean ranged) {
        try {
            return Arsenal.offenseBonus(weapon,ranged);
        } catch(NoSuchMethodError olderCore){
            return trained(weapon,ranged?"marksman":"duelist")?.12:0;
        }
    }

    static double arsenalDefense(LivingEntity wearer) {
        try{
            return Arsenal.defenseBonus(wearer);
        }catch(NoSuchMethodError olderCore){
            return EquipmentActions.armor(wearer).anyMatch(s->trained(s,"bulwark"))?.10:0;
        }
    }

    static double offense(ItemStack weapon,boolean ranged,double wanted) {
        double base=arsenalOffense(weapon,ranged);
        return Math.clamp((1+Progression.FOCUS.offenseBudget.get()/100)/(1+base)-1,0,Math.max(0,wanted));
    }

    static double defense(LivingEntity wearer,double wanted) {
        double base=arsenalDefense(wearer);
        return Math.clamp(1-(1-Progression.FOCUS.defenseBudget.get()/100)/(1-base),0,Math.max(0,wanted));
    }

    static int drawReduction(ItemStack gear,LivingEntity user,int requested) {
        int ticks;
        try {ticks=EquipmentContent.rangedDrawTicks(gear,user);}
        catch(NoSuchMethodError earlierCore) {return Math.min(1,requested);}
        return Math.min(Math.max(0,requested),Math.max(0,ticks/4));
    }
}
