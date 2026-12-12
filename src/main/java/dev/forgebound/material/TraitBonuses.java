package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.equipment.HarvestTiers;

/** Relative changes to finished equipment, before discrete points are rounded. */
public record TraitBonuses(double durability, double miningSpeed, double attack, double attackSpeed, double repair,
                          double heldMovement, double wornJump, double performance,
                          double wornArmor, double wornHealth, double wornOxygen, EquipmentProperties equipment) {
    public TraitBonuses(double durability, double miningSpeed, double attack, double attackSpeed, double repair,
                        double heldMovement, double wornJump, double performance,
                        double wornArmor, double wornHealth, double wornOxygen) {
        this(durability, miningSpeed, attack, attackSpeed, repair, heldMovement, wornJump, performance,
                wornArmor, wornHealth, wornOxygen, EquipmentProperties.NONE);
    }

    /** Capabilities and channel-specific values that cannot be expressed as a global performance rate. */
    public record EquipmentProperties(int minimumHarvestLevel, boolean protectedDrop, boolean unbreakable,
                                      double armorToughness, double knockbackResistance, double projectileVelocity,
                                      boolean glint, boolean suppressMelee, double stepHeight, boolean piglinNeutral,
                                      double safeFallDistance, double attackKnockback) {
        static final EquipmentProperties NONE = new EquipmentProperties(0, false, false, 0, 0, 0, false, false, 0, false, 0, 0);
        public EquipmentProperties(int minimumHarvestLevel, boolean protectedDrop, boolean unbreakable,
                                   double armorToughness, double knockbackResistance, double projectileVelocity,
                                   boolean glint, boolean suppressMelee) {
            this(minimumHarvestLevel,protectedDrop,unbreakable,armorToughness,knockbackResistance,projectileVelocity,
                    glint,suppressMelee,0,false,0);
        }
        public EquipmentProperties(int minimumHarvestLevel, boolean protectedDrop, boolean unbreakable,
                                   double armorToughness, double knockbackResistance, double projectileVelocity,
                                   boolean glint, boolean suppressMelee, double stepHeight, boolean piglinNeutral) {
            this(minimumHarvestLevel,protectedDrop,unbreakable,armorToughness,knockbackResistance,projectileVelocity,
                    glint,suppressMelee,stepHeight,piglinNeutral,0);
        }
        public EquipmentProperties(int minimumHarvestLevel, boolean protectedDrop, boolean unbreakable,
                                   double armorToughness, double knockbackResistance, double projectileVelocity,
                                   boolean glint, boolean suppressMelee, double stepHeight, boolean piglinNeutral,
                                   double safeFallDistance) {
            this(minimumHarvestLevel,protectedDrop,unbreakable,armorToughness,knockbackResistance,projectileVelocity,
                    glint,suppressMelee,stepHeight,piglinNeutral,safeFallDistance,0);
        }
        static final Codec<EquipmentProperties> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0, HarvestTiers.MAX_LEVEL).optionalFieldOf("minimum_harvest_level", 0).forGetter(EquipmentProperties::minimumHarvestLevel),
                Codec.BOOL.optionalFieldOf("protected_drop", false).forGetter(EquipmentProperties::protectedDrop),
                Codec.BOOL.optionalFieldOf("unbreakable", false).forGetter(EquipmentProperties::unbreakable),
                Codec.doubleRange(0, 20).optionalFieldOf("armor_toughness", 0d).forGetter(EquipmentProperties::armorToughness),
                Codec.doubleRange(0, 1).optionalFieldOf("knockback_resistance", 0d).forGetter(EquipmentProperties::knockbackResistance),
                Codec.doubleRange(-0.95, 8).optionalFieldOf("projectile_velocity", 0d).forGetter(EquipmentProperties::projectileVelocity),
                Codec.BOOL.optionalFieldOf("glint", false).forGetter(EquipmentProperties::glint),
                Codec.BOOL.optionalFieldOf("suppress_melee", false).forGetter(EquipmentProperties::suppressMelee),
                Codec.doubleRange(0, 2).optionalFieldOf("step_height", 0d).forGetter(EquipmentProperties::stepHeight),
                Codec.BOOL.optionalFieldOf("piglin_neutral", false).forGetter(EquipmentProperties::piglinNeutral),
                Codec.doubleRange(0, 8).optionalFieldOf("safe_fall_distance", 0d).forGetter(EquipmentProperties::safeFallDistance),
                Codec.doubleRange(0, 5).optionalFieldOf("attack_knockback", 0d).forGetter(EquipmentProperties::attackKnockback)
        ).apply(fields, EquipmentProperties::new));

        EquipmentProperties atLevel(int level) {
            return level <= 0 ? NONE : new EquipmentProperties(minimumHarvestLevel, protectedDrop, unbreakable,
                    armorToughness * level, knockbackResistance * level, projectileVelocity * level, glint, suppressMelee,
                    stepHeight * level,piglinNeutral,safeFallDistance * level,attackKnockback * level);
        }

        EquipmentProperties plus(EquipmentProperties other) {
            return new EquipmentProperties(Math.max(minimumHarvestLevel, other.minimumHarvestLevel),
                    protectedDrop || other.protectedDrop, unbreakable || other.unbreakable,
                    armorToughness + other.armorToughness, knockbackResistance + other.knockbackResistance,
                    projectileVelocity + other.projectileVelocity, glint || other.glint, suppressMelee || other.suppressMelee,
                    stepHeight + other.stepHeight,piglinNeutral || other.piglinNeutral,safeFallDistance + other.safeFallDistance,
                    attackKnockback + other.attackKnockback);
        }

        EquipmentProperties bounded() {
            return new EquipmentProperties(minimumHarvestLevel, protectedDrop, unbreakable,
                    Math.min(20, armorToughness), Math.min(1, knockbackResistance), rate(projectileVelocity), glint, suppressMelee,
                    Math.min(2,stepHeight),piglinNeutral,Math.min(8,safeFallDistance),Math.min(5,attackKnockback));
        }

        boolean equipmentWide() {
            return minimumHarvestLevel > 0 || protectedDrop || unbreakable || projectileVelocity != 0 || glint
                    || suppressMelee || attackKnockback > 0;
        }
    }

    public TraitBonuses(double durability, double miningSpeed, double attack, double attackSpeed, double repair,
                        double heldMovement, double wornJump, double performance) {
        this(durability, miningSpeed, attack, attackSpeed, repair, heldMovement, wornJump, performance, 0, 0, 0);
    }
    public TraitBonuses(double durability, double miningSpeed, double attack, double attackSpeed, double repair) {
        this(durability, miningSpeed, attack, attackSpeed, repair, 0, 0, 0);
    }
    private static final Codec<Double> RATE = Codec.doubleRange(-0.95,8);
    private static final Codec<Double> POINTS = Codec.doubleRange(-64,64);
    public static final TraitBonuses NONE = new TraitBonuses(0,0,0,0,0);
    public static final Codec<TraitBonuses> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            RATE.optionalFieldOf("durability",0.0).forGetter(TraitBonuses::durability),
            RATE.optionalFieldOf("mining_speed",0.0).forGetter(TraitBonuses::miningSpeed),
            RATE.optionalFieldOf("attack_damage",0.0).forGetter(TraitBonuses::attack),
            RATE.optionalFieldOf("attack_speed",0.0).forGetter(TraitBonuses::attackSpeed),
            RATE.optionalFieldOf("repair_yield",0.0).forGetter(TraitBonuses::repair),
            RATE.optionalFieldOf("held_movement",0.0).forGetter(TraitBonuses::heldMovement),
            RATE.optionalFieldOf("worn_jump",0.0).forGetter(TraitBonuses::wornJump),
            RATE.optionalFieldOf("equipment_performance",0.0).forGetter(TraitBonuses::performance),
            POINTS.optionalFieldOf("worn_armor",0.0).forGetter(TraitBonuses::wornArmor),
            POINTS.optionalFieldOf("worn_health",0.0).forGetter(TraitBonuses::wornHealth),
            POINTS.optionalFieldOf("worn_oxygen",0.0).forGetter(TraitBonuses::wornOxygen),
            EquipmentProperties.CODEC.optionalFieldOf("equipment", EquipmentProperties.NONE).forGetter(TraitBonuses::equipment)
    ).apply(fields,TraitBonuses::new));

    TraitBonuses atLevel(int level) {
        return new TraitBonuses(durability * level, miningSpeed * level, attack * level, attackSpeed * level,
                repair * level, heldMovement * level, wornJump * level, performance * level,
                wornArmor * level, wornHealth * level, wornOxygen * level, equipment.atLevel(level));
    }

    TraitBonuses plus(TraitBonuses other) {
        return new TraitBonuses(durability + other.durability, miningSpeed + other.miningSpeed,
                attack + other.attack, attackSpeed + other.attackSpeed, repair + other.repair,
                heldMovement + other.heldMovement, wornJump + other.wornJump, performance + other.performance,
                wornArmor + other.wornArmor, wornHealth + other.wornHealth, wornOxygen + other.wornOxygen, equipment.plus(other.equipment));
    }

    TraitBonuses bounded() {
        return new TraitBonuses(rate(durability), rate(miningSpeed), rate(attack), rate(attackSpeed), rate(repair),
                rate(heldMovement), rate(wornJump), rate(performance), Math.clamp(wornArmor,-64,64),
                Math.clamp(wornHealth,-64,64), Math.clamp(wornOxygen,-64,64), equipment.bounded());
    }

    public TraitBonuses withDurability(double value) {
        return new TraitBonuses(value, miningSpeed, attack, attackSpeed, repair, heldMovement, wornJump, performance,
                wornArmor, wornHealth, wornOxygen, equipment);
    }

    public boolean wornOnly() {
        return durability == 0 && miningSpeed == 0 && attack == 0 && attackSpeed == 0 && repair == 0
                && heldMovement == 0 && performance == 0 && !equipment.equipmentWide()
                && (wornJump != 0 || wornArmor != 0 || wornHealth != 0 || wornOxygen != 0
                || equipment.armorToughness() != 0 || equipment.knockbackResistance() != 0
                || equipment.stepHeight() != 0 || equipment.piglinNeutral() || equipment.safeFallDistance() != 0);
    }

    private static double rate(double total) { return Math.clamp(total, -0.95, 8); }
}
