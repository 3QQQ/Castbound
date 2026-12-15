package dev.forgebound.integration;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.PackData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Collectors;

/** Resolves optional native player attributes from the current armor traits and data pack. */
final class WornAttributeRules {
    private static final List<EquipmentSlot> ARMOR_SLOTS = List.of(
            EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET);
    private static final Codec<EquipmentSlot> ARMOR_SLOT = Codec.STRING.comapFlatMap(name ->
            ARMOR_SLOTS.stream().filter(slot -> slot.getName().equals(name)).findFirst().map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "Expected an armor slot, got " + name)),EquipmentSlot::getName);
    private static final MaterialReload.Extension<Rules> RULES = MaterialReload.registerData(
            ResourceLocation.fromNamespaceAndPath(Integration.ID,"worn_attributes"), (packs,catalog) -> load(packs));
    private static final Map<ServerPlayer,Set<Applied>> APPLIED = new WeakHashMap<>();

    private WornAttributeRules() {}

    static void register() { NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,WornAttributeRules::wear); }

    private static Rules load(PackData packs) {
        var byTrait = PackData.byTarget(packs.read("forgebound_integration/worn_attributes",Rule.CODEC).values(),Rule::trait)
                .values().stream().map(PackData.Entry::value).collect(Collectors.toUnmodifiableMap(Rule::trait,rule -> rule));
        var active = byTrait.values().stream().filter(rule -> rule.modifiers().stream().anyMatch(Effect::available)).toList();
        return new Rules(byTrait,active);
    }

    private static void wear(EntityTickEvent.Pre event) {
        if (event.getEntity() instanceof ServerPlayer player) refresh(player);
    }

    static void refresh(ServerPlayer player) {
        var rules = RULES.get(player.server.getResourceManager()).active();
        var previous = APPLIED.getOrDefault(player,Set.of());
        if (rules.isEmpty() && previous.isEmpty()) return;
        var ranks = new EnumMap<EquipmentSlot,Map<ResourceLocation,Integer>>(EquipmentSlot.class);
        if (!rules.isEmpty() && player.isAlive() && !player.isSpectator()) {
            for (var slot : ARMOR_SLOTS) {
                var stack = player.getItemBySlot(slot);
                var kind = EquipmentContent.gearKind(stack);
                if (kind != null && kind.isPlateArmor() && EquipmentContent.isWorkingGear(stack)) {
                    ranks.put(slot,ForgeboundApi.traitLevels(player.serverLevel(),stack));
                }
            }
        }
        var next = new HashSet<Applied>();
        for (var rule : rules) {
            var slots = rule.slots().isEmpty() ? ARMOR_SLOTS : rule.slots();
            long rank = slots.stream().mapToLong(slot -> ranks.getOrDefault(slot,Map.of()).getOrDefault(rule.trait(),0)).sum();
            if (rank <= 0) continue;
            for (var effect : rule.modifiers()) {
                var attribute = attribute(player,effect.attribute());
                if (attribute == null || effect.amount() == 0) continue;
                var key = new Applied(effect.attribute(),modifierId(rule.trait(),effect.operation()));
                set(attribute,key.id(),effect.scaledAmount(rank),effect.operation());
                next.add(key);
            }
        }
        for (var old : previous) {
            if (next.contains(old)) continue;
            var attribute = attribute(player,old.attribute());
            if (attribute != null) attribute.removeModifier(old.id());
        }
        if (next.isEmpty()) APPLIED.remove(player);
        else APPLIED.put(player,Set.copyOf(next));
    }

    static AttributeInstance attribute(ServerPlayer player,ResourceLocation id) {
        return BuiltInRegistries.ATTRIBUTE.getHolder(id).map(player::getAttribute).orElse(null);
    }

    static void set(AttributeInstance attribute,ResourceLocation id,double amount,AttributeModifier.Operation operation) {
        if (attribute == null) return;
        var existing = attribute.getModifier(id);
        if (existing != null && existing.amount() == amount && existing.operation() == operation) return;
        if (existing != null) attribute.removeModifier(id);
        if (amount != 0) attribute.addTransientModifier(new AttributeModifier(id,amount,operation));
    }

    private static ResourceLocation modifierId(ResourceLocation trait,AttributeModifier.Operation operation) {
        String path = "worn/" + trait.getNamespace() + "/" + trait.getPath() + "/" + operation.name().toLowerCase(Locale.ROOT);
        return ResourceLocation.fromNamespaceAndPath(Integration.ID,path);
    }

    private record Applied(ResourceLocation attribute,ResourceLocation id) {}

    private record Rules(Map<ResourceLocation,Rule> byTrait,List<Rule> active) implements MaterialTraits.TraitDetails {
        @Override public Optional<Component> describe(ResourceLocation trait,int rank) {
            var rule = byTrait.get(trait);
            if (rule == null) return Optional.empty();
            var modifiers = rule.modifiers().stream().filter(Effect::available).map(effect ->
                    BuiltInRegistries.ATTRIBUTE.get(effect.attribute()).toComponent(
                            new AttributeModifier(modifierId(trait,effect.operation()),effect.scaledAmount(rank),effect.operation()),
                            TooltipFlag.NORMAL)).toList();
            if (modifiers.isEmpty()) return Optional.of(Component.translatable("tooltip.forgebound_integration.worn_unavailable"));
            var amounts = ComponentUtils.formatList(modifiers,Component.literal(" · "));
            if (rule.slots().isEmpty()) return Optional.of(Component.translatable("tooltip.forgebound_integration.worn_attributes",amounts));
            var slots = rule.slots().stream().map(slot -> Component.translatable("tooltip.forgebound_integration.armor_slot."+slot.getName())).toList();
            return Optional.of(Component.translatable("tooltip.forgebound_integration.worn_attributes.slots",
                    ComponentUtils.formatList(slots,Component.literal(" / ")),amounts));
        }
    }

    private record Rule(ResourceLocation trait,List<Effect> modifiers,List<EquipmentSlot> slots) {
        private static final Codec<Rule> CODEC = RecordCodecBuilder.<Rule>create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("trait").forGetter(Rule::trait),
                Effect.CODEC.listOf(1,16).fieldOf("modifiers").forGetter(Rule::modifiers),
                ARMOR_SLOT.listOf(1,4).optionalFieldOf("slots",List.of()).forGetter(Rule::slots)
        ).apply(fields,Rule::new)).validate(rule -> rule.slots().stream().distinct().count() == rule.slots().size()
                && rule.modifiers().stream().map(effect -> List.of(effect.attribute(),effect.operation())).distinct().count() == rule.modifiers().size()
                ? DataResult.success(rule)
                : DataResult.error(() -> "Duplicate armor slot or worn attribute operation for " + rule.trait()));
    }

    private record Effect(ResourceLocation attribute,AttributeModifier.Operation operation,double amount) {
        private static final Codec<Effect> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("attribute").forGetter(Effect::attribute),
                StringRepresentable.fromEnum(AttributeModifier.Operation::values)
                        .optionalFieldOf("operation",AttributeModifier.Operation.ADD_VALUE).forGetter(Effect::operation),
                Codec.doubleRange(-1024,1024).fieldOf("amount").forGetter(Effect::amount)
        ).apply(fields,Effect::new));

        boolean available() { return amount != 0 && BuiltInRegistries.ATTRIBUTE.containsKey(attribute); }

        double scaledAmount(long rank) { return amount * rank; }
    }
}
