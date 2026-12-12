package dev.forgebound.equipment;

import dev.forgebound.compat.mixin.AttackStrengthAccess;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

public final class HandheldCombat {
    private record Offhand(DamageSource source,ItemStack gear) {}
    private record EquippedAttribute(Holder<Attribute> attribute,ResourceLocation id) {}
    private static final ThreadLocal<Offhand> STRIKE = new ThreadLocal<>();
    private static final Map<ServerPlayer,Long> PUNCH_READY = new WeakHashMap<>();
    private static final Map<ServerPlayer,Set<EquippedAttribute>> EQUIPPED_MAIN_HAND = new WeakHashMap<>();

    private HandheldCombat() {}

    public static Optional<ItemStack> offhandFor(DamageSource source) {
        var current = STRIKE.get();
        return current != null && current.source() == source ? Optional.of(current.gear()) : Optional.empty();
    }

    static double damageMultiplier(ServerPlayer player) {
        var main = player.getMainHandItem();
        var off = player.getOffhandItem();
        return EquipmentActions.meleeTool(main) && EquipmentActions.meleeTool(off)
                ? 1-MaterialUtilities.hands(off).dualPenalty() : 1;
    }

    static boolean strikeOffhand(ServerPlayer player) {
        if (!GearStorage.canInteract(player) || player.isUsingItem()) return false;
        var off = player.getOffhandItem();
        boolean punch = off.isEmpty();
        var equipment = punch ? player.getItemBySlot(EquipmentSlot.CHEST) : off;
        EquipmentTraitStats.refresh(player.serverLevel(),equipment);
        int cooldown = punch ? punchCooldown(equipment) : 0;
        long now = player.serverLevel().getServer().overworld().getGameTime();
        if (punch) {
            if (cooldown <= 0 || PUNCH_READY.getOrDefault(player,Long.MIN_VALUE) > now) return false;
        } else if (!canSwing(player,off)) return false;
        var target = ChargedGear.aimedTarget(player,player.entityInteractionRange());
        if (target == null || NeoForge.EVENT_BUS.post(new AttackEntityEvent(player,target)).isCanceled()) return false;
        if (!punch && (player.getOffhandItem() != off || off.getItem().onLeftClickEntity(off,player,target))) return false;
        if (punch && (!player.getOffhandItem().isEmpty() || player.getItemBySlot(EquipmentSlot.CHEST) != equipment
                || punchCooldown(equipment) == 0)) return false;
        if (!punch && !canSwing(player,off)) return false;
        MagneticEffect.prepareAttack(player,off,target,!punch);
        var source = player.damageSources().playerAttack(player);
        return withOffhand(source,off,() -> {
            if (punch) PUNCH_READY.put(player,now + cooldown);
            else player.resetAttackStrengthTicker();
            player.swing(InteractionHand.OFF_HAND,true);
            float damage = (float)handAttribute(player,off,Attributes.ATTACK_DAMAGE);
            if (!punch) damage = EnchantmentHelper.modifyDamage(player.serverLevel(),off,target,source,damage);
            if (target.hurt(source,damage)) {
                if (punch) EquipmentWear.apply(equipment,player,1);
                else {
                    knockback(player,off,target,source);
                    EnchantmentHelper.doPostAttackEffectsWithItemSource(player.serverLevel(),target,source,off);
                    off.getItem().postHurtEnemy(off,target,player);
                }
            }
            return true;
        });
    }

    static boolean hurtWithHand(ServerPlayer player,InteractionHand hand,ItemStack gear,LivingEntity target,float damage) {
        var source = player.damageSources().playerAttack(player);
        return hand == InteractionHand.MAIN_HAND ? target.hurt(source,damage)
                : withOffhand(source,gear,() -> target.hurt(source,damage));
    }

    private static boolean withOffhand(DamageSource source,ItemStack gear,BooleanSupplier attack) {
        var previous = STRIKE.get();
        STRIKE.set(new Offhand(source,gear));
        try {
            return attack.getAsBoolean();
        } finally {
            if (previous == null) STRIKE.remove();
            else STRIKE.set(previous);
        }
    }

    static int punchCooldown(ItemStack chest) {
        return EquipmentContent.gearKind(chest) == ToolKind.PLATE_CHESTPLATE ? MaterialUtilities.hands(chest).punchCooldown() : 0;
    }

    static OffhandCooldown.Mode offhandMode(Player player) {
        var off = player.getOffhandItem();
        if (EquipmentActions.meleeTool(off) && MaterialUtilities.hands(off).dualPenalty() > 0)
            return OffhandCooldown.Mode.WEAPON;
        if (off.isEmpty() && punchCooldown(player.getItemBySlot(EquipmentSlot.CHEST)) > 0)
            return OffhandCooldown.Mode.PUNCH;
        return OffhandCooldown.Mode.NONE;
    }

    static int attackTicks(Player player) { return ((AttackStrengthAccess)player).forgebound$attackStrengthTicks(); }

    static double weaponReadyTicks(ServerPlayer player,ItemStack off) {
        double speed = handAttribute(player,off,Attributes.ATTACK_SPEED);
        return speed > 0 ? (20 / speed) * OffhandCooldown.READY_FRACTION : Double.POSITIVE_INFINITY;
    }

