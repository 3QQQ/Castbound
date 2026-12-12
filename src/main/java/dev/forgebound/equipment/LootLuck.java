package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.enchanting.EnchantedEntityLootEvent;

import java.util.Map;

/** Applies worn and attack bonuses in the native loot table that consumes the enchantment level. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class LootLuck {
    private static final String SHOT_LUCK = "ForgeboundLootLuck";
    private static final String SHOT_LOOTING = "ForgeboundLootingLevel";

    private LootLuck() {}

    static void captureShot(ServerPlayer player, ItemStack launcher, ItemStack ammo, Projectile projectile) {
        var enchantment = looting(player);
        var data = projectile.getPersistentData();
        data.putInt(SHOT_LOOTING, Math.max(EnchantmentHelper.getItemEnchantmentLevel(enchantment,launcher),
                EnchantmentHelper.getItemEnchantmentLevel(enchantment,ammo)));
        if (player.hasInfiniteMaterials()) {
            int bonus = Math.max(MaterialUtilities.lootLuck(launcher),MaterialUtilities.lootLuck(ammo));
            if (bonus > 0) data.putInt(SHOT_LUCK,bonus);
            else data.remove(SHOT_LUCK);
        }
    }

    static void applyShotLuck(MaterialTraits rules,ItemStack launcher,Map<ResourceLocation,Integer> launcherLevels,
                              ItemStack ammo,Map<ResourceLocation,Integer> ammoLevels,Projectile projectile) {
        int bonus = (int)Math.max(TriggeredMaterialTraits.strongestEquippedAmount(rules,launcher,launcherLevels,TraitAction.Kind.LOOT_LUCK),
                TriggeredMaterialTraits.strongestEquippedAmount(rules,ammo,ammoLevels,TraitAction.Kind.LOOT_LUCK));
        var data = projectile.getPersistentData();
        if (bonus > 0) data.putInt(SHOT_LUCK,bonus);
        else data.remove(SHOT_LUCK);
    }

    public static int wornFortune(ItemStack tool,int nativeRank,Entity miner) {
        if (!(miner instanceof ServerPlayer player) || tool.isEmpty() || ToolHarvestModifiers.hasSilkTouch(tool,player)) return nativeRank;
        return addBonus(nativeRank,wornRank(player));
    }

    public static int offhandLooting(Holder<Enchantment> enchantment,int nativeRank,DamageSource source) {
        if (source == null || !(source.getEntity() instanceof LivingEntity attacker)) return nativeRank;
        var weapon = HandheldCombat.offhandFor(source).orElse(null);
        if (weapon == null) return nativeRank;
        return rankWithWeapon(enchantment,attacker,EnchantmentHelper.getItemEnchantmentLevel(enchantment,weapon));
    }

    public static int attackLooting(Holder<Enchantment> enchantment,int nativeRank,DamageSource source) {
        if (source != null && source.getEntity() instanceof ServerPlayer attacker
                && source.getDirectEntity() instanceof Projectile projectile) {
            var data = projectile.getPersistentData();
            if (data.contains(SHOT_LOOTING,Tag.TAG_INT)) {
                return rankWithWeapon(enchantment,attacker,Math.max(0,data.getInt(SHOT_LOOTING)));
            }
        }
        return offhandLooting(enchantment,nativeRank,source);
    }

    private static int rankWithWeapon(Holder<Enchantment> enchantment,LivingEntity attacker,int weaponRank) {
        int rank = enchantment.value().matchingSlot(EquipmentSlot.MAINHAND) ? weaponRank : 0;
        for (var slot : EquipmentSlot.values()) {
            if (slot == EquipmentSlot.MAINHAND || !enchantment.value().matchingSlot(slot)) continue;
            rank = Math.max(rank,EnchantmentHelper.getItemEnchantmentLevel(enchantment,attacker.getItemBySlot(slot)));
        }
        return rank;
    }

    static int effectiveLooting(DamageSource source) {
        if (!(source.getEntity() instanceof LivingEntity attacker)) return 0;
        var enchantment = looting(attacker);
        int rank = attackLooting(enchantment,EnchantmentHelper.getEnchantmentLevel(enchantment,attacker),source);
        return attacker instanceof ServerPlayer player ? addBonus(rank,killBonus(player,source)) : rank;
    }

    private static Holder<Enchantment> looting(LivingEntity attacker) {
        return attacker.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.LOOTING);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void entityDrops(EnchantedEntityLootEvent event) {
        var source = event.getDamageSource();
        if (!event.getEnchantment().is(Enchantments.LOOTING) || !(source.getEntity() instanceof ServerPlayer player)) return;
        int bonus = killBonus(player,source);
        if (bonus > 0) event.setEnchantmentLevel(addBonus(event.getEnchantmentLevel(),bonus));
    }

    private static int killBonus(ServerPlayer player,DamageSource source) {
        int bonus = wornRank(player);
        var attack = EquipmentActions.playerAttack(source);
        if (attack != null) {
            bonus += attack.ranged()
                    ? Math.clamp(attack.projectile().getPersistentData().getInt(SHOT_LUCK),0,TraitAction.MAX_LOOT_LUCK)
                    : MaterialUtilities.lootLuck(attack.gear());
        }
        return bonus;
    }

    private static int wornRank(ServerPlayer player) {
        return EquipmentActions.armor(player).mapToInt(MaterialUtilities::lootLuck).sum();
    }

    private static int addBonus(int nativeRank,int bonus) {
        return nativeRank >= TraitAction.MAX_LOOT_LUCK ? nativeRank : Math.min(TraitAction.MAX_LOOT_LUCK,nativeRank+bonus);
    }
}
