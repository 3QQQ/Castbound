package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.Tool;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

record ClassicExtras(boolean emerald, int reinforced, int bonusSlots, boolean silky) {
    private static final ClassicExtras EMPTY = new ClassicExtras(false, 0, 0, false);
    private static final ResourceLocation SILKY_ATTACK = Forgebound.id("silky_attack");
    static final Codec<ClassicExtras> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("emerald", false).forGetter(ClassicExtras::emerald),
            Codec.intRange(0, 10).optionalFieldOf("reinforced", 0).forGetter(ClassicExtras::reinforced),
            Codec.intRange(0, 7).optionalFieldOf("bonus_slots", 0).forGetter(ClassicExtras::bonusSlots),
            Codec.BOOL.optionalFieldOf("silky", false).forGetter(ClassicExtras::silky)
    ).apply(instance, ClassicExtras::new));
    static final StreamCodec<ByteBuf, ClassicExtras> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);

    enum Upgrade {
        EMERALD(0), REINFORCED(0), SILKY(0), EXTRA_GOLD(1), EXTRA_APPLE(2), EXTRA_STAR(4);

        final int slotFlag;

        Upgrade(int slotFlag) {
            this.slotFlag = slotFlag;
        }

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Upgrade byId(String id) {
            for (var upgrade : values()) if (upgrade.id().equals(id)) return upgrade;
            return null;
        }
    }

    static final List<String> IDS = Arrays.stream(Upgrade.values()).map(Upgrade::id).toList();

    static ClassicExtras get(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.CLASSIC_EXTRAS.get(), EMPTY);
    }

    int level(Upgrade upgrade) {
        return switch (upgrade) {
            case EMERALD -> emerald ? 1 : 0;
            case REINFORCED -> reinforced;
            case SILKY -> silky ? 1 : 0;
            default -> (bonusSlots & upgrade.slotFlag) == 0 ? 0 : 1;
        };
    }

    ClassicExtras add(Upgrade upgrade) {
        return switch (upgrade) {
            case EMERALD -> new ClassicExtras(true, reinforced, bonusSlots, silky);
            case REINFORCED -> new ClassicExtras(emerald, reinforced + 1, bonusSlots, silky);
            case SILKY -> new ClassicExtras(emerald, reinforced, bonusSlots, true);
            default -> new ClassicExtras(emerald, reinforced, bonusSlots | upgrade.slotFlag, silky);
        };
    }

    ClassicExtras remove(Upgrade upgrade) {
        return switch (upgrade) {
            case EMERALD -> new ClassicExtras(false,reinforced,bonusSlots,silky);
            case REINFORCED -> new ClassicExtras(emerald,Math.max(0,reinforced-1),bonusSlots,silky);
            case SILKY -> new ClassicExtras(emerald,reinforced,bonusSlots,false);
            default -> new ClassicExtras(emerald,reinforced,bonusSlots & ~upgrade.slotFlag,silky);
        };
    }

    void write(ItemStack stack) {
        var type = EquipmentContent.CLASSIC_EXTRAS.get();
        if (equals(EMPTY)) stack.remove(type);
        else stack.set(type,this);
    }

    static int baseDurability(ItemStack stack) {
        var saved = stack.get(EquipmentContent.BASE_DURABILITY.get());
        if (saved != null) return saved;
        var kind = EquipmentContent.gearKind(stack);
        int scale = kind != null && kind.hasReserve() ? kind.durabilityPerRound() : 1;
        var raw = stack.get(EquipmentContent.AMMO_BASE_DURABILITY.get());
        if (raw != null && scale > 1) return (int) Math.max(1, Math.ceilDiv(raw, (long) scale));
        long effective = (long) stack.getMaxDamage() * scale;
        if (get(stack).emerald) effective = (effective * 2 + 1) / 3;
        if (stack.has(EquipmentContent.DIAMOND_UPGRADE.get())) effective -= DiamondUpgrade.BONUS;
        return (int) Math.ceilDiv(effective, scale);
    }

    static long maximumDurability(ItemStack stack, int base) {
        return maximumDurability(stack,base,EquipmentTraitStats.get(stack));
    }

    static long maximumDurability(ItemStack stack, int base, dev.forgebound.material.TraitBonuses bonuses) {
        var kind = EquipmentContent.gearKind(stack);
        int scale = kind != null && kind.hasReserve() ? kind.durabilityPerRound() : 1;
        long points = scale == 1 ? base : stack.getOrDefault(EquipmentContent.AMMO_BASE_DURABILITY.get(), (long) base * scale);
        return maximumFromPoints(stack,points,scale,bonuses);
    }

    static long maximumAmmunition(ItemStack stack,ToolKind kind,long points,dev.forgebound.material.TraitBonuses bonuses) {
        return maximumFromPoints(stack,points,kind.durabilityPerRound(),bonuses);
    }

    private static long maximumFromPoints(ItemStack stack,long points,int scale,dev.forgebound.material.TraitBonuses bonuses) {
        if (bonuses.durability()!=0) points = Math.max(1,(long)Math.floor(points*(1+bonuses.durability())));
        if (stack.has(EquipmentContent.DIAMOND_UPGRADE.get())) points += DiamondUpgrade.BONUS;
        if (get(stack).emerald) points += points / 2;
        long maximum = Math.ceilDiv(points,scale);
        if (EquipmentOverrides.has(stack,EquipmentOverrides.Stat.DURABILITY)) {
            maximum = Math.round(EquipmentOverrides.apply(stack,EquipmentOverrides.Stat.DURABILITY,maximum));
        }
        return Math.max(1,maximum);
    }

    static void setMaximum(ItemStack stack, int maximum, int wear) {
        var kind = EquipmentContent.gearKind(stack);
        if (kind != null && kind.hasReserve() && stack.has(DataComponents.TOOL)) {
            int rounds = Math.max(0, stack.getMaxDamage() - wear);
            wear = maximum - Math.min(rounds, maximum);
        }
        stack.set(DataComponents.MAX_DAMAGE, maximum);
        stack.setDamageValue(wear);
    }

    static boolean restoreDurability(ItemStack before,ItemStack after) {
        int fitted = baseDurability(before);
        if (fitted <= 0) return false;
        long external = before.getMaxDamage()-maximumDurability(before,fitted);
        long maximum = Math.max(1,maximumDurability(after,fitted)+external);
        if (maximum > Integer.MAX_VALUE) return false;
        after.set(EquipmentContent.BASE_DURABILITY.get(),fitted);
        int wear = before.getDamageValue();
        var kind = EquipmentContent.gearKind(after);
        setMaximum(after,(int)maximum,wear);
        if (!kind.hasReserve() && (wear > maximum || kind.isPlateArmor() && wear == maximum)) {
            EquipmentWear.markBroken(after);
            if (kind.isPlateArmor()) after.setDamageValue((int)maximum-1);
        }
        return true;
    }

    static void applySavedHarvestFloor(ItemStack stack, int minimum) {
        Tool previous = stack.get(DataComponents.TOOL);
        if (previous == null || minimum <= 0) return;
        var updated = previous.rules().stream().map(rule -> {
            if (!rule.correctForDrops().orElse(true)) {
                var tag = rule.blocks().unwrapKey().orElse(null);
                if (tag != null) {
                    var raised = HarvestTiers.raise(tag, minimum);
                    if (!raised.equals(tag)) return Tool.Rule.deniesDrops(raised);
                }
            }
            return rule;
        }).toList();
        if (!previous.rules().equals(updated)) {
            stack.set(DataComponents.TOOL, new Tool(updated, previous.defaultMiningSpeed(), previous.damagePerBlock()));
        }
    }

    float miningSpeed(float speed) { return silky ? Math.max(0, speed - 3) : speed; }

    static void applySilkyAttack(ItemStack stack, int quartzBonus) {
        var attributes = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        if (!get(stack).silky) {
            if (attributes.modifiers().stream().anyMatch(entry -> entry.modifier().is(SILKY_ATTACK))) {
                var remaining = attributes.modifiers().stream().filter(entry -> !entry.modifier().is(SILKY_ATTACK)).toList();
                stack.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(remaining,attributes.showInTooltip()));
            }
            return;
        }
        double attack = attributes.modifiers().stream()
                .filter(entry -> entry.attribute().equals(Attributes.ATTACK_DAMAGE)
                        && entry.modifier().id().equals(Item.BASE_ATTACK_DAMAGE_ID))
                .mapToDouble(entry -> entry.modifier().amount()).sum() + quartzBonus;
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, attributes.withModifierAdded(Attributes.ATTACK_DAMAGE,
                new AttributeModifier(SILKY_ATTACK,-Math.clamp(attack,0,3),
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND));
    }

    void appendTooltips(List<Component> lines) {
        if (emerald) lines.add(Component.translatable("tooltip.forgebound.emerald_upgrade").withColor(0x41f384));
        if (reinforced > 0) lines.add(Component.translatable("tooltip.forgebound.reinforced_upgrade", reinforced).withColor(0x41f384));
        if (silky) lines.add(Component.translatable("tooltip.forgebound.silky_upgrade").withColor(0xf7cdbb));
        if (bonusSlots != 0) lines.add(Component.translatable("tooltip.forgebound.extra_modifier_slots", Integer.bitCount(bonusSlots)));
    }
}