    static long punchReadyAt(ServerPlayer player) { return PUNCH_READY.getOrDefault(player,Long.MIN_VALUE); }

    private static boolean canSwing(ServerPlayer player,ItemStack off) {
        if (player.getOffhandItem() != off || !EquipmentActions.meleeTool(off)
                || MaterialUtilities.hands(off).dualPenalty() <= 0) return false;
        return attackTicks(player) + .5 >= weaponReadyTicks(player,off);
    }

    private static void knockback(ServerPlayer player,ItemStack off,LivingEntity target,DamageSource source) {
        float base = (float)handAttribute(player,off,Attributes.ATTACK_KNOCKBACK);
        float strength = EnchantmentHelper.modifyKnockback(player.serverLevel(),off,target,source,base);
        if (player.isSprinting()) strength += 1;
        if (strength <= 0) return;
        float yaw = player.getYRot() * Mth.DEG_TO_RAD;
        target.knockback(strength * .5,Mth.sin(yaw),-Mth.cos(yaw));
        player.setDeltaMovement(player.getDeltaMovement().multiply(.6,1,.6));
        player.setSprinting(false);
    }

    static void mainHandChanged(ServerPlayer player,ItemStack held) {
        var keys = new HashSet<EquippedAttribute>();
        collectHandModifiers(held,keys);
        if (keys.isEmpty()) EQUIPPED_MAIN_HAND.remove(player);
        else EQUIPPED_MAIN_HAND.put(player,Set.copyOf(keys));
    }

    private static double handAttribute(ServerPlayer player,ItemStack weapon,Holder<Attribute> attribute) {
        var live = player.getAttribute(attribute);
        if (live == null) return attribute.value().getDefaultValue();
        // The held stack can change before vanilla has replaced the last equipment modifiers.
        var held = new HashSet<>(EQUIPPED_MAIN_HAND.getOrDefault(player,Set.of()));
        collectHandModifiers(player.getMainHandItem(),held);
        var projected = new AttributeInstance(attribute,ignored -> {});
        projected.setBaseValue(live.getBaseValue());
        for (var modifier : live.getModifiers()) {
            if (!held.contains(new EquippedAttribute(attribute,modifier.id()))) projected.addTransientModifier(modifier);
        }
        if (attribute.equals(Attributes.ATTACK_DAMAGE)) {
            projected.removeModifier(Item.BASE_ATTACK_DAMAGE_ID);
            equipConditional(player,weapon,projected,TraitAction.Channel.ATTACK,EquippedMaterialTraits.MAIN_HAND_ATTACK);
        } else if (attribute.equals(Attributes.ATTACK_SPEED)) {
            projected.removeModifier(Item.BASE_ATTACK_SPEED_ID);
            equipConditional(player,weapon,projected,TraitAction.Channel.ATTACK_SPEED,EquippedMaterialTraits.MAIN_HAND_ATTACK_SPEED);
        }
        weapon.forEachModifier(EquipmentSlot.MAINHAND,(key,modifier) -> {
            if (key.equals(attribute)) projected.addOrUpdateTransientModifier(modifier);
        });
        return projected.getValue();
    }

    private static void equipConditional(ServerPlayer player,ItemStack weapon,AttributeInstance projected,
                                         TraitAction.Channel channel,String modifier) {
        var id = EquipmentContent.id(modifier);
        var flatId = EquipmentContent.id(modifier + "/flat");
        projected.removeModifier(id);
        projected.removeModifier(flatId);
        var adjustment = EquippedMaterialTraits.adjustment(player, weapon, channel);
        if (adjustment.ratio() != 0) {
            projected.addTransientModifier(new AttributeModifier(id, adjustment.ratio(), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        if (adjustment.flat() != 0) {
            projected.addTransientModifier(new AttributeModifier(flatId, adjustment.flat(), AttributeModifier.Operation.ADD_VALUE));
        }
    }

    private static void collectHandModifiers(ItemStack held,Set<EquippedAttribute> destination) {
        held.forEachModifier(EquipmentSlot.MAINHAND,(attribute,modifier) -> {
            if (attribute.equals(Attributes.ATTACK_DAMAGE) || attribute.equals(Attributes.ATTACK_SPEED)
                    || attribute.equals(Attributes.ATTACK_KNOCKBACK)) destination.add(new EquippedAttribute(attribute,modifier.id()));
        });
    }

    static boolean throwHeld(ServerPlayer player) {
        if (!GearStorage.canInteract(player) || player.isUsingItem()) return false;
        var held = player.getMainHandItem();
        var level = player.serverLevel();
        EquipmentTraitStats.refresh(level,held);
        double speed = MaterialUtilities.hands(held).throwSpeed();
        if (!EquipmentActions.meleeTool(held) || speed <= 0) return false;
        var direction = Vec3.directionFromRotation(Math.max(-90,player.getXRot()-10),player.getYRot());
        if (!RangedUse.launchEquipment(level,player,ItemStack.EMPTY,held,direction,(float)speed,0,1)) return false;
        player.swing(InteractionHand.MAIN_HAND,true);
        return true;
    }
}
