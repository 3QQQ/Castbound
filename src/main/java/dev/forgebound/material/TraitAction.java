package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.equipment.TraitUpgradeDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Function;

/** The same rule drives server events, equipment eligibility and translated descriptions. */
public record TraitAction(Kind kind, When when, double amount, int duration, double chance, int levelCap,
                          Optional<ResourceLocation> effect, boolean heldOrWorn, int interval, double threshold,
                          Combat combat, Equipped equipped, Reserve reserve, List<HitVariant> variants, Optional<Aura> aura,
                          Optional<Movement> movement, Scope scope) {
    public static final int MAX_AREA_BONUS = 2;
    public static final double MAX_REACH_BONUS = 4;
    public static final int MAX_BLOCK_BONUS = 64;
    public static final double MAX_BLOCK_SCALE = 3;
    public static final double MAX_PROTECTION_CAP_BONUS = .15;
    public static final int MAX_REFLECT_TICKS = 100;
    public static final double MAX_SHIELD_RECOVERY = .8;
    public static final int MAX_REFLECTION_WEAR = 8;
    public static final int MAX_PROJECTILE_BOUNCES = 8;
    public static final int MAX_LOOT_LUCK = 3;
    public static final double MAX_GROUND_JUMP_BONUS = 1;

    public enum Trigger { ATTACK, MINING, HIT, DEFENSE, REWARD, WEAR, TICK, STRIKE, EQUIPPED, USE, MAINTENANCE }
    private enum Value { NUMBER, TIME, STATUS, EFFECT, NONE }

    public enum Kind implements StringRepresentable {
        DAMAGE(Trigger.ATTACK, Value.NUMBER), MINING(Trigger.MINING, Value.NUMBER), BLAST_MINING(Trigger.MINING, Value.NUMBER),
        AQUATIC_MINING(Trigger.MINING, Value.NUMBER),
        STATUS(Trigger.HIT, Value.STATUS), IGNITE(Trigger.HIT, Value.TIME), FREEZE(Trigger.HIT, Value.TIME),
        TELEPORT_WARD(Trigger.HIT, Value.TIME),
        HEAL(Trigger.HIT, Value.NUMBER), DAMAGE_ARMOR(Trigger.HIT, Value.NUMBER), PIERCE(Trigger.ATTACK, Value.NUMBER),
        GUARD(Trigger.DEFENSE, Value.NUMBER), PROTECTION(Trigger.DEFENSE, Value.NUMBER), PROTECTION_CAP(Trigger.DEFENSE, Value.NUMBER),
        EVADE(Trigger.DEFENSE, Value.NONE), KNOCKBACK(Trigger.DEFENSE, Value.NUMBER),
        HURT_STATUS(Trigger.DEFENSE, Value.STATUS), MINING_STATUS(Trigger.REWARD, Value.STATUS), EXTRA_DROPS(Trigger.REWARD, Value.NUMBER),
        COPY_DROPS(Trigger.REWARD, Value.NUMBER), EXPERIENCE(Trigger.REWARD, Value.NUMBER),
        KILL_DROP(Trigger.REWARD, Value.NUMBER), ITEM_DROP(Trigger.REWARD, Value.NUMBER), BACKPACK_RETENTION(Trigger.EQUIPPED, Value.NUMBER),
        SPAWN_SLIME(Trigger.REWARD, Value.NONE),
        NUGGET(Trigger.REWARD, Value.NUMBER), SMELT(Trigger.REWARD, Value.NONE), MINED_REPAIR(Trigger.REWARD, Value.NUMBER),
        SAVE_WEAR(Trigger.WEAR, Value.NONE), REDUCE_WEAR(Trigger.WEAR, Value.NUMBER),
        CORROSION_RESISTANCE(Trigger.WEAR, Value.NUMBER), SHARE_DURABILITY(Trigger.WEAR, Value.NUMBER),
        LOW_WEAR_STATUS(Trigger.WEAR, Value.STATUS), REPAIR_TICK(Trigger.TICK, Value.NUMBER),
        WEAR_LIMIT(Trigger.WEAR, Value.NUMBER), REPAIR_MATERIAL(Trigger.MAINTENANCE, Value.NUMBER), PART_SLOTS(Trigger.MAINTENANCE, Value.NUMBER),
        TARGET_DAMAGE(Trigger.ATTACK, Value.NUMBER), DIRECT_DAMAGE(Trigger.STRIKE, Value.NUMBER),
        BLOOD_DAMAGE(Trigger.STRIKE, Value.NUMBER), DRAIN_HEALTH(Trigger.HIT, Value.NUMBER),
        AREA_PUSH(Trigger.HIT, Value.NUMBER), AREA_DAMAGE(Trigger.HIT, Value.NUMBER), CHAIN_DAMAGE(Trigger.HIT, Value.NUMBER),
        SPREAD_EFFECTS(Trigger.HIT, Value.TIME), POWER_PULSE(Trigger.HIT, Value.NUMBER), STORE_ENERGY(Trigger.HIT, Value.NUMBER),
        COMBO_DAMAGE(Trigger.STRIKE, Value.NUMBER), COMBO_SPEED(Trigger.STRIKE, Value.NUMBER),
        CHARGE_STRIKE(Trigger.STRIKE, Value.NUMBER), CHARGE_RUSH(Trigger.STRIKE, Value.NUMBER), CHARGE_ARC(Trigger.STRIKE, Value.NUMBER),
        CONTEXT_STATS(Trigger.EQUIPPED, Value.NUMBER), PICKUP_REACH(Trigger.EQUIPPED, Value.NUMBER),
        SHORTEN_HARMFUL(Trigger.EQUIPPED, Value.NUMBER), CONSUMED_DURATION(Trigger.EQUIPPED, Value.NUMBER),
        CLEANSE(Trigger.EQUIPPED, Value.NUMBER), HELD_LIGHT(Trigger.EQUIPPED, Value.NUMBER), RADIANCE(Trigger.HIT, Value.NUMBER),
        AUTO_LIGHT(Trigger.TICK, Value.NUMBER), PROJECTILE_LIGHT(Trigger.EQUIPPED, Value.NUMBER),
        IGNORE_HASTE(Trigger.MINING, Value.NONE), DODGE_ONCE(Trigger.DEFENSE, Value.NONE),
        SOUL_COLLECT(Trigger.REWARD, Value.NUMBER), DEATH_XP(Trigger.DEFENSE, Value.NUMBER),
        ENERGY_CAPACITY(Trigger.EQUIPPED, Value.NUMBER), ENERGY_RESERVE(Trigger.EQUIPPED, Value.NONE),
        COOLING(Trigger.WEAR, Value.NUMBER), CONSUMPTION_COPY(Trigger.EQUIPPED, Value.NONE),
        PROJECTILE_DEFLECT(Trigger.DEFENSE, Value.NONE), REFLECT_KNOCKBACK(Trigger.DEFENSE, Value.NUMBER),
        HIT_VARIANT(Trigger.HIT, Value.NONE), VOID_PULL(Trigger.HIT, Value.NUMBER), DISPLACE(Trigger.HIT, Value.NUMBER),
        STATUS_BUNDLE(Trigger.HIT, Value.NONE), SHEAR_RECOLOR(Trigger.EQUIPPED, Value.NONE),
        REACTIVE_BLAST(Trigger.DEFENSE, Value.NUMBER), ATTACKER_DISPLACE(Trigger.DEFENSE, Value.NUMBER), AURA(Trigger.EQUIPPED, Value.NONE),
        BUILD_SPEED(Trigger.EQUIPPED, Value.NUMBER), ENCHANT_LEVEL(Trigger.EQUIPPED, Value.NUMBER),
        LAVA_MINING(Trigger.MINING, Value.NONE), CRIT_WARNING(Trigger.EQUIPPED, Value.NONE),
        LUCK(Trigger.EQUIPPED, Value.NUMBER), STAT_SHIFT(Trigger.EQUIPPED, Value.NUMBER),
        STAT_FLUCTUATION(Trigger.EQUIPPED, Value.NUMBER), TELEPORT(Trigger.USE, Value.NUMBER),
        METEOR(Trigger.HIT, Value.NUMBER), MOMENTUM(Trigger.EQUIPPED, Value.NUMBER),
        QUICK_CHARGE(Trigger.EQUIPPED, Value.NUMBER), PRECISE_SHOT(Trigger.EQUIPPED, Value.NUMBER),
        ERRATIC_SHOT(Trigger.EQUIPPED, Value.NUMBER), MULTISHOT(Trigger.EQUIPPED, Value.NUMBER),
        IMPALING(Trigger.EQUIPPED, Value.NUMBER), SCOPE(Trigger.EQUIPPED, Value.NUMBER),
        FINS(Trigger.EQUIPPED, Value.NONE), RETURNING(Trigger.EQUIPPED, Value.NONE),
        ENCHANTMENT(Trigger.EQUIPPED, Value.NONE), IMMUNITY(Trigger.EQUIPPED, Value.EFFECT),
        SNOW_BOOTS(Trigger.EQUIPPED, Value.NONE), WORN_SPEED(Trigger.EQUIPPED, Value.NUMBER),
        WORN_SLOWNESS(Trigger.EQUIPPED, Value.NUMBER), WORN_GRAVITY(Trigger.EQUIPPED, Value.NUMBER), ARMOR_POWER(Trigger.EQUIPPED, Value.NUMBER),
        SWIM_SPEED(Trigger.EQUIPPED, Value.NUMBER), CRITICAL_DAMAGE(Trigger.EQUIPPED, Value.NUMBER),
        ITEM_USE_SPEED(Trigger.EQUIPPED, Value.NUMBER), PROJECTILE_KNOCKBACK(Trigger.HIT, Value.NUMBER),
        SELF_STATUS(Trigger.EQUIPPED, Value.STATUS), HELD_STATUS(Trigger.EQUIPPED, Value.STATUS), WORN_STATUS(Trigger.EQUIPPED, Value.STATUS),
        ATTACKER_STATUS(Trigger.DEFENSE, Value.STATUS), ATTACKER_FREEZE(Trigger.DEFENSE, Value.TIME),
        HOTBAR_RETENTION(Trigger.EQUIPPED, Value.NONE),
        REFLECT_DAMAGE(Trigger.DEFENSE, Value.NUMBER), UNDYING(Trigger.DEFENSE, Value.NUMBER),
        BLOCK_DRAIN(Trigger.DEFENSE, Value.NUMBER), BLOCK_IGNITE(Trigger.DEFENSE, Value.TIME),
        BLOCK_ARROW_REPAIR(Trigger.DEFENSE, Value.NUMBER),
        BLOCK_PROJECTILE_REFLECT(Trigger.DEFENSE, Value.NUMBER), SHIELD_RECOVERY(Trigger.DEFENSE, Value.NUMBER),
        TOOL_INTERACTION(Trigger.EQUIPPED, Value.NONE),
        AREA_WIDTH(Trigger.EQUIPPED, Value.NUMBER), AREA_HEIGHT(Trigger.EQUIPPED, Value.NUMBER), AREA_EXPAND(Trigger.EQUIPPED, Value.NUMBER),
        TREE_FELL(Trigger.EQUIPPED, Value.NONE), FOLLOW_MINE(Trigger.EQUIPPED, Value.NONE), MINING_MODE(Trigger.EQUIPPED, Value.NONE),
        INTERACTION_REACH(Trigger.EQUIPPED, Value.NUMBER), LOOT_LUCK(Trigger.EQUIPPED, Value.NUMBER),
        KILL_HEAL(Trigger.REWARD, Value.NUMBER), SEVERING(Trigger.REWARD, Value.NONE),
        CHANCE_DAMAGE(Trigger.STRIKE, Value.NUMBER), COPY_HARMFUL(Trigger.HIT, Value.TIME),
        STEAL_AIR(Trigger.HIT, Value.NUMBER), TRANSFER_FIRE(Trigger.HIT, Value.TIME), AREA_STATUS(Trigger.HIT, Value.STATUS),
        BLOCKING(Trigger.EQUIPPED, Value.NONE), BLOCK_CAPACITY(Trigger.EQUIPPED, Value.NUMBER),
        BLOCK_CAPACITY_SCALE(Trigger.EQUIPPED, Value.NUMBER), REFLECT_WINDOW(Trigger.EQUIPPED, Value.TIME),
        KNOCKBACK_BOOST(Trigger.DEFENSE, Value.NUMBER), DODGE_STEP(Trigger.DEFENSE, Value.NUMBER), LANDING_BOUNCE(Trigger.DEFENSE, Value.NUMBER),
        DAMPEN_KNOCKBACK(Trigger.HIT, Value.NUMBER),
        PROJECTILE_STATS(Trigger.EQUIPPED, Value.NONE), PROJECTILE_BOUNCE(Trigger.EQUIPPED, Value.NUMBER),
        CRYSTALSHOT(Trigger.EQUIPPED, Value.NUMBER), INVENTORY_CHARGE(Trigger.USE, Value.NUMBER), TILL_RESULT(Trigger.USE, Value.NONE),
        BAREBOW(Trigger.EQUIPPED, Value.NONE), REDIRECTED(Trigger.EQUIPPED, Value.NONE),
        COATING_CAPACITY(Trigger.EQUIPPED, Value.NUMBER), COATING_GROWTH(Trigger.TICK, Value.NUMBER),
        MINING_STREAK(Trigger.MINING, Value.NUMBER), MOSS_XP(Trigger.TICK, Value.NUMBER),
        BULK_QUIVER(Trigger.EQUIPPED, Value.NUMBER), TRICK_QUIVER(Trigger.EQUIPPED, Value.NUMBER),
        EQUIPMENT_POCKETS(Trigger.EQUIPPED, Value.NUMBER),
        SLEEVES(Trigger.EQUIPPED, Value.NUMBER), TOOL_BELT(Trigger.EQUIPPED, Value.NUMBER), SHIELD_STRAP(Trigger.EQUIPPED, Value.NUMBER),
        AIR_JUMPS(Trigger.EQUIPPED, Value.NUMBER), WATER_WALK(Trigger.EQUIPPED, Value.NONE), GLIDING_WINGS(Trigger.EQUIPPED, Value.NONE),
        FEATHER_DESCENT(Trigger.EQUIPPED, Value.NUMBER), GROUND_JUMP(Trigger.EQUIPPED, Value.NUMBER),
        WAR_CHARGE(Trigger.EQUIPPED, Value.NUMBER), SINISTRAL(Trigger.EQUIPPED, Value.NONE), OLYMPIC(Trigger.HIT, Value.NONE),
        FLUID_CAPACITY(Trigger.EQUIPPED, Value.NONE), BUCKETING(Trigger.EQUIPPED, Value.NONE),
        SLURPING(Trigger.EQUIPPED, Value.NONE), SPILLING(Trigger.HIT, Value.NONE), WETTING(Trigger.DEFENSE, Value.NONE),
        SPLASHING(Trigger.USE, Value.NONE), BURSTING(Trigger.DEFENSE, Value.NONE), FIREBREATH(Trigger.EQUIPPED, Value.NONE),
        FIRE_TRAIL(Trigger.EQUIPPED, Value.NONE), SNOW_TRAIL(Trigger.EQUIPPED, Value.NONE),
        FISHING(Trigger.EQUIPPED, Value.NUMBER), FISHING_COLLECTION(Trigger.EQUIPPED, Value.NONE),
        SMASHING(Trigger.EQUIPPED, Value.NONE), FIREPRIMER(Trigger.EQUIPPED, Value.NUMBER),
        FLINGING(Trigger.EQUIPPED, Value.NONE), SPRINGING(Trigger.EQUIPPED, Value.NONE),
        BONKING(Trigger.EQUIPPED, Value.NUMBER), DRILL_ATTACK(Trigger.EQUIPPED, Value.NUMBER),
        SPITTING(Trigger.EQUIPPED, Value.NONE), WARPING(Trigger.EQUIPPED, Value.NONE),
        PARRYING(Trigger.HIT, Value.TIME),
        TOOL_POUCH(Trigger.EQUIPPED, Value.NUMBER), PORTABLE_CRAFTING(Trigger.EQUIPPED, Value.NUMBER),
        HELMET_MAP(Trigger.EQUIPPED, Value.NUMBER), HELMET_DISPLAY(Trigger.EQUIPPED, Value.NUMBER),
        NEARSIGHTED(Trigger.EQUIPPED, Value.NUMBER), FARSIGHTED(Trigger.EQUIPPED, Value.NUMBER), HELMET_ZOOM(Trigger.EQUIPPED, Value.NUMBER),
        DUAL_WIELDING(Trigger.EQUIPPED, Value.NUMBER), UNARMED_OFFHAND(Trigger.EQUIPPED, Value.TIME), EDIBLE_STOCK(Trigger.EQUIPPED, Value.NONE),
        FOOD_NUTRITION(Trigger.EQUIPPED, Value.NUMBER), FOOD_SATURATION(Trigger.EQUIPPED, Value.NUMBER),
        THROWING(Trigger.EQUIPPED, Value.NUMBER), BALLISTA(Trigger.EQUIPPED, Value.NONE),
        GEAR_SMELTING(Trigger.EQUIPPED, Value.NUMBER), GEAR_MELTING(Trigger.HIT, Value.NUMBER), GRAPPLE(Trigger.EQUIPPED, Value.NUMBER),
        SLIME_MAGAZINE(Trigger.EQUIPPED, Value.NUMBER), SLIME_LAUNCHER(Trigger.EQUIPPED, Value.NONE),
        DEFENSE_ATTRIBUTE(Trigger.EQUIPPED, Value.NUMBER), CRITICAL_STRIKE(Trigger.ATTACK, Value.NONE),
        HELD_CHARGE(Trigger.EQUIPPED, Value.NONE), WORN_REDUCTION(Trigger.DEFENSE, Value.NONE),
        WET_WEAR_SAVING(Trigger.WEAR, Value.NUMBER), MAGNETIC_PULL(Trigger.EQUIPPED, Value.NONE),
        SUPPLIED_REPAIR(Trigger.TICK, Value.NONE), SPELL_DAMAGE(Trigger.ATTACK, Value.NUMBER),
        POWERED_DAMAGE(Trigger.ATTACK, Value.NUMBER), SHIELD_PIERCE(Trigger.ATTACK, Value.NONE),
        WEAR_CURVE(Trigger.EQUIPPED, Value.NONE), BLOCK_INSPECTION(Trigger.EQUIPPED, Value.NONE),
        DURABILITY_PROTECTION(Trigger.EQUIPPED, Value.NONE);

        private final Trigger trigger;
        private final Value value;
        Kind(Trigger trigger, Value value) { this.trigger = trigger; this.value = value; }
        public Trigger trigger() { return trigger; }
        public boolean onHit() { return trigger == Trigger.HIT; }
        boolean usesChanceStat() {
            return switch (this) {
                case CRITICAL_STRIKE, EXTRA_DROPS, SHIELD_PIERCE, PIERCE, STATUS, IGNITE, FREEZE, TELEPORT_WARD, HEAL, DAMAGE_ARMOR,
                        EVADE, DODGE_STEP, PROJECTILE_DEFLECT, ATTACKER_FREEZE, NUGGET, MINED_REPAIR, MINING_STATUS,
                        ITEM_DROP, KILL_DROP, SPAWN_SLIME, EXPERIENCE, COPY_DROPS, KILL_HEAL,
                        SAVE_WEAR, REDUCE_WEAR, REPAIR_TICK, COATING_GROWTH, REACTIVE_BLAST, ATTACKER_DISPLACE, REFLECT_KNOCKBACK,
                        HURT_STATUS, BLOCK_IGNITE, BLOCK_ARROW_REPAIR, BLOCK_PROJECTILE_REFLECT -> true;
                default -> false;
            };
        }
        boolean usesCombatAmountStat() {
            return switch (this) {
                case HEAL, KILL_HEAL, DAMAGE_ARMOR, PIERCE, TARGET_DAMAGE, DIRECT_DAMAGE, DRAIN_HEALTH, GUARD, PROTECTION,
                        PROTECTION_CAP, BLOCK_CAPACITY, BLOCK_CAPACITY_SCALE, SHIELD_RECOVERY,
                        REFLECT_DAMAGE, BLOCK_DRAIN, BLOCK_ARROW_REPAIR, BLOCK_PROJECTILE_REFLECT, QUICK_CHARGE, PRECISE_SHOT, ERRATIC_SHOT,
                        SCOPE, MULTISHOT, IMPALING, CRYSTALSHOT, PROJECTILE_BOUNCE, PROJECTILE_KNOCKBACK,
                        EXTRA_DROPS, COPY_DROPS, EXPERIENCE, ITEM_DROP, KILL_DROP, MINED_REPAIR,
                        REACTIVE_BLAST, ATTACKER_DISPLACE, REFLECT_KNOCKBACK -> true;
                default -> false;
            };
        }
        public boolean usesEquippedAmountStat() {
            return switch (this) {
                case WORN_SPEED, WORN_SLOWNESS, WORN_GRAVITY, ARMOR_POWER, SWIM_SPEED, CRITICAL_DAMAGE,
                        ITEM_USE_SPEED, INTERACTION_REACH, PICKUP_REACH, SHORTEN_HARMFUL, CONSUMED_DURATION,
                        DEFENSE_ATTRIBUTE, ENERGY_CAPACITY, COATING_CAPACITY, LUCK, LOOT_LUCK, FISHING, GRAPPLE,
                        AREA_WIDTH, AREA_HEIGHT, AREA_EXPAND -> true;
                default -> false;
            };
        }
        public boolean usesHitVariants() { return this == HIT_VARIANT || this == STATUS_BUNDLE; }
        public boolean countsStrikes() {
            return this == COMBO_DAMAGE || this == COMBO_SPEED || charged();
        }
        public boolean charged() { return this == CHARGE_STRIKE || this == CHARGE_RUSH || this == CHARGE_ARC; }
        public boolean area() {
            return this == AREA_PUSH || this == AREA_DAMAGE || this == CHAIN_DAMAGE || this == SPREAD_EFFECTS
                    || this == POWER_PULSE || this == CHARGE_ARC || this == REACTIVE_BLAST || this == METEOR || this == MOMENTUM
                    || this == AREA_STATUS;
        }
        public boolean fluctuates() { return this == STAT_SHIFT || this == STAT_FLUCTUATION; }
        public boolean dropsItem() { return this == ITEM_DROP || this == KILL_DROP; }
        public boolean adjustsMeal() { return this == FOOD_NUTRITION || this == FOOD_SATURATION; }
        private boolean usesDamageStat() { return this == SPELL_DAMAGE || this == POWERED_DAMAGE; }
        public boolean meleeOnly() {
            return countsStrikes() || this == BLOOD_DAMAGE || this == STORE_ENERGY || this == POWER_PULSE || this == SOUL_COLLECT
                    || this == CHANCE_DAMAGE || this == COPY_HARMFUL || this == STEAL_AIR || this == TRANSFER_FIRE
                    || this == DAMPEN_KNOCKBACK || this == DISPLACE || this == SPILLING || this == PARRYING || this == GEAR_MELTING;
        }
        public boolean usesCharge() {
            return this == FLINGING || this == SPRINGING || this == BONKING || this == DRILL_ATTACK
                    || this == SPITTING || this == WARPING;
        }
        public boolean usesFluid() {
            return this == SLURPING || this == SPILLING || this == WETTING
                    || this == SPLASHING || this == BURSTING || this == FIREBREATH || this == SMASHING || this == SPITTING;
        }
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public enum When implements StringRepresentable {
        ALWAYS, AIRBORNE, NETHER, BELOW_ZERO, DAY, NIGHT, OPEN_SKY, THUNDER, SNEAKING, COLD,
        MISSING_HEALTH, CURRENT_HEALTH, INTACT, HARD_BLOCK, WOODLAND, SPRINTING_MELEE,
        ATTACK, EXPLOSION, RADIATION, REPEATED_DAMAGE, ORE, ORE_ITEMS, CROP, BLOCK, KILL, BLOCK_OR_KILL, BLOCK_KILL_OR_WORN_DAMAGE, EXTREME_TEMPERATURE,
        ABOVE_128, OTHER_DIMENSION, LOW_DURABILITY, HOT, MILD, LOW_LIGHT, OUT_OF_COMBAT, IMMERSED, MAGIC_DAMAGE, MELEE_DAMAGE,
        BRIGHT_LIGHT, WET, NIGHT_OR_END, FALL, FIRE, PROJECTILE, WORN, MAIN_HAND, LOW_BLAST_RESISTANCE, NEAR_LAVA, THUNDER_OPEN_SKY,
        BURNING, FULL_HEALTH, BURNING_ATTACKER, UNDEAD_ATTACKER, ATTACKER_HELD_ITEMS, SKY_LIGHT, HELMET_TOGGLE,
        PROJECTILE_SUBMERGED, EYES_IN_WATER, SUBMERGED_NOT_SNEAKING, RAIN_EXPOSED, FIRE_IMMUNE_TARGET, FIRE_VULNERABLE_TARGET,
        ARMOR_COVERAGE, UNARMORED_TARGET, FULL_HEALTH_TARGET, WORN_DURABILITY, BURNING_NON_FIRE, SHEARING, FISHING, ALL_DROPS,
        MELEE_HIT, BLOCK_OR_MELEE_HIT, POWERED_BLOCK, MOONLIT_BLOCK, GATHER_OR_KILL;

        private boolean targetDamageCondition() {
            return switch (this) {
                case PROJECTILE_SUBMERGED, FIRE_IMMUNE_TARGET, FIRE_VULNERABLE_TARGET, ARMOR_COVERAGE,
                     UNARMORED_TARGET, FULL_HEALTH_TARGET, NIGHT_OR_END -> true;
                default -> false;
            };
        }

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public enum Element implements StringRepresentable {
        PULSE, ELECTRIC, SONIC, VIBRATION;
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public enum Channel implements StringRepresentable {
        ATTACK, ATTACK_SPEED, MINING, ARMOR, RANGED, GUARD, PROJECTILE_VELOCITY;
        private static final Codec<Channel> CODEC = StringRepresentable.fromEnum(Channel::values);
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public enum Impact implements StringRepresentable {
        FIRE, FROST, ELECTRIC, LIGHTNING, FRAGMENT, STATUS, HEAL, BACKLASH;
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public record HitVariant(Impact impact, double amount, int duration, Optional<ResourceLocation> effect) {
        private static final Codec<HitVariant> CODEC = RecordCodecBuilder.<HitVariant>create(fields -> fields.group(
                StringRepresentable.fromEnum(Impact::values).fieldOf("impact").forGetter(HitVariant::impact),
                Codec.doubleRange(0,16).optionalFieldOf("amount",0d).forGetter(HitVariant::amount),
                Codec.intRange(0,1200).optionalFieldOf("duration_ticks",0).forGetter(HitVariant::duration),
                ResourceLocation.CODEC.optionalFieldOf("effect").forGetter(HitVariant::effect)
        ).apply(fields,HitVariant::new)).validate(value -> {
            boolean status = value.impact == Impact.STATUS;
            boolean timed = status || value.impact == Impact.FIRE || value.impact == Impact.FROST;
            if (status != value.effect.isPresent() || status == (value.amount > 0)
                    || status && value.duration == 0 || !timed && value.duration != 0) {
                return DataResult.error(() -> "Hit variant does not accept these damage or status settings");
            }
            return DataResult.success(value);
        });
    }

    public enum AuraEffect implements StringRepresentable {
        GROW_CROPS, HEAL_ANIMALS, ATTRACT_ANIMALS, CALM_MOBS, HEAT_FURNACES;
        public boolean periodic() { return this != CALM_MOBS; }
        public boolean usesAmount() { return this == HEAL_ANIMALS || this == HEAT_FURNACES; }
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public record Aura(AuraEffect effect, double radius, int targets, double amount) {
        private static final int MAX_RADIUS = 6;
        private static final int MAX_TARGETS = 8;
        private static final Codec<Aura> CODEC = RecordCodecBuilder.<Aura>create(fields -> fields.group(
                StringRepresentable.fromEnum(AuraEffect::values).fieldOf("effect").forGetter(Aura::effect),
                Codec.doubleRange(1,MAX_RADIUS).optionalFieldOf("radius",3d).forGetter(Aura::radius),
                Codec.intRange(1,MAX_TARGETS).optionalFieldOf("targets",2).forGetter(Aura::targets),
                Codec.doubleRange(0,20).optionalFieldOf("amount",0d).forGetter(Aura::amount)
        ).apply(fields,Aura::new)).validate(value -> {
            if (value.effect.usesAmount() != (value.amount > 0) || value.effect == AuraEffect.HEAT_FURNACES && value.amount != Math.floor(value.amount)
                    || !value.effect.periodic() && value.targets != 2) {
                return DataResult.error(() -> "Aura does not accept these strength or target settings");
            }
            return DataResult.success(value);
        });

        public double scaledAmount(int rank) { return scaledAmount(rank,OptionalDouble.empty()); }

        public double scaledAmount(int rank, OptionalDouble fitted) {
            double scaled = Math.clamp(fitted.orElse(amount) * rank,0,20);
            return effect == AuraEffect.HEAT_FURNACES ? Math.floor(scaled) : scaled;
        }
    }

    public record Movement(double distance, int settleTicks) {
        private static final Codec<Movement> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(1,32).fieldOf("distance").forGetter(Movement::distance),
                Codec.intRange(1,20).optionalFieldOf("settle_ticks",4).forGetter(Movement::settleTicks)
        ).apply(fields,Movement::new));
    }

    public record ClimateWeights(double drynessWeight, double rainPenalty) {
        private static final Codec<ClimateWeights> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(0,2).optionalFieldOf("dryness_weight",0d).forGetter(ClimateWeights::drynessWeight),
                Codec.doubleRange(0,2).optionalFieldOf("rain_penalty",0d).forGetter(ClimateWeights::rainPenalty)
        ).apply(fields,ClimateWeights::new));
    }

    public record StatCondition(When when, List<Channel> channels, Optional<Double> temperatureNeutral,
                                List<ResourceLocation> dimensions, Map<Channel,Double> flatValues,List<String> blockNamespaces,
                                List<ResourceLocation> excludedDimensions,Map<Channel,Double> ratioValues,
                                Optional<ClimateWeights> climateWeights,Map<Channel,ModelStat> amountStats) {
        public StatCondition(When when, List<Channel> channels, Optional<Double> temperatureNeutral,
                             List<ResourceLocation> dimensions, Map<Channel,Double> flatValues, List<String> blockNamespaces,
                             List<ResourceLocation> excludedDimensions, Map<Channel,Double> ratioValues) {
            this(when, channels, temperatureNeutral, dimensions, flatValues, blockNamespaces, excludedDimensions, ratioValues, Optional.empty());
        }

        public StatCondition(When when,List<Channel> channels,Optional<Double> temperatureNeutral,
                             List<ResourceLocation> dimensions,Map<Channel,Double> flatValues,List<String> blockNamespaces,
                             List<ResourceLocation> excludedDimensions,Map<Channel,Double> ratioValues,Optional<ClimateWeights> climateWeights) {
            this(when,channels,temperatureNeutral,dimensions,flatValues,blockNamespaces,excludedDimensions,ratioValues,climateWeights,Map.of());
        }

        private static final Codec<StatCondition> CODEC = RecordCodecBuilder.<StatCondition>create(fields -> fields.group(
                StringRepresentable.fromEnum(When::values).fieldOf("when").forGetter(StatCondition::when),
                Channel.CODEC.listOf(1, Channel.values().length).fieldOf("channels").forGetter(StatCondition::channels),
                Codec.doubleRange(-1,2).optionalFieldOf("temperature_neutral").forGetter(StatCondition::temperatureNeutral),
                ResourceLocation.CODEC.listOf(1,16).optionalFieldOf("dimensions",List.of()).forGetter(StatCondition::dimensions),
                Codec.unboundedMap(Channel.CODEC,Codec.doubleRange(-64,64)).optionalFieldOf("flat_values",Map.of())
                        .forGetter(StatCondition::flatValues),
                NAMESPACES.optionalFieldOf("block_namespaces",List.of()).forGetter(StatCondition::blockNamespaces),
                ResourceLocation.CODEC.listOf(1,16).optionalFieldOf("excluded_dimensions",List.of()).forGetter(StatCondition::excludedDimensions),
                Codec.unboundedMap(Channel.CODEC,Codec.doubleRange(-2,2)).optionalFieldOf("ratio_values",Map.of()).forGetter(StatCondition::ratioValues),
                ClimateWeights.CODEC.optionalFieldOf("climate").forGetter(StatCondition::climateWeights),
                Codec.unboundedMap(Channel.CODEC,ModelStat.CODEC).optionalFieldOf("amount_stats",Map.of()).forGetter(StatCondition::amountStats)
        ).apply(fields,StatCondition::new)).validate(rule ->
                (rule.contextCondition() && rule.channels().stream().distinct().count() == rule.channels().size()
                        && rule.dimensions().stream().distinct().count() == rule.dimensions().size()
                        && rule.excludedDimensions().stream().distinct().count() == rule.excludedDimensions().size()
                        && rule.channels().containsAll(rule.ratioValues().keySet())
                        && rule.channels().containsAll(rule.amountStats().keySet())
                        && (rule.climateWeights().isEmpty() || rule.temperatureNeutral().isPresent())
                        && java.util.Collections.disjoint(rule.flatValues().keySet(),rule.ratioValues().keySet())
                        && (rule.blockNamespaces().isEmpty() || rule.channels().equals(List.of(Channel.MINING)))
                        && rule.flatValues().keySet().stream().allMatch(channel -> rule.channels().contains(channel)
                                && (channel == Channel.MINING || channel == Channel.ATTACK)))
                        ? DataResult.success(rule) : DataResult.error(() -> "Invalid contextual equipment condition or repeated stat"));

        private boolean contextCondition() {
            return switch (when) {
                case ALWAYS, DAY, NIGHT, OPEN_SKY, THUNDER, COLD, HOT, MILD, EXTREME_TEMPERATURE, WOODLAND,
                     ABOVE_128, OTHER_DIMENSION, LOW_DURABILITY, NIGHT_OR_END, MISSING_HEALTH -> true;
                default -> false;
            };
        }
    }

    public enum ToolInteraction implements StringRepresentable {
        TILL, PATH, STRIP, SHEAR, SHEAR_AREA, HARVEST, IGNITE, LIGHT, BRUSH, EXCHANGE, OFFHANDED;
        public static final Codec<ToolInteraction> CODEC = StringRepresentable.fromEnum(ToolInteraction::values);
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public record ProjectileTuning(double velocity, double spread, double damage, int fuseTicks, double shooterDamage,
                                  Optional<ModelStat> velocityStat, Optional<ModelStat> spreadStat, Optional<ModelStat> damageStat) {
        public ProjectileTuning(double velocity, double spread, double damage, int fuseTicks, double shooterDamage) {
            this(velocity, spread, damage, fuseTicks, shooterDamage, Optional.empty(), Optional.empty(), Optional.empty());
        }

        private static final Codec<ProjectileTuning> CODEC = RecordCodecBuilder.<ProjectileTuning>create(fields -> fields.group(
                Codec.doubleRange(-.75,2).optionalFieldOf("velocity",0d).forGetter(ProjectileTuning::velocity),
                Codec.doubleRange(-.95,3).optionalFieldOf("spread",0d).forGetter(ProjectileTuning::spread),
                Codec.doubleRange(0,16).optionalFieldOf("damage",0d).forGetter(ProjectileTuning::damage),
                Codec.intRange(0,1200).optionalFieldOf("fuse_ticks",0).forGetter(ProjectileTuning::fuseTicks),
                Codec.doubleRange(0,8).optionalFieldOf("shooter_damage",0d).forGetter(ProjectileTuning::shooterDamage),
                ModelStat.CODEC.optionalFieldOf("velocity_stat").forGetter(ProjectileTuning::velocityStat),
                ModelStat.CODEC.optionalFieldOf("spread_stat").forGetter(ProjectileTuning::spreadStat),
                ModelStat.CODEC.optionalFieldOf("damage_stat").forGetter(ProjectileTuning::damageStat)
        ).apply(fields,ProjectileTuning::new)).validate(tuning -> tuning.velocity == 0 && tuning.spread == 0 && tuning.damage == 0
                && tuning.fuseTicks == 0 && tuning.shooterDamage == 0 && tuning.velocityStat().isEmpty()
                && tuning.spreadStat().isEmpty() && tuning.damageStat().isEmpty()
                ? DataResult.error(() -> "Projectile tuning requires a nonzero stat") : DataResult.success(tuning));
    }

    public enum Coating implements StringRepresentable {
        BARKSKIN, OVERSLIME, FROSTSHIELD;
        public static final Codec<Coating> CODEC = StringRepresentable.fromEnum(Coating::values);
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public record CoatingCharge(ResourceLocation damageTag,double pointsPerDamage) {
        private static final Codec<CoatingCharge> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("damage_tag").forGetter(CoatingCharge::damageTag),
                Codec.doubleRange(.125,16).optionalFieldOf("points_per_damage",1d).forGetter(CoatingCharge::pointsPerDamage)
        ).apply(fields,CoatingCharge::new));
    }

    public record UseCharge(int ticks,double forward,double lift,double reach,int travelTicks,
                            Optional<ModelStat> drawTimeStat,Optional<ModelStat> forceStat,
                            Optional<ModelStat> reachStat,Optional<ModelStat> travelTimeStat) {
        private static final Codec<UseCharge> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(1,120).fieldOf("ticks").forGetter(UseCharge::ticks),
                Codec.doubleRange(0,2.5).optionalFieldOf("forward",0d).forGetter(UseCharge::forward),
                Codec.doubleRange(0,2).optionalFieldOf("lift",0d).forGetter(UseCharge::lift),
                Codec.doubleRange(1,12).optionalFieldOf("reach",4d).forGetter(UseCharge::reach),
                Codec.intRange(1,30).optionalFieldOf("travel_ticks",12).forGetter(UseCharge::travelTicks),
                ModelStat.CODEC.optionalFieldOf("draw_time_stat").forGetter(UseCharge::drawTimeStat),
                ModelStat.CODEC.optionalFieldOf("force_stat").forGetter(UseCharge::forceStat),
                ModelStat.CODEC.optionalFieldOf("reach_stat").forGetter(UseCharge::reachStat),
                ModelStat.CODEC.optionalFieldOf("travel_time_stat").forGetter(UseCharge::travelTimeStat)
        ).apply(fields,UseCharge::new));

        public UseCharge(int ticks,double forward,double lift,double reach,int travelTicks) {
            this(ticks,forward,lift,reach,travelTicks,Optional.empty(),Optional.empty(),Optional.empty(),Optional.empty());
        }

        public boolean modeled() {
            return drawTimeStat.isPresent() || forceStat.isPresent() || reachStat.isPresent() || travelTimeStat.isPresent();
        }

        public UseCharge fitted(Function<ModelStat,OptionalDouble> models) {
            if (!modeled()) return this;
            double force = multiplier(forceStat,models);
            return new UseCharge(
                    (int)Math.round(Math.clamp(ticks*multiplier(drawTimeStat,models),1,120)),
                    Math.clamp(forward*force,0,2.5),Math.clamp(lift*force,0,2),
                    Math.clamp(reach*multiplier(reachStat,models),1,12),
                    (int)Math.round(Math.clamp(travelTicks*multiplier(travelTimeStat,models),1,30)));
        }

        private static double multiplier(Optional<ModelStat> stat,Function<ModelStat,OptionalDouble> models) {
            return stat.map(source -> Math.clamp(models.apply(source).orElse(1),.125,8)).orElse(1d);
        }

        private boolean applies(Kind kind) {
            return switch (kind) {
                case FLINGING, DRILL_ATTACK -> forward > 0;
                case SPRINGING -> lift > 0;
                case BONKING, WARPING -> forward == 0 && lift == 0;
                case SPITTING -> forward > 0 && lift == 0;
                default -> false;
            };
        }
    }

    public record Meal(int nutrition,double saturation,int wear,int ticks,double counterChance,
                       Optional<ResourceLocation> clearEffect,boolean cureHarmful) {
        public static final int MAX_NUTRITION = 20;
        public static final double MAX_SATURATION = 2;
        public static final Codec<Meal> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(1,MAX_NUTRITION).fieldOf("nutrition").forGetter(Meal::nutrition),
                Codec.doubleRange(0,MAX_SATURATION).fieldOf("saturation").forGetter(Meal::saturation),
                Codec.intRange(1,64).fieldOf("wear").forGetter(Meal::wear),
                Codec.intRange(8,160).optionalFieldOf("ticks",32).forGetter(Meal::ticks),
                Codec.doubleRange(0,1).optionalFieldOf("counter_chance",0d).forGetter(Meal::counterChance),
                ResourceLocation.CODEC.optionalFieldOf("clear_effect").forGetter(Meal::clearEffect),
                Codec.BOOL.optionalFieldOf("cure_harmful",false).forGetter(Meal::cureHarmful)
        ).apply(fields,Meal::new));

        public double counterChance(int rank) { return Math.min(1,counterChance*rank); }
    }

    public record RepairPayment(ResourceLocation provider, Map<ResourceLocation, Integer> cost,
                                Map<ResourceLocation, ModelStat> costStats, boolean perWear,
                                Optional<ModelStat> costMultiplierStat) {
        private static final int MAX_COST = 1_000_000;
        private static final int MAX_RESOURCES = 16;
        private static final Codec<RepairPayment> CODEC = RecordCodecBuilder.<RepairPayment>create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("provider").forGetter(RepairPayment::provider),
                Codec.unboundedMap(ResourceLocation.CODEC, Codec.intRange(1, MAX_COST)).fieldOf("cost").forGetter(RepairPayment::cost),
                Codec.unboundedMap(ResourceLocation.CODEC, ModelStat.CODEC).optionalFieldOf("cost_stats", Map.of()).forGetter(RepairPayment::costStats),
                Codec.BOOL.optionalFieldOf("per_wear", false).forGetter(RepairPayment::perWear),
                ModelStat.CODEC.optionalFieldOf("cost_multiplier_stat").forGetter(RepairPayment::costMultiplierStat)
        ).apply(fields, RepairPayment::new)).validate(payment -> {
            if (payment.cost.isEmpty() || payment.cost.size() > MAX_RESOURCES)
                return DataResult.error(() -> "Repair payment requires between one and sixteen costs");
            if (!payment.cost.keySet().containsAll(payment.costStats.keySet()))
                return DataResult.error(() -> "Each repair payment cost stat requires a fixed cost for the same resource");
            return DataResult.success(payment);
        });

        public RepairPayment(ResourceLocation provider, Map<ResourceLocation, Integer> cost) {
            this(provider, cost, Map.of(), false, Optional.empty());
        }

        public RepairPayment(ResourceLocation provider, Map<ResourceLocation, Integer> cost,
                             Map<ResourceLocation, ModelStat> costStats, boolean perWear) {
            this(provider, cost, costStats, perWear, Optional.empty());
        }

        public RepairPayment {
            cost = Map.copyOf(cost);
            costStats = Map.copyOf(costStats);
        }

        public Map<ResourceLocation, Integer> fittedCost(Function<ModelStat, OptionalDouble> models) {
            if (costStats.isEmpty() && costMultiplierStat.isEmpty()) return cost;
            double multiplier = costMultiplierStat.map(models).orElseGet(OptionalDouble::empty).orElse(1);
            var fitted = new HashMap<ResourceLocation, Integer>(cost.size());
            cost.forEach((resource, fallback) -> {
                var stat = costStats.get(resource);
                double amount = stat == null ? fallback : models.apply(stat).orElse(fallback);
                fitted.put(resource, (int) Math.clamp(Math.round(amount * multiplier), 1, MAX_COST));
            });
            return Map.copyOf(fitted);
        }
    }

    public record RepairSupply(Optional<ResourceLocation> itemTag, Optional<ResourceLocation> blockTag,
                               Optional<ResourceLocation> equipmentMaterial, int ticksPerPoint, int blockUnits,
                               double minimumWear, Optional<ModelStat> rateStat, Optional<ModelStat> blockUnitsStat,
                               Optional<ModelStat> minimumWearStat) {
        private static final Codec<RepairSupply> CODEC = RecordCodecBuilder.<RepairSupply>create(fields -> fields.group(
                ResourceLocation.CODEC.optionalFieldOf("item_tag").forGetter(RepairSupply::itemTag),
                ResourceLocation.CODEC.optionalFieldOf("block_tag").forGetter(RepairSupply::blockTag),
                ResourceLocation.CODEC.optionalFieldOf("equipment_material").forGetter(RepairSupply::equipmentMaterial),
                Codec.intRange(0,Integer.MAX_VALUE).optionalFieldOf("ticks_per_point",256).forGetter(RepairSupply::ticksPerPoint),
                Codec.intRange(0,Integer.MAX_VALUE).optionalFieldOf("block_units",9).forGetter(RepairSupply::blockUnits),
                Codec.doubleRange(0,1).optionalFieldOf("minimum_wear",0d).forGetter(RepairSupply::minimumWear),
                ModelStat.CODEC.optionalFieldOf("rate_stat").forGetter(RepairSupply::rateStat),
                ModelStat.CODEC.optionalFieldOf("block_units_stat").forGetter(RepairSupply::blockUnitsStat),
                ModelStat.CODEC.optionalFieldOf("minimum_wear_stat").forGetter(RepairSupply::minimumWearStat)
        ).apply(fields,RepairSupply::new)).validate(rule -> rule.itemTag().isPresent() || rule.blockTag().isPresent()
                || rule.equipmentMaterial().isPresent() ? DataResult.success(rule) : DataResult.error(() -> "Expected a repair supply"));
    }

    public record Maintenance(int partsPerSlot, Optional<Integer> twoPartEquipment, boolean repairInInventory,
                              Optional<Integer> fullSetSlots,int twoPartHeadBonus,Optional<RepairPayment> repairPayment,
                              boolean repairOnlyWhenIdle, Optional<ModelStat> wetWearStat, Optional<RepairSupply> repairSupply,
                              Optional<Double> wearCurve) {
        private static final Maintenance DEFAULT = new Maintenance(1,Optional.empty(),false,Optional.empty(),0,Optional.empty());
        private static final Codec<Maintenance> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(1,64).optionalFieldOf("parts_per_slot",1).forGetter(Maintenance::partsPerSlot),
                Codec.intRange(1,64).optionalFieldOf("two_part_equipment").forGetter(Maintenance::twoPartEquipment),
                Codec.BOOL.optionalFieldOf("repair_in_inventory",false).forGetter(Maintenance::repairInInventory),
                Codec.intRange(1,32).optionalFieldOf("full_set_slots").forGetter(Maintenance::fullSetSlots),
                Codec.intRange(0,32).optionalFieldOf("two_part_head_bonus",0).forGetter(Maintenance::twoPartHeadBonus),
                RepairPayment.CODEC.optionalFieldOf("repair_payment").forGetter(Maintenance::repairPayment),
                Codec.BOOL.optionalFieldOf("repair_only_when_idle",false).forGetter(Maintenance::repairOnlyWhenIdle),
                ModelStat.CODEC.optionalFieldOf("wet_wear_stat").forGetter(Maintenance::wetWearStat),
                RepairSupply.CODEC.optionalFieldOf("repair_supply").forGetter(Maintenance::repairSupply),
                Codec.doubleRange(-8,8).optionalFieldOf("wear_curve").forGetter(Maintenance::wearCurve)
        ).apply(fields,Maintenance::new));

        public Maintenance(int partsPerSlot,Optional<Integer> twoPartEquipment,boolean repairInInventory,
                           Optional<Integer> fullSetSlots,int twoPartHeadBonus,Optional<RepairPayment> repairPayment,
                           boolean repairOnlyWhenIdle,Optional<ModelStat> wetWearStat,Optional<RepairSupply> repairSupply) {
            this(partsPerSlot,twoPartEquipment,repairInInventory,fullSetSlots,twoPartHeadBonus,repairPayment,repairOnlyWhenIdle,
                    wetWearStat,repairSupply,Optional.empty());
        }

        public Maintenance(int partsPerSlot,Optional<Integer> twoPartEquipment,boolean repairInInventory,
                           Optional<Integer> fullSetSlots,int twoPartHeadBonus,Optional<RepairPayment> repairPayment,
                           boolean repairOnlyWhenIdle,Optional<ModelStat> wetWearStat) {
            this(partsPerSlot,twoPartEquipment,repairInInventory,fullSetSlots,twoPartHeadBonus,repairPayment,repairOnlyWhenIdle,wetWearStat,Optional.empty());
        }

        public Maintenance(int partsPerSlot,Optional<Integer> twoPartEquipment,boolean repairInInventory,
                           Optional<Integer> fullSetSlots,int twoPartHeadBonus,Optional<RepairPayment> repairPayment,
                           boolean repairOnlyWhenIdle) {
            this(partsPerSlot,twoPartEquipment,repairInInventory,fullSetSlots,twoPartHeadBonus,repairPayment,repairOnlyWhenIdle,Optional.empty());
        }

        public Maintenance(int partsPerSlot,Optional<Integer> twoPartEquipment,boolean repairInInventory,
                           Optional<Integer> fullSetSlots,int twoPartHeadBonus,Optional<RepairPayment> repairPayment) {
            this(partsPerSlot,twoPartEquipment,repairInInventory,fullSetSlots,twoPartHeadBonus,repairPayment,false);
        }

        public int partsPerSlot(int fittedParts) {
            return fittedParts == 2 ? twoPartEquipment.orElse(partsPerSlot) : partsPerSlot;
        }
    }

    public record Equipped(List<StatCondition> statConditions, int burnTicks, Optional<ResourceLocation> enchantment,
                           Optional<ToolInteraction> toolInteraction, Optional<ProjectileTuning> projectile, Optional<Coating> coating,
                           int miningSteps, Optional<UseCharge> charge, double unequipDamage,
                           Map<ResourceLocation,Integer> immunityLimits, Optional<Meal> meal, Optional<ResourceLocation> repairItem,
                           List<ResourceLocation> crystalItems,Optional<CoatingCharge> coatingCharge,int throwHarvestTicks,
                           Maintenance maintenance) {
        public static final Equipped DEFAULT = new Equipped(List.of(),0,Optional.empty(),Optional.empty(),Optional.empty(),Optional.empty(),0);
        private static final Codec<Equipped> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                StatCondition.CODEC.listOf(0,8).optionalFieldOf("stat_conditions",List.of()).forGetter(Equipped::statConditions),
                Codec.intRange(0,12000).optionalFieldOf("burn_ticks",0).forGetter(Equipped::burnTicks),
                ResourceLocation.CODEC.optionalFieldOf("enchantment").forGetter(Equipped::enchantment),
                ToolInteraction.CODEC.optionalFieldOf("tool_interaction").forGetter(Equipped::toolInteraction),
                ProjectileTuning.CODEC.optionalFieldOf("projectile").forGetter(Equipped::projectile),
                Coating.CODEC.optionalFieldOf("coating").forGetter(Equipped::coating),
                Codec.intRange(0,32).optionalFieldOf("mining_steps",0).forGetter(Equipped::miningSteps),
                UseCharge.CODEC.optionalFieldOf("use_charge").forGetter(Equipped::charge),
                Codec.doubleRange(0,8).optionalFieldOf("unequip_damage",0d).forGetter(Equipped::unequipDamage),
                Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(1,16)).optionalFieldOf("immunity_limits",Map.of())
                        .forGetter(Equipped::immunityLimits),
                Meal.CODEC.optionalFieldOf("meal").forGetter(Equipped::meal),
                ResourceLocation.CODEC.optionalFieldOf("repair_item").forGetter(Equipped::repairItem),
                ResourceLocation.CODEC.listOf(0,8).optionalFieldOf("crystal_items",List.of()).forGetter(Equipped::crystalItems),
                CoatingCharge.CODEC.optionalFieldOf("coating_charge").forGetter(Equipped::coatingCharge),
                Codec.intRange(0,120).optionalFieldOf("throw_harvest_ticks",0).forGetter(Equipped::throwHarvestTicks),
                Maintenance.CODEC.optionalFieldOf("maintenance",Maintenance.DEFAULT).forGetter(Equipped::maintenance)
        ).apply(fields,Equipped::new));

        public Equipped(List<StatCondition> statConditions, int burnTicks, Optional<ResourceLocation> enchantment,
                        Optional<ToolInteraction> toolInteraction, Optional<ProjectileTuning> projectile,
                        Optional<Coating> coating, int miningSteps) {
            this(statConditions,burnTicks,enchantment,toolInteraction,projectile,coating,miningSteps,Optional.empty(),0,Map.of(),
                    Optional.empty(),Optional.empty(),List.of(),Optional.empty(),0,Maintenance.DEFAULT);
        }

        public Equipped(List<StatCondition> statConditions, int burnTicks, Optional<ResourceLocation> enchantment,
                        Optional<ToolInteraction> toolInteraction) {
            this(statConditions,burnTicks,enchantment,toolInteraction,Optional.empty(),Optional.empty(),0);
        }

        public Equipped(List<StatCondition> statConditions, int burnTicks, Optional<ResourceLocation> enchantment,
                        Optional<ToolInteraction> toolInteraction, Optional<ProjectileTuning> projectile) {
            this(statConditions,burnTicks,enchantment,toolInteraction,projectile,Optional.empty(),0);
        }

        public Equipped(List<StatCondition> statConditions, int burnTicks, Optional<ResourceLocation> enchantment,
                        Optional<ToolInteraction> toolInteraction, Optional<ProjectileTuning> projectile, Optional<Coating> coating) {
            this(statConditions,burnTicks,enchantment,toolInteraction,projectile,coating,0);
        }
    }

    public record HeldCharge(double pointsPerSecond, double damageMultiplier, Optional<ModelStat> rateStat,
                             Optional<ModelStat> damageStat) {
        private static final Codec<HeldCharge> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(0,100).optionalFieldOf("points_per_second",0d).forGetter(HeldCharge::pointsPerSecond),
                Codec.doubleRange(1,4).optionalFieldOf("damage_multiplier",1d).forGetter(HeldCharge::damageMultiplier),
                ModelStat.CODEC.optionalFieldOf("rate_stat").forGetter(HeldCharge::rateStat),
                ModelStat.CODEC.optionalFieldOf("damage_stat").forGetter(HeldCharge::damageStat)
        ).apply(fields,HeldCharge::new));
    }

    public record Reserve(int capacity, int repairPoints, int repairBatch, Optional<FluidUse> fluidUse,
                          Optional<HeldCharge> heldCharge, Optional<ModelStat> capacityStat) {
        public static final Reserve DEFAULT = new Reserve(0,0,0);

        public Reserve(int capacity,int repairPoints,int repairBatch,Optional<FluidUse> fluidUse,Optional<HeldCharge> heldCharge) {
            this(capacity,repairPoints,repairBatch,fluidUse,heldCharge,Optional.empty());
        }

        public Reserve(int capacity, int repairPoints, int repairBatch, Optional<FluidUse> fluidUse) {
            this(capacity, repairPoints, repairBatch, fluidUse, Optional.empty());
        }

        public Reserve(int capacity, int repairPoints, int repairBatch) {
            this(capacity,repairPoints,repairBatch,Optional.empty());
        }

        public Reserve(int capacity, int repairPoints) {
            this(capacity,repairPoints,0);
        }

        private static final Codec<Reserve> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0,1000000).optionalFieldOf("capacity",0).forGetter(Reserve::capacity),
                Codec.intRange(0,1024).optionalFieldOf("repair_points",0).forGetter(Reserve::repairPoints),
                Codec.intRange(0,1024).optionalFieldOf("repair_batch",0).forGetter(Reserve::repairBatch),
                FluidUse.CODEC.optionalFieldOf("fluid_use").forGetter(Reserve::fluidUse),
                HeldCharge.CODEC.optionalFieldOf("held_charge").forGetter(Reserve::heldCharge),
                ModelStat.CODEC.optionalFieldOf("capacity_stat").forGetter(Reserve::capacityStat)
        ).apply(fields,Reserve::new));
    }

    public record Freezing(int extraTicksPerLevel,int randomTicks,int durability) {
        static final Freezing NONE = new Freezing(0,0,0);
        private static final Codec<Freezing> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0,12000).optionalFieldOf("extra_ticks_per_level",0).forGetter(Freezing::extraTicksPerLevel),
                Codec.intRange(0,12000).optionalFieldOf("random_ticks",0).forGetter(Freezing::randomTicks),
                Codec.intRange(0,64).optionalFieldOf("durability_use",0).forGetter(Freezing::durability)
        ).apply(fields,Freezing::new));
    }

    public record StatusStacking(int maxTicks,int maxLevel) {
        private static final Codec<StatusStacking> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(1,12000).fieldOf("max_ticks").forGetter(StatusStacking::maxTicks),
                Codec.intRange(1,256).fieldOf("max_level").forGetter(StatusStacking::maxLevel)
        ).apply(fields,StatusStacking::new));
    }

    private static final Codec<List<String>> NAMESPACES = Codec.STRING.listOf(1,16).validate(names ->
            names.stream().allMatch(name -> !name.isEmpty() && ResourceLocation.tryBuild(name,"context") != null)
                    && names.stream().distinct().count() == names.size()
                    ? DataResult.success(names) : DataResult.error(() -> "Invalid or repeated registry namespace"));

    public record ModelStat(ResourceLocation model, String stat) {
        static final Codec<ModelStat> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("model").forGetter(ModelStat::model),
                Codec.STRING.validate(name -> name.matches("[a-z0-9_]+") ? DataResult.success(name)
                        : DataResult.error(() -> "Invalid material stat name")).fieldOf("stat").forGetter(ModelStat::stat)
        ).apply(fields, ModelStat::new));
    }

    public record HeldLight(ModelStat brightnessStat, int levelCap) {
        private static final Codec<HeldLight> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ModelStat.CODEC.fieldOf("brightness_stat").forGetter(HeldLight::brightnessStat),
                Codec.intRange(1,64).optionalFieldOf("level_cap",64).forGetter(HeldLight::levelCap)
        ).apply(fields, HeldLight::new));
    }

    public record HitStatus(int extraTicksPerLevel, Optional<Integer> amplifier, boolean onAttacker,
                            Optional<StatusStacking> stacking,boolean meleeOnly,int weaponAmplifierBonus,
                            Optional<ModelStat> durationStat, boolean freezableTarget, Optional<HeldLight> heldLight,
                            boolean durationStatBaseOnly) {
        public static final HitStatus DEFAULT = new HitStatus(0,Optional.empty(),false,Optional.empty(),false,0);

        public HitStatus(int extraTicksPerLevel, Optional<Integer> amplifier, boolean onAttacker,
                         Optional<StatusStacking> stacking, boolean meleeOnly, int weaponAmplifierBonus) {
            this(extraTicksPerLevel, amplifier, onAttacker, stacking, meleeOnly, weaponAmplifierBonus, Optional.empty(), false);
        }

        public HitStatus(int extraTicksPerLevel, Optional<Integer> amplifier, boolean onAttacker,
                         Optional<StatusStacking> stacking, boolean meleeOnly, int weaponAmplifierBonus,
                         Optional<ModelStat> durationStat, boolean freezableTarget) {
            this(extraTicksPerLevel, amplifier, onAttacker, stacking, meleeOnly, weaponAmplifierBonus,
                    durationStat, freezableTarget, Optional.empty());
        }

        public HitStatus(int extraTicksPerLevel, Optional<Integer> amplifier, boolean onAttacker,
                         Optional<StatusStacking> stacking, boolean meleeOnly, int weaponAmplifierBonus,
                         Optional<ModelStat> durationStat, boolean freezableTarget, Optional<HeldLight> heldLight) {
            this(extraTicksPerLevel, amplifier, onAttacker, stacking, meleeOnly, weaponAmplifierBonus,
                    durationStat, freezableTarget, heldLight, false);
        }

        private static final Codec<HitStatus> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0,12000).optionalFieldOf("extra_ticks_per_level",0).forGetter(HitStatus::extraTicksPerLevel),
                Codec.intRange(0,255).optionalFieldOf("amplifier").forGetter(HitStatus::amplifier),
                Codec.BOOL.optionalFieldOf("on_attacker",false).forGetter(HitStatus::onAttacker),
                StatusStacking.CODEC.optionalFieldOf("stacking").forGetter(HitStatus::stacking),
                Codec.BOOL.optionalFieldOf("melee_only",false).forGetter(HitStatus::meleeOnly),
                Codec.intRange(0,16).optionalFieldOf("weapon_amplifier_bonus",0).forGetter(HitStatus::weaponAmplifierBonus),
                ModelStat.CODEC.optionalFieldOf("duration_stat").forGetter(HitStatus::durationStat),
                Codec.BOOL.optionalFieldOf("freezable_target",false).forGetter(HitStatus::freezableTarget),
                HeldLight.CODEC.optionalFieldOf("held_light").forGetter(HitStatus::heldLight),
                Codec.BOOL.optionalFieldOf("duration_stat_base_only",false).forGetter(HitStatus::durationStatBaseOnly)
        ).apply(fields,HitStatus::new));

        boolean applies(Kind kind) {
            if (durationStatBaseOnly && durationStat.isEmpty()) return false;
            boolean durationOnly = amplifier.isEmpty() && !onAttacker && stacking.isEmpty() && !meleeOnly
                    && weaponAmplifierBonus == 0 && !freezableTarget && heldLight.isEmpty();
            return switch (kind) {
                case STATUS -> true;
                case IGNITE, TELEPORT_WARD, AREA_STATUS, MINING_STATUS, HURT_STATUS, ATTACKER_STATUS, BLOCK_IGNITE -> durationOnly;
                case FREEZE, ATTACKER_FREEZE -> durationOnly && extraTicksPerLevel == 0;
                default -> equals(DEFAULT);
            };
        }
    }

    public record Drain(int wearPerLevel, boolean meleeCritical, Optional<ResourceLocation> excludedTargets) {
        public static final Drain DEFAULT = new Drain(0,false,Optional.empty());
        private static final Codec<Drain> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0,64).optionalFieldOf("wear_per_level",0).forGetter(Drain::wearPerLevel),
                Codec.BOOL.optionalFieldOf("melee_critical",false).forGetter(Drain::meleeCritical),
                ResourceLocation.CODEC.optionalFieldOf("excluded_targets").forGetter(Drain::excludedTargets)
        ).apply(fields,Drain::new));
    }

    public record DamageAdjustment(boolean flat, Optional<ModelStat> amountStat, double armorPiercePerLevel,
                                   double rainMultiplier, boolean burningAttacker, int levelCap, Optional<When> condition) {
        public DamageAdjustment(boolean flat, Optional<ModelStat> amountStat, double armorPiercePerLevel,
                                double rainMultiplier, boolean burningAttacker, int levelCap) {
            this(flat, amountStat, armorPiercePerLevel, rainMultiplier, burningAttacker, levelCap, Optional.empty());
        }

        private static final Codec<DamageAdjustment> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.BOOL.optionalFieldOf("flat", false).forGetter(DamageAdjustment::flat),
                ModelStat.CODEC.optionalFieldOf("amount_stat").forGetter(DamageAdjustment::amountStat),
                Codec.doubleRange(0,1).optionalFieldOf("armor_pierce_per_level",0d).forGetter(DamageAdjustment::armorPiercePerLevel),
                Codec.doubleRange(1,4).optionalFieldOf("rain_multiplier",1d).forGetter(DamageAdjustment::rainMultiplier),
                Codec.BOOL.optionalFieldOf("burning_attacker",false).forGetter(DamageAdjustment::burningAttacker),
                Codec.intRange(1,64).optionalFieldOf("level_cap",64).forGetter(DamageAdjustment::levelCap),
                StringRepresentable.fromEnum(When::values).optionalFieldOf("condition").forGetter(DamageAdjustment::condition)
        ).apply(fields, DamageAdjustment::new));
    }

    public record TargetFilter(List<String> namespaces,Optional<ResourceLocation> excludedTag,boolean meleeOnly,
                               Optional<DamageAdjustment> damageAdjustment, Optional<Integer> maxTargetLight,
                               List<String> attackerBlockNamespaces) {
        private static final TargetFilter ANY = new TargetFilter(List.of(),Optional.empty(),false);

        public TargetFilter(List<String> namespaces,Optional<ResourceLocation> excludedTag,boolean meleeOnly) {
            this(namespaces, excludedTag, meleeOnly, Optional.empty());
        }

        public TargetFilter(List<String> namespaces, Optional<ResourceLocation> excludedTag, boolean meleeOnly,
                            Optional<DamageAdjustment> damageAdjustment) {
            this(namespaces, excludedTag, meleeOnly, damageAdjustment, Optional.empty());
        }

        public TargetFilter(List<String> namespaces, Optional<ResourceLocation> excludedTag, boolean meleeOnly,
                            Optional<DamageAdjustment> damageAdjustment, Optional<Integer> maxTargetLight) {
            this(namespaces,excludedTag,meleeOnly,damageAdjustment,maxTargetLight,List.of());
        }

        private static final Codec<TargetFilter> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                NAMESPACES.optionalFieldOf("namespaces",List.of()).forGetter(TargetFilter::namespaces),
                ResourceLocation.CODEC.optionalFieldOf("excluded_tag").forGetter(TargetFilter::excludedTag),
                Codec.BOOL.optionalFieldOf("melee_only",false).forGetter(TargetFilter::meleeOnly),
                DamageAdjustment.CODEC.optionalFieldOf("damage_adjustment").forGetter(TargetFilter::damageAdjustment),
                Codec.intRange(0,15).optionalFieldOf("max_target_light").forGetter(TargetFilter::maxTargetLight),
                NAMESPACES.optionalFieldOf("attacker_block_namespaces",List.of()).forGetter(TargetFilter::attackerBlockNamespaces)
        ).apply(fields,TargetFilter::new));
    }

    public record FlatReflection(double constant,double random,int wear,Optional<ModelStat> constantStat,
                                 Optional<ModelStat> randomStat,Optional<ModelStat> wearStat) {
        public FlatReflection(double constant,double random,int wear) {
            this(constant,random,wear,Optional.empty(),Optional.empty(),Optional.empty());
        }

        private static final Codec<FlatReflection> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(0,64).optionalFieldOf("constant",0d).forGetter(FlatReflection::constant),
                Codec.doubleRange(0,64).optionalFieldOf("random",0d).forGetter(FlatReflection::random),
                Codec.intRange(0,16).optionalFieldOf("wear",0).forGetter(FlatReflection::wear),
                ModelStat.CODEC.optionalFieldOf("constant_stat").forGetter(FlatReflection::constantStat),
                ModelStat.CODEC.optionalFieldOf("random_stat").forGetter(FlatReflection::randomStat),
                ModelStat.CODEC.optionalFieldOf("wear_stat").forGetter(FlatReflection::wearStat)
        ).apply(fields,FlatReflection::new));

        public boolean hasModel() { return constantStat.isPresent() || randomStat.isPresent() || wearStat.isPresent(); }

        public FlatReflection fitted(java.util.function.Function<ModelStat,java.util.OptionalDouble> model) {
            if (!hasModel()) return this;
            return new FlatReflection(Math.clamp(fittedValue(constantStat,constant,model),0,64),
                    Math.clamp(fittedValue(randomStat,random,model),0,64),
                    (int)Math.clamp(Math.round(fittedValue(wearStat,wear,model)),0,16));
        }

        private static double fittedValue(Optional<ModelStat> source,double fallback,
                java.util.function.Function<ModelStat,java.util.OptionalDouble> model) {
            return source.map(model).orElseGet(java.util.OptionalDouble::empty).orElse(fallback);
        }
    }

    public record Area(double radius, int targets) {
        private static final Codec<Double> RADIUS = Codec.doubleRange(1,12);
        private static final Codec<Integer> TARGETS = Codec.intRange(1,12);
        public static final Codec<Area> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                RADIUS.fieldOf("radius").forGetter(Area::radius),
                TARGETS.fieldOf("targets").forGetter(Area::targets)
        ).apply(fields, Area::new));
    }

    public Area fittedArea(OptionalDouble radius, OptionalDouble targets) {
        var field = aura.orElse(null);
        double baseRadius = field == null ? combat.radius() : field.radius();
        int baseTargets = field == null ? combat.targets() : field.targets();
        return new Area(Math.clamp(radius.orElse(baseRadius),1,field == null ? 12 : Aura.MAX_RADIUS),
                (int)Math.round(Math.clamp(targets.orElse(baseTargets),1,field == null ? 12 : Aura.MAX_TARGETS)));
    }

    public record Combat(Optional<ResourceLocation> targetTag, double radius, int targets, int hits, int window,
                         double health, int energy, Element element, Optional<ResourceLocation> rewardItem,
                         Optional<ResourceLocation> rewardEntity, Freezing freezing, HitStatus hitStatus, Drain drain,
                         Optional<ResourceLocation> shearedWoolPalette,TargetFilter targetFilter,Optional<FlatReflection> flatReflection) {
        public static final Combat DEFAULT = new Combat(Optional.empty(),4,3,3,60,2,64,Element.PULSE);
        public Combat(Optional<ResourceLocation> targetTag, double radius, int targets, int hits, int window,
                      double health, int energy, Element element) {
            this(targetTag,radius,targets,hits,window,health,energy,element,Optional.empty(),Optional.empty(),
                    Freezing.NONE,HitStatus.DEFAULT,Drain.DEFAULT,Optional.empty(),TargetFilter.ANY,Optional.empty());
        }
        private static final Codec<Combat> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.optionalFieldOf("target_tag").forGetter(Combat::targetTag),
                Area.RADIUS.optionalFieldOf("radius",4d).forGetter(Combat::radius),
                Area.TARGETS.optionalFieldOf("targets",3).forGetter(Combat::targets),
                Codec.intRange(1,32).optionalFieldOf("hits",3).forGetter(Combat::hits),
                Codec.intRange(1,1200).optionalFieldOf("window_ticks",60).forGetter(Combat::window),
                Codec.doubleRange(0.1,40).optionalFieldOf("health",2d).forGetter(Combat::health),
                Codec.intRange(1,100000).optionalFieldOf("energy",64).forGetter(Combat::energy),
                StringRepresentable.fromEnum(Element::values).optionalFieldOf("element",Element.PULSE).forGetter(Combat::element),
                ResourceLocation.CODEC.optionalFieldOf("reward_item").forGetter(Combat::rewardItem),
                ResourceLocation.CODEC.optionalFieldOf("reward_entity").forGetter(Combat::rewardEntity),
                Freezing.CODEC.optionalFieldOf("freezing",Freezing.NONE).forGetter(Combat::freezing),
                HitStatus.CODEC.optionalFieldOf("hit_status",HitStatus.DEFAULT).forGetter(Combat::hitStatus),
                Drain.CODEC.optionalFieldOf("drain",Drain.DEFAULT).forGetter(Combat::drain),
                ResourceLocation.CODEC.optionalFieldOf("sheared_wool_palette").forGetter(Combat::shearedWoolPalette),
                TargetFilter.CODEC.optionalFieldOf("target_filter",TargetFilter.ANY).forGetter(Combat::targetFilter),
                FlatReflection.CODEC.optionalFieldOf("flat_reflection").forGetter(Combat::flatReflection)
        ).apply(fields, Combat::new));

        private boolean applies(Kind kind,When when) {
            boolean validTarget = switch (kind) {
                case TARGET_DAMAGE -> targetTag.isPresent() || !targetFilter.namespaces().isEmpty()
                        || when.targetDamageCondition() || targetFilter.damageAdjustment().isPresent() || targetFilter.maxTargetLight().isPresent()
                        || !targetFilter.attackerBlockNamespaces().isEmpty();
                case STATUS, KILL_DROP, ITEM_DROP, BLOCK_IGNITE -> true;
                case BLOCK_PROJECTILE_REFLECT -> targetTag.isPresent();
                default -> targetTag.isEmpty();
            };
            var damageAdjustment = targetFilter.damageAdjustment();
            boolean secondaryDamage = kind == Kind.IGNITE && targetFilter.meleeOnly()
                    && damageAdjustment.filter(adjustment -> adjustment.amountStat().isPresent()).isPresent();
            boolean miningDamage = kind == Kind.MINING && damageAdjustment.filter(adjustment -> adjustment.amountStat().isPresent()
                    && adjustment.condition().isPresent()).isPresent();
            boolean statusFilter = kind == Kind.STATUS && damageAdjustment
                    .filter(adjustment -> adjustment.amountStat().isEmpty()).isEmpty();
            return validTarget
                    && (targetFilter.attackerBlockNamespaces().isEmpty() || kind == Kind.TARGET_DAMAGE && targetFilter.meleeOnly())
                    && (kind == Kind.TARGET_DAMAGE || statusFilter || secondaryDamage || miningDamage || targetFilter.equals(TargetFilter.ANY))
                    && damageAdjustment.flatMap(DamageAdjustment::condition).filter(condition -> kind != Kind.MINING
                            || condition != When.ALWAYS && condition != When.MELEE_DAMAGE && !condition.targetDamageCondition()).isEmpty()
                    && (flatReflection.isEmpty() || kind == Kind.REFLECT_DAMAGE && when != When.BLOCK)
                    && (shearedWoolPalette.isPresent() == (kind == Kind.SHEAR_RECOLOR))
                    && (rewardItem.isPresent() == kind.dropsItem())
                    && (rewardEntity.isPresent() == (kind == Kind.SPAWN_SLIME))
                    && (kind.area() || kind == Kind.FIREBREATH || radius == DEFAULT.radius && targets == DEFAULT.targets)
                    && (kind.countsStrikes() || hits == DEFAULT.hits)
                    && (kind == Kind.COMBO_DAMAGE || kind == Kind.COMBO_SPEED || kind == Kind.CHARGE_RUSH || window == DEFAULT.window)
                    && (kind == Kind.BLOOD_DAMAGE || kind == Kind.DRAIN_HEALTH || health == DEFAULT.health)
                    && (kind == Kind.POWER_PULSE || energy == DEFAULT.energy)
                    && hitStatus.applies(kind)
                    && (kind == Kind.DRAIN_HEALTH || drain.equals(Drain.DEFAULT))
                    && (kind == Kind.AREA_DAMAGE || kind == Kind.CHAIN_DAMAGE || kind == Kind.CHARGE_ARC || element == DEFAULT.element)
                    && (kind == Kind.ATTACKER_FREEZE || kind == Kind.FREEZE && freezing.durability() == 0 || freezing.equals(Freezing.NONE));
        }
    }

    public int statusTicks(int rank) {
        int steps = Math.max(0,Math.min(rank,levelCap)-1);
        return Math.min(12000,duration+steps*combat.hitStatus().extraTicksPerLevel());
    }

    public int statusAmplifier(int rank) {
        return combat.hitStatus().amplifier().orElse(Math.max(0,Math.min(rank,levelCap)-1));
    }

    public int freezeTicks(int rank) {
        return Math.min(12000,duration + Math.max(0,Math.min(rank,levelCap)-1)*combat.freezing().extraTicksPerLevel());
    }

    public int maxFreezeTicks(int rank) { return freezeDurationUpperBound(freezeTicks(rank)); }

    public int freezeDurationUpperBound(int minimumTicks) { return Math.min(12000,minimumTicks+combat.freezing().randomTicks()); }

    public double counterFreezeChance(int rank) { return Math.min(1,chance*Math.min(rank,levelCap)); }

    public boolean usesPartWeightedReward() {
        return kind == Kind.SPAWN_SLIME || scope.itemDrop().orElse(ItemDrop.DEFAULT).partWeighted();
    }

    public boolean fixedRewardQuantity() {
        return kind == Kind.ITEM_DROP || kind == Kind.EXTRA_DROPS && scope.itemDrop().orElse(ItemDrop.DEFAULT).firstExistingStack();
    }

    public int mossCapacity(int rank) {
        return mossCapacity(rank,OptionalDouble.empty());
    }

    public int mossCapacity(int rank,OptionalDouble fittedCapacity) {
        int capacity = Math.clamp(Math.round(fittedCapacity.orElse(reserve.capacity())),0,4096);
        for (int index = 1; index < Math.min(rank,levelCap) && capacity < 4096; index++) {
            capacity = Math.min(4096, capacity * 3);
        }
        return capacity;
    }

    public double energyCapacityBoost(int rank,OptionalDouble fittedAmount) {
        return Math.clamp(fittedAmount.orElse(amount),0,4) * Math.min(rank,levelCap);
    }

    public long energyReserve(int rank,OptionalDouble fittedCapacity) {
        long capacity = Math.clamp(Math.round(fittedCapacity.orElse(reserve.capacity())),0,1_000_000);
        return capacity * Math.min(rank,levelCap);
    }

    public int coatingCapacity(int rank,OptionalDouble fittedAmount) {
        return (int)Math.clamp(equippedAmount(rank,fittedAmount.orElse(amount)),0,4096);
    }

    public int fluidCapacity(int rank,OptionalDouble fittedCapacity) {
        long capacity = Math.clamp(Math.round(fittedCapacity.orElse(reserve.capacity())),0,128000);
        return Math.clamp(capacity * Math.min(rank,levelCap),0,128000);
    }

    /** Scale capped equipped values through the same path used by the runtime and the tooltip. */
    public double equippedAmount(int rank) {
        return equippedAmount(rank,amount);
    }

    public double equippedAmount(int rank,double amountPerLevel) {
        double scaled = amountPerLevel * Math.min(rank,levelCap);
        return switch (kind) {
            case PICKUP_REACH -> Math.min(8,scaled);
            case BACKPACK_RETENTION -> Math.min(4,scaled);
            case CONTEXT_STATS, CONSUMED_DURATION -> Math.min(2,scaled);
            case SHORTEN_HARMFUL -> Math.min(1,scaled);
            case HELD_LIGHT -> Math.min(when == When.LOW_LIGHT ? 7 : 15,scaled);
            case RADIANCE -> Math.min(15,scaled);
            case LUCK -> Math.min(1,scaled);
            case LOOT_LUCK -> Math.min(MAX_LOOT_LUCK, scaled);
            case GRAPPLE -> Math.min(2.5,scaled);
            case STAT_SHIFT -> Math.min(.5,scaled);
            case STAT_FLUCTUATION -> Math.min(.25,scaled);
            case AREA_WIDTH, AREA_HEIGHT, AREA_EXPAND -> Math.min(MAX_AREA_BONUS, Math.floor(scaled));
            case INTERACTION_REACH -> Math.min(MAX_REACH_BONUS, scaled);
            case BLOCK_CAPACITY -> Math.min(MAX_BLOCK_BONUS, scaled);
            case BLOCK_CAPACITY_SCALE -> Math.min(MAX_BLOCK_SCALE, scaled);
            case SWIM_SPEED, CRITICAL_DAMAGE, ITEM_USE_SPEED, DEFENSE_ATTRIBUTE, REDUCE_WEAR, CORROSION_RESISTANCE -> Math.min(1,scaled);
            case WORN_GRAVITY -> Math.min(when == When.SUBMERGED_NOT_SNEAKING ? 1 : .5,scaled);
            case DAMPEN_KNOCKBACK -> 1 - Math.pow(1 - amountPerLevel, Math.min(rank,levelCap));
            case CRYSTALSHOT -> Math.min(20,scaled);
            case PROJECTILE_BOUNCE -> Math.clamp(2*scaled-amountPerLevel,0,MAX_PROJECTILE_BOUNCES);
            case FIREPRIMER -> Math.min(2,scaled);
            default -> scaled;
        };
    }

    public record WetWear(double wading, double rain) {
        private static final Codec<WetWear> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(0,1).fieldOf("wading").forGetter(WetWear::wading),
                Codec.doubleRange(0,1).fieldOf("rain").forGetter(WetWear::rain)
        ).apply(fields,WetWear::new));
    }

    public enum DefenseAttribute implements StringRepresentable {
        BURNING_TIME, EXPLOSION_KNOCKBACK_RESISTANCE, KNOCKBACK_RESISTANCE;

        private static final Codec<DefenseAttribute> CODEC = StringRepresentable.fromEnum(DefenseAttribute::values);

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public enum WornChannel implements StringRepresentable {
        EXPLOSION, KNOCKBACK, FALL;

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public record WornReduction(WornChannel channel, double amount, Optional<ModelStat> amountStat, int maxRanks) {
        private static final Codec<WornReduction> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                StringRepresentable.fromEnum(WornChannel::values).fieldOf("channel").forGetter(WornReduction::channel),
                Codec.doubleRange(0,1).optionalFieldOf("amount",0d).forGetter(WornReduction::amount),
                ModelStat.CODEC.optionalFieldOf("amount_stat").forGetter(WornReduction::amountStat),
                Codec.intRange(1,64).optionalFieldOf("max_ranks",1).forGetter(WornReduction::maxRanks)
        ).apply(fields,WornReduction::new));
    }

    public record DefenseScope(Optional<DefenseAttribute> attribute, List<WornReduction> wornReductions) {
        private static final MapCodec<DefenseScope> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                DefenseAttribute.CODEC.optionalFieldOf("defense_attribute").forGetter(DefenseScope::attribute),
                WornReduction.CODEC.listOf(1,3).optionalFieldOf("worn_reductions",List.of()).forGetter(DefenseScope::wornReductions)
        ).apply(fields,DefenseScope::new));
    }

    public record Landing(double minimumImpactSpeed, boolean preventsFallDamage) {
        private static final Codec<Landing> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(0,4).fieldOf("minimum_impact_speed").forGetter(Landing::minimumImpactSpeed),
                Codec.BOOL.optionalFieldOf("prevents_fall_damage",false).forGetter(Landing::preventsFallDamage)
        ).apply(fields,Landing::new));
    }

    public record EmptyExperience(int points,double chance,Optional<ModelStat> pointsStat) {
        public EmptyExperience(int points,double chance) { this(points,chance,Optional.empty()); }

        private static final Codec<EmptyExperience> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(1,16).fieldOf("points").forGetter(EmptyExperience::points),
                Codec.doubleRange(0,1).fieldOf("chance").forGetter(EmptyExperience::chance),
                ModelStat.CODEC.optionalFieldOf("points_stat").forGetter(EmptyExperience::pointsStat)
        ).apply(fields,EmptyExperience::new));

        public int fittedPoints(int rank,java.util.OptionalDouble model) {
            return (int)Math.floor(Math.clamp(model.orElse(points)*rank,0,16d*rank));
        }
    }

    public record ItemDrop(boolean partWeighted, boolean atPlayer, boolean firstExistingStack) {
        public static final ItemDrop DEFAULT = new ItemDrop(false, false);
        public ItemDrop(boolean partWeighted, boolean atPlayer) { this(partWeighted, atPlayer, false); }

        private static final Codec<ItemDrop> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.BOOL.optionalFieldOf("part_weighted", false).forGetter(ItemDrop::partWeighted),
                Codec.BOOL.optionalFieldOf("at_player", false).forGetter(ItemDrop::atPlayer),
                Codec.BOOL.optionalFieldOf("first_existing_stack", false).forGetter(ItemDrop::firstExistingStack)
        ).apply(fields, ItemDrop::new));
    }

    public record NuggetRule(Optional<String> oreFamily, Optional<ResourceLocation> resultItem, Optional<ModelStat> countStat) {
        public static final NuggetRule DEFAULT = new NuggetRule(Optional.empty(),Optional.empty(),Optional.empty());
        private static final Codec<String> FAMILY = Codec.STRING.validate(name -> name.matches("[a-z0-9_./-]+")
                ? DataResult.success(name) : DataResult.error(() -> "Expected an ore tag path"));
        private static final Codec<NuggetRule> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                FAMILY.optionalFieldOf("ore_family").forGetter(NuggetRule::oreFamily),
                ResourceLocation.CODEC.optionalFieldOf("result_item").forGetter(NuggetRule::resultItem),
                ModelStat.CODEC.optionalFieldOf("count_stat").forGetter(NuggetRule::countStat)
        ).apply(fields,NuggetRule::new));
    }

    public record MagneticPull(int duration, double baseRadius, double strength, Optional<ModelStat> durationStat,
                               Optional<ModelStat> radiusStat, Optional<ModelStat> strengthStat) {
        private static final Codec<MagneticPull> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0,1200).optionalFieldOf("duration_ticks",40).forGetter(MagneticPull::duration),
                Codec.doubleRange(0,48).optionalFieldOf("base_radius",3d).forGetter(MagneticPull::baseRadius),
                Codec.doubleRange(0,2).optionalFieldOf("strength",.05).forGetter(MagneticPull::strength),
                ModelStat.CODEC.optionalFieldOf("duration_stat").forGetter(MagneticPull::durationStat),
                ModelStat.CODEC.optionalFieldOf("radius_stat").forGetter(MagneticPull::radiusStat),
                ModelStat.CODEC.optionalFieldOf("strength_stat").forGetter(MagneticPull::strengthStat)
        ).apply(fields,MagneticPull::new));
    }

    public record Mining(Optional<ResourceLocation> minedBlockTag, boolean countMinedBlocks, Optional<ModelStat> miningStat,
                         Optional<NuggetRule> nugget, Optional<MagneticPull> magneticPull) {
        public Mining(Optional<ResourceLocation> minedBlockTag, boolean countMinedBlocks, Optional<ModelStat> miningStat) {
            this(minedBlockTag,countMinedBlocks,miningStat,Optional.empty(),Optional.empty());
        }

        private static final MapCodec<Mining> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                ResourceLocation.CODEC.optionalFieldOf("mined_block_tag").forGetter(Mining::minedBlockTag),
                Codec.BOOL.optionalFieldOf("count_mined_blocks",false).forGetter(Mining::countMinedBlocks),
                ModelStat.CODEC.optionalFieldOf("mining_stat").forGetter(Mining::miningStat),
                NuggetRule.CODEC.optionalFieldOf("nugget").forGetter(Mining::nugget),
                MagneticPull.CODEC.optionalFieldOf("magnetic_pull").forGetter(Mining::magneticPull)
        ).apply(fields, Mining::new));
    }

    public record ActionModels(Optional<ModelStat> chanceStat, Optional<ModelStat> damageStat,
                               Optional<ModelStat> amountStat, Optional<ModelStat> intervalStat,
                               Optional<ModelStat> areaRadiusStat, Optional<ModelStat> areaTargetsStat) {
        public ActionModels(Optional<ModelStat> chanceStat, Optional<ModelStat> damageStat) {
            this(chanceStat, damageStat, Optional.empty(), Optional.empty());
        }

        public ActionModels(Optional<ModelStat> chanceStat, Optional<ModelStat> damageStat,
                            Optional<ModelStat> amountStat, Optional<ModelStat> intervalStat) {
            this(chanceStat, damageStat, amountStat, intervalStat, Optional.empty(), Optional.empty());
        }

        private static final MapCodec<ActionModels> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                ModelStat.CODEC.optionalFieldOf("chance_stat").forGetter(ActionModels::chanceStat),
                ModelStat.CODEC.optionalFieldOf("damage_stat").forGetter(ActionModels::damageStat),
                ModelStat.CODEC.optionalFieldOf("amount_stat").forGetter(ActionModels::amountStat),
                ModelStat.CODEC.optionalFieldOf("interval_stat").forGetter(ActionModels::intervalStat),
                ModelStat.CODEC.optionalFieldOf("area_radius_stat").forGetter(ActionModels::areaRadiusStat),
                ModelStat.CODEC.optionalFieldOf("area_targets_stat").forGetter(ActionModels::areaTargetsStat)
        ).apply(fields,ActionModels::new));
    }

    public record Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear, Optional<ResourceLocation> tilledBlock,
                        boolean clearActiveEffects, DefenseScope defense, Optional<Landing> landing,
                        Mining mining, Optional<EmptyExperience> emptyExperience,
                        double rainMiningBonus, double extraWearChance, int wearEveryHits, boolean fixedStrikeDamage,
                        boolean targetStreak, boolean ammoMultishot, Optional<ItemDrop> itemDrop, ActionModels models) {
        private static final Scope DEFAULT = new Scope(Optional.empty(),Optional.empty(),Optional.empty(),false);
        private static final Codec<Scope> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                StringRepresentable.fromEnum(TraitUpgradeDefinition.Target::values).optionalFieldOf("target").forGetter(Scope::target),
                WetWear.CODEC.optionalFieldOf("wet_wear").forGetter(Scope::wetWear),
                ResourceLocation.CODEC.optionalFieldOf("tilled_block").forGetter(Scope::tilledBlock),
                Codec.BOOL.optionalFieldOf("clear_active_effects",false).forGetter(Scope::clearActiveEffects),
                DefenseScope.CODEC.forGetter(Scope::defense),
                Landing.CODEC.optionalFieldOf("landing").forGetter(Scope::landing),
                Mining.CODEC.forGetter(Scope::mining),
                EmptyExperience.CODEC.optionalFieldOf("empty_experience").forGetter(Scope::emptyExperience),
                Codec.doubleRange(0,1).optionalFieldOf("rain_mining_bonus",0d).forGetter(Scope::rainMiningBonus),
                Codec.doubleRange(0,1).optionalFieldOf("extra_wear_chance",0d).forGetter(Scope::extraWearChance),
                Codec.intRange(0,32).optionalFieldOf("wear_every_hits",0).forGetter(Scope::wearEveryHits),
                Codec.BOOL.optionalFieldOf("fixed_strike_damage",false).forGetter(Scope::fixedStrikeDamage),
                Codec.BOOL.optionalFieldOf("target_streak",false).forGetter(Scope::targetStreak),
                Codec.BOOL.optionalFieldOf("ammo_multishot",false).forGetter(Scope::ammoMultishot),
                ItemDrop.CODEC.optionalFieldOf("item_drop").forGetter(Scope::itemDrop),
                ActionModels.CODEC.forGetter(Scope::models)
        ).apply(fields,Scope::new));

        public Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear, Optional<ResourceLocation> tilledBlock,
                     boolean clearActiveEffects, DefenseScope defense, Optional<Landing> landing,
                     Mining mining, Optional<EmptyExperience> emptyExperience, double rainMiningBonus, double extraWearChance,
                     int wearEveryHits, boolean fixedStrikeDamage, boolean targetStreak, boolean ammoMultishot, Optional<ItemDrop> itemDrop,
                     Optional<ModelStat> chanceStat) {
            this(target, wetWear, tilledBlock, clearActiveEffects, defense, landing, mining, emptyExperience, rainMiningBonus,
                    extraWearChance, wearEveryHits, fixedStrikeDamage, targetStreak, ammoMultishot, itemDrop,
                    new ActionModels(chanceStat,Optional.empty()));
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear, Optional<ResourceLocation> tilledBlock,
                     boolean clearActiveEffects, Optional<DefenseAttribute> defenseAttribute, Optional<Landing> landing,
                     Mining mining, Optional<EmptyExperience> emptyExperience, double rainMiningBonus, double extraWearChance,
                     int wearEveryHits, boolean fixedStrikeDamage, boolean targetStreak, boolean ammoMultishot, Optional<ItemDrop> itemDrop,
                     Optional<ModelStat> chanceStat) {
            this(target, wetWear, tilledBlock, clearActiveEffects, new DefenseScope(defenseAttribute,List.of()), landing, mining,
                    emptyExperience, rainMiningBonus, extraWearChance, wearEveryHits, fixedStrikeDamage, targetStreak, ammoMultishot,
                    itemDrop, chanceStat);
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear, Optional<ResourceLocation> tilledBlock,
                     boolean clearActiveEffects, Optional<DefenseAttribute> defenseAttribute, Optional<Landing> landing,
                     Mining mining, Optional<EmptyExperience> emptyExperience, double rainMiningBonus, double extraWearChance,
                     int wearEveryHits, boolean fixedStrikeDamage, boolean targetStreak, boolean ammoMultishot, Optional<ItemDrop> itemDrop) {
            this(target, wetWear, tilledBlock, clearActiveEffects, defenseAttribute, landing, mining, emptyExperience,
                    rainMiningBonus, extraWearChance, wearEveryHits, fixedStrikeDamage, targetStreak, ammoMultishot, itemDrop, Optional.empty());
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear, Optional<ResourceLocation> tilledBlock,
                     boolean clearActiveEffects, Optional<DefenseAttribute> defenseAttribute, Optional<Landing> landing,
                     Optional<ResourceLocation> minedBlockTag, boolean countMinedBlocks, Optional<EmptyExperience> emptyExperience,
                     double rainMiningBonus, double extraWearChance, int wearEveryHits, boolean fixedStrikeDamage,
                     boolean targetStreak, boolean ammoMultishot, Optional<ItemDrop> itemDrop) {
            this(target, wetWear, tilledBlock, clearActiveEffects, defenseAttribute, landing,
                    new Mining(minedBlockTag, countMinedBlocks, Optional.empty()), emptyExperience, rainMiningBonus,
                    extraWearChance, wearEveryHits, fixedStrikeDamage, targetStreak, ammoMultishot, itemDrop);
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear, Optional<ResourceLocation> tilledBlock,
                     boolean clearActiveEffects, Optional<DefenseAttribute> defenseAttribute, Optional<Landing> landing,
                     Optional<ResourceLocation> minedBlockTag, boolean countMinedBlocks, Optional<EmptyExperience> emptyExperience,
                     double rainMiningBonus, double extraWearChance, int wearEveryHits, boolean fixedStrikeDamage,
                     boolean targetStreak, boolean ammoMultishot) {
            this(target, wetWear, tilledBlock, clearActiveEffects, defenseAttribute, landing, minedBlockTag,
                    countMinedBlocks, emptyExperience, rainMiningBonus, extraWearChance, wearEveryHits, fixedStrikeDamage,
                    targetStreak, ammoMultishot, Optional.empty());
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear, Optional<ResourceLocation> tilledBlock,
                     boolean clearActiveEffects, Optional<DefenseAttribute> defenseAttribute, Optional<Landing> landing,
                     Optional<ResourceLocation> minedBlockTag, boolean countMinedBlocks, Optional<EmptyExperience> emptyExperience,
                     double rainMiningBonus, double extraWearChance, int wearEveryHits, boolean fixedStrikeDamage) {
            this(target, wetWear, tilledBlock, clearActiveEffects, defenseAttribute, landing, minedBlockTag,
                    countMinedBlocks, emptyExperience, rainMiningBonus, extraWearChance, wearEveryHits, fixedStrikeDamage, false, false);
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear, Optional<ResourceLocation> tilledBlock,
                     boolean clearActiveEffects, Optional<DefenseAttribute> defenseAttribute, Optional<Landing> landing,
                     Optional<ResourceLocation> minedBlockTag, boolean countMinedBlocks, Optional<EmptyExperience> emptyExperience,
                     double rainMiningBonus) {
            this(target, wetWear, tilledBlock, clearActiveEffects, defenseAttribute, landing, minedBlockTag,
                    countMinedBlocks, emptyExperience, rainMiningBonus, 0, 0, false);
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear, Optional<ResourceLocation> tilledBlock,
                     boolean clearActiveEffects, Optional<DefenseAttribute> defenseAttribute, Optional<Landing> landing,
                     Optional<ResourceLocation> minedBlockTag, boolean countMinedBlocks, Optional<EmptyExperience> emptyExperience) {
            this(target, wetWear, tilledBlock, clearActiveEffects, defenseAttribute, landing, minedBlockTag,
                    countMinedBlocks, emptyExperience, 0);
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear,
                     Optional<ResourceLocation> tilledBlock, boolean clearActiveEffects) {
            this(target, wetWear, tilledBlock, clearActiveEffects, Optional.empty());
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target, Optional<WetWear> wetWear,
                     Optional<ResourceLocation> tilledBlock, boolean clearActiveEffects, Optional<DefenseAttribute> defenseAttribute) {
            this(target, wetWear, tilledBlock, clearActiveEffects, defenseAttribute, Optional.empty());
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target,Optional<WetWear> wetWear,
                     Optional<ResourceLocation> tilledBlock,boolean clearActiveEffects,Optional<DefenseAttribute> defenseAttribute,
                     Optional<Landing> landing) {
            this(target,wetWear,tilledBlock,clearActiveEffects,defenseAttribute,landing,Optional.empty());
        }

        public Scope(Optional<TraitUpgradeDefinition.Target> target,Optional<WetWear> wetWear,
                     Optional<ResourceLocation> tilledBlock,boolean clearActiveEffects,Optional<DefenseAttribute> defenseAttribute,
                     Optional<Landing> landing,Optional<ResourceLocation> minedBlockTag) {
            this(target,wetWear,tilledBlock,clearActiveEffects,defenseAttribute,landing,minedBlockTag,false,Optional.empty());
        }

        public Optional<ResourceLocation> minedBlockTag() { return mining.minedBlockTag(); }
        public boolean countMinedBlocks() { return mining.countMinedBlocks(); }
        public Optional<ModelStat> miningStat() { return mining.miningStat(); }
        public Optional<NuggetRule> nugget() { return mining.nugget(); }
        public Optional<MagneticPull> magneticPull() { return mining.magneticPull(); }
        public Optional<DefenseAttribute> defenseAttribute() { return defense.attribute(); }
        public List<WornReduction> wornReductions() { return defense.wornReductions(); }
        public Optional<ModelStat> chanceStat() { return models.chanceStat(); }
        public Optional<ModelStat> damageStat() { return models.damageStat(); }
        public Optional<ModelStat> amountStat() { return models.amountStat(); }
        public Optional<ModelStat> intervalStat() { return models.intervalStat(); }
        public Optional<ModelStat> areaRadiusStat() { return models.areaRadiusStat(); }
        public Optional<ModelStat> areaTargetsStat() { return models.areaTargetsStat(); }
        public boolean modelsArea() { return areaRadiusStat().isPresent() || areaTargetsStat().isPresent(); }
    }

    public boolean multipliesMiningSpeed() {
        return kind == Kind.MINING && (scope.miningStat().isPresent() || when == When.POWERED_BLOCK || when == When.MOONLIT_BLOCK);
    }

    public int fittedInterval(OptionalDouble ticks) {
        return Math.clamp(Math.round(ticks.orElse(interval)),1,Timing.MAX_INTERVAL);
    }

    private record Timing(int interval,double threshold) {
        private static final int MAX_INTERVAL = 72000;
        private static final MapCodec<Timing> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                Codec.intRange(1,MAX_INTERVAL).optionalFieldOf("interval_ticks",100).forGetter(Timing::interval),
                Codec.doubleRange(0,1).optionalFieldOf("remaining_below",.3).forGetter(Timing::threshold)
        ).apply(fields,Timing::new));
    }

    public static final Codec<TraitAction> CODEC = RecordCodecBuilder.<TraitAction>create(fields -> fields.group(
            StringRepresentable.fromEnum(Kind::values).fieldOf("action").forGetter(TraitAction::kind),
            StringRepresentable.fromEnum(When::values).optionalFieldOf("when", When.ALWAYS).forGetter(TraitAction::when),
            Codec.doubleRange(0, 64).optionalFieldOf("amount", 0d).forGetter(TraitAction::amount),
            Codec.intRange(0, 12000).optionalFieldOf("duration_ticks", 0).forGetter(TraitAction::duration),
            Codec.doubleRange(0, 1).optionalFieldOf("chance", 1d).forGetter(TraitAction::chance),
            Codec.intRange(1, 64).optionalFieldOf("level_cap", 1).forGetter(TraitAction::levelCap),
            ResourceLocation.CODEC.optionalFieldOf("effect").forGetter(TraitAction::effect),
            Codec.BOOL.optionalFieldOf("held_or_worn", false).forGetter(TraitAction::heldOrWorn),
            Timing.CODEC.forGetter(rule -> new Timing(rule.interval(),rule.threshold())),
            Combat.CODEC.optionalFieldOf("combat",Combat.DEFAULT).forGetter(TraitAction::combat),
            Equipped.CODEC.optionalFieldOf("equipped",Equipped.DEFAULT).forGetter(TraitAction::equipped),
            Reserve.CODEC.optionalFieldOf("reserve",Reserve.DEFAULT).forGetter(TraitAction::reserve),
            HitVariant.CODEC.listOf(0,8).optionalFieldOf("variants",List.of()).forGetter(TraitAction::variants),
            Aura.CODEC.optionalFieldOf("aura").forGetter(TraitAction::aura),
            Movement.CODEC.optionalFieldOf("movement").forGetter(TraitAction::movement),
            Scope.CODEC.optionalFieldOf("scope",Scope.DEFAULT).forGetter(TraitAction::scope)
    ).apply(fields, (kind,when,amount,duration,chance,levelCap,effect,heldOrWorn,timing,combat,equipped,reserve,variants,aura,movement,scope) ->
            new TraitAction(kind,when,amount,duration,chance,levelCap,effect,heldOrWorn,timing.interval(),timing.threshold(),
                    combat,equipped,reserve,variants,aura,movement,scope))).validate(TraitAction::validate);

    private DataResult<TraitAction> validate() {
        if (scope.itemDrop().filter(drop -> drop.firstExistingStack()
                ? kind != Kind.EXTRA_DROPS || drop.partWeighted() || drop.atPlayer() : !kind.dropsItem()).isPresent())
            return invalid("Item drop settings do not apply to this action");
        if (scope.chanceStat().isPresent() && !kind.usesChanceStat() && !(kind == Kind.MULTISHOT && scope.ammoMultishot())
                && !(kind == Kind.REFLECT_DAMAGE && combat.flatReflection().isPresent()))
            return invalid("This equipment action does not support a chance model stat");
        if (scope.damageStat().isPresent() && !kind.usesDamageStat())
            return invalid("A damage model stat requires spell damage or powered damage");
        boolean timedRecovery = kind == Kind.REPAIR_TICK || kind == Kind.COATING_GROWTH || kind == Kind.COOLING || kind == Kind.MOSS_XP;
        var auraEffect = aura.map(Aura::effect).orElse(null);
        boolean timedAmount = kind == Kind.CLEANSE || kind == Kind.UNDYING || auraEffect != null && auraEffect.usesAmount();
        if (scope.amountStat().isPresent() && ((!timedRecovery && !timedAmount && !kind.usesCombatAmountStat() && !kind.usesEquippedAmountStat()) || combat.flatReflection().isPresent()
                || kind == Kind.TARGET_DAMAGE && combat.targetFilter().damageAdjustment().isPresent()))
            return invalid("This equipment action does not support a modeled amount");
        boolean timedEffect = kind == Kind.CLEANSE || kind == Kind.UNDYING || kind == Kind.DODGE_ONCE || kind == Kind.MOMENTUM
                || auraEffect != null && auraEffect.periodic();
        if (scope.intervalStat().isPresent() && !timedRecovery && !timedEffect)
            return invalid("This equipment action does not support a modeled interval");
        if (scope.modelsArea() && !kind.area() && kind != Kind.AURA)
            return invalid("Modeled radius and target limits require an area action or aura");
        if (auraEffect == AuraEffect.CALM_MOBS && scope.areaTargetsStat().isPresent())
            return invalid("The calm aura has no target limit");
        if ((scope.extraWearChance() > 0 && (kind != Kind.SAVE_WEAR || when != When.ALWAYS || chance + scope.extraWearChance() > 1))
                || (scope.wearEveryHits() > 0 && (kind != Kind.COMBO_DAMAGE || scope.wearEveryHits() > combat.hits()))
                || (scope.fixedStrikeDamage() && kind != Kind.CHANCE_DAMAGE && kind != Kind.COMBO_DAMAGE)
                || (scope.targetStreak() && (kind != Kind.COMBO_DAMAGE || scope.wearEveryHits() > 0))
                || (scope.ammoMultishot() && kind != Kind.MULTISHOT)) {
            return invalid("Invalid wear or strike settings for this action");
        }
        if (scope.rainMiningBonus() > 0 && kind != Kind.AQUATIC_MINING
                || kind == Kind.AQUATIC_MINING && (amount > 1 || chance != 1))
            return invalid("Aquatic mining requires a fixed fraction of the submerged penalty to recover");
        if (scope.miningStat().isPresent() && kind != Kind.MINING && kind != Kind.AQUATIC_MINING)
            return invalid("A mining model stat requires a mining speed or aquatic recovery action");
        if (scope.nugget().isPresent() && kind != Kind.NUGGET)
            return invalid("Ore-family reward settings require a nugget action");
        if (scope.magneticPull().isPresent() != (kind == Kind.MAGNETIC_PULL) || kind == Kind.MAGNETIC_PULL && levelCap > 5)
            return invalid("Magnetic pull requires a profile and up to five levels");
        if (scope.countMinedBlocks() && kind != Kind.MINING_STREAK || scope.emptyExperience().isPresent() && kind != Kind.EXPERIENCE)
            return invalid("Block counting or empty experience does not apply to this action");
        if (scope.defenseAttribute().isPresent() != (kind == Kind.DEFENSE_ATTRIBUTE)
                || kind == Kind.DEFENSE_ATTRIBUTE && (amount > 1 || chance != 1))
            return invalid("Defense attributes require an attribute and a fixed amount up to one");
        var reductions = scope.wornReductions();
        if (reductions.isEmpty() == (kind == Kind.WORN_REDUCTION)
                || reductions.stream().map(WornReduction::channel).distinct().count() != reductions.size()
                || kind == Kind.WORN_REDUCTION && heldOrWorn)
            return invalid("Worn reduction requires one value per channel");
        if (scope.minedBlockTag().isPresent() != (kind == Kind.MINED_REPAIR)
                || kind == Kind.MINED_REPAIR && amount != Math.floor(amount))
            return invalid("Mining repairs require a block tag and a whole durability amount");
        if (scope.landing().isPresent() && kind != Kind.LANDING_BOUNCE
                || scope.wetWear().isPresent() && (kind != Kind.REDUCE_WEAR || when != When.WET)
                || scope.tilledBlock().isPresent() != (kind == Kind.TILL_RESULT) || scope.clearActiveEffects() && kind != Kind.IMMUNITY)
            return invalid("Scope settings do not apply to this equipment action");
        var maintenance = equipped.maintenance();
        if (maintenance.wetWearStat().isPresent() && kind != Kind.WET_WEAR_SAVING)
            return invalid("A wet wear model stat requires the wet wear saving action");
        if (maintenance.repairSupply().isPresent() != (kind == Kind.SUPPLIED_REPAIR))
            return invalid("A supplied repair action requires a repair supply rule");
        if (maintenance.wearCurve().isPresent() != (kind == Kind.WEAR_CURVE))
            return invalid("A wear curve action requires a signed coefficient");
        if (kind != Kind.PART_SLOTS && (maintenance.partsPerSlot() != 1 || maintenance.twoPartEquipment().isPresent()
                || maintenance.fullSetSlots().isPresent() || maintenance.twoPartHeadBonus() > 0))
            return invalid("Slot grouping requires a part slots action");
        if (kind != Kind.REPAIR_TICK && (maintenance.repairInInventory() || maintenance.repairPayment().isPresent() || maintenance.repairOnlyWhenIdle()))
            return invalid("Carried or paid repair requires a repair tick action");
        if (kind != Kind.CRYSTALSHOT && !equipped.crystalItems().isEmpty())
            return invalid("Crystal items require a crystalshot action");
        boolean timed = kind.value == Value.STATUS || kind.value == Value.TIME || kind == Kind.METEOR;
        boolean limitedImmunity = !equipped.immunityLimits().isEmpty();
        if (limitedImmunity && (kind != Kind.IMMUNITY || effect.isPresent() || equipped.immunityLimits().size() > 8))
            return invalid("Immunity limits replace the single effect on an immunity action");
        if ((kind.value == Value.STATUS || kind.value == Value.EFFECT) != (effect.isPresent() || limitedImmunity)
                || kind != Kind.COPY_HARMFUL && timed != (duration > 0)
                || kind != Kind.SMELT && !kind.usesDamageStat() && (kind.value == Value.NUMBER) != (amount > 0))
            return invalid("Unexpected or missing amount, effect or duration_ticks");
        if (kind.usesDamageStat() && amount > 1) return invalid("A conditional damage bonus must be a fraction up to one");
        if (kind == Kind.SMELT && (amount < 0 || amount > 1)) return invalid("Smelting bonus must be a probability");
        if (kind == Kind.SHARE_DURABILITY && (amount > 8 || amount != Math.floor(amount)))
            return invalid("Durability sharing requires one to eight coating points per wear");
        if (heldOrWorn && kind != Kind.DEFENSE_ATTRIBUTE && (kind.trigger != Trigger.DEFENSE || kind == Kind.ATTACKER_FREEZE)
                || threshold != .3 && kind != Kind.LOW_WEAR_STATUS && kind != Kind.CONTEXT_STATS
                || interval != 100 && kind != Kind.REPAIR_TICK && kind != Kind.CLEANSE && kind != Kind.DODGE_ONCE
                        && kind != Kind.COOLING && kind != Kind.AURA && !kind.fluctuates() && kind != Kind.TELEPORT && kind != Kind.MOMENTUM
                        && kind != Kind.SELF_STATUS && kind != Kind.HELD_STATUS && kind != Kind.WORN_STATUS
                        && kind != Kind.UNDYING && kind != Kind.COATING_GROWTH
                        && kind != Kind.MINING_STREAK && kind != Kind.MOSS_XP)
            return invalid("Option does not apply to this equipment action");
        if (kind.usesHitVariants() != !variants.isEmpty() || (kind == Kind.AURA) != aura.isPresent())
            return invalid("Hit variants or aura settings are missing or do not apply to this action");
        if (kind == Kind.STATUS_BUNDLE && variants.stream().anyMatch(variant -> variant.impact() != Impact.STATUS))
            return invalid("Status bundles accept only status variants");
        if (aura.isPresent() && (interval < 20 || aura.orElseThrow().effect == AuraEffect.CALM_MOBS && interval != 100))
            return invalid("Aura interval is invalid");
        if ((kind == Kind.MOMENTUM) != movement.isPresent() || kind.fluctuates() && interval < 20
                || kind == Kind.METEOR && (duration < 4 || duration > 40)) return invalid("Invalid movement or effect timing");
        if (!combat.applies(kind,when)) return invalid("Combat settings do not apply to this equipment action");
        if (equipped.statConditions().isEmpty() == (kind == Kind.CONTEXT_STATS)
                || (equipped.burnTicks() > 0) != (kind == Kind.RADIANCE)
                || equipped.enchantment().isPresent() != (kind == Kind.ENCHANTMENT)
                || equipped.toolInteraction().isPresent() != (kind == Kind.TOOL_INTERACTION)
                || equipped.projectile().isPresent() != (kind == Kind.PROJECTILE_STATS)
                || equipped.coating().isPresent() != (kind == Kind.COATING_CAPACITY || kind == Kind.COATING_GROWTH)
                || equipped.coatingCharge().isPresent() && kind != Kind.COATING_CAPACITY
                || (equipped.miningSteps() > 0) != (kind == Kind.MINING_STREAK)
                || equipped.charge().isPresent() != kind.usesCharge()
                || equipped.unequipDamage() > 0 && kind.trigger() != Trigger.EQUIPPED
                || equipped.meal().isPresent() != (kind == Kind.EDIBLE_STOCK)
                || equipped.repairItem().isPresent() && kind != Kind.REPAIR_MATERIAL
                || equipped.throwHarvestTicks()>0 && kind!=Kind.THROWING && kind!=Kind.BALLISTA
                || equipped.charge().filter(charge -> !charge.applies(kind)).isPresent()) {
            return invalid("Equip settings do not apply to this equipment action");
        }
        if ((reserve.capacity() > 0) != (kind == Kind.SOUL_COLLECT || kind == Kind.ENERGY_RESERVE || kind == Kind.MOSS_XP
                || kind == Kind.WAR_CHARGE || kind == Kind.FLUID_CAPACITY)
                || reserve.repairPoints() > 0 && kind != Kind.SOUL_COLLECT
                || reserve.repairBatch() > 0 && (reserve.repairPoints() == 0 || reserve.repairBatch() > reserve.capacity())
                || kind == Kind.SOUL_COLLECT && reserve.capacity() > 1024
                || kind == Kind.MOSS_XP && reserve.capacity() > 4096
                || reserve.capacityStat().isPresent() && kind != Kind.MOSS_XP && kind != Kind.ENERGY_RESERVE && kind != Kind.FLUID_CAPACITY
                || kind == Kind.WAR_CHARGE && (reserve.capacity() > 100 || amount > .05)
                || kind == Kind.FLUID_CAPACITY && reserve.capacity() > 128000
                || reserve.fluidUse().isPresent() != kind.usesFluid()
                || reserve.heldCharge().isPresent() != (kind == Kind.HELD_CHARGE))
            return invalid("Reserve settings do not apply to this equipment action");
        if ((kind == Kind.HELD_LIGHT || kind == Kind.RADIANCE) && (amount != Math.floor(amount) || amount > 15)
                || kind == Kind.PICKUP_REACH && amount > 8 || kind == Kind.SHORTEN_HARMFUL && amount > 1
                || (kind == Kind.COOLING || kind == Kind.DEATH_XP || kind == Kind.REFLECT_KNOCKBACK) && amount > 1
                || kind == Kind.ENERGY_CAPACITY && amount > 4 || (kind == Kind.VOID_PULL || kind == Kind.LUCK) && amount > 1
                || kind == Kind.BUILD_SPEED && amount > 3 || kind == Kind.ENCHANT_LEVEL && amount > 3
                || kind == Kind.STAT_SHIFT && amount > .5 || kind == Kind.STAT_FLUCTUATION && amount > .25
                || (kind == Kind.TELEPORT || kind == Kind.DISPLACE || kind == Kind.ATTACKER_DISPLACE) && (amount < 2 || amount > 12))
            return invalid("Equipped value is out of range");
        if ((kind == Kind.AUTO_LIGHT || kind == Kind.PROJECTILE_LIGHT) && amount != Math.floor(amount))
            return invalid("Light placement wear must be a whole number");
        if (kind == Kind.UNARMED_OFFHAND && duration > 100) return invalid("Offhand punch cooldown exceeds the supported duration");
        if (kind == Kind.FOOD_NUTRITION && (amount != Math.floor(amount) || amount > Meal.MAX_NUTRITION)
                || kind == Kind.FOOD_SATURATION && amount > Meal.MAX_SATURATION)
            return invalid("Meal bonus is out of range");
        if (kind == Kind.PART_SLOTS && (amount > 8 || amount != Math.floor(amount))) return invalid("Part slots must be a whole number up to eight");
        if ((kind == Kind.WEAR_LIMIT || kind == Kind.REPAIR_MATERIAL || kind == Kind.WET_WEAR_SAVING) && amount != Math.floor(amount))
            return invalid("Wear and repair material limits must be whole numbers");
        if ((kind == Kind.QUICK_CHARGE || kind == Kind.PRECISE_SHOT || kind == Kind.SCOPE) && amount >= 1
                || kind == Kind.ERRATIC_SHOT && amount > 3
                || kind == Kind.CRYSTALSHOT && (amount > 20 || amount != Math.floor(amount))
                || kind == Kind.PROJECTILE_BOUNCE && (amount > 4 || amount != Math.floor(amount))
                || kind == Kind.MULTISHOT && (amount > 2 || amount != Math.floor(amount))
                || kind == Kind.IMPALING && (amount > 5 || amount != Math.floor(amount))) {
            return invalid("Ranged equipment value is out of range");
        }
        if (kind == Kind.WORN_GRAVITY && amount > (when == When.SUBMERGED_NOT_SNEAKING ? 1 : .5)
                || (kind == Kind.WORN_SPEED || kind == Kind.WORN_SLOWNESS || kind == Kind.ARMOR_POWER) && amount >= 1
                || (kind == Kind.REFLECT_DAMAGE || kind == Kind.UNDYING) && amount > 1) return invalid("Armor effect amount is out of range");
        if ((kind == Kind.AREA_WIDTH || kind == Kind.AREA_HEIGHT || kind == Kind.AREA_EXPAND)
                && (amount > MAX_AREA_BONUS || amount != Math.floor(amount))
                || kind == Kind.INTERACTION_REACH && amount > MAX_REACH_BONUS
                || kind == Kind.FIREPRIMER && (amount > 2 || amount != Math.floor(amount)))
            return invalid("Tool range amount is out of range");
        if (kind == Kind.REFLECT_WINDOW && duration > MAX_REFLECT_TICKS || kind == Kind.PARRYING && duration > 40
                || (kind == Kind.KNOCKBACK_BOOST || kind == Kind.DODGE_STEP || kind == Kind.LANDING_BOUNCE
                    || kind == Kind.DAMPEN_KNOCKBACK) && amount > 1)
            return invalid("Defensive timing or movement is out of range");
        if (kind == Kind.BLAST_MINING && amount > 1) return invalid("Blast mining speed per rank must be at most one");
        if (kind == Kind.LOOT_LUCK && (amount != Math.floor(amount) || amount > MAX_LOOT_LUCK))
            return invalid("Loot luck requires a whole level bonus from one to three");
        if (kind == Kind.REDUCE_WEAR && amount > 1) return invalid("Wear reduction must be a probability");
        if (kind == Kind.BLOCK_DRAIN && amount > 8
                || kind == Kind.BLOCK_ARROW_REPAIR && (amount > 16 || amount != Math.floor(amount)))
            return invalid("Shield recovery value is out of range");
        if (kind == Kind.SHIELD_RECOVERY && amount > MAX_SHIELD_RECOVERY
                || kind == Kind.BLOCK_PROJECTILE_REFLECT && (amount > MAX_REFLECTION_WEAR || amount != Math.floor(amount)))
            return invalid("Shield cooldown or reflection wear is out of range");
        if (chance != 1 && !kind.onHit() && kind.trigger != Trigger.REWARD && kind != Kind.REPAIR_TICK && kind != Kind.EVADE && kind != Kind.PIERCE
                && kind != Kind.BLAST_MINING && kind != Kind.CRITICAL_STRIKE && kind != Kind.SHIELD_PIERCE
                && kind != Kind.SAVE_WEAR && kind != Kind.CONSUMPTION_COPY && kind != Kind.PROJECTILE_DEFLECT
                && kind != Kind.REACTIVE_BLAST && kind != Kind.ATTACKER_DISPLACE && kind != Kind.CHANCE_DAMAGE
                && kind != Kind.DODGE_STEP && kind != Kind.REFLECT_KNOCKBACK && kind != Kind.COATING_GROWTH
                && kind != Kind.WETTING && kind != Kind.BURSTING && kind != Kind.ATTACKER_FREEZE && !scope.ammoMultishot()
                && combat.flatReflection().isEmpty())
            return invalid("Chance is unsupported for this equipment action");
        if ((kind == Kind.EXTRA_DROPS || kind == Kind.COPY_DROPS || kind == Kind.NUGGET || kind == Kind.REPAIR_TICK
                || kind.dropsItem() || kind == Kind.BACKPACK_RETENTION
                || kind == Kind.DAMAGE_ARMOR || kind == Kind.STORE_ENERGY || kind == Kind.INVENTORY_CHARGE
                || kind == Kind.CLEANSE || kind == Kind.SOUL_COLLECT
                || kind == Kind.BUILD_SPEED || kind == Kind.ENCHANT_LEVEL || kind == Kind.STEAL_AIR
                || kind == Kind.COATING_CAPACITY || kind == Kind.COATING_GROWTH || kind == Kind.MOSS_XP)
                && amount != Math.floor(amount)) return invalid("Expected whole item or durability units");
        if (kind == Kind.BACKPACK_RETENTION && amount > 4) return invalid("Backpack retention accepts up to four items");
        if (kind == Kind.MINING_STREAK && amount * equipped.miningSteps() > 2)
            return invalid("Mining streak bonus exceeds the maximum");
        int storageLimit = switch (kind) {
            case BULK_QUIVER, TRICK_QUIVER, SLEEVES, TOOL_BELT, TOOL_POUCH -> 9;
            case EQUIPMENT_POCKETS -> 36;
            case HELMET_MAP, HELMET_DISPLAY, SLIME_MAGAZINE -> 3;
            case SHIELD_STRAP -> 4;
            default -> 0;
        };
        if (storageLimit > 0 && (amount != Math.floor(amount) || amount > storageLimit))
            return invalid("Equipment storage requires a whole number of slots within its capacity");
        if (kind == Kind.PORTABLE_CRAFTING && amount != 2 && amount != 3)
            return invalid("Portable crafting requires a two- or three-wide crafting grid");
        if ((kind == Kind.NEARSIGHTED || kind == Kind.FARSIGHTED) && amount > .5
                || kind == Kind.HELMET_ZOOM && amount > .75)
            return invalid("Helmet optics exceed their supported field of view range");
        if (kind == Kind.DUAL_WIELDING && amount > .9 || kind == Kind.THROWING && amount > 3)
            return invalid("Handheld fighting ability exceeds its supported range");
        if (kind == Kind.GEAR_SMELTING && amount != Math.floor(amount)
                || kind == Kind.GEAR_MELTING && amount > 1 || kind == Kind.GRAPPLE && amount > 2.5)
            return invalid("Tool smelting, melting or grappling value is out of range");
        if (kind == Kind.AIR_JUMPS && (amount != Math.floor(amount) || amount > 3))
            return invalid("Air jump tiers require one to three extra jumps");
        if (kind == Kind.FEATHER_DESCENT && (amount < .05 || amount > .8))
            return invalid("Feather descent speed must be within .05 to .8 blocks per tick");
        if (kind == Kind.GROUND_JUMP && (amount > MAX_GROUND_JUMP_BONUS || chance != 1))
            return invalid("Ground jump requires a fixed bonus of up to one block per tick");
        if (kind == Kind.PROTECTION && amount > 1 || kind == Kind.PROTECTION_CAP && amount > MAX_PROTECTION_CAP_BONUS
                || kind == Kind.BLOCK_CAPACITY_SCALE && amount > MAX_BLOCK_SCALE
                || (kind == Kind.SWIM_SPEED || kind == Kind.CRITICAL_DAMAGE || kind == Kind.ITEM_USE_SPEED) && amount > 1
                || kind == Kind.PROJECTILE_KNOCKBACK && amount > 3)
            return invalid("Protection or equipment handling bonus exceeds its supported range");
        if (kind == Kind.PROJECTILE_KNOCKBACK && amount > 3)
            return invalid("Projectile knockback exceeds its supported range");
        if (kind == Kind.CORROSION_RESISTANCE && amount > 1)
            return invalid("Corrosion resistance must be a fraction from zero to one");
        boolean allowed = switch (kind) {
            case DAMAGE, MINING -> switch (when) {
                case HARD_BLOCK, INTACT, EXTREME_TEMPERATURE, BRIGHT_LIGHT, WET, LOW_BLAST_RESISTANCE, NEAR_LAVA,
                     RAIN_EXPOSED, POWERED_BLOCK, MOONLIT_BLOCK -> kind == Kind.MINING;
                case SPRINTING_MELEE -> kind == Kind.DAMAGE;
                case ALWAYS, AIRBORNE, NETHER, BELOW_ZERO, DAY, NIGHT, OPEN_SKY, THUNDER, SNEAKING, COLD,
                     MISSING_HEALTH, CURRENT_HEALTH, WOODLAND, MILD, NIGHT_OR_END, EYES_IN_WATER -> true;
                default -> false;
            };
            case GUARD, PROTECTION, HURT_STATUS, ATTACKER_STATUS, REFLECT_DAMAGE, EVADE, DODGE_ONCE, DODGE_STEP -> switch (when) {
                case ALWAYS, ATTACK, EXPLOSION, RADIATION, REPEATED_DAMAGE, FALL, FIRE, PROJECTILE -> true;
                case BLOCK -> kind == Kind.REFLECT_DAMAGE || kind == Kind.HURT_STATUS;
                case BURNING, BURNING_NON_FIRE, FULL_HEALTH, BURNING_ATTACKER, UNDEAD_ATTACKER, ATTACKER_HELD_ITEMS -> kind == Kind.GUARD;
                case AIRBORNE, IMMERSED, MAGIC_DAMAGE, MELEE_DAMAGE, SNEAKING -> kind == Kind.PROTECTION;
                default -> false;
            };
            case LANDING_BOUNCE -> when == When.FALL;
            case TARGET_DAMAGE -> when == When.ALWAYS || when.targetDamageCondition();
            case STATUS, STATUS_BUNDLE, COPY_HARMFUL, STEAL_AIR, TRANSFER_FIRE, IGNITE, TELEPORT_WARD ->
                    when == When.ALWAYS || when == When.MELEE_DAMAGE;
            case MINING_STATUS -> when == When.BLOCK || when == When.ORE;
            case SPAWN_SLIME -> when == When.BLOCK_KILL_OR_WORN_DAMAGE || when == When.ORE || when == When.CROP
                    || when == When.BLOCK || when == When.KILL || when == When.BLOCK_OR_KILL;
            case EXTRA_DROPS, COPY_DROPS -> kind == Kind.COPY_DROPS && when == When.ORE_ITEMS
                    || kind == Kind.EXTRA_DROPS && when == When.GATHER_OR_KILL
                    || when == When.SHEARING || when == When.FISHING || when == When.ALL_DROPS
                    || when == When.ORE || when == When.CROP || when == When.BLOCK || when == When.KILL || when == When.BLOCK_OR_KILL;
            case EXPERIENCE ->
                    when == When.ORE || when == When.CROP || when == When.BLOCK || when == When.KILL || when == When.BLOCK_OR_KILL;
            case SMELT -> when == When.BLOCK || when == When.ORE || when == When.BLOCK_OR_KILL;
            case NUGGET -> when == When.ORE;
            case REPAIR_TICK -> when == When.ALWAYS || when == When.DAY || when == When.NIGHT || when == When.OUT_OF_COMBAT;
            case MINED_REPAIR -> when == When.BLOCK;
            case SOUL_COLLECT, KILL_HEAL, SEVERING, KILL_DROP -> when == When.KILL;
            case ITEM_DROP -> when == When.BLOCK || when == When.KILL || when == When.BLOCK_OR_KILL
                    || when == When.MELEE_HIT || when == When.BLOCK_OR_MELEE_HIT;
            case SAVE_WEAR -> when == When.ALWAYS || when == When.SKY_LIGHT;
            case REDUCE_WEAR -> when == When.ALWAYS || when == When.SKY_LIGHT || when == When.WET || when == When.WORN_DURABILITY;
            case WET_WEAR_SAVING -> when == When.WET;
            case SHARE_DURABILITY -> when == When.ALWAYS;
            case HIT_VARIANT -> when == When.ALWAYS || when == When.THUNDER_OPEN_SKY;
            case REACTIVE_BLAST -> when == When.ATTACK;
            case ATTACKER_DISPLACE, BLOCK_DRAIN, BLOCK_IGNITE, BLOCK_ARROW_REPAIR, BLOCK_PROJECTILE_REFLECT, SHIELD_RECOVERY ->
                    when == When.BLOCK;
            case ATTACKER_FREEZE -> when == When.ATTACK || when == When.BLOCK;
            case REFLECT_KNOCKBACK -> when == When.ALWAYS || when == When.BLOCK;
            case TELEPORT -> when == When.SNEAKING;
            case HELD_LIGHT -> when == When.ALWAYS || when == When.LOW_LIGHT || when == When.WORN;
            case AUTO_LIGHT -> when == When.LOW_LIGHT || when == When.WORN;
            case WORN_STATUS -> when == When.ALWAYS || when == When.SNEAKING || when == When.HELMET_TOGGLE || when == When.EYES_IN_WATER;
            case WORN_GRAVITY -> when == When.ALWAYS || when == When.SUBMERGED_NOT_SNEAKING;
            case HELD_STATUS -> when == When.ALWAYS || when == When.MAIN_HAND;
            case WORN_SPEED, WORN_SLOWNESS, ARMOR_POWER, SELF_STATUS -> switch (when) {
                case ALWAYS, SNEAKING, BRIGHT_LIGHT, NIGHT, DAY, WET -> true;
                default -> false;
            };
            default -> when == When.ALWAYS;
        };
        return allowed ? DataResult.success(this) : invalid("Unsupported trigger condition " + when + " for " + kind);
    }

    private DataResult<TraitAction> invalid(String message) { return DataResult.error(() -> message); }
}

