package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MaterialStrikeTraits {
    private static final int MAX_TRAITS = 64;
    private static final String TARGET_STREAKS = "forgebound:target_strikes";
    private static final Map<DamageContainer, Payment> PAYMENTS = Collections.synchronizedMap(new WeakHashMap<>());

    private record Payment(ServerPlayer player, EquipmentActions.Attack attack, ItemStack charge, double health) {}

    record Streak(TraitAction.Kind kind, int hits, long expires) {
        private static final Codec<Streak> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                StringRepresentable.fromEnum(TraitAction.Kind::values).fieldOf("action").forGetter(Streak::kind),
                Codec.intRange(1,32).fieldOf("hits").forGetter(Streak::hits),
                Codec.LONG.fieldOf("expires").forGetter(Streak::expires)
        ).apply(fields, Streak::new));

        boolean active(TraitAction.Kind action, long tick) {
            return action == kind && (action.charged() || expires > tick);
        }
    }

    record Progress(UUID owner, Map<ResourceLocation,Streak> streaks, double speed) {
        private static final Codec<Map<ResourceLocation,Streak>> STREAKS = Codec.unboundedMap(ResourceLocation.CODEC,Streak.CODEC)
                .validate(values -> values.size() <= MAX_TRAITS ? DataResult.success(values) : DataResult.error(() -> "Too many strike traits"));
        static final Codec<Progress> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                UUIDUtil.CODEC.fieldOf("owner").forGetter(Progress::owner),
                STREAKS.fieldOf("streaks").forGetter(Progress::streaks),
                Codec.doubleRange(0,2).optionalFieldOf("speed",0d).forGetter(Progress::speed)
        ).apply(fields, Progress::new));
    }

    private MaterialStrikeTraits() {}

    static double attackSpeed(ItemStack gear) {
        var progress = gear.get(EquipmentContent.MATERIAL_STRIKES.get());
        return progress == null ? 0 : progress.speed();
    }

    private static Map<ResourceLocation,Streak> streaks(ServerPlayer player, ItemStack gear) {
        var progress = gear.get(EquipmentContent.MATERIAL_STRIKES.get());
        return progress != null && progress.owner().equals(player.getUUID()) ? progress.streaks() : Map.of();
    }

    static int extraWear(ServerPlayer player, ItemStack gear) {
        var prior = streaks(player, gear);
        if (prior.isEmpty()) return 0;
        long tick = player.serverLevel().getGameTime();
        int wear = 0;
        for (var action : TriggeredMaterialTraits.select(player, gear, TraitAction.Trigger.STRIKE)) {
            int every = action.rule().scope().wearEveryHits();
            if (every > 0) wear = Math.max(wear, hits(prior, action, tick) / every);
        }
        return wear;
    }

    /** Resolve damage bonuses after the last pre-damage adjustment and reserve their eventual costs. */
    public static float preparePayment(LivingEntity target, DamageContainer damage, float accepted) {
        if (accepted <= 0) return accepted;
        var attack = EquipmentActions.playerAttack(damage.getSource());
        if (attack == null || !(attack.attacker() instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return accepted;

        var charge = StockTraits.resolveCharge(player, attack);
        float base = accepted * (float)charge.multiplier();
        var gear = attack.weaponState();
        double extra = attack.ranged() ? TriggeredMaterialTraits.shotDirect(attack.projectile()) : 0;
        var active = target == player ? List.<TriggeredMaterialTraits.Applied>of()
                : TriggeredMaterialTraits.strikeRules(player,attack,gear);

        double bonus = 0;
        double healthCost = 0;
        if (!active.isEmpty()) {
            var prior = streaks(player,gear);
            var targetPrior = active.stream().anyMatch(action -> action.rule().scope().targetStreak())
                    ? targetStreaks(target) : Map.<ResourceLocation,Streak>of();
            long tick = player.serverLevel().getGameTime();
            double luck = MaterialLuck.attack(player,attack.projectile());
            for (var action : active) {
                var rule = action.rule();
                int hits = hits(rule.scope().targetStreak() ? targetPrior : prior, action, tick);
                switch (rule.kind()) {
                    case DIRECT_DAMAGE -> extra += action.amount();
                    case CHANCE_DAMAGE -> {
                        if (action.rolls(player,luck)) {
                            if (rule.scope().fixedStrikeDamage()) extra += action.amount();
                            else bonus += action.amount();
                        }
                    }
                    case COMBO_DAMAGE -> {
                        double increase = action.amount() * hits;
                        if (rule.scope().fixedStrikeDamage()) extra += increase;
                        else bonus += increase;
                    }
                    case CHARGE_STRIKE, CHARGE_RUSH -> {
                        if (hits >= rule.combat().hits()) bonus += action.amount();
                    }
                    case BLOOD_DAMAGE -> {
                        double cost = rule.combat().health() * action.rank();
                        double increased = base * (1 + bonus + action.amount()) + extra;
                        if (player.getHealth() > healthCost + cost && increased > target.getAbsorptionAmount()) {
                            healthCost += cost;
                            bonus += action.amount();
                        }
                    }
                    default -> { }
                }
            }
        }
        if (healthCost > 0 || !charge.payer().isEmpty()) {
            PAYMENTS.put(damage, new Payment(player, attack, charge.payer(), healthCost));
        }
        return bonus > 0 || extra > 0 ? (float)(base * (1 + bonus) + extra) : base;
    }

    /** A hit that took health may spend its reservation once. Armor and absorption finish first. */
    public static void commitPayment(DamageContainer damage) {
        var payment = PAYMENTS.remove(damage);
        if (payment == null || damage.getNewDamage() <= 0) return;
        if (payment.health() > 0 && payment.player().getHealth() > payment.health()) {
            payment.player().setHealth(payment.player().getHealth() - (float)payment.health());
        }
        if (!payment.charge().isEmpty() && StockTraits.spendCharge(payment.charge())) {
            if (payment.attack().projectile() instanceof ModularProjectile thrown) thrown.syncCarriedItem();
        }
    }

    static void afterDamage(ServerPlayer player, EquipmentActions.Attack attack, LivingEntity target) {
        if (target == player) return;
        var gear = attack.weaponState();
        if (!EquipmentContent.isWorkingGear(gear)) return;
        var active = TriggeredMaterialTraits.strikeRules(player,attack,gear);
        if (attack.ranged() && active.stream().noneMatch(action -> action.rule().kind().countsStrikes())) return;
        advanceTarget(target, active, player.serverLevel().getGameTime());
        if (advance(player,gear,target,active)) attack.syncWeaponState();
    }

    private static Map<ResourceLocation,Streak> targetStreaks(LivingEntity target) {
        var encoded = target.getPersistentData().get(TARGET_STREAKS);
        return encoded == null ? Map.of() : Progress.STREAKS.parse(NbtOps.INSTANCE, encoded).result().orElse(Map.of());
    }

    private static void advanceTarget(LivingEntity target, List<TriggeredMaterialTraits.Applied> active, long tick) {
        var effects = active.stream().filter(action -> action.rule().scope().targetStreak()).toList();
        if (effects.isEmpty()) return;
        var marks = new TreeMap<>(targetStreaks(target));
        marks.values().removeIf(streak -> !streak.active(TraitAction.Kind.COMBO_DAMAGE, tick));
        for (var effect : effects) {
            var id = effect.id().orElseThrow();
            if (marks.size() >= MAX_TRAITS && !marks.containsKey(id)) continue;
            var combat = effect.rule().combat();
            int count = Math.min(combat.hits(), hits(marks, effect, tick) + 1);
            marks.put(id, new Streak(TraitAction.Kind.COMBO_DAMAGE, count, tick + combat.window()));
        }
        Progress.STREAKS.encodeStart(NbtOps.INSTANCE, marks).result().ifPresent(encoded -> target.getPersistentData().put(TARGET_STREAKS, encoded));
    }

    @SubscribeEvent
    public static void expire(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        expireHeld(player,player.getMainHandItem());
        expireHeld(player,player.getOffhandItem());
    }

    private static void expireHeld(ServerPlayer player, ItemStack gear) {
        if (gear.has(EquipmentContent.MATERIAL_STRIKES.get())) {
            advance(player,gear,null,TriggeredMaterialTraits.select(player,gear,TraitAction.Trigger.STRIKE));
        }
    }

    private static boolean advance(ServerPlayer player, ItemStack gear, @org.jetbrains.annotations.Nullable LivingEntity hit,
                                   List<TriggeredMaterialTraits.Applied> active) {
        var component = EquipmentContent.MATERIAL_STRIKES.get();
        var prior = streaks(player,gear);
        var next = new TreeMap<ResourceLocation,Streak>();
        long tick = player.serverLevel().getGameTime();
        double speed = 0;
        for (var action : active) {
            var rule = action.rule();
            if (!rule.kind().countsStrikes() || rule.scope().targetStreak() || next.size() >= MAX_TRAITS) continue;
            int count = hits(prior,action,tick);
            var id = action.id().orElseThrow();
            if (hit != null && rule.kind().charged() && count >= rule.combat().hits()) {
                if (rule.kind() == TraitAction.Kind.CHARGE_RUSH) {
                    player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,rule.combat().window(),action.rank()-1),player);
                } else if (rule.kind() == TraitAction.Kind.CHARGE_ARC) {
                    MaterialAreaCombat.apply(player,gear,hit,action);
                }
                continue;
            }
            if (hit == null && count == 0) continue;
            if (hit != null) count = Math.min(rule.combat().hits(),count+1);
            long expires = rule.kind().charged() ? 0 : hit == null ? prior.get(id).expires() : tick + rule.combat().window();
            next.put(id,new Streak(rule.kind(),count,expires));
            if (rule.kind() == TraitAction.Kind.COMBO_SPEED) speed += action.amount() * count;
        }
        if (next.isEmpty()) {
            return gear.remove(component) != null;
        }
        var update = new Progress(player.getUUID(),Map.copyOf(next),Math.min(2,speed));
        if (update.equals(gear.get(component))) return false;
        gear.set(component,update);
        return true;
    }

    private static int hits(Map<ResourceLocation,Streak> prior, TriggeredMaterialTraits.Applied action, long tick) {
        var old = prior.get(action.id().orElseThrow());
        return old != null && old.active(action.rule().kind(),tick) ? Math.min(old.hits(),action.rule().combat().hits()) : 0;
    }
}
