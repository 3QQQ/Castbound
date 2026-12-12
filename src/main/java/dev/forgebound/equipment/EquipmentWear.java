package dev.forgebound.equipment;

import dev.forgebound.api.v1.CoreApi;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Applies the shared enchantment, material and breakage rules to any modular equipment. */
public final class EquipmentWear {
    private EquipmentWear() {}

    static void apply(ItemStack stack, LivingEntity user, int amount) {
        if (user != null && user.level() instanceof ServerLevel level) apply(level, stack, user, amount);
    }

    public static boolean handleNativeWear(ServerLevel level, ItemStack stack, @Nullable LivingEntity user, int amount) {
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null || kind.hasReserve()) return false;
        if (amount < 0) {
            if ((user == null || !user.hasInfiniteMaterials()) && acceptsExternalRepair(stack) && stack.isDamageableItem()) {
                int before = stack.getDamageValue();
                if (before > 0) {
                    stack.setDamageValue(Math.max(0,before + amount));
                    finishExternalRepair(stack,before);
                }
            }
            return true;
        }
        apply(level, stack, user, amount);
        return true;
    }

    private static void apply(ServerLevel level, ItemStack stack, @Nullable LivingEntity user, int amount) {
        if (amount <= 0 || user != null && user.hasInfiniteMaterials() || !EquipmentContent.isWorkingGear(stack)) return;
        EquipmentTraitStats.refresh(level, stack);
        if (!stack.isDamageableItem()) return;
        var kind = EquipmentContent.gearKind(stack);
        if (user instanceof ServerPlayer player && GearStorage.limits(stack).smeltingUses() > 0)
            GearProcessing.advanceSmelting(player,stack);
        int strikeWear = user instanceof ServerPlayer player ? MaterialStrikeTraits.extraWear(player, stack) : 0;
        int limited = MaterialWearActions.limit(level, stack, (int) Math.min(Integer.MAX_VALUE, (long) amount + strikeWear));
        var random = user == null ? level.getRandom() : user.getRandom();
        int wear = CoreApi.reinforcedWear(level, stack, EnchantmentHelper.processDurabilityChange(level, stack, limited), random);
        if (user != null) {
            wear = MaterialWearActions.reduceWetWear(level,stack,wear,user);
            wear = MaterialWearActions.preserveForHolder(level,stack,wear,user);
        }
        wear = GearCoatings.absorb(level,stack,wear);
        if (wear <= 0 || !kind.isPlateArmor() && FluxUpgrade.payWear(level, stack, user, kind, wear)) return;

        int sharedWear = GearCoatings.shareWear(level,stack,user,wear);
        long next = (long) stack.getDamageValue() + wear + sharedWear;
        if (MaterialWearActions.beginCooling(level,stack,next)) {
            playBreakSound(level, user, 0.65F);
            return;
        }
        if (kind.isPlateArmor() ? next >= stack.getMaxDamage() : next > stack.getMaxDamage()) {
            markBroken(stack);
            stack.setDamageValue(stack.getMaxDamage() - (kind.isPlateArmor() ? 1 : 0));
            if (!kind.isPlateArmor()) playBreakSound(level, user, 1F);
        } else {
            stack.setDamageValue((int) next);
        }
        if (!kind.isPlateArmor() && user instanceof ServerPlayer player) {
            CriteriaTriggers.ITEM_DURABILITY_CHANGED.trigger(player, stack, stack.getDamageValue());
        }
    }

    static boolean acceptsExternalRepair(ItemStack stack) {
        var kind = EquipmentContent.gearKind(stack);
        return kind != null && !kind.hasReserve() && EquipmentContent.hasEquipmentBody(stack);
    }

    public static int automaticRepairRoom(ServerLevel level,ItemStack stack) {
        int wear = stack.getDamageValue();
        var kind = EquipmentContent.gearKind(stack);
        if (wear <= 0 || kind == null || !kind.hasReserve()) return wear;
        int rounds = stack.getMaxDamage()-wear;
        if (rounds <= 0) return 0;
        return Math.max(0,EquipmentStatMigration.ammunitionRestockLimit(level,stack,kind)-rounds);
    }

    static int restoreAutomatically(ServerLevel level, ItemStack stack, int requested) {
        int restored = Math.min(requested,automaticRepairRoom(level,stack));
        if (restored <= 0) return 0;
        stack.setDamageValue(stack.getDamageValue()-restored);
        return restored;
    }

    /** A paid external repair restores usability without counting as a workshop service. */
    public static void finishExternalRepair(ItemStack stack,int previousWear) {
        int wear = stack.getDamageValue();
        if (!acceptsExternalRepair(stack) || wear >= previousWear || wear >= stack.getMaxDamage()) return;
        var condition = PickaxeCondition.get(stack);
        if (condition.broken()) {
            stack.set(EquipmentContent.PICKAXE_CONDITION.get(),condition.repaired(0));
            stack.remove(EquipmentContent.MATERIAL_COOLING.get());
        }
    }

    public static boolean anvilMaterial(ServerLevel level,ItemStack base,ItemStack stock,BooleanSupplier vanilla) {
        if (!(base.getItem() instanceof TravelerArmorItem traveler)) return vanilla.getAsBoolean();
        var profile = traveler.profile(level,base);
        return profile != null && profile.repair().test(stock);
    }

    public static void finishAnvilRepair(ItemStack base,ItemStack result) {
        if (!result.isEmpty() && result.is(base.getItem())
                && Objects.equals(EquipmentContent.gearDefinition(base),EquipmentContent.gearDefinition(result))) {
            finishExternalRepair(result,base.getDamageValue());
        }
    }

    private static void playBreakSound(ServerLevel level, @Nullable LivingEntity user, float volume) {
        if (user != null) level.playSound(null, user.getX(), user.getY(), user.getZ(), SoundEvents.ITEM_BREAK,
                SoundSource.PLAYERS, volume, 1F);
    }

    static void markBroken(ItemStack stack) {
        var condition = PickaxeCondition.get(stack);
        stack.set(EquipmentContent.PICKAXE_CONDITION.get(), new PickaxeCondition(condition.repairCount(), true));
    }
}
