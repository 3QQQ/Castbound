package dev.forgebound.compat.mixin;

import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MobEffectInstance.class)
public interface MaterialEffectDurationAccess {
    @Accessor("duration") void forgebound$setDuration(int duration);
    @Accessor("hiddenEffect") MobEffectInstance forgebound$getHiddenEffect();
    @Accessor("hiddenEffect") void forgebound$setHiddenEffect(MobEffectInstance effect);
}
