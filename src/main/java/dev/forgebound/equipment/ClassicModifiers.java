package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.Tool;
import dev.forgebound.material.MaterialTraits;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Ports the progress and slot rules from Tinkers' Construct 1 ModRedstone, ModAttack and ModInteger. */
record ClassicModifiers(int redstone, int quartz, int moss, int remainingSlots, LuckUpgrade luck,
                        boolean autosmelt, int magnetic) {
    private static final Codec<Integer> COUNT = Codec.intRange(0, Integer.MAX_VALUE);
    private static final ResourceLocation QUARTZ_ATTACK = Forgebound.id("quartz_attack");
    static final Codec<ClassicModifiers> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            COUNT.fieldOf("redstone").forGetter(ClassicModifiers::redstone),
            COUNT.fieldOf("quartz").forGetter(ClassicModifiers::quartz),
            COUNT.fieldOf("moss").forGetter(ClassicModifiers::moss),
            COUNT.fieldOf("remaining_slots").forGetter(ClassicModifiers::remainingSlots),
            LuckUpgrade.CODEC.optionalFieldOf("luck", LuckUpgrade.EMPTY).forGetter(ClassicModifiers::luck),
            Codec.BOOL.optionalFieldOf("autosmelt", false).forGetter(ClassicModifiers::autosmelt),
            Codec.intRange(0, 5).optionalFieldOf("magnetic", 0).forGetter(ClassicModifiers::magnetic)
    ).apply(instance, ClassicModifiers::new));
    static final StreamCodec<ByteBuf, ClassicModifiers> STREAM_CODEC = ByteBufCodecs.fromCodec(CODEC);

    static final ClassicModifiers EMPTY = new ClassicModifiers(0, 0, 0, 0);

    static void tickMoss(ItemStack stack, Level level, Entity entity, ToolKind kind) {
        var modifiers = get(stack);
        int damage = stack.getDamageValue();
        if (modifiers.moss() == 0 || damage == 0 || kind.hasReserve() && damage >= stack.getMaxDamage()
                || !(level instanceof ServerLevel server) || !(entity instanceof LivingEntity holder)
                || holder.hasInfiniteMaterials() || holder.swinging || holder.isUsingItem()) return;
        if (!modifiers.rollsMossRepair(level.getRandom(), level.canSeeSky(holder.blockPosition()), kind.hasReserve())) return;
        if (EquipmentWear.restoreAutomatically(server,stack,1) == 0) return;
        var condition = PickaxeCondition.get(stack);
        if (damage == 1 && condition.broken())
            stack.set(EquipmentContent.PICKAXE_CONDITION.get(), new PickaxeCondition(condition.repairCount(), false));
    }

    ClassicModifiers(int redstone, int quartz, int moss, int remainingSlots) {
        this(redstone, quartz, moss, remainingSlots, LuckUpgrade.EMPTY, false, 0);
    }

    record Configuration(int slots, List<String> allowed, Map<String, Rule> rules,
                         Optional<List<net.minecraft.resources.ResourceLocation>> traitUpgrades) {
        private static final List<String> CLASSIC_IDS = List.of("redstone", "quartz", "moss", "luck", "autosmelt", "flux", "magnetic");
        static final List<String> IDS = java.util.stream.Stream.of(CLASSIC_IDS.stream(), ClassicExtras.IDS.stream(),
                        java.util.Arrays.stream(ClassicCombatModifiers.Kind.values()).map(ClassicCombatModifiers.Kind::id),
                        java.util.stream.Stream.of("diamond")).flatMap(java.util.function.Function.identity()).toList();
        static final Codec<String> ID = Codec.STRING.validate(id -> IDS.contains(id) || TraitUpgrades.id(id) != null
                ? DataResult.success(id) : DataResult.error(() -> "Unknown classic modifier " + id));
        static final Codec<Configuration> CODEC = RecordCodecBuilder.<Configuration>create(instance -> instance.group(
                Codec.intRange(1, Integer.MAX_VALUE).fieldOf("slots").forGetter(Configuration::slots),
                ID.listOf().validate(ids -> ids.contains("diamond")
                        ? DataResult.error(() -> "Enable diamond with diamond_upgrade") : DataResult.success(ids))
                        .optionalFieldOf("allowed", CLASSIC_IDS).forGetter(Configuration::allowed),
                Codec.unboundedMap(ID, Rule.CODEC).optionalFieldOf("rules", Map.of()).forGetter(Configuration::rules),
                net.minecraft.resources.ResourceLocation.CODEC.listOf().optionalFieldOf("trait_upgrades").forGetter(Configuration::traitUpgrades)
        ).apply(instance, Configuration::new)).validate(config -> config.rules.entrySet().stream().anyMatch(entry ->
                entry.getValue().requires().containsKey(entry.getKey()) || entry.getValue().excludes().contains(entry.getKey()))
                ? DataResult.error(() -> "A classic modifier cannot require or exclude itself") : DataResult.success(config));

        record Rule(Map<String, Integer> requires, List<String> excludes, boolean requiresActive) {
            static final Rule NONE = new Rule(Map.of(), List.of(), false);
            static final Codec<Rule> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.unboundedMap(ID, Codec.intRange(1, Integer.MAX_VALUE))
                            .optionalFieldOf("requires", Map.of()).forGetter(Rule::requires),
                    ID.listOf().optionalFieldOf("excludes", List.of()).forGetter(Rule::excludes),
                    Codec.BOOL.optionalFieldOf("requires_active", false).forGetter(Rule::requiresActive)
            ).apply(instance, Rule::new));
        }

        boolean lacksPrerequisite(MaterialTraits traits, ItemStack stack, String id) {
            var rule = rules.getOrDefault(id, Rule.NONE);
            if (rule.requires().isEmpty()) return false;
            if (rule.requiresActive()) return !TraitUpgrades.meets(traits,stack,rule.requires(),TraitUpgrades.activeLevels(traits,stack));
            return rule.requires().entrySet().stream()
                    .anyMatch(requirement -> level(stack, requirement.getKey()) < requirement.getValue());
        }

        boolean conflicts(ItemStack stack, String id) {
            var rule = rules.getOrDefault(id, Rule.NONE);
            if (level(stack, "diamond") > 0 && (rule.excludes().contains("diamond")
                    || rules.getOrDefault("diamond", Rule.NONE).excludes().contains(id))) {
                return true;
            }
            return java.util.stream.Stream.concat(CLASSIC_IDS.stream(), ClassicExtras.IDS.stream())
                    .anyMatch(other -> level(stack, other) > 0
                    && (rule.excludes().contains(other) || rules.getOrDefault(other, Rule.NONE).excludes().contains(id)))
                    || ClassicCombatModifiers.get(stack).progress().keySet().stream().map(ClassicCombatModifiers.Kind::id)
                    .anyMatch(other -> rule.excludes().contains(other) || rules.getOrDefault(other, Rule.NONE).excludes().contains(id))
                    || TraitUpgrades.installed(stack).keySet().stream().map(net.minecraft.resources.ResourceLocation::toString)
                    .anyMatch(other -> rule.excludes().contains(other) || rules.getOrDefault(other, Rule.NONE).excludes().contains(id));
        }

        static int level(ItemStack stack, String id) {
            var upgrade = TraitUpgrades.id(id);
            if (upgrade != null) return TraitUpgrades.level(stack, upgrade);
            if (id.equals("diamond")) {
                return stack.has(EquipmentContent.DIAMOND_UPGRADE.get()) ? 1 : 0;
            }
            if (id.equals("flux")) {
                return FluxUpgrade.hasBattery(stack) ? 1 : 0;
            }
            if (ClassicExtras.IDS.contains(id)) {
                return ClassicExtras.get(stack).level(ClassicExtras.Upgrade.valueOf(id.toUpperCase(Locale.ROOT)));
            }
            var combat = ClassicCombatModifiers.Kind.byId(id);
            if (combat != null) return ClassicCombatModifiers.get(stack).level(combat);
            Kind kind = Kind.valueOf(id.toUpperCase(Locale.ROOT));
            int capacity = kind.perSlot(EquipmentContent.gearKind(stack));
            return (int) Math.ceilDiv((long) get(stack).progress(kind), capacity);
        }
    }

    enum Kind {
        REDSTONE(50, true), QUARTZ(72, true), MOSS(1, true),
        LUCK(LuckUpgrade.CAP, false), AUTOSMELT(1, false), MAGNETIC(1, true);

        final int perSlot;
        private final boolean repeatable;

        Kind(int perSlot, boolean repeatable) {
            this.perSlot = perSlot;
            this.repeatable = repeatable;
        }

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        int perSlot(ToolKind tool) {
            return this == QUARTZ && tool != null && tool.hasReserve() ? 48 : perSlot;
        }

        static Kind byId(String id) {
            for (Kind kind : values()) {
                if (kind.id().equals(id)) return kind;
            }
            return null;
        }
    }

    int progress(Kind kind) {
        return switch (kind) {
            case REDSTONE -> redstone;
            case QUARTZ -> quartz;
            case MOSS -> moss;
            case LUCK -> luck.units();
            case AUTOSMELT -> autosmelt ? 1 : 0;
            case MAGNETIC -> magnetic;
        };
    }

    static ClassicModifiers get(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.CLASSIC_MODIFIERS.get(), EMPTY);
    }

    static int remainingSlots(ItemStack stack, int initialSlots) {
        var classic = stack.get(EquipmentContent.CLASSIC_MODIFIERS.get());
        if (classic != null) {
            return classic.remainingSlots;
        }
        var diamond = stack.get(EquipmentContent.DIAMOND_UPGRADE.get());
        return addSlots(diamond == null ? initialSlots : diamond.remainingSlots(),MaterialSlots.accounted(stack));
    }

    static int addSlots(int slots, int adjustment) {
        return (int) Math.min(Integer.MAX_VALUE, (long) slots + adjustment);
    }

    ClassicModifiers withRemainingSlots(int slots) {
        return new ClassicModifiers(redstone, quartz, moss, slots, luck, autosmelt, magnetic);
    }

    ClassicModifiers withLuck(LuckUpgrade updated) {
        return new ClassicModifiers(redstone, quartz, moss, remainingSlots, updated, autosmelt, magnetic);
    }

    void write(ItemStack stack) {
        stack.set(EquipmentContent.CLASSIC_MODIFIERS.get(), this);
        var diamond = stack.get(EquipmentContent.DIAMOND_UPGRADE.get());
        if (diamond != null && diamond.remainingSlots() != remainingSlots) {
            stack.set(EquipmentContent.DIAMOND_UPGRADE.get(),
                    new DiamondUpgrade(remainingSlots, diamond.raiseHarvestLevel()));
        }
    }

    ClassicModifiers add(Kind kind, int units) {
        return add(kind, units, null);
    }

    ClassicModifiers add(Kind kind, int units, ToolKind tool) {
        int progress = progress(kind);
        int capacity = kind.perSlot(tool);
        int usedInSlot = progress % capacity;
        int slotCost = usedInSlot == 0 ? 1 : 0;
        if (isFull(kind) || units < 1 || units > room(kind, tool)
                || remainingSlots < slotCost) {
            return null;
        }
        return withProgress(kind,progress+units,remainingSlots-slotCost);
    }

    ClassicModifiers removeLastTier(Kind kind,ToolKind tool) {
        return withProgress(kind,previousTierProgress(progress(kind),kind.perSlot(tool)),remainingSlots);
    }

    static int previousTierProgress(int progress,int perSlot) {
        return Math.max(0,progress-1)/perSlot*perSlot;
    }

    private ClassicModifiers withProgress(Kind kind,int progress,int slots) {
        return switch (kind) {
            case REDSTONE -> new ClassicModifiers(progress,quartz,moss,slots,luck,autosmelt,magnetic);
            case QUARTZ -> new ClassicModifiers(redstone,progress,moss,slots,luck,autosmelt,magnetic);
            case MOSS -> new ClassicModifiers(redstone,quartz,progress,slots,luck,autosmelt,magnetic);
            case LUCK -> withLuck(progress==0 ? LuckUpgrade.EMPTY : luck.addMaterial(progress-luck.units())).withRemainingSlots(slots);
            case AUTOSMELT -> new ClassicModifiers(redstone,quartz,moss,slots,luck,progress>0,magnetic);
            case MAGNETIC -> new ClassicModifiers(redstone,quartz,moss,slots,luck,autosmelt,progress);
        };
    }

    int room(Kind kind, ToolKind tool) {
        int progress = progress(kind);
        int capacity = kind.perSlot(tool);
        return Math.min(capacity - progress % capacity, Integer.MAX_VALUE - progress);
    }

    boolean isFull(Kind kind) {
        return kind == Kind.MAGNETIC ? magnetic >= 5 : !kind.repeatable && progress(kind) >= kind.perSlot;
    }

    float miningBonus(ToolKind kind) {
        if (redstone == 0 || kind.isRanged()) return 0;
        long extraHeads = kind.roles().stream().skip(1).filter(role ->
                role == ToolPartDefinition.Role.HEAD || role == ToolPartDefinition.Role.PLATE).count();
        long complete = redstone / Kind.REDSTONE.perSlot;
        long partial = redstone % Kind.REDSTONE.perSlot;
        long boost = 8 + 2 * extraHeads;
        long rawBonus = 50 * complete * (boost + complete - 1) + partial * (boost + 2 * complete);
        return rawBonus / 100F * kind.miningSpeedFactor();
    }

    int attackBonus() {
        return quartz == 0 ? 0 : 1 + quartz / 24;
    }

    int meleeBonus(ItemStack stack) {
        var attack = stack.get(EquipmentContent.CLASSIC_ATTACK.get());
        return attack == null ? attackBonus() : attack.damage(attackBonus()) - attack.damage(0);
    }

    void applyStats(ItemStack stack, ToolKind kind, ClassicModifiers previous) {
        applyMining(stack, kind, previous);
        applyAttack(stack, kind);
    }

    void applyMining(ItemStack stack, ToolKind kind, ClassicModifiers previous) {
        addMiningSpeed(stack, miningBonus(kind) - previous.miningBonus(kind));
    }

    static void addMiningSpeed(ItemStack stack, float increase) {
        Tool tool = stack.get(DataComponents.TOOL);
        if (tool != null && increase != 0 && !ToolDefinition.hasBladeMining(tool)) {
            var rules = tool.rules().stream().map(rule -> rule.speed().isEmpty() || rule.correctForDrops().equals(Optional.of(false)) ? rule
                    : new Tool.Rule(rule.blocks(), Optional.of(rule.speed().orElseThrow() + increase),
                            rule.correctForDrops())).toList();
            stack.set(DataComponents.TOOL, new Tool(rules, tool.defaultMiningSpeed(), tool.damagePerBlock()));
        }
    }

    void applyAttack(ItemStack stack, ToolKind kind) {
        var attributes = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY);
        if (quartz > 0 && (!kind.hasReserve() || kind == ToolKind.JAVELIN)) {
            stack.set(DataComponents.ATTRIBUTE_MODIFIERS, attributes.withModifierAdded(Attributes.ATTACK_DAMAGE,
                    new AttributeModifier(QUARTZ_ATTACK,meleeBonus(stack),
                            AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND));
        } else if (attributes.modifiers().stream().anyMatch(entry -> entry.modifier().is(QUARTZ_ATTACK))) {
            var remaining = attributes.modifiers().stream().filter(entry -> !entry.modifier().is(QUARTZ_ATTACK)).toList();
            stack.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(remaining,attributes.showInTooltip()));
        }
        ClassicExtras.applySilkyAttack(stack, meleeBonus(stack));
    }

    boolean rollsMossRepair(RandomSource random, boolean seesSky) {
        return rollsMossRepair(random, seesSky, false);
    }

    boolean rollsMossRepair(RandomSource random, boolean seesSky, boolean ammunition) {
        int interval = (seesSky ? 350 : 1150) * (ammunition ? 3 : 1);
        return moss > 0 && random.nextInt(interval) < 3L * moss;
    }

    void appendTooltips(List<Component> lines, ItemStack stack) {
        var tool = EquipmentContent.gearKind(stack);
        if (redstone > 0) {
            lines.add(Component.translatable("tooltip.forgebound.redstone", redstone, openedCapacity(Kind.REDSTONE, tool)).withStyle(net.minecraft.ChatFormatting.RED));
        }
        if (quartz > 0) {
            int bonus = tool != null && tool.hasReserve() ? attackBonus() : meleeBonus(stack);
            lines.add(Component.translatable("tooltip.forgebound.quartz", quartz, openedCapacity(Kind.QUARTZ, tool), bonus).withStyle(net.minecraft.ChatFormatting.WHITE));
        }
        if (moss > 0) {
            lines.add(Component.translatable("tooltip.forgebound.moss", moss).withStyle(net.minecraft.ChatFormatting.GREEN));
        }
        if (luck.units() > 0) {
            lines.add(Component.translatable("tooltip.forgebound.luck", luck.units(), LuckUpgrade.CAP, luck.fortune()).withStyle(net.minecraft.ChatFormatting.BLUE));
        }
        if (autosmelt) {
            lines.add(Component.translatable("tooltip.forgebound.autosmelt").withStyle(net.minecraft.ChatFormatting.GOLD));
        }
        if (magnetic > 0) {
            lines.add(Component.translatable("tooltip.forgebound.magnetic", magnetic).withStyle(TraitColors.style(EquipmentContent.id("magnetic"),null)));
        }
    }

    private long openedCapacity(Kind kind, ToolKind tool) {
        int capacity = kind.perSlot(tool);
        return Math.ceilDiv((long) progress(kind), capacity) * capacity;
    }
}
