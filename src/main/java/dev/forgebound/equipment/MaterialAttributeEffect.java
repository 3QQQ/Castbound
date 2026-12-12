package dev.forgebound.equipment;

import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;

/** Vanilla handles duration, rank, saves and removal of these attribute modifiers. */
final class MaterialAttributeEffect extends MobEffect {
    MaterialAttributeEffect(String name, MobEffectCategory category, int color, Holder<Attribute> attribute,
                            double value, AttributeModifier.Operation operation) {
        super(category,color);
        addAttributeModifier(attribute,EquipmentContent.id(name),value,operation);
    }
}
