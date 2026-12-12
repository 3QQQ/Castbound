package dev.forgebound.equipment;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** An administrative adjustment which is applied after resolving the fitted equipment. */
public final class EquipmentOverrides {
    enum Stat implements StringRepresentable {
        DURABILITY, MINING_SPEED, ATTACK_DAMAGE, ATTACK_SPEED, ARMOR, ARMOR_TOUGHNESS, KNOCKBACK_RESISTANCE,
        BLOCK_LIMIT, DRAW_TICKS, PROJECTILE_SPEED, PROJECTILE_DAMAGE;

        private static final Codec<Stat> CODEC = StringRepresentable.fromEnum(Stat::values);

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }

        boolean supports(ItemStack stack) {
            var kind = EquipmentContent.gearKind(stack);
            if (kind == null || !ToolMaintenance.canService(stack)) return false;
            var ranged = stack.get(EquipmentContent.RANGED_STATS.get());
            return switch (this) {
                case DURABILITY -> true;
                case MINING_SPEED -> HarvestTiers.workshopDefault(kind,HarvestTiers.tag(0));
                case ATTACK_DAMAGE, ATTACK_SPEED -> !kind.isPlateArmor() && !kind.isShield() && (!kind.isRanged() || kind == ToolKind.JAVELIN);
                case ARMOR, ARMOR_TOUGHNESS, KNOCKBACK_RESISTANCE -> kind.isPlateArmor();
                case BLOCK_LIMIT -> kind.isShield();
                case DRAW_TICKS -> ranged != null && ranged.drawTicks() > 0;
                case PROJECTILE_SPEED -> ranged != null && ranged.velocity() > 0;
                case PROJECTILE_DAMAGE -> ranged != null && ranged.damage() > 0;
            };
        }

