package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.entity.projectile.Projectile;

import java.util.Optional;

/** Stores the resolved native material effects of a fired projectile. */
record RangedStockEffects(double crystalChance, int holy, int sharp, double sharpDamage,
                          double conductiveDamage, double darkDamage, double starlightDamage,
                          double essenceChance, double chargedMultiplier, boolean chargeFromCarriedItem) {
    static final RangedStockEffects NONE = new RangedStockEffects(0,0,0,0,0,0,0,0,0,false);
    private static final String DATA = "ForgeboundRangedStockEffects";
    private static final Codec<RangedStockEffects> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.DOUBLE.optionalFieldOf("crystal",0d).forGetter(RangedStockEffects::crystalChance),
            Codec.intRange(0,3).optionalFieldOf("holy",0).forGetter(RangedStockEffects::holy),
            Codec.intRange(0,3).optionalFieldOf("sharp",0).forGetter(RangedStockEffects::sharp),
            Codec.DOUBLE.optionalFieldOf("sharp_damage",0d).forGetter(RangedStockEffects::sharpDamage),
            Codec.DOUBLE.optionalFieldOf("conductive",0d).forGetter(RangedStockEffects::conductiveDamage),
            Codec.DOUBLE.optionalFieldOf("dark",0d).forGetter(RangedStockEffects::darkDamage),
            Codec.DOUBLE.optionalFieldOf("starlight",0d).forGetter(RangedStockEffects::starlightDamage),
            Codec.DOUBLE.optionalFieldOf("essence",0d).forGetter(RangedStockEffects::essenceChance),
            Codec.DOUBLE.optionalFieldOf("charged",0d).forGetter(RangedStockEffects::chargedMultiplier),
            Codec.BOOL.optionalFieldOf("charge_from_carried_item",false).forGetter(RangedStockEffects::chargeFromCarriedItem)
    ).apply(fields,RangedStockEffects::new));

    void store(Projectile projectile) {
        CODEC.encodeStart(NbtOps.INSTANCE,this).result().ifPresent(tag -> projectile.getPersistentData().put(DATA,tag));
    }

    static Optional<RangedStockEffects> read(Projectile projectile) {
        var tag = projectile.getPersistentData().get(DATA);
        return tag == null ? Optional.empty() : CODEC.parse(NbtOps.INSTANCE,tag).result();
    }

    RangedStockEffects merge(RangedStockEffects ammo) {
        var charged = chargedMultiplier >= ammo.chargedMultiplier ? this : ammo;
        return new RangedStockEffects(Math.max(crystalChance,ammo.crystalChance),Math.max(holy,ammo.holy),
                Math.max(sharp,ammo.sharp),Math.max(sharpDamage,ammo.sharpDamage),Math.max(conductiveDamage,ammo.conductiveDamage),
                Math.max(darkDamage,ammo.darkDamage),Math.max(starlightDamage,ammo.starlightDamage),Math.max(essenceChance,ammo.essenceChance),
                charged.chargedMultiplier,charged.chargeFromCarriedItem);
    }

    RangedStockEffects withCharge(double multiplier, boolean fromCarriedItem) {
        return new RangedStockEffects(crystalChance,holy,sharp,sharpDamage,conductiveDamage,darkDamage,starlightDamage,
                essenceChance,multiplier,fromCarriedItem);
    }
}
