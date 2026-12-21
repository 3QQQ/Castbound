package dev.forgebound.progression;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Practice is stored in points. Rebalancing thresholds never rewrites those points. */
final class FocusRules {
    static final int STAGES = 4;
    final ModConfigSpec.IntValue minimum, perAction, retainedPercent;
    final ModConfigSpec.IntValue specializationMinimum, specializationKnee, specializationCeiling;
    private final java.util.List<ModConfigSpec.IntValue> switchPrices;
    final ModConfigSpec.DoubleValue costScale, mining, combat, armor, shield;
    final ModConfigSpec.DoubleValue offenseBudget, defenseBudget;
    final ModConfigSpec.DoubleValue materialTierStep;

    FocusRules(ModConfigSpec.Builder builder) {
        builder.push("focus");
        minimum = builder.comment("Minimum practice for full mastery. Four stages require at least four points.")
                .defineInRange("minimumPractice", 32, STAGES, 1_000_000);
        costScale = builder.comment("Multiply the equipment's first level cost by this factor. Zero uses only minimumPractice.")
                .defineInRange("practiceScale", 1.0, 0.0, 100.0);
        perAction = builder.comment("Maximum practice per matching action. Does not limit equipment XP.")
                .defineInRange("practicePerActionCap", 4, 1, 1_000_000);
        specializationMinimum = builder.comment("Mastery floor for elected techniques; old focus points are preserved.")
                .defineInRange("specializationMinimum", 128, STAGES, 1_000_000);
        specializationKnee = builder.comment("Above this first-level cost, square-root scaling slows mastery cost growth. Zero disables compression.")
                .defineInRange("specializationKnee", 512, 0, 1_000_000);
        specializationCeiling = builder.comment("Maximum elected mastery target after compression. Zero disables the ceiling. Explicit minimums take precedence.")
                .defineInRange("specializationCeiling", 4096, 0, 100_000_000);
        materialTierStep = builder.comment("Minimum elected mastery cost increment per fitted acquisition tier. Zero uses the ordinary curve only.")
                .defineInRange("materialTierStep", 0.25, 0.0, 2.0);
        offenseBudget = builder.comment("Maximum combined damage increase from Arsenal and Progression specializations, percent.")
                .defineInRange("specializationOffenseBudget", 25.0, 12.0, 100.0);
        defenseBudget = builder.comment("Maximum combined reduction from Arsenal and Progression specializations, percent.")
                .defineInRange("specializationDefenseBudget", 15.0, 10.0, 90.0);
        switchPrices = java.util.List.of(
                builder.comment("Player levels to change an existing focus before stage 1. First selection is free.")
                        .defineInRange("switchLevels", 3, 0, 1000),
                builder.defineInRange("switchLevelsStage1", 5, 0, 1000),
                builder.defineInRange("switchLevelsStage2", 10, 0, 1000),
                builder.defineInRange("switchLevelsStage3", 20, 0, 1000),
                builder.defineInRange("switchLevelsStage4", 30, 0, 1000));
        retainedPercent = builder.comment("Percentage of current practice carried over on switching, rounded up.")
                .defineInRange("retainedPracticePercent", 50, 0, 100);
        mining = bonus(builder, "miningSpeedPercent", 15);
        combat = bonus(builder, "combatDamagePercent", 8);
        armor = bonus(builder, "armorReductionPercent", 5);
        shield = bonus(builder, "shieldBlockPercent", 5);
        builder.pop();
    }

    private static ModConfigSpec.DoubleValue bonus(ModConfigSpec.Builder builder, String key, double value) {
        return builder.comment("Percentage at full mastery. Each quarter of practice unlocks a quarter of this bonus.")
                .defineInRange(key, value, 0.0, 100.0);
    }

    int goal(int base) {
        return (int)Math.min(Integer.MAX_VALUE, Math.max(minimum.get(), Math.round(base * costScale.get())));
    }

    int techniqueGoal(int base) {
        double cost=Math.max(0,base)*costScale.get();
        int knee=specializationKnee.get();
        if(knee>0 && cost>knee)cost=2*Math.sqrt(cost*knee)-knee;
        int floor=Math.max(minimum.get(),specializationMinimum.get());
        long goal=Math.max(floor,Math.round(cost));
        int ceiling=specializationCeiling.get();
        if(ceiling>0)goal=Math.min(goal,Math.max(floor,ceiling));
        return (int)Math.min(Integer.MAX_VALUE,goal);
    }

    int goal(int base, boolean selected) {return selected?techniqueGoal(base):goal(base);}
    int stage(int practice,int base,boolean selected) {
        return (int)Math.min(STAGES,(long)practice*STAGES/goal(base,selected));
    }

    int stage(int practice, int base) {
        return (int)Math.min(STAGES, (long)practice * STAGES / goal(base));
    }

    int price(int stage) {
        return switchPrices.get(stage).get();
    }

    int retained(int practice) {
        return (int)(((long)practice * retainedPercent.get() + 99) / 100);
    }

    int train(int practice, int amount, int base, boolean selected) {
        // A lower new threshold must not discard previously earned practice.
        return Math.max(practice, (int)Math.min(goal(base,selected), (long)practice + Math.min(amount, perAction.get())));
    }
}