        Component title() { return Component.translatable("tooltip.forgebound.stat_override." + getSerializedName()); }
    }

    record Adjustment(double bonus,double multiplier) {
        static final Adjustment NONE = new Adjustment(0,1);
        static final Codec<Adjustment> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(-Integer.MAX_VALUE,Integer.MAX_VALUE).optionalFieldOf("bonus",0.0).forGetter(Adjustment::bonus),
                Codec.doubleRange(0,Integer.MAX_VALUE).optionalFieldOf("multiplier",1.0).forGetter(Adjustment::multiplier)
        ).apply(fields,Adjustment::new));
    }

    static final Codec<Map<Stat,Adjustment>> CODEC =
            Codec.unboundedMap(Stat.CODEC,Adjustment.CODEC).xmap(Map::copyOf,Map::copyOf);

    private EquipmentOverrides() {}

    private static Map<Stat,Adjustment> get(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.STAT_OVERRIDES.get(),Map.of());
    }

    static boolean has(ItemStack stack,Stat stat) { return get(stack).containsKey(stat); }

    static double apply(ItemStack stack,Stat stat,double value) {
        var adjustment = get(stack).get(stat);
        return adjustment == null ? value : (value + adjustment.bonus()) * adjustment.multiplier();
    }

    static void attributes(ItemAttributeModifierEvent event,ItemStack stack,ToolKind kind) {
        var overrides = get(stack);
        if (overrides.isEmpty() || PickaxeCondition.get(stack).broken()) return;
        if (kind.isPlateArmor()) {
            var group = EquipmentSlotGroup.bySlot(DefenseContent.armorType(kind).getSlot());
            attribute(event,overrides,Stat.ARMOR,Attributes.ARMOR,group);
            attribute(event,overrides,Stat.ARMOR_TOUGHNESS,Attributes.ARMOR_TOUGHNESS,group);
            attribute(event,overrides,Stat.KNOCKBACK_RESISTANCE,Attributes.KNOCKBACK_RESISTANCE,group);
        } else if (!kind.isShield() && (!kind.isRanged() || kind == ToolKind.JAVELIN)
                && !EquipmentTraitStats.get(stack).equipment().suppressMelee()) {
            attribute(event,overrides,Stat.ATTACK_DAMAGE,Attributes.ATTACK_DAMAGE,EquipmentSlotGroup.MAINHAND);
            attribute(event,overrides,Stat.ATTACK_SPEED,Attributes.ATTACK_SPEED,EquipmentSlotGroup.MAINHAND);
        }
    }

    private static void attribute(ItemAttributeModifierEvent event,Map<Stat,Adjustment> overrides,Stat stat,
                                  Holder<Attribute> attribute,EquipmentSlotGroup group) {
        var adjustment = overrides.get(stat);
        if (adjustment == null) return;
        String id = "stat_override/" + stat.getSerializedName();
        if (adjustment.bonus() != 0) event.addModifier(attribute,new AttributeModifier(EquipmentContent.id(id + "/bonus"),
                adjustment.bonus(),AttributeModifier.Operation.ADD_VALUE),group);
        if (adjustment.multiplier() != 1) event.addModifier(attribute,new AttributeModifier(EquipmentContent.id(id + "/multiplier"),
                adjustment.multiplier()-1,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),group);
    }

    static void append(ItemStack stack,List<Component> lines,boolean expanded) {
        var overrides = get(stack);
        if (overrides.isEmpty()) return;
        lines.add(Component.translatable("tooltip.forgebound.stat_override").withStyle(ChatFormatting.GOLD));
        if (expanded) Arrays.stream(Stat.values()).filter(overrides::containsKey)
                .forEach(stat -> lines.add(description(stat,overrides.get(stat))));
    }

    private static Component description(Stat stat,Adjustment adjustment) {
        return Component.translatable("tooltip.forgebound.stat_override.values",stat.title(),
                EquipmentStats.number(adjustment.bonus()),EquipmentStats.number(adjustment.multiplier()));
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("stats").executes(EquipmentOverrides::show)
                .then(operands("bonus",false)).then(operands("multiply",true))
                .then(Commands.literal("clear").executes(context -> change(context,null,Adjustment.NONE))
                        .then(Commands.argument("stat",StringArgumentType.word()).suggests(EquipmentOverrides::suggest)
                                .executes(context -> stat(context,stat -> change(context,stat,Adjustment.NONE)))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> operands(String name,boolean multiplier) {
        return Commands.literal(name).then(Commands.argument("stat",StringArgumentType.word()).suggests(EquipmentOverrides::suggest)
                .then(Commands.argument("value",DoubleArgumentType.doubleArg(multiplier ? 0 : -Integer.MAX_VALUE,Integer.MAX_VALUE))
                        .executes(context -> stat(context,stat -> {
                            var old = get(held(context)).getOrDefault(stat,Adjustment.NONE);
                            double value = DoubleArgumentType.getDouble(context,"value");
                            return change(context,stat,multiplier ? new Adjustment(old.bonus(),value) : new Adjustment(value,old.multiplier()));
                        }))));
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggest(
            CommandContext<CommandSourceStack> context,com.mojang.brigadier.suggestion.SuggestionsBuilder builder) throws CommandSyntaxException {
        var stack = held(context);
        return SharedSuggestionProvider.suggest(Arrays.stream(Stat.values()).filter(stat -> stat.supports(stack) || has(stack,stat))
                .map(Stat::getSerializedName),builder);
    }

    private static int stat(CommandContext<CommandSourceStack> context,CommandStat execute) throws CommandSyntaxException {
        String name = StringArgumentType.getString(context,"stat");
        for (var stat : Stat.values()) if (stat.getSerializedName().equals(name)) return execute.apply(stat);
        context.getSource().sendFailure(Component.translatable("command.forgebound.stat_override.unknown",name));
        return 0;
    }

    @FunctionalInterface private interface CommandStat { int apply(Stat stat) throws CommandSyntaxException; }

    private static ItemStack held(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return context.getSource().getPlayerOrException().getMainHandItem();
    }

    private static int show(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var stack = held(context);
        if (!ToolMaintenance.canService(stack)) {
            context.getSource().sendFailure(WorkshopOperation.Status.INVALID_TOOL.warning());
            return 0;
        }
        var overrides = get(stack);
        if (overrides.isEmpty()) context.getSource().sendSuccess(() -> Component.translatable("command.forgebound.stat_override.empty"),false);
        Arrays.stream(Stat.values()).filter(overrides::containsKey).forEach(stat ->
                context.getSource().sendSuccess(() -> description(stat,overrides.get(stat)),false));
        return overrides.size();
    }

    private static int change(CommandContext<CommandSourceStack> context,Stat stat,Adjustment adjustment) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        var stack = player.getMainHandItem();
        var previous = get(stack);
        if (!ToolMaintenance.canService(stack) || stat != null
                && !(adjustment.equals(Adjustment.NONE) && previous.containsKey(stat)) && !stat.supports(stack)) {
            context.getSource().sendFailure(Component.translatable("command.forgebound.stat_override.incompatible"));
            return 0;
        }
        var next = new EnumMap<Stat,Adjustment>(Stat.class);
        if (stat != null) {
            next.putAll(previous);
            if (adjustment.equals(Adjustment.NONE)) next.remove(stat);
            else next.put(stat,adjustment);
        }
        if (previous.equals(next)) return show(context);

        var changed = stack.copy();
        if (next.isEmpty()) changed.remove(EquipmentContent.STAT_OVERRIDES.get());
        else changed.set(EquipmentContent.STAT_OVERRIDES.get(),Map.copyOf(next));
        if (!previous.getOrDefault(Stat.DURABILITY,Adjustment.NONE).equals(next.getOrDefault(Stat.DURABILITY,Adjustment.NONE))
                && !updateDurability(stack,changed)) {
            context.getSource().sendFailure(Component.translatable("command.forgebound.stat_override.capacity"));
            return 0;
        }
        player.setItemInHand(InteractionHand.MAIN_HAND,changed);
        player.getInventory().setChanged();
        player.containerMenu.broadcastChanges();
        context.getSource().sendSuccess(() -> stat != null && next.containsKey(stat) ? description(stat,adjustment)
                : Component.translatable("command.forgebound.stat_override.cleared"),false);
        return 1;
    }

    private static boolean updateDurability(ItemStack before,ItemStack after) {
        int base = ClassicExtras.baseDurability(before);
        if (base <= 0) return false;
        long external = before.getMaxDamage() - ClassicExtras.maximumDurability(before,base);
        after.set(EquipmentContent.BASE_DURABILITY.get(),base);
        long maximum = ClassicExtras.maximumDurability(after,base) + external;
        int wear = before.getDamageValue();
        var kind = EquipmentContent.gearKind(before);
        long minimum = kind.hasReserve() ? before.getMaxDamage()-wear : (long)wear + (PickaxeCondition.get(before).broken() ? 0 : 1);
        if (maximum < Math.max(1,minimum) || maximum > Integer.MAX_VALUE) return false;
        ClassicExtras.setMaximum(after,(int)maximum,wear);
        return true;
    }
}
