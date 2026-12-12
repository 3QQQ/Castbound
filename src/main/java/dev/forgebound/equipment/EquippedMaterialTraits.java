package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/** Shared evaluation for condition-dependent stats and utilities from currently equipped gear. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class EquippedMaterialTraits {
    static final String MAIN_HAND_ATTACK = "equipped_attack";
    static final String MAIN_HAND_ATTACK_SPEED = "equipped_attack_speed";
    private static final ResourceKey<DamageType> UNEQUIP_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            EquipmentContent.id("entangled"));

    private EquippedMaterialTraits() {}

    record StatAdjustment(double ratio,double flat) {}

    static double bonus(ServerPlayer player, ItemStack stack, TraitAction.Channel channel) {
        return adjustment(player,stack,channel).ratio();
    }

    static StatAdjustment adjustment(ServerPlayer player,ItemStack stack,TraitAction.Channel channel) {
        return adjustment(player,stack,channel,null);
    }

    private static StatAdjustment adjustment(ServerPlayer player,ItemStack stack,TraitAction.Channel channel,
                                             @org.jetbrains.annotations.Nullable BlockState mined) {
        var values = bonuses(player,stack,channel,null,mined).values();
        double ratio = Math.clamp(values.stream().mapToDouble(StatAdjustment::ratio).sum(),-.75,2);
        return new StatAdjustment(ratio,values.stream().mapToDouble(StatAdjustment::flat).sum());
    }

    static double rangedBonus(ServerPlayer player, ItemStack launcher, List<TriggeredMaterialTraits.Applied> launcherEffects,
                              ItemStack ammo, List<TriggeredMaterialTraits.Applied> ammoEffects) {
        return projectileBonus(player,launcher,launcherEffects,ammo,ammoEffects,TraitAction.Channel.RANGED);
    }

    static double projectileVelocity(ServerPlayer player, ItemStack launcher, ItemStack ammo) {
        var launcherEffects = TriggeredMaterialTraits.select(player,launcher,TraitAction.Trigger.EQUIPPED);
        var ammoEffects = launcher != ammo && EquipmentContent.isWorkingGear(ammo)
                ? TriggeredMaterialTraits.select(player,RangedTraitEffects.ammunitionLevels(player.serverLevel(),launcher,ammo),TraitAction.Trigger.EQUIPPED)
                : List.<TriggeredMaterialTraits.Applied>of();
        return projectileBonus(player,launcher,launcherEffects,ammo,ammoEffects,TraitAction.Channel.PROJECTILE_VELOCITY);
    }

    private static double projectileBonus(ServerPlayer player, ItemStack launcher, List<TriggeredMaterialTraits.Applied> launcherEffects,
                                          ItemStack ammo, List<TriggeredMaterialTraits.Applied> ammoEffects,TraitAction.Channel channel) {
        var total = bonuses(player,launcher,channel,launcherEffects,null);
        bonuses(player,ammo,channel,ammoEffects,null).forEach((id,amount)->total.merge(id,amount,
                (first,second)->Math.abs(first.ratio()) >= Math.abs(second.ratio()) ? first : second));
        return Math.clamp(total.values().stream().mapToDouble(StatAdjustment::ratio).sum(),-.75,2);
    }

    private static Map<net.minecraft.resources.ResourceLocation,StatAdjustment> bonuses(ServerPlayer player, ItemStack stack,
            TraitAction.Channel channel,@org.jetbrains.annotations.Nullable List<TriggeredMaterialTraits.Applied> resolved,
            @org.jetbrains.annotations.Nullable BlockState mined) {
        var result = new TreeMap<net.minecraft.resources.ResourceLocation,StatAdjustment>();
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null || !EquipmentActions.supportsChannel(kind,channel) || player.hasInfiniteMaterials()
                || !player.isAlive() || player.isSpectator()) return result;
        var actions = resolved == null ? TriggeredMaterialTraits.select(player,stack,TraitAction.Trigger.EQUIPPED) : resolved;
        for (var action : actions) {
            var rule = action.rule();
            if (rule.kind().fluctuates() && channel != TraitAction.Channel.PROJECTILE_VELOCITY) {
                result.put(action.id().orElseThrow(),new StatAdjustment(MaterialVolatility.value(player,kind,channel,action),0));
                continue;
            }
            if (rule.kind() != TraitAction.Kind.CONTEXT_STATS) continue;
            for (var condition : rule.equipped().statConditions()) {
                if (!condition.channels().contains(channel)) continue;
                var dimension = player.serverLevel().dimension().location();
                if (!condition.dimensions().isEmpty() && !condition.dimensions().contains(dimension)
                        || condition.excludedDimensions().contains(dimension)) continue;
                if (!condition.blockNamespaces().isEmpty() && (mined == null
                        || !condition.blockNamespaces().contains(BuiltInRegistries.BLOCK.getKey(mined.getBlock()).getNamespace()))) continue;
                double strength = condition.when() == TraitAction.When.LOW_DURABILITY
                        ? (stack.getMaxDamage() > 0 && 1d - (double)stack.getDamageValue()/stack.getMaxDamage() < rule.threshold() ? 1 : 0)
                        : TriggeredMaterialTraits.strength(condition.when(),player,player.blockPosition(),null,stack);
                if (strength <= 0) continue;
                double factor = climateFactor(player.serverLevel(), player.blockPosition(), condition);
                var model = condition.amountStats().get(channel);
                double amount = model == null ? rule.equippedAmount(action.rank())
                        : contextAmount(rule,action.rank(),TriggeredMaterialTraits.modeledValue(player.serverLevel(),stack,action,model));
                double value = amount * factor * strength;
                var flat = condition.flatValues().get(channel);
                result.put(action.id().orElseThrow(),flat == null
                        ? new StatAdjustment(value*condition.ratioValues().getOrDefault(channel,1d),0) : new StatAdjustment(0,value*flat));
                break;
            }
        }
        return result;
    }

    static double contextAmount(TraitAction rule,int rank,java.util.OptionalDouble fitted) {
        return rule.equippedAmount(rank,Math.clamp(fitted.orElse(rule.amount()),0,64));
    }

    private static double climateFactor(ServerLevel level, BlockPos position, TraitAction.StatCondition condition) {
        if (condition.temperatureNeutral().isEmpty()) return 1;
        var biome = level.getBiome(position).value();
        double neutral = condition.temperatureNeutral().orElseThrow();
        double factor = biome.getBaseTemperature() - neutral;
        if (condition.climateWeights().isPresent()) {
            var weights = condition.climateWeights().orElseThrow();
            var climate = biome.getModifiedClimateSettings();
            factor = climate.temperature() - neutral
                    + weights.drynessWeight() * (1 - Math.clamp(climate.downfall(), 0, 1));
            if (weights.rainPenalty() > 0 && level.isRainingAt(position)) factor -= weights.rainPenalty();
        }
        return Math.clamp(factor, -1, 1);
    }

    static Stream<TriggeredMaterialTraits.Applied> active(ServerPlayer player, TraitAction.Kind kind) {
        return active(player,kind,stack -> true);
    }

    static Stream<TriggeredMaterialTraits.Applied> active(ServerPlayer player, TraitAction.Kind kind, Predicate<ItemStack> equipment) {
        if (!player.isAlive() || player.isSpectator() || player.hasInfiniteMaterials()) return Stream.empty();
        return StreamSupport.stream(player.getAllSlots().spliterator(),false).filter(equipment)
                .flatMap(stack->TriggeredMaterialTraits.select(player,stack,TraitAction.Trigger.EQUIPPED).stream())
                .filter(action->action.rule().kind() == kind);
    }

    static boolean has(ServerPlayer player, TraitAction.Kind kind) { return active(player,kind).findAny().isPresent(); }

    static double strongest(ServerPlayer player, TraitAction.Kind kind) {
        return active(player,kind).mapToDouble(TriggeredMaterialTraits.Applied::equippedAmount).max().orElse(0);
    }

    static float mining(ServerPlayer player, ItemStack stack, float speed,BlockState state) {
        var haste = player.getEffect(MobEffects.DIG_SPEED);
        if (haste != null && TriggeredMaterialTraits.select(player,stack,TraitAction.Trigger.MINING).stream()
                .anyMatch(action -> action.rule().kind() == TraitAction.Kind.IGNORE_HASTE)) {
            var conduit = player.getEffect(MobEffects.CONDUIT_POWER);
            float before = 1 + (MobEffectUtil.getDigSpeedAmplification(player) + 1)*.2F;
            float without = conduit == null ? 1 : 1 + (conduit.getAmplifier() + 1)*.2F;
            speed *= without / before;
        }
        var adjustment = adjustment(player,stack,TraitAction.Channel.MINING,state);
        return (float)(speed * (1 + adjustment.ratio()) + adjustment.flat());
    }

    static double heldLight(ServerPlayer player, ItemStack stack) {
        if (!EquipmentContent.isWorkingGear(stack)) return 0;
        double strongest = 0;
        for (var action : TriggeredMaterialTraits.select(player,stack,TraitAction.Trigger.EQUIPPED)) {
            if (action.rule().kind() != TraitAction.Kind.HELD_LIGHT) continue;
            if (action.rule().when() == TraitAction.When.WORN
                    && stack != player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)) continue;
            if (action.rule().when() == TraitAction.When.LOW_LIGHT) {
                var eye = net.minecraft.core.BlockPos.containing(player.getEyePosition());
                if (player.serverLevel().getMaxLocalRawBrightness(eye) > 7) continue;
                strongest = Math.max(strongest,action.rule().equippedAmount(action.rank()));
            } else {
                strongest = Math.max(strongest,action.rule().equippedAmount(action.rank()));
            }
        }
        boolean held = stack == player.getMainHandItem() || stack == player.getOffhandItem();
        for (var action : TriggeredMaterialTraits.select(player,stack,TraitAction.Trigger.HIT)) {
            var rule = action.rule();
            if (rule.kind() == TraitAction.Kind.RADIANCE) strongest = Math.max(strongest,rule.equippedAmount(action.rank()));
            var light = rule.combat().hitStatus().heldLight().orElse(null);
            if (held && light != null) {
                double brightness = TriggeredMaterialTraits.modeledValue(player.serverLevel(), stack, action, light.brightnessStat()).orElse(0);
                strongest = Math.max(strongest, modeledLight(light, action.rank(), brightness));
            }
        }
        return strongest;
    }

    static double modeledLight(TraitAction.HeldLight light, int rank, double brightness) {
        return brightness * Math.min(rank, light.levelCap());
    }

    @SubscribeEvent
    public static void onEquipment(LivingEquipmentChangeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getSlot() == EquipmentSlot.MAINHAND) HandheldCombat.mainHandChanged(player,event.getTo());
        attributes(player);
        if (!player.isAlive() || player.isSpectator() || player.hasInfiniteMaterials()) return;
        var previous = event.getFrom();
        var current = event.getTo();
        if (!EquipmentContent.isWorkingGear(previous) || ItemStack.isSameItem(previous,current)
                && EquipmentContent.gearPartIds(previous).equals(EquipmentContent.gearPartIds(current))) return;
        double damage = TriggeredMaterialTraits.select(player,previous,TraitAction.Trigger.EQUIPPED).stream()
                .mapToDouble(action -> action.rule().equipped().unequipDamage()).max().orElse(0);
        if (damage > 0) {
            var type = player.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(UNEQUIP_DAMAGE);
            player.hurt(new DamageSource(type),(float)damage);
        }
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MaterialStatusTraits.deliverReplicas(player);
        var worn = attributes(player);
        OffhandCooldown.publish(player);
        EquipmentStatusEffects.refresh(player,worn);
        MaterialVolatility.warn(player);
        if (!player.isAlive() || player.hasInfiniteMaterials() || player.isSpectator()) return;
        clearBlockedEffects(player,worn);
        long time = player.serverLevel().getGameTime();
        if (time % 5 == 0) pickup(player);
        cleanse(player,time);
        for (var action : worn) {
            var rule = action.rule();
            if (rule.kind() == TraitAction.Kind.SELF_STATUS && time % rule.interval() == 0 && wearsCondition(player, action)) {
                rule.effect().flatMap(net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT::getHolder).ifPresent(effect ->
                        player.addEffect(new MobEffectInstance(effect, rule.duration(), action.rank() - 1, true, false, false), player));
            }
        }
    }

    private static List<TriggeredMaterialTraits.Applied> attributes(ServerPlayer player) {
        var main = player.getMainHandItem();
        var multiply = AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
        var attack = adjustment(player,main,TraitAction.Channel.ATTACK);
        update(player,Attributes.ATTACK_DAMAGE,MAIN_HAND_ATTACK,attack.ratio(),multiply);
        update(player,Attributes.ATTACK_DAMAGE,MAIN_HAND_ATTACK + "/flat",attack.flat(),AttributeModifier.Operation.ADD_VALUE);
        update(player,Attributes.ATTACK_SPEED,MAIN_HAND_ATTACK_SPEED,bonus(player,main,TraitAction.Channel.ATTACK_SPEED),multiply);
        var armor = new HashMap<Holder<Attribute>,Double>();
        for (var slot : EquipmentSlot.values()) {
            if (slot.getType() != EquipmentSlot.Type.HUMANOID_ARMOR) continue;
            var piece = player.getItemBySlot(slot);
            double rate = bonus(player,piece,TraitAction.Channel.ARMOR);
            if (rate == 0) continue;
            piece.forEachModifier(slot,(attribute,modifier) -> {
                if ((attribute.equals(Attributes.ARMOR) || attribute.equals(Attributes.ARMOR_TOUGHNESS))
                        && modifier.operation() == AttributeModifier.Operation.ADD_VALUE) armor.merge(attribute,modifier.amount()*rate,Double::sum);
            });
        }
        var add = AttributeModifier.Operation.ADD_VALUE;
        update(player,Attributes.ARMOR,"equipped_armor",armor.getOrDefault(Attributes.ARMOR,0d),add);
        update(player,Attributes.ARMOR_TOUGHNESS,"equipped_toughness",armor.getOrDefault(Attributes.ARMOR_TOUGHNESS,0d),add);
        var worn = armorActions(player).toList();
        double speed = wornAmount(player, worn.stream(), TraitAction.Kind.WORN_SPEED) - wornAmount(player, worn.stream(), TraitAction.Kind.WORN_SLOWNESS);
        update(player, Attributes.MOVEMENT_SPEED, "worn_speed", Math.clamp(speed, -.75, 1), multiply);
        update(player, Attributes.GRAVITY, "worn_gravity", -wornAmount(player,worn.stream(),TraitAction.Kind.WORN_GRAVITY), multiply);
        update(player, Attributes.ATTACK_DAMAGE, "armor_power", wornAmount(player, worn.stream(), TraitAction.Kind.ARMOR_POWER), multiply);
        update(player,NeoForgeMod.SWIM_SPEED,"worn_swim",wornAmount(player,worn.stream(),TraitAction.Kind.SWIM_SPEED),multiply);
        defenseAttributes(player, worn);
        return worn;
    }

    private static void defenseAttributes(ServerPlayer player, List<TriggeredMaterialTraits.Applied> worn) {
        var values = new EnumMap<TraitAction.DefenseAttribute, Double>(TraitAction.DefenseAttribute.class);
        if (player.isAlive() && !player.isSpectator() && !player.hasInfiniteMaterials()) {
            var shields = Stream.of(player.getMainHandItem(), player.getOffhandItem())
                    .filter(stack -> {
                        var kind = EquipmentContent.gearKind(stack);
                        return kind != null && kind.isShield();
                    })
                    .flatMap(stack -> TriggeredMaterialTraits.select(player, stack, TraitAction.Trigger.EQUIPPED).stream())
                    .filter(action -> action.rule().heldOrWorn());
            Stream.concat(worn.stream(), shields)
                    .filter(action -> action.rule().kind() == TraitAction.Kind.DEFENSE_ATTRIBUTE)
                    .forEach(action -> values.merge(action.rule().scope().defenseAttribute().orElseThrow(),
                            action.equippedAmount(), Math::max));
        }
        update(player, Attributes.BURNING_TIME, "defense_burning_time",
                -values.getOrDefault(TraitAction.DefenseAttribute.BURNING_TIME, 0d),
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        update(player, Attributes.EXPLOSION_KNOCKBACK_RESISTANCE, "defense_explosion_knockback",
                values.getOrDefault(TraitAction.DefenseAttribute.EXPLOSION_KNOCKBACK_RESISTANCE, 0d),
                AttributeModifier.Operation.ADD_VALUE);
        update(player, Attributes.KNOCKBACK_RESISTANCE, "defense_knockback",
                values.getOrDefault(TraitAction.DefenseAttribute.KNOCKBACK_RESISTANCE, 0d),
                AttributeModifier.Operation.ADD_VALUE);
    }

    static Stream<TriggeredMaterialTraits.Applied> armorActions(ServerPlayer player) {
        return EquipmentActions.armor(player).flatMap(stack -> TriggeredMaterialTraits.select(player, stack, TraitAction.Trigger.EQUIPPED).stream());
    }

    static double strongestWorn(ServerPlayer player, TraitAction.Kind kind) {
        return wornAmount(player,armorActions(player),kind);
    }

    private static boolean wearsCondition(ServerPlayer player, TriggeredMaterialTraits.Applied action) {
        return TriggeredMaterialTraits.strength(action.rule().when(), player, player.blockPosition(), null, ItemStack.EMPTY) > 0;
    }

    private static double wornAmount(ServerPlayer player, Stream<TriggeredMaterialTraits.Applied> actions, TraitAction.Kind kind) {
        return actions.filter(action -> action.rule().kind() == kind && wearsCondition(player, action))
                .mapToDouble(TriggeredMaterialTraits.Applied::equippedAmount).max().orElse(0);
    }

    @SubscribeEvent
    public static void immunity(MobEffectEvent.Applicable event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return;
        var instance = event.getEffectInstance();
        if (armorActions(player).map(TriggeredMaterialTraits.Applied::rule).anyMatch(rule -> blocksEffect(rule,instance))) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    private static void clearBlockedEffects(ServerPlayer player,List<TriggeredMaterialTraits.Applied> worn) {
        if (player.getActiveEffects().isEmpty()) return;
        var rules = worn.stream().map(TriggeredMaterialTraits.Applied::rule).filter(rule -> rule.scope().clearActiveEffects()).toList();
        if (rules.isEmpty()) return;
        var blocked = player.getActiveEffects().stream().filter(instance -> rules.stream().anyMatch(rule -> blocksEffect(rule,instance)))
                .map(MobEffectInstance::getEffect).toList();
        blocked.forEach(player::removeEffect);
    }

    private static boolean blocksEffect(TraitAction rule,MobEffectInstance instance) {
        if (rule.kind() != TraitAction.Kind.IMMUNITY) return false;
        var effect = instance.getEffect().unwrapKey().map(net.minecraft.resources.ResourceKey::location);
        return effect.filter(id -> rule.effect().equals(effect) || instance.getAmplifier() < rule.equipped().immunityLimits().getOrDefault(id,0)).isPresent();
    }

    private static void update(ServerPlayer player, Holder<Attribute> attribute, String key, double amount, AttributeModifier.Operation operation) {
        var instance = player.getAttribute(attribute);
        if (instance == null) return;
        var id = EquipmentContent.id(key);
        var prior = instance.getModifier(id);
        if (prior != null && prior.amount() == amount) return;
        if (prior != null) instance.removeModifier(id);
        if (amount != 0) instance.addTransientModifier(new AttributeModifier(id,amount,operation));
    }

    private static void pickup(ServerPlayer player) {
        double radius = strongest(player,TraitAction.Kind.PICKUP_REACH);
        if (radius <= 0) return;
        double distance = radius*radius;
        var nearby = player.serverLevel().getEntitiesOfClass(ItemEntity.class,player.getBoundingBox().inflate(radius),
                item -> !item.hasPickUpDelay() && item.distanceToSqr(player) <= distance && player.hasLineOfSight(item));
        nearby.stream().sorted(Comparator.comparingDouble(player::distanceToSqr)).limit(32).forEach(item -> item.playerTouch(player));
    }

    private static void cleanse(ServerPlayer player, long time) {
        if (player.getActiveEffects().isEmpty()) return;
        int count = active(player,TraitAction.Kind.CLEANSE).filter(action->time % action.intervalTicks() == 0)
                .mapToInt(action->(int)action.amount()).max().orElse(0);
        if (count > 0) player.getActiveEffects().stream()
                .filter(effect -> effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL)
                .sorted(Comparator.comparingInt(MobEffectInstance::getDuration).reversed()).limit(count)
                .map(MobEffectInstance::getEffect).toList().forEach(player::removeEffect);
    }
}
