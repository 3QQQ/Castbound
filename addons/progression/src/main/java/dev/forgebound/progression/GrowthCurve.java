package dev.forgebound.progression;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.material.MaterialReload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Total XP stays on the equipment. Thresholds are evaluated against its installed parts and the active preset.
 */
record GrowthCurve(boolean equipmentCurve, int initialLevel, int cap, double growth, double scale,
                   List<Integer> rewards) {
    static final GrowthCurve LINEAR = new GrowthCurve(false, 0, 12, 1, 1, List.of());
    static final Codec<GrowthCurve> CODEC = RecordCodecBuilder.<GrowthCurve>create(f -> f.group(
            Codec.BOOL.optionalFieldOf("equipment_curve", false).forGetter(GrowthCurve::equipmentCurve),
            Codec.intRange(0, 1).optionalFieldOf("initial_level", 0).forGetter(GrowthCurve::initialLevel),
            Codec.intRange(1, 40).optionalFieldOf("max_level", 12).forGetter(GrowthCurve::cap),
            Codec.doubleRange(1, 10).optionalFieldOf("experience_growth", 1.15).forGetter(GrowthCurve::growth),
            Codec.doubleRange(0.01, 100).optionalFieldOf("experience_scale", 1.0).forGetter(GrowthCurve::scale),
            Codec.intRange(1, 40).listOf().optionalFieldOf("modifier_levels", List.of()).forGetter(GrowthCurve::rewards)
    ).apply(f, GrowthCurve::new)).validate(c -> c.cap >= c.initialLevel &&
            c.rewards.equals(c.rewards.stream().distinct().sorted().toList()) &&
            c.rewards.stream().allMatch(l -> l > c.initialLevel && l <= c.cap)
            ? DataResult.success(c) : DataResult.error(() -> "Invalid progression levels or reward schedule"));

    record Rank(int level, int next, int rewards) {
    }

    long stepCost(double basis, int first, int increment, int step) {
        double cost = equipmentCurve ? basis * Math.pow(growth, step) : first + (long) increment * step;
        return Math.max(1, Math.round(cost * scale));
    }

    Rank rank(int experience, double basis, int first, int increment, int configuredCap, int interval) {
        int level = initialLevel;
        int maximum = configuredCap != 12 ? configuredCap : cap;
        long total = 0;
        int next = 0;
        while (level < maximum) {
            int step = level - initialLevel;
            long needed = stepCost(basis, first, increment, step);
            if (needed > Integer.MAX_VALUE - total) {
                next = Integer.MAX_VALUE;
                break;
            }
            total += needed;
            if (experience < total) {
                next = (int) total;
                break;
            }
            level++;
        }
        int attained = level;
        int earned = rewards.isEmpty() || interval != 3 ? level / interval : (int) rewards.stream().filter(l -> l <= attained).count();
        return new Rank(level, next, earned);
    }

    boolean supports(ToolKind kind) {
        return equipmentCurve && kind != null && !kind.isShield() && !kind.isPlateArmor() && switch (kind) {
            case JAVELIN, SHURIKEN, THROWING_KNIFE, ARROW, BOLT -> false;
            default -> true;
        };
    }

    double basis(ServerLevel level, ItemStack stack, ToolKind kind) {
        if (!equipmentCurve) return 0;
        if (kind == ToolKind.SHORTBOW || kind == ToolKind.LONGBOW || kind == ToolKind.CROSSBOW)
            return 200 * 0.7 * EquipmentContent.flightSpeed(stack).orElse(1);
        if (kind.isMeleeWeapon() || kind == ToolKind.SCYTHE) {
            double factor = switch (kind) {
                case RAPIER -> 0.8;
                case CLEAVER -> 1.4;
                case SCYTHE -> 0.75 * 1.5;
                default -> 1;
            };
            return 140 * factor * Math.max(1, EquipmentContent.baseWeaponDamage(stack) - 1) * 1.2;
        }
        var catalog = MaterialReload.get(level.getServer().getResourceManager());
        var fitted = ForgeboundApi.equipment(stack).orElseThrow().installedParts();
        double baseSpeed = 0;
        int heads = 0;
        int harvest = -1;
        for (var part : fitted) {
            if (!part.role().equals("head") && !part.role().equals("plate")) continue;
            var stats = catalog.calculate(part.material(), part.model());
            var speed = stats.get("mining_speed");
            if (speed == null) continue;
            if (heads++ == 0 && stats.containsKey("harvest_level")) harvest = (int) stats.get("harvest_level").result();
            baseSpeed += 100 * speed.result();
        }
        double modifiedContribution = 100 * heads * EquipmentContent.miningSpeedAddedPerHead(stack) / 5;
        double base = 100 + (baseSpeed + modifiedContribution) / (2.4 + Math.max(0, heads - 1));
        if (harvest >= 0 && harvest < 2) base -= 15;
        if (harvest == 0) base = (base - 20) / (growth * growth);
        return base * switch (kind) {
            case HAMMER -> 5.1;
            case EXCAVATOR -> 6.2;
            case LUMBER_AXE -> 1.38;
            case SHOVEL -> 1.2;
            case HATCHET -> 0.66;
            default -> 1;
        };
    }
}
