package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import dev.forgebound.Forgebound;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
record ClassicCombatModifiers(Map<Kind, Integer> progress) {
    static final String LAUNCH_KNOCKBACK = "forgebound:launch_knockback";
    private static final ClassicCombatModifiers EMPTY = new ClassicCombatModifiers(Map.of());
    static final Codec<ClassicCombatModifiers> CODEC = Codec.unboundedMap(StringRepresentable.fromEnum(Kind::values),
            Codec.intRange(1, Integer.MAX_VALUE)).xmap(ClassicCombatModifiers::new, ClassicCombatModifiers::progress);
    static final StreamCodec<ByteBuf, ClassicCombatModifiers> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);

    ClassicCombatModifiers { progress = Map.copyOf(progress); }

    enum Kind implements StringRepresentable {
        KNOCKBACK(10), FIERY(25), NECROTIC(1), BEHEADING(1), SMITE(36), ARTHROPODS(4);

        final int perSlot;
        private final String id;

        Kind(int perSlot) {
            this.perSlot = perSlot;
            this.id = name().toLowerCase(Locale.ROOT);
        }

        @Override public String getSerializedName() { return id; }
        String id() { return id; }

        static Kind byId(String id) {
            for (var kind : values()) if (kind.id.equals(id)) return kind;
            return null;
        }

        boolean supports(ToolKind tool) {
            if (tool.isShield() || tool.isPlateArmor()) return false;
            boolean weapon = tool.isMeleeWeapon() || tool == ToolKind.HAMMER || tool == ToolKind.SCYTHE;
            return switch (this) {
                case KNOCKBACK -> weapon || tool.hasReserve() || tool.isLauncher();
                case FIERY -> weapon || tool.hasReserve();
                case NECROTIC -> !tool.isLauncher();
                case BEHEADING, SMITE, ARTHROPODS -> !tool.isRanged();
            };
        }
    }

    static ClassicCombatModifiers get(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.COMBAT_MODIFIERS.get(), EMPTY);
    }

    int units(Kind kind) { return progress.getOrDefault(kind, 0); }

    int level(Kind kind) { return (int) Math.ceilDiv((long) units(kind), kind.perSlot); }

    int room(Kind kind) {
        int used = units(kind);
        return Math.min(kind.perSlot - used % kind.perSlot, Integer.MAX_VALUE - used);
    }

    ClassicCombatModifiers add(Kind kind, int units) {
        return withUnits(kind,Math.addExact(units(kind),units));
    }

    ClassicCombatModifiers removeLastTier(Kind kind) {
        return withUnits(kind,ClassicModifiers.previousTierProgress(units(kind),kind.perSlot));
    }

    private ClassicCombatModifiers withUnits(Kind kind,int units) {
        var updated = new EnumMap<Kind, Integer>(Kind.class);
        updated.putAll(progress);
        if (units == 0) updated.remove(kind);
        else updated.put(kind,units);
        return new ClassicCombatModifiers(updated);
    }

    void appendTooltips(List<Component> lines) {
        for (var kind : Kind.values()) {
            int units = units(kind);
            if (units > 0) lines.add(Component.translatable("tooltip.forgebound.combat_modifier",
                    ClassicModifierRecipe.modifierName(kind.id()), units, (long) level(kind) * kind.perSlot));
        }
    }

    @SubscribeEvent
    public static void damageBonus(LivingIncomingDamageEvent event) {
        var attack = EquipmentActions.attack(event.getSource());
        if (attack == null || attack.gear().isEmpty() || event.getAmount() <= 0
                || attack.ranged() && EquipmentContent.gearKind(attack.gear()) != ToolKind.DAGGER
                    && !(attack.projectile() instanceof ModularProjectile shot && shot.carriedGear())) return;
        var weapon = attack.gear();
        var modifiers = get(weapon);
        var target = event.getEntity();
        int bonus = 0;
        if (target.getType().is(EntityTypeTags.SENSITIVE_TO_SMITE)) bonus += damageRoll(modifiers.units(Kind.SMITE), 18, target);
        if (target.getType().is(EntityTypeTags.SENSITIVE_TO_BANE_OF_ARTHROPODS)) bonus += damageRoll(modifiers.units(Kind.ARTHROPODS), 2, target);
        if (bonus > 0) event.setAmount(event.getAmount() + bonus);
    }

    private static int damageRoll(int units, int step, LivingEntity target) {
        if (units == 0) return 0;
        int base = units / step;
        return 1 + base + target.getRandom().nextInt(base + 1);
    }

    @SubscribeEvent
    public static void successfulHit(LivingDamageEvent.Post event) {
        var attack = EquipmentActions.attack(event.getSource());
        if (attack == null || event.getNewDamage() <= 0) return;
        var attacker = attack.attacker();
        var direct = attack.projectile();
        var modifiers = get(attack.gear());
        var target = event.getEntity();
        int fiery = modifiers.units(Kind.FIERY);
        if (fiery > 0) target.igniteForSeconds(1 + fiery / 5);
        int necrotic = modifiers.units(Kind.NECROTIC);
        if (necrotic > 0 && attacker.getHealth() < attacker.getMaxHealth()) {
            attacker.heal(attacker.getRandom().nextInt((int) Math.min(Integer.MAX_VALUE, 2L * necrotic + 1)));
        }
        int launchKnockback = direct instanceof AbstractArrow arrow ? arrow.getPersistentData().getInt(LAUNCH_KNOCKBACK) : 0;
        double push = 0.05 * ((long) modifiers.units(Kind.KNOCKBACK) + launchKnockback);
        if (push > 0) {
            var direction = direct instanceof AbstractArrow arrow ? arrow.getDeltaMovement() : attacker.getLookAngle();
            var horizontal = new Vec3(direction.x, 0, direction.z).normalize().scale(push);
            target.push(horizontal.x, 0.1, horizontal.z);
            target.hurtMarked = true;
            if (!(direct instanceof AbstractArrow)) {
                attacker.setDeltaMovement(attacker.getDeltaMovement().multiply(0.6, 1, 0.6));
                attacker.setSprinting(false);
            }
        }
    }
}
