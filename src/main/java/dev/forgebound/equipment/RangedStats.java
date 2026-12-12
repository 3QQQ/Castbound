package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialCatalog;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;

record RangedStats(int drawTicks, float velocity, float damage, float spread, float breakChance, float mass, boolean bowFlightLimit) {
    private static final Set<String> ARROWHEAD_STATS = Set.of("projectile_damage", "ammo_mass", "ammo_break_factor");
    private static final ResourceLocation DRAW_SPEED = ResourceLocation.fromNamespaceAndPath("apothic_attributes", "draw_speed");
    static final Codec<RangedStats> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.intRange(0, 72000).fieldOf("draw_ticks").forGetter(RangedStats::drawTicks),
            Codec.floatRange(0, 32).fieldOf("velocity").forGetter(RangedStats::velocity),
            Codec.floatRange(0, 100).fieldOf("damage").forGetter(RangedStats::damage),
            Codec.floatRange(0, 10).fieldOf("spread").forGetter(RangedStats::spread),
            Codec.floatRange(0, 1).fieldOf("break_chance").forGetter(RangedStats::breakChance),
            Codec.floatRange(0, 16).optionalFieldOf("mass", 0F).forGetter(RangedStats::mass),
            Codec.BOOL.optionalFieldOf("bow_flight_limit", false).forGetter(RangedStats::bowFlightLimit)
    ).apply(instance, RangedStats::new));
    static final StreamCodec<ByteBuf, RangedStats> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);

    RangedStats(int ticks, float velocity, float damage, float spread, float breakChance, float mass) {
        this(ticks, velocity, damage, spread, breakChance, mass, false);
    }

    float launchVelocity() { return bowFlightLimit ? velocity * 0.9F : velocity; }

    @org.jetbrains.annotations.Nullable
    static RangedStats effective(ItemStack stack) {
        var raw = stack.get(EquipmentContent.RANGED_STATS.get());
        var bonuses = EquipmentTraitStats.get(stack);
        double bonus = bonuses.performance();
        double velocity = bonuses.equipment().projectileVelocity();
        if (raw == null || bonus == 0 && velocity == 0 && !EquipmentOverrides.has(stack,EquipmentOverrides.Stat.DRAW_TICKS)
                && !EquipmentOverrides.has(stack,EquipmentOverrides.Stat.PROJECTILE_SPEED)
                && !EquipmentOverrides.has(stack,EquipmentOverrides.Stat.PROJECTILE_DAMAGE)) return raw;
        double scale = 1 + bonus;
        int draw = raw.drawTicks == 0 ? 0 : Math.clamp(Math.round(raw.drawTicks / scale), 1, 72000);
        if (draw > 0 && EquipmentOverrides.has(stack,EquipmentOverrides.Stat.DRAW_TICKS)) {
            draw = Math.clamp(Math.round(EquipmentOverrides.apply(stack,EquipmentOverrides.Stat.DRAW_TICKS,draw)),1,72000);
        }
        double speed = Math.min(32,raw.velocity * scale * (1 + velocity));
        float modifiedSpeed = raw.velocity > 0 && EquipmentOverrides.has(stack,EquipmentOverrides.Stat.PROJECTILE_SPEED)
                ? (float)Math.clamp(EquipmentOverrides.apply(stack,EquipmentOverrides.Stat.PROJECTILE_SPEED,speed),0,32) : (float)speed;
        float damage = raw.damage > 0 && EquipmentOverrides.has(stack,EquipmentOverrides.Stat.PROJECTILE_DAMAGE)
                ? (float)Math.clamp(EquipmentOverrides.apply(stack,EquipmentOverrides.Stat.PROJECTILE_DAMAGE,raw.damage),0,100) : raw.damage;
        return new RangedStats(draw, modifiedSpeed, damage,
                (float)Math.min(10, raw.spread / scale), (float)Math.min(1, raw.breakChance / scale), raw.mass, raw.bowFlightLimit);
    }

    int drawTicks(ItemStack stack) {
        var kind = EquipmentContent.gearKind(stack);
        return kind != null && kind.isLauncher()
                ? RangedTraitEffects.get(stack).chargeTicks(windup(drawTicks, ClassicModifiers.get(stack).redstone())) : drawTicks;
    }

    int drawTicks(ItemStack stack, @Nullable LivingEntity holder) {
        int base = drawTicks(stack);
        if (holder == null || base == 0) return base;
        float seconds = base / 20F;
        if (EquipmentContent.gearKind(stack) == ToolKind.CROSSBOW) {
            seconds = EnchantmentHelper.modifyCrossbowChargingTime(stack, holder, seconds);
        }
        var draw = BuiltInRegistries.ATTRIBUTE.getHolder(DRAW_SPEED).map(holder::getAttribute).orElse(null);
        double speed = draw == null ? 1D : Math.max(0.01D, draw.getValue());
        return (int) Math.clamp(Math.round(seconds * 20 / speed), 1, 72000);
    }

    static int windup(int baseTicks, int redstone) {
        if (redstone == 0 || baseTicks <= 5) return baseTicks;
        return Math.max(5, baseTicks - (int) (0.1F * redstone + 2F * (redstone / 50)));
    }

    static float impactDamage(float speed, float base, int quartz, boolean arrow, float distance, float criticalRoll) {
        float damage = speed * base + quartz;
        if (arrow) damage -= (base + quartz) / 2F;
        damage = Math.max(1F, damage);
        if (criticalRoll >= 0) damage += (criticalRoll / 4F + Math.min(0.75F, distance / 25F)) * (damage / 2F + 2F);
        return damage;
    }

    static float bowSpread(ToolKind kind, float pull, @org.jetbrains.annotations.Nullable RangedStats arrow) {
        if (arrow == null) return 1F; // The original vanilla arrow constructor uses its own spread.
        float error = arrow.spread() * 10F;
        if (kind == ToolKind.LONGBOW) {
            return 7.5F + (3.33F - 7.5F) * pull + error / Math.max(1F, arrow.mass() - 1F);
        }
        return 1F + error / (arrow.mass() > 0 ? arrow.mass() : 1F);
    }

    static boolean apply(ItemStack stack, ToolKind kind, List<ToolPart> parts,
                      List<Map<String, MaterialCatalog.Calculation>> stats, MaterialCatalog catalog) {
        var head = stats.getFirst();
        boolean copper = parts.getFirst().material().equals(EquipmentContent.id("c11000_annealed"));
        boolean flint = parts.getFirst().material().equals(EquipmentContent.id("flint"));
        float limbDraw = value(head, "draw_ticks", copper ? 40 : 18);
        float limbSpeed = value(head, "projectile_velocity", copper ? 4.9F : 3F);
        boolean needsAmmoDefaults = kind == ToolKind.ARROW && !head.keySet().containsAll(ARROWHEAD_STATS)
                || kind == ToolKind.JAVELIN && !head.containsKey("projectile_damage");
        String pattern = WorkshopDefaults.patternOf(parts.getFirst().id());
        boolean derivedBolt = kind == ToolKind.BOLT && !copper && pattern.equals("bolt_core")
                && !head.keySet().containsAll(ARROWHEAD_STATS);
        boolean derivedThrowingWeapon = (kind == ToolKind.JAVELIN || kind == ToolKind.THROWING_KNIFE)
                && WorkshopDefaults.generated(parts.getFirst().id()) && !head.containsKey("projectile_damage");
        var ammoDefaults = (needsAmmoDefaults && pattern.equals("arrowhead") || derivedBolt || derivedThrowingWeapon)
                ? catalog.calculate(parts.getFirst().material(), EquipmentContent.id("workshop_ammunition"))
                : Map.<String, MaterialCatalog.Calculation>of();
        float damage = value(head, "projectile_damage", value(ammoDefaults, "projectile_damage", copper || flint ? 2F : 1F));
        float headMass = value(head, "ammo_mass", value(ammoDefaults, "ammo_mass", copper ? 2.7F : flint ? 1.325F : 0.69F));
        float headBreak = value(head, "ammo_break_factor", value(ammoDefaults, "ammo_break_factor", copper ? 1.1F : flint ? 1F : 0.5F));
        RangedStats ranged = switch (kind) {
            case SHORTBOW, LONGBOW -> {
                boolean secondCopper = parts.get(2).material().equals(EquipmentContent.id("c11000_annealed"));
                var second = stats.get(2);
                var string = stats.get(1);
                float draw = (limbDraw + value(second, "draw_ticks", secondCopper ? 40 : 18)) / 2
                        * value(string, "draw_multiplier", 1);
                float speed = (limbSpeed + value(second, "projectile_velocity", secondCopper ? 4.9F : 3F)) / 2
                        * value(string, "velocity_multiplier", 1);
                yield new RangedStats(bowDrawTicks(kind, draw),
                        Math.clamp(speed * (kind == ToolKind.SHORTBOW ? 1F : 1.5F), 0.1F, 32F), 0, 0.55F, 0, 0, true);
            }
            case CROSSBOW -> new RangedStats(crossbowDrawTicks(limbDraw * value(stats.get(2), "draw_multiplier", 1)),
                    Math.clamp(limbSpeed * value(stats.get(2), "velocity_multiplier", 1) * 1.5F, 0.1F, 32F), 0, 0.5F, 0, 0);
            case SHURIKEN -> {
                float total = 0;
                for (int i = 0; i < parts.size(); i++) {
                    boolean metal = parts.get(i).material().equals(EquipmentContent.id("c11000_annealed"));
                    float fallback = metal ? 2F : 1F;
                    if (WorkshopDefaults.generated(parts.get(i).id()) && !stats.get(i).containsKey("projectile_damage")) {
                        fallback = value(catalog.calculate(parts.get(i).material(), EquipmentContent.id("workshop_ammunition")),
                                "projectile_damage", fallback);
                    }
                    total += value(stats.get(i), "projectile_damage", fallback);
                }
                yield new RangedStats(0, 1.9F, Math.clamp((1 + total / parts.size()) * 1.2F, 0, 100), 0, 0, 0);
            }
            case JAVELIN -> new RangedStats(17, 2, 3 + damage, 0.5F, 0, 0);
            case THROWING_KNIFE -> new RangedStats(15, 2.2F,
                    Math.clamp(1 + value(head, "projectile_damage",
                            value(ammoDefaults, "projectile_damage", value(head, "attack", copper ? 1.5F : 1F))), 0, 100), 1F, 0, 0);
            case ARROW -> {
                var shaft = stats.get(1);
                var fletching = stats.get(2);
                float accuracy = Math.clamp(value(fletching, "accuracy", 0.95F), 0, 1);
                float chance = value(shaft, "fragility", 0.15F) * headBreak + value(fletching, "break_chance", 0.05F);
                yield ammunition(1 + damage, 1 - accuracy, chance, headMass + value(shaft, "ammo_mass", 1));
            }
            case BOLT -> {
                var fletching = stats.get(1);
                var core = stats.size() == 3 ? stats.get(2) : Map.<String, MaterialCatalog.Calculation>of();
                float accuracy = (1 + Math.clamp(value(fletching, "accuracy", 0.95F), 0, 1)) / 2;
                float chance = (2 * value(fletching, "break_chance", 0.05F)
                        + 0.15F * value(core, "ammo_break_factor", 0.5F)) * headBreak / 2;
                yield ammunition(2 + damage, 1 - accuracy, chance, headMass + 1.5F * value(core, "ammo_mass", 0.69F));
            }
            default -> throw new IllegalArgumentException("Expected a ranged tool");
        };
        var component = EquipmentContent.RANGED_STATS.get();
        if (ranged.equals(stack.get(component))) return false;
        stack.set(component,ranged);
        return true;
    }

    static int bowDrawTicks(ToolKind kind, float average) {
        int base = (int) average;
        return Math.clamp((int) (base * (kind == ToolKind.LONGBOW ? 1.8F : 0.9F)), 1, 72000);
    }

    static int crossbowDrawTicks(float limbDraw) {
        return Math.clamp((int) ((int) ((int) limbDraw * 2.5F) * 0.75F), 1, 72000);
    }

    private static RangedStats ammunition(float damage, float spread, float chance, float mass) {
        return new RangedStats(0, 0, Math.clamp(damage, 0, 100), spread, Math.clamp(chance, 0, 1), Math.clamp(mass, 0, 16));
    }

    private static float value(Map<String, MaterialCatalog.Calculation> stats, String key, float fallback) {
        var stat = stats.get(key);
        return stat == null ? fallback : Math.clamp((float) stat.result(), 0, key.equals("draw_ticks") ? 72000 : 64);
    }
}
