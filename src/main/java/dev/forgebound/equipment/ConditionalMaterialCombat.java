package dev.forgebound.equipment;

import dev.forgebound.material.TraitAction;
import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.ForgeboundApi;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;

import java.util.Map;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class ConditionalMaterialCombat {
    static final ResourceLocation ARCANE = EquipmentContent.id("arcane"), POWER = EquipmentContent.id("naquadah"),
            QUANTUM = EquipmentContent.id("quantum");
    private static final ResourceLocation FIRE = EquipmentContent.id("fire");
    private static final TagKey<DamageType> SPELL = TagKey.create(Registries.DAMAGE_TYPE, EquipmentContent.id("spell"));
    private static final String CAST_BONUS = "ForgeboundSpellBonus", SHOT_BONUS = "ForgeboundPoweredShot", SHOT_PIERCE = "ForgeboundShieldPierce";
    private static final String FIERY_SHOT = "ForgeboundBurningShot", CARRIED_POWER = "ForgeboundCarriedPower";
    private static final String CARRIED_BONUS = "ForgeboundCarriedPowerBonus";

    private ConditionalMaterialCombat() {}

    private static double spellFocus(ServerPlayer player) {
        return Math.max(heldDamage(player,player.getMainHandItem(),TraitAction.Kind.SPELL_DAMAGE,ARCANE,"spell_damage_bonus"),
                heldDamage(player,player.getOffhandItem(),TraitAction.Kind.SPELL_DAMAGE,ARCANE,"spell_damage_bonus"));
    }

    private static double heldDamage(ServerPlayer player, ItemStack gear, TraitAction.Kind kind, ResourceLocation legacy, String stat) {
        return Math.max(TriggeredMaterialTraits.conditionalDamage(player,gear,kind),StockTraits.effect(player,gear,legacy,stat));
    }

    @SubscribeEvent public static void cast(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || event.loadedFromDisk() || !(event.getEntity() instanceof Projectile projectile)
                || !(projectile.getOwner() instanceof ServerPlayer player)) return;
        if (!player.hasInfiniteMaterials()) {
            double bonus = spellFocus(player);
            if (bonus > 0) projectile.getPersistentData().putDouble(CAST_BONUS, bonus);
        }
        if (!(projectile instanceof ModularProjectile) && projectile instanceof ItemSupplier carrier
                && EquipmentContent.gearKind(carrier.getItem()) == ToolKind.DAGGER) {
            TriggeredMaterialTraits.launch(player,ItemStack.EMPTY,carrier.getItem(),projectile);
        }
    }

    @SubscribeEvent public static void launch(GearShotEvent event) {
        if (!(event.player() instanceof ServerPlayer player)) return;
        var launcher = event.gear();
        var projectile = event.projectile();
        var ammo = projectile instanceof ItemSupplier carrier ? carrier.getItem() : event.ammunition();
        if (projectile instanceof ModularProjectile thrown && !thrown.carriedGear() && thrown.thrownByHand(launcher)) {
            launcher = ItemStack.EMPTY;
        }
        TriggeredMaterialTraits.launch(player, launcher, ammo, projectile);
    }

    static void captureLaunchEffects(ServerPlayer player, Projectile projectile, ItemStack launcher, ItemStack ammo,
                                     Map<ResourceLocation,Integer> launcherTraits, Map<ResourceLocation,Integer> ammoTraits,
                                     double shieldChance) {
        var level = player.serverLevel();
        var data = projectile.getPersistentData();
        double launcherChance = EquipmentContent.isWorkingGear(launcher) ? StockTraits.effect(level, launcher, QUANTUM,
                "shield_pierce_chance", launcherTraits.getOrDefault(QUANTUM, 0)) : 0;
        double ammoChance = EquipmentContent.isWorkingGear(ammo) ? StockTraits.effect(level, ammo, QUANTUM,
                "shield_pierce_chance", ammoTraits.getOrDefault(QUANTUM, 0)) : 0;
        recordPositive(data, SHOT_PIERCE, Math.max(shieldChance,Math.max(launcherChance, ammoChance)));

        double burning = 0;
        if (player.isOnFire()) {
            burning = Math.max(StockTraits.effect(player, launcher, FIRE, "burning_attacker_damage"),
                    StockTraits.effect(player, ammo, FIRE, "burning_attacker_damage"));
        }
        recordPositive(data, FIERY_SHOT, burning);

        // Carried equipment pays its own wear on impact, including equipment fired by a launcher.
        var carried = projectile instanceof ModularProjectile thrown && thrown.carriesEquipment()
                ? thrown.carriedItem() : ItemStack.EMPTY;
        var kind = EquipmentContent.gearKind(launcher);
        double launcherPower = kind != null && kind.isLauncher() ? paidPower(player, launcher) : 0;
        double carriedPower = paidPower(player, carried);
        if (launcherPower == 0 && carriedPower > 0) {
            recordPositive(data, SHOT_BONUS, carriedPower);
            data.putBoolean(CARRIED_POWER, true);
            data.remove(CARRIED_BONUS);
        } else {
            recordPositive(data, SHOT_BONUS, launcherPower);
            data.remove(CARRIED_POWER);
            recordPositive(data, CARRIED_BONUS, carriedPower);
        }
    }

    static boolean supportsPower(ToolKind kind) {
        return kind != null && !kind.hasReserve() && !kind.isPlateArmor() && !kind.isShield();
    }

    private static double paidPower(ServerPlayer player, ItemStack gear) {
        double power = heldDamage(player, gear, TraitAction.Kind.POWERED_DAMAGE, POWER, "powered_damage_bonus");
        return power > 0 && FluxUpgrade.canPowerHit(gear, player) ? power : 0;
    }

    private static double projectilePower(ServerPlayer player, Projectile projectile) {
        var data = projectile.getPersistentData();
        boolean carriedOnly = data.getBoolean(CARRIED_POWER);
        double launcherPower = carriedOnly ? 0 : data.getDouble(SHOT_BONUS);
        double carriedPower = carriedOnly ? data.getDouble(SHOT_BONUS) : data.getDouble(CARRIED_BONUS);
        if (carriedPower > launcherPower && projectile instanceof ModularProjectile thrown
                && FluxUpgrade.canPowerHit(thrown.carriedItem(), player)) return carriedPower;
        return launcherPower;
    }

    private static void recordPositive(CompoundTag data, String key, double value) {
        if (value > 0) data.putDouble(key, value);
        else data.remove(key);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void damage(LivingIncomingDamageEvent event) {
        var source = event.getSource();
        if (event.getAmount() <= 0 || !(source.getEntity() instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return;
        var attack = EquipmentActions.playerAttack(source);
        if (source.getDirectEntity() instanceof ModularFishingHook && attack == null) return;
        var targetDamage = attack == null ? TriggeredMaterialTraits.TargetDamage.NONE
                : TriggeredMaterialTraits.targetDamage(player,attack,event.getEntity());
        double bonus = targetDamage.multiplier();
        double pierce = attack == null ? 0 : TriggeredMaterialTraits.armorPierce(player,attack);
        if (source.getDirectEntity() instanceof Projectile projectile) {
            var data = projectile.getPersistentData();
            bonus += TriggeredMaterialTraits.shotDamage(projectile);
            double burning = data.getDouble(FIERY_SHOT);
            if (burning > 0) event.setAmount(event.getAmount() + (float)burning);
            if (source.is(SPELL)) bonus += data.getDouble(CAST_BONUS);
            bonus += projectilePower(player, projectile);
        } else if (source.getDirectEntity() == player) {
            if (source.is(SPELL)) bonus += spellFocus(player);
            if (attack != null && !attack.gear().isEmpty()) {
                var levels = ForgeboundApi.traitLevels(player.serverLevel(), attack.gear());
                bonus += TriggeredMaterialTraits.bonus(player, levels,
                        dev.forgebound.material.TraitAction.Kind.DAMAGE, player.blockPosition(), null, attack.gear());
                bonus += paidPower(player, attack.gear());
            }
        }
        if (bonus != 0 || targetDamage.flat() > 0) {
            event.setAmount((float)(event.getAmount() * (1 + Math.max(-.75,bonus)) + targetDamage.flat()));
        }
        if (pierce > 0) {
            float armorFraction = (float)Math.max(0, 1 - pierce);
            event.addReductionModifier(Reduction.ARMOR, (hit, reduction) -> reduction * armorFraction);
        }
    }

    @SubscribeEvent public static void contact(LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0) return;
        var attack = EquipmentActions.playerAttack(event.getSource());
        if (attack != null && attack.attacker() instanceof ServerPlayer player && !player.hasInfiniteMaterials()) {
            TriggeredMaterialTraits.hit(player, attack, event.getEntity(),event.getNewDamage());
            if (!attack.ranged() && event.getEntity() != player) {
                InventoryCharge.onUse(player,attack.gear());
                MaterialRewardTraits.meleeRewards(player, attack.gear(), event.getEntity());
            }
            MaterialStrikeTraits.afterDamage(player,attack,event.getEntity());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void shield(LivingShieldBlockEvent event) {
        if (!event.getBlocked() || event.getBlockedDamage() <= 0) return;
        var attack = EquipmentActions.playerAttack(event.getDamageSource());
        if (attack == null || !(attack.attacker() instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return;
        double chance = attack.ranged() ? attack.projectile().getPersistentData().getDouble(SHOT_PIERCE)
                : Math.max(TriggeredMaterialTraits.attackChance(player,attack.gear(),TraitAction.Kind.SHIELD_PIERCE),
                        StockTraits.effect(player, attack.gear(), QUANTUM, "shield_pierce_chance"));
        if (chance <= 0 || !MaterialLuck.roll(player.getRandom(),chance,MaterialLuck.attack(player,attack.projectile()))) return;
        event.setBlocked(false);
        event.setShieldDamage(0);
        var damage = event.getDamageContainer();
        for (var layer : java.util.List.of(Reduction.ARMOR, Reduction.ENCHANTMENTS, Reduction.MOB_EFFECTS, Reduction.INNATE_RESISTANCE)) {
            damage.addModifier(layer, (hit, reduction) -> 0F);
        }
    }

    @SubscribeEvent public static void fall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return;
        double reduction = StockTraits.wornReduction(player,TraitAction.WornChannel.FALL);
        if (reduction > 0) event.setDamageMultiplier((float)(event.getDamageMultiplier() * (1 - reduction)));
    }
}
