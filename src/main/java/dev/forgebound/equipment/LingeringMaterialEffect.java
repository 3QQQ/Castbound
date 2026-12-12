package dev.forgebound.equipment;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;

/** A single timed exposure, saved and refreshed by the vanilla effect system. */
final class LingeringMaterialEffect extends MobEffect {
    static final ResourceKey<DamageType> RADIATION_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE, EquipmentContent.id("radiation"));
    private final ResourceKey<DamageType> damage;
    private final boolean strongerOnUndead;

    LingeringMaterialEffect(int color, ResourceKey<DamageType> damage, boolean strongerOnUndead) {
        super(MobEffectCategory.HARMFUL, color);
        this.damage = damage;
        this.strongerOnUndead = strongerOnUndead;
    }

    @Override public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) { return duration % 20 == 1; }

    @Override public boolean applyEffectTick(LivingEntity target, int amplifier) {
        if (target.level() instanceof ServerLevel level) {
            float amount = 1 + amplifier;
            if (strongerOnUndead && target.getType().is(EntityTypeTags.UNDEAD)) amount *= 2;
            var type = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(damage);
            target.hurt(new net.minecraft.world.damagesource.DamageSource(type), amount);
        }
        return true;
    }

}
