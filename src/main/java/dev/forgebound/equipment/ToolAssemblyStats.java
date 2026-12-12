package dev.forgebound.equipment;

import dev.forgebound.material.MaterialCatalog;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.IntToDoubleFunction;

record ToolAssemblyStats(int durability, float speed, float secondarySpeed, OptionalDouble headAttack, int attackHeads,
                         OptionalInt primaryHarvest, OptionalInt secondaryHarvest, double attackSpeedMultiplier, double classicHeadSum) {
    ToolAssemblyStats(int durability, float speed, float secondarySpeed, OptionalDouble headAttack, int attackHeads) {
        this(durability, speed, secondarySpeed, headAttack, attackHeads, OptionalInt.empty(), OptionalInt.empty(), 1,
                Math.floor(headAttack.orElse(0)));
    }
    @Nullable
    static ToolAssemblyStats calculate(ToolKind kind, List<Map<String, MaterialCatalog.Calculation>> stats) {
        return calculate(kind, stats, slot -> 1);
    }

    @Nullable
    static ToolAssemblyStats calculate(ToolKind kind, List<Map<String, MaterialCatalog.Calculation>> stats,
                                       IntToDoubleFunction materialGrip) {
        if (kind.isRanged()) return calculateRanged(kind, stats, materialGrip);
        if (kind.isPlateArmor() || kind.isShield()) {
            double durability = stat(stats.get(kind.isShield() ? 1 : 0), "durability");
            if (kind.isShield()) {
                durability += Math.round(value(stats.getFirst(), "durability_add", 0));
            } else {
                var maille = stats.get(1);
                durability = Math.round(Math.round(durability) * value(maille, "durability_multiplier", 1))
                        + Math.round(value(maille, "durability_add", 0));
            }
            return Double.isFinite(durability) && durability > 0 && durability <= Integer.MAX_VALUE
                    ? new ToolAssemblyStats((int) Math.round(durability), 1, 0, OptionalDouble.empty(), 1) : null;
        }
        double durability = stat(stats.get(0), "durability");
        double speed = stat(stats.get(0), "mining_speed");
        float secondarySpeed = 0;
        var attack = stats.getFirst().get("attack");
        double headAttack = attack == null ? 0 : attack.result();
        double classicHeadSum = Math.floor(headAttack);
        int attackHeads = 1;
        if (kind.requiresForge() && kind != ToolKind.SPEAR) {
            durability = Math.floor(durability);
            int heads = 1;
            int handles = 0;
            double handleMultiplier = 0;
            for (int index = 1; index < stats.size(); index++) {
                var part = stats.get(index);
                if (kind.roles().get(index) == ToolPartDefinition.Role.PLATE || index == kind.secondaryHeadSlot()) {
                    heads++;
                    durability += Math.floor(stat(part, "durability"));
                    speed += stat(part, "mining_speed");
                    headAttack += value(part, "attack", 0);
                    classicHeadSum += Math.floor(value(part, "attack", 0));
                } else {
                    handles++;
                    handleMultiplier += stat(part, "handle_multiplier");
                }
            }
            // ToolBuilder averages contributing head/plate values as integers, then applies
            // the extra-head weight, handle multiplier and the tool's durability modifier.
            double handleFactor = handleMultiplier * (0.5 + handles * 0.5) / handles;
            durability = Math.floor(Math.floor(durability / heads) * (0.5 + heads * 0.5)
                    * handleFactor * kind.durabilityFactor());
            speed = (speed / heads) * kind.miningSpeedFactor();
            attackHeads = heads;
        } else if (kind == ToolKind.MATTOCK) {
            double second = stat(stats.get(2), "durability");
            var handle = stats.get(1);
            double heads = Math.floor((Math.floor(durability) + Math.floor(second)) / 2) * 1.5;
            durability = handle.containsKey("handle_multiplier")
                    ? Math.floor(heads * stat(handle, "handle_multiplier"))
                    : heads + stat(handle, "durability");
            secondarySpeed = (float) stat(stats.get(2), "mining_speed");
            headAttack += value(stats.get(2), "attack", 0);
            classicHeadSum += Math.floor(value(stats.get(2), "attack", 0));
            attackHeads = 2;
        } else if (kind == ToolKind.CUTLASS) {
            var handle = stats.get(1);
            double handleFactor = handle.containsKey("handle_multiplier") ? stat(handle, "handle_multiplier") : 1;
            double guardFactor = stat(stats.get(2), "handle_multiplier");
            durability = Math.floor(Math.floor(durability) * (handleFactor + guardFactor) * 0.75);
        } else if (kind != ToolKind.SHEARS && kind != ToolKind.HOE) {
            var handle = stats.get(1);
            if (!kind.requiresForge() && handle.containsKey("handle_multiplier")) {
                // Tinkers' Construct 1 truncates the multiplied durability before it is stored.
                durability = Math.floor(Math.floor(durability) * stat(handle, "handle_multiplier") * kind.durabilityFactor());
            } else {
                durability += stat(handle, "durability");
                if (kind.isMeleeWeapon()) durability *= kind.durabilityFactor();
            }
            if (kind.requiresBinding() && !stats.get(2).isEmpty()) {
                return null;
            }
        }
        float miningSpeed = (float) speed;
        if (!Double.isFinite(durability) || durability < 1 || durability > Integer.MAX_VALUE
                || !Float.isFinite(miningSpeed) || miningSpeed <= 0 || !Float.isFinite(secondarySpeed)) {
            return null;
        }
        return new ToolAssemblyStats((int) Math.round(durability), miningSpeed, secondarySpeed,
                attack == null ? OptionalDouble.empty() : OptionalDouble.of(headAttack), attackHeads,
                harvest(stats.getFirst()), kind == ToolKind.MATTOCK ? harvest(stats.get(2)) : OptionalInt.empty(),
                attackSpeedMultiplier(kind, slot -> value(stats.get(slot), "attack_speed_multiplier", 1)), classicHeadSum);
    }

    static double attackSpeedMultiplier(ToolKind kind, IntToDoubleFunction handleFactor) {
        double average = 0;
        int handles = 0;
        for (int i = 0; i < kind.roles().size(); i++) {
            var role = kind.roles().get(i);
            if (role == ToolPartDefinition.Role.HANDLE || role == ToolPartDefinition.Role.TOUGH_HANDLE) {
                var factor = handleFactor.applyAsDouble(i);
                if (!Double.isFinite(factor) || factor <= 0) throw new IllegalArgumentException("Invalid handle attack speed multiplier");
                average += (factor - average) / ++handles;
            }
        }
        return handles == 0 ? 1 : average;
    }

    private static OptionalInt harvest(Map<String, MaterialCatalog.Calculation> head) {
        var value = head.get("harvest_level");
        return value == null ? OptionalInt.empty() : OptionalInt.of((int) Math.floor(value.result()));
    }

    private static ToolAssemblyStats calculateRanged(ToolKind kind, List<Map<String, MaterialCatalog.Calculation>> stats, IntToDoubleFunction materialGrip) {
        double durability = rangedCapacity(kind, stats, materialGrip);
        if (!Double.isFinite(durability) || durability > Integer.MAX_VALUE) return null;
        int maximum = kind.hasReserve() ? (int) Math.ceil(durability) : (int) Math.floor(durability);
        return new ToolAssemblyStats(Math.max(1, maximum), 1, 0, OptionalDouble.empty(), 1);
    }

    static double rangedCapacity(ToolKind kind, List<Map<String, MaterialCatalog.Calculation>> stats) {
        return rangedCapacity(kind, stats, slot -> 1);
    }

    static long ammunitionPoints(ToolKind kind,List<Map<String,MaterialCatalog.Calculation>> stats) {
        return Math.round(rangedCapacity(kind,stats)*kind.durabilityPerRound());
    }

    private static double rangedCapacity(ToolKind kind, List<Map<String, MaterialCatalog.Calculation>> stats, IntToDoubleFunction materialGrip) {
        double head = stat(stats.getFirst(), "durability");
        return switch (kind) {
            case SHORTBOW -> Math.floor((Math.floor(head) + Math.floor(stat(stats.get(2), "durability"))) / 2)
                    * 1.5 * value(stats.get(1), "durability_multiplier", 1);
            case LONGBOW -> Math.floor((Math.floor(head) + Math.floor(stat(stats.get(2), "durability"))) / 2)
                    * 1.5 * (value(stats.get(1), "durability_multiplier", 1) + grip(stats, 3, materialGrip)) * 0.75;
            case CROSSBOW -> Math.floor(head) * grip(stats, 1, materialGrip);
            case SHURIKEN -> Math.floor(Math.floor(stats.stream().mapToDouble(part ->
                    Math.floor(stat(part, "durability"))).sum() / 4) * 2.5) / 10;
            case JAVELIN -> Math.floor(Math.floor(head) * stat(stats.get(1), "handle_multiplier") * 0.1F) / 5;
            case THROWING_KNIFE -> Math.floor(Math.floor(head) * value(stats.get(1), "handle_multiplier", 1)) * 0.1;
            case ARROW -> Math.floor(head * value(stats.get(1), "durability_multiplier", 1)
                    * value(stats.get(2), "durability_multiplier", 1)) / 10;
            case BOLT -> Math.floor(head * (stats.size() == 3 ? stat(stats.get(2), "handle_multiplier") : 1)
                    * value(stats.get(1), "durability_multiplier", 1)) / 10;
            default -> throw new IllegalArgumentException("Expected a ranged tool");
        };
    }

    private static double grip(List<Map<String, MaterialCatalog.Calculation>> stats, int slot, IntToDoubleFunction fallback) {
        return stats.get(slot).containsKey("handle_multiplier") ? stat(stats.get(slot), "handle_multiplier") : fallback.applyAsDouble(slot);
    }

    static double materialGrip(MaterialCatalog catalog, net.minecraft.resources.ResourceLocation material, net.minecraft.resources.ResourceLocation model) {
        var observed = catalog.observations(material, model).get(EquipmentContent.id("classic_handle_multiplier"));
        return observed == null ? 1 : Math.clamp(observed.measurement().value(), 0.01, 64);
    }

    static double value(Map<String, MaterialCatalog.Calculation> values, String name, double fallback) {
        var value = values.get(name);
        return value == null ? fallback : value.result();
    }

    private static double stat(Map<String, MaterialCatalog.Calculation> values, String name) {
        var value = values.get(name);
        if (value == null || value.result() <= 0) {
            throw new IllegalArgumentException("Unavailable tool stat " + name);
        }
        return value.result();
    }
}
