package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;
import java.util.function.BinaryOperator;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class WearerMaterialTraits {
    private static final TagKey<DamageType> RADIATION = TagKey.create(Registries.DAMAGE_TYPE, EquipmentContent.id("is_radiation"));
    private static final TagKey<DamageType> MAGIC = TagKey.create(Registries.DAMAGE_TYPE,EquipmentContent.id("protection/magic"));
    private static final TagKey<DamageType> MELEE_DAMAGE = TagKey.create(Registries.DAMAGE_TYPE,EquipmentContent.id("protection/melee"));
    private static final String DODGE_READY = "ForgeboundNextEquippedDodge";
    private static final String UNDYING_READY = "forgebound:undying_ready";
    private static final Map<ServerPlayer, ResourceKey<DamageType>> PREVIOUS = new WeakHashMap<>();
    private record MeleeImpact(LivingEntity attacker, long tick) {}
    private record PaddedImpact(long tick, Vec3 towardAttacker, double fraction) {}
    private record EquippedDefense(ToolKind kind,ItemStack stack,TriggeredMaterialTraits.Applied action) {}
    private record Reflection(ItemStack gear,double damage,int wear) {}
    private static final Comparator<TriggeredMaterialTraits.Applied> DEFENSE_ORDER = Comparator
            .comparingDouble(TriggeredMaterialTraits.Applied::chance).thenComparingDouble(TriggeredMaterialTraits.Applied::amount)
            .thenComparingInt(action -> action.resolvedDuration().orElse(0))
            .thenComparingInt(TriggeredMaterialTraits.Applied::rank);
    private static final BinaryOperator<TriggeredMaterialTraits.Applied> STRONGER_DEFENSE = BinaryOperator.maxBy(DEFENSE_ORDER);
    private static final Map<ServerPlayer,MeleeImpact> MELEE = new WeakHashMap<>();
    private static final Map<LivingEntity,PaddedImpact> PADDING = new WeakHashMap<>();
    private static final Map<ServerPlayer,Double> BOUNCES = new WeakHashMap<>();
    public static final float PROTECTION_POINTS = 25;
    public static final float BASE_PROTECTION_CAP = 20;
    public record Protection(float points, float capBonus) {}
    private WearerMaterialTraits() {}

    static List<TriggeredMaterialTraits.Applied> protection(ServerPlayer player) {
        return protection(equippedDefense(player));
    }

    private static List<TriggeredMaterialTraits.Applied> protection(List<EquippedDefense> equipped) {
        var traits = new TreeMap<ResourceLocation,TriggeredMaterialTraits.Applied>();
        for (var defense : equipped) {
            var action = defense.action();
            if (action.rule().kind() != TraitAction.Kind.PROTECTION && action.rule().kind() != TraitAction.Kind.PROTECTION_CAP)
                traits.merge(action.id().orElseThrow(),action,STRONGER_DEFENSE);
        }
        return List.copyOf(traits.values());
    }

    private static List<EquippedDefense> equippedDefense(ServerPlayer player) {
        var active = new ArrayList<EquippedDefense>();
        for (var stack : player.getAllSlots()) {
            if (!EquipmentContent.isWorkingGear(stack)) continue;
            boolean held = stack == player.getMainHandItem() || stack == player.getOffhandItem();
            var kind = EquipmentContent.gearKind(stack);
            if (held == kind.isPlateArmor()) continue;
            for (var action : TriggeredMaterialTraits.select(player, stack, TraitAction.Trigger.DEFENSE)) {
                var rule = action.rule();
                if (rule.when() != TraitAction.When.BLOCK && (!held || rule.heldOrWorn()))
                    active.add(new EquippedDefense(kind,stack,action));
            }
        }
        return active;
    }

    /** Equipment protection and vanilla enchantment protection share the same post-armor limit. */
    public static Protection enchantmentProtection(ServerPlayer player, DamageSource source) {
        double protection = 0, capBonus = 0;
        if (!player.hasInfiniteMaterials() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            for (var defense : equippedDefense(player)) {
                var action = defense.action();
                if (action.rule().kind() == TraitAction.Kind.PROTECTION && matchesProtection(player,source,defense))
                    protection += action.amount();
                if (action.rule().kind() == TraitAction.Kind.PROTECTION_CAP) capBonus += action.amount();
            }
        }
        return new Protection((float)(protection * PROTECTION_POINTS),(float)Math.min(capBonus,TraitAction.MAX_PROTECTION_CAP_BONUS));
    }

    private static boolean matchesProtection(ServerPlayer player, DamageSource source, EquippedDefense defense) {
        var when = defense.action().rule().when();
        if (when == TraitAction.When.AIRBORNE)
            return !player.onGround() && !player.isInWaterOrBubble() && !player.isInLava();
        if (when == TraitAction.When.IMMERSED)
            return switch (defense.kind()) {
                case PLATE_HELMET, PLATE_CHESTPLATE -> player.isEyeInFluid(FluidTags.WATER);
                default -> player.isInWater();
            };
        return matches(player,source,when);
    }

    private static boolean matches(ServerPlayer player, DamageSource source, TraitAction.When when) {
        return switch (when) {
            case ALWAYS -> true;
            case SNEAKING -> player.isShiftKeyDown();
            case ATTACK -> source.getEntity() instanceof LivingEntity;
            case EXPLOSION -> source.is(DamageTypeTags.IS_EXPLOSION);
            case FALL -> source.is(DamageTypeTags.IS_FALL);
            case FIRE -> source.is(DamageTypeTags.IS_FIRE);
            case MAGIC_DAMAGE -> source.is(MAGIC);
            case MELEE_DAMAGE -> source.is(MELEE_DAMAGE)
                    && (source.getDirectEntity() == null || source.getDirectEntity() == source.getEntity());
            case BURNING -> player.isOnFire();
            case BURNING_NON_FIRE -> player.getRemainingFireTicks() > 0 && !source.is(DamageTypeTags.IS_FIRE);
            case FULL_HEALTH -> player.getHealth() >= player.getMaxHealth();
            case BURNING_ATTACKER -> source.getEntity() instanceof LivingEntity attacker && attacker.isOnFire();
            case UNDEAD_ATTACKER -> source.getEntity() instanceof LivingEntity attacker && attacker.getType().is(EntityTypeTags.UNDEAD);
            case ATTACKER_HELD_ITEMS -> heldItems(source) > 0;
            case PROJECTILE -> source.is(DamageTypeTags.IS_PROJECTILE);
            case RADIATION -> source.is(RADIATION);
            case REPEATED_DAMAGE -> source.typeHolder().unwrapKey().filter(key -> key.equals(PREVIOUS.get(player))).isPresent();
            default -> false;
        };
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void incoming(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !canDefend(player, event.getSource(), event.getAmount())) return;
        var source = event.getSource();
        double remaining = 1;
        for (var action : protection(player)) {
            if (action.rule().kind() != TraitAction.Kind.GUARD || !matches(player, source, action.rule().when())) continue;
            double scale = switch (action.rule().when()) {
                case ATTACKER_HELD_ITEMS -> heldItems(source);
                case BURNING_NON_FIRE -> Math.min(1, player.getRemainingFireTicks() / 200d)
                        * (player.hasEffect(MobEffects.FIRE_RESISTANCE) ? .5 : 1);
                default -> 1;
            };
            remaining *= 1 - Math.min(1,action.amount() * scale);
        }
        if (remaining != 1) event.setAmount((float)(event.getAmount() * remaining));
    }

    /** Resolve evasion after the shield and hurt cooldown have left damage to avoid. */
    public static boolean evadeAcceptedHit(LivingEntity defender, DamageSource source, float damage) {
        if (!(defender instanceof ServerPlayer player) || !canDefend(player, source, damage)) return false;
        for (var action : protection(player)) {
            if (!matches(player, source, action.rule().when())) continue;
            switch (action.rule().kind()) {
                case EVADE -> {
                    if (action.rolls(player)) return true;
                }
                case DODGE_STEP -> {
                    if (!action.rolls(player)) continue;
                    var origin = source.getSourcePosition();
                    var away = origin == null ? player.getLookAngle().reverse() : player.position().subtract(origin);
                    var direction = away.multiply(1,0,1).normalize();
                    double speed = Math.min(1,action.amount());
                    player.push(direction.x * speed,.28,direction.z * speed);
                    player.hurtMarked = true;
                    return true;
                }
                case PROJECTILE_DEFLECT -> {
                    if (source.is(DamageTypeTags.IS_PROJECTILE)
                            && source.getDirectEntity() instanceof AbstractArrow arrow && action.rolls(player)) {
                        // The native arrow rebounds when its damage is rejected.
                        arrow.setOwner(player);
                        return true;
                    }
                }
                case DODGE_ONCE -> {
                    var record = player.getPersistentData();
                    long time = player.serverLevel().getGameTime();
                    long ready = record.getLong(DODGE_READY);
                    if (ready <= time || ready > time + 72000) {
                        record.putLong(DODGE_READY,time + action.intervalTicks());
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static int heldItems(DamageSource source) {
        if (!(source.getEntity() instanceof LivingEntity attacker)) return 0;
        return (attacker.getMainHandItem().isEmpty() ? 0 : 1) + (attacker.getOffhandItem().isEmpty() ? 0 : 1);
    }

    /** Charge coatings from damage still present after the final pre-damage adjustment. */
    public static float chargeCoatings(LivingEntity defender, DamageSource source, float damage) {
        return defender instanceof ServerPlayer player && canDefend(player, source, damage)
                ? GearCoatings.absorbDamage(player, source, damage) : damage;
    }

    private static boolean canDefend(ServerPlayer player, DamageSource source, float damage) {
        return damage > 0 && !player.hasInfiniteMaterials() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    @SubscribeEvent public static void hurt(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.hasInfiniteMaterials() || event.getNewDamage() <= 0) return;
        MaterialRewardTraits.wornDamage(player);
        EdibleEquipment.afterHurt(player);
        var equipped = equippedDefense(player);
        var actions = protection(equipped);
        if (player.isAlive() && actions.stream().anyMatch(action -> action.rule().kind() == TraitAction.Kind.WETTING))
            EquipmentFluidEffects.afterHurt(player);
        var source = event.getSource();
        var retaliateAgainst = source.getEntity() instanceof LivingEntity attacker && !source.is(DamageTypes.THORNS)
                && EquipmentActions.canAffect(player, attacker) ? attacker : null;
        if (retaliateAgainst != null && retaliateAgainst == source.getDirectEntity()
                && actions.stream().anyMatch(action -> action.rule().kind() == TraitAction.Kind.REFLECT_KNOCKBACK)) {
            MELEE.put(player,new MeleeImpact(retaliateAgainst,player.serverLevel().getGameTime()));
        } else MELEE.remove(player);
        if (retaliateAgainst != null && player.isAlive()
                && actions.stream().anyMatch(action -> action.rule().kind() == TraitAction.Kind.BURSTING))
            EquipmentFluidEffects.retaliate(player,retaliateAgainst);
        if (retaliateAgainst != null && player.isAlive()) {
            equipped.stream().filter(defense -> defense.action().rule().kind() == TraitAction.Kind.ATTACKER_FREEZE
                            && matches(player,source,defense.action().rule().when()))
                    .sorted(Comparator.comparing(EquippedDefense::action, DEFENSE_ORDER.reversed()))
                    .anyMatch(defense -> MaterialFreezing.counter(player,retaliateAgainst,defense.stack(),defense.action()));
        }
        double reflection = 0;
        for (var action : actions) {
            if (action.rule().kind() == TraitAction.Kind.HURT_STATUS && matches(player,event.getSource(),action.rule().when()))
                status(player, action);
            if (action.rule().kind() == TraitAction.Kind.REACTIVE_BLAST && action.amount() > 0 && event.getSource().getEntity() != player
                    && matches(player,event.getSource(),action.rule().when()) && action.rolls(player))
                MaterialAreaCombat.retaliate(player,action);
            if (retaliateAgainst != null && matches(player, source, action.rule().when())) {
                if (action.rule().kind() == TraitAction.Kind.ATTACKER_STATUS) applyStatus(retaliateAgainst,player,action);
                if (action.rule().kind() == TraitAction.Kind.REFLECT_DAMAGE && action.rule().combat().flatReflection().isEmpty())
                    reflection += action.amount();
            }
        }
        if (retaliateAgainst != null) {
            var counter = new Reflection(ItemStack.EMPTY,event.getNewDamage()*Math.min(1,reflection),0);
            if (retaliateAgainst == source.getDirectEntity()) counter = flatReflection(player,source,equipped,counter);
            if (counter.damage() > 0 && retaliateAgainst.hurt(player.damageSources().thorns(player),(float)counter.damage())
                    && counter.wear() > 0) {
                EquipmentWear.apply(counter.gear(),player,counter.wear());
            }
        }
        if (actions.stream().anyMatch(action -> action.rule().when() == TraitAction.When.REPEATED_DAMAGE)) {
            event.getSource().typeHolder().unwrapKey().ifPresent(key -> PREVIOUS.put(player,key));
        } else PREVIOUS.remove(player);
    }

    private static Reflection flatReflection(ServerPlayer player,DamageSource source,List<EquippedDefense> equipped,Reflection strongest) {
        for (var armor : equipped) {
            var action = armor.action();
            var rule = action.rule();
            var spec = rule.combat().flatReflection().orElse(null);
            if (spec == null || !matches(player,source,rule.when())) continue;
            double chance = action.resolvedChance().orElseGet(() -> TriggeredMaterialTraits.resolvedChance(rule,action.rank(),java.util.OptionalDouble.empty()));
            if (player.getRandom().nextFloat() >= chance) continue;
            var fitted = spec.fitted(stat -> TriggeredMaterialTraits.modeledValue(player.serverLevel(),armor.stack(),action,stat));
            double damage = fitted.constant()+player.getRandom().nextFloat()*fitted.random();
            if (damage > strongest.damage()) strongest = new Reflection(armor.stack(),damage,fitted.wear());
        }
        return strongest;
    }

    public static boolean preventDeath(LivingEntity victim, DamageSource source) {
        if (!(victim instanceof ServerPlayer player) || player.hasInfiniteMaterials()
                || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        long now = player.serverLevel().getServer().overworld().getGameTime();
        var data = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        long ready = data.getLong(UNDYING_READY);
        if (ready > now && ready - now <= 72000) return false;
        var action = protection(player).stream().filter(effect -> effect.rule().kind() == TraitAction.Kind.UNDYING)
                .max(Comparator.comparingDouble(TriggeredMaterialTraits.Applied::amount)).orElse(null);
        if (action == null) return false;

        player.setHealth((float)Math.max(1, player.getMaxHealth() * Math.min(1, action.amount())));
        data.putLong(UNDYING_READY, now + action.intervalTicks());
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, data);
        return true;
    }

    static void dampen(ServerPlayer attacker, LivingEntity target, double fraction) {
        Vec3 towardAttacker = attacker.position().subtract(target.position()).multiply(1,0,1).normalize();
        if (towardAttacker.lengthSqr() == 0) return;
        long tick = target.level().getGameTime();
        PADDING.merge(target,new PaddedImpact(tick,towardAttacker,fraction),
                (old,next) -> old.tick() == tick && old.fraction() > fraction ? old : next);
    }

    public static void finishKnockback(LivingKnockBackEvent event) {
        var entity = event.getEntity();
        var hit = entity instanceof ServerPlayer player ? MELEE.remove(player) : null;
        boolean accepted = !event.isCanceled() && event.getStrength() > 0;
        var padding = PADDING.get(entity);
        if (padding != null && padding.tick() != entity.level().getGameTime()) PADDING.remove(entity);
        else if (padding != null && padding.towardAttacker().dot(new Vec3(event.getRatioX(),0,event.getRatioZ()).normalize()) >= .95) {
            if (accepted) event.setStrength((float)(event.getStrength() * (1 - padding.fraction())));
            PADDING.remove(entity);
        }
        if (!accepted || !(entity instanceof ServerPlayer player) || player.hasInfiniteMaterials() || event.getStrength() <= 0) return;
        double remaining = 1;
        double added = 0;
        double reflected = 0;
        for (var action : protection(player)) {
            if (action.rule().kind() == TraitAction.Kind.KNOCKBACK) remaining *= 1 - Math.min(1, action.amount());
            if (action.rule().kind() == TraitAction.Kind.KNOCKBACK_BOOST) added += action.amount();
            if (hit != null && action.rule().kind() == TraitAction.Kind.REFLECT_KNOCKBACK && action.rolls(player))
                reflected = Math.max(reflected,Math.min(1,action.amount()));
        }
        if (remaining != 1 || added > 0) event.setStrength((float)(event.getStrength() * remaining * (1 + Math.min(1,added))));
        if (hit != null && reflected > 0 && event.getStrength() > 0 && hit.tick() == player.serverLevel().getGameTime()
                && hit.attacker().isAlive() && hit.attacker().level() == player.level()) {
            var attacker = hit.attacker();
            attacker.knockback(event.getStrength()*reflected,player.getX()-attacker.getX(),player.getZ()-attacker.getZ());
        }
    }

    public static void finishLanding(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.hasInfiniteMaterials()
                || player.isShiftKeyDown() || !(event.getDistance() > 0)) return;
        // The server checks the landing before it replaces the last movement with the landing packet's movement.
        double impactSpeed = -player.getKnownMovement().y;
        double rebound = 0;
        boolean preventDamage = false;
        for (var action : protection(player)) {
            if (action.rule().kind() != TraitAction.Kind.LANDING_BOUNCE) continue;
            var landing = action.rule().scope().landing().orElse(null);
            double speed;
            if (landing == null) {
                if (event.getDistance() <= 1.5F || event.getDamageMultiplier() <= 0) continue;
                speed = Math.sqrt(event.getDistance()) * .35;
            } else {
                if (!(impactSpeed > landing.minimumImpactSpeed())) continue;
                speed = impactSpeed;
            }
            if (!action.rolls(player)) continue;
            rebound = Math.max(rebound,speed * Math.min(1,action.amount()));
            preventDamage |= landing == null || landing.preventsFallDamage();
        }
        if (rebound <= 0) return;
        if (preventDamage) event.setDamageMultiplier(0);
        BOUNCES.merge(player,Math.min(1.2,rebound),Math::max);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void bounceAfterLanding(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || BOUNCES.isEmpty()) return;
        var velocity = BOUNCES.remove(player);
        if (velocity == null || !player.isAlive() || player.isShiftKeyDown()) return;
        var current = player.getDeltaMovement();
        player.setDeltaMovement(current.x,Math.max(current.y,velocity),current.z);
        player.setOnGround(false);
        player.fallDistance = 0;
        player.hurtMarked = true;
    }

    static void status(ServerPlayer wearer, TriggeredMaterialTraits.Applied action) {
        if (action.rule().kind() == TraitAction.Kind.HURT_STATUS && !action.rolls(wearer)) return;
        applyStatus(wearer, wearer, action);
    }

    private static void applyStatus(LivingEntity target, ServerPlayer wearer, TriggeredMaterialTraits.Applied action) {
        int ticks = action.durationTicks();
        if (ticks <= 0) return;
        action.rule().effect().flatMap(BuiltInRegistries.MOB_EFFECT::getHolder).ifPresent(effect ->
                target.addEffect(new MobEffectInstance(effect, ticks, action.rank()-1), wearer));
    }
}
