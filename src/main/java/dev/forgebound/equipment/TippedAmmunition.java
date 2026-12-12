package dev.forgebound.equipment;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

final class TippedAmmunition {
    private TippedAmmunition() {}

    static List<MobEffectInstance> effects(ItemStack stack) {
        var potion = stack.get(DataComponents.POTION_CONTENTS);
        var kind = EquipmentContent.gearKind(stack);
        if (potion == null || kind == null || !kind.usesPotionCoating()) return List.of();
        var effects = new ArrayList<MobEffectInstance>();
        potion.potion().ifPresent(base -> {
            for (var effect : base.value().getEffects()) {
                int duration = Math.max(1, effect.mapDuration(ticks -> ticks / 8));
                effects.add(new MobEffectInstance(effect.getEffect(), duration, effect.getAmplifier(),
                        effect.isAmbient(), effect.isVisible()));
            }
        });
        effects.addAll(potion.customEffects());
        return effects;
    }
}
