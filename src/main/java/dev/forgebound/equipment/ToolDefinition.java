package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import com.mojang.serialization.Codec;
import com.google.common.collect.ImmutableSet;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

public record ToolDefinition(List<ResourceLocation> headModels, List<ResourceLocation> handleModels,
                             List<ResourceLocation> bindingModels, TagKey<Block> mineable,
                             Harvest harvest, float defaultMiningSpeed, int wearPerBlock,
                             Attack attack, AttackSpeed attackSpeed, Optional<ResourceLocation> type,
                             List<ResourceLocation> assemblyHeads, List<ResourceLocation> plateModels,
                             List<ResourceLocation> toughBindingModels, Optional<DiamondUpgrade.Configuration> diamondUpgrade,
                             Optional<ClassicModifiers.Configuration> classicModifiers, Optional<SecondaryHead> secondaryHead) {
    // Generated material families contain thousands of heads. Keep the encounter order
    // required by the codec and expose the set-backed list for repeated slot checks.
    public ToolDefinition {
        assemblyHeads = ImmutableSet.copyOf(assemblyHeads).asList();
    }

    private static final Codec<List<ResourceLocation>> UNIQUE_IDS = ResourceLocation.CODEC.listOf().validate(ids ->
            Set.copyOf(ids).size() == ids.size()
                    ? DataResult.success(ids)
                    : DataResult.error(() -> "Tool part model IDs must be unique"));
    private static final Codec<List<ResourceLocation>> MODELS = UNIQUE_IDS.validate(ids ->
            !ids.isEmpty()
                    ? DataResult.success(ids)
                    : DataResult.error(() -> "Tool part models must be a nonempty list"));
    private static final Codec<TagKey<Block>> BLOCK_TAG = TagKey.codec(Registries.BLOCK);
    private static final Codec<Float> FINITE_FLOAT = Codec.FLOAT.validate(value ->
            Float.isFinite(value) ? DataResult.success(value) : DataResult.error(() -> "Expected a finite number"));

    public static final Codec<ToolDefinition> CODEC = RecordCodecBuilder.<ToolDefinition>create(instance -> instance.group(
            MODELS.fieldOf("head_models").forGetter(ToolDefinition::headModels),
            UNIQUE_IDS.optionalFieldOf("handle_models", List.of()).forGetter(ToolDefinition::handleModels),
            UNIQUE_IDS.optionalFieldOf("binding_models", List.of()).forGetter(ToolDefinition::bindingModels),
            BLOCK_TAG.fieldOf("mineable").forGetter(ToolDefinition::mineable),
            Harvest.CODEC.forGetter(ToolDefinition::harvest),
            Codec.floatRange(0, Float.MAX_VALUE).fieldOf("default_mining_speed").forGetter(ToolDefinition::defaultMiningSpeed),
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("wear_per_block").forGetter(ToolDefinition::wearPerBlock),
            Attack.codec(FINITE_FLOAT).forGetter(ToolDefinition::attack),
            AttackSpeed.codec(FINITE_FLOAT).forGetter(ToolDefinition::attackSpeed),
            ResourceLocation.CODEC.optionalFieldOf("type").forGetter(ToolDefinition::type),
            MODELS.optionalFieldOf("assembly_heads", List.of()).forGetter(ToolDefinition::assemblyHeads),
            UNIQUE_IDS.optionalFieldOf("plate_models", List.of()).forGetter(ToolDefinition::plateModels),
            UNIQUE_IDS.optionalFieldOf("tough_binding_models", List.of()).forGetter(ToolDefinition::toughBindingModels),
            DiamondUpgrade.Configuration.CODEC.optionalFieldOf("diamond_upgrade").forGetter(ToolDefinition::diamondUpgrade),
            ClassicModifiers.Configuration.CODEC.optionalFieldOf("classic_modifiers").forGetter(ToolDefinition::classicModifiers),
            SecondaryHead.CODEC.optionalFieldOf("secondary_head").forGetter(ToolDefinition::secondaryHead)
    ).apply(instance, ToolDefinition::new)).validate(ToolDefinition::validateKind);

    public float attackDamageModifier() { return attack.fixedDamage(); }

    public float attackSpeedModifier() { return attackSpeed.baseModifier(); }

    public TagKey<Block> incorrectForDrops() { return harvest.fallback(); }

    private static final TagKey<Block> BLADE_BLOCKS = TagKey.create(Registries.BLOCK, Forgebound.id("blade_mineable"));

    public record Harvest(TagKey<Block> fallback, Optional<Boolean> materialBased, boolean bladeMining) {
        public Harvest(TagKey<Block> fallback, Optional<Boolean> materialBased) { this(fallback, materialBased, false); }
        static final MapCodec<Harvest> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                BLOCK_TAG.fieldOf("incorrect_for_drops").forGetter(Harvest::fallback),
                Codec.BOOL.optionalFieldOf("material_harvest").forGetter(Harvest::materialBased),
                Codec.BOOL.optionalFieldOf("classic_blade_mining", false).forGetter(Harvest::bladeMining)
        ).apply(instance, Harvest::new));

        Harvest forWorkshop(ToolKind kind) {
            return new Harvest(fallback, Optional.of(materialBased.orElse(HarvestTiers.workshopDefault(kind, fallback))), bladeMining);
        }

        TagKey<Block> tagFor(OptionalInt level, TagKey<Block> tag) {
            return materialBased.orElse(false) && level.isPresent() ? HarvestTiers.tag(level.getAsInt()) : tag;
        }
    }

    public record Attack(float fixedDamage, Optional<Float> materialBase, Optional<ClassicAttack> classic) {
        public Attack(float fixedDamage, Optional<Float> materialBase) { this(fixedDamage, materialBase, Optional.empty()); }
        static MapCodec<Attack> codec(Codec<Float> finiteFloat) {
            return RecordCodecBuilder.mapCodec(instance -> instance.group(
                    finiteFloat.fieldOf("attack_damage_modifier").forGetter(Attack::fixedDamage),
                    finiteFloat.optionalFieldOf("attack_damage_base").forGetter(Attack::materialBase),
                    ClassicAttack.CODEC.optionalFieldOf("classic_attack").forGetter(Attack::classic)
            ).apply(instance, Attack::new));
        }

        double modifier(ToolAssemblyStats stats) {
            if (classic.isPresent()) return classic.get().fitted(stats).damage(0) - 1;
            if (materialBase.isEmpty() || stats.headAttack().isEmpty()) return fixedDamage;
            if (stats.attackHeads() == 1) return materialBase.orElseThrow() + stats.headAttack().orElseThrow();
            double combined = materialBase.orElseThrow() + Math.floor(stats.headAttack().orElseThrow() / stats.attackHeads());
            return combined % stats.attackHeads() == 0 ? combined : combined + 1;
        }
    }

    public record AttackSpeed(float baseModifier, boolean materialBased, Optional<Integer> hitInterval) {
        public AttackSpeed(float baseModifier, boolean materialBased) { this(baseModifier, materialBased, Optional.empty()); }
        static MapCodec<AttackSpeed> codec(Codec<Float> finiteFloat) {
            return RecordCodecBuilder.mapCodec(instance -> instance.group(
                    finiteFloat.fieldOf("attack_speed_modifier").forGetter(AttackSpeed::baseModifier),
                    Codec.BOOL.optionalFieldOf("material_attack_speed", false).forGetter(AttackSpeed::materialBased),
                    Codec.intRange(1, 200).optionalFieldOf("classic_hit_interval").forGetter(AttackSpeed::hitInterval)
            ).apply(instance, AttackSpeed::new));
        }

        boolean usesHandles() { return materialBased && hitInterval.isEmpty(); }
        double modifier(double handleMultiplier) {
            if (hitInterval.isPresent()) return 20.0 / hitInterval.get() - 4.0;
            return materialBased ? Math.clamp((4 + (double) baseModifier) * handleMultiplier, 0, 1024) - 4 : baseModifier;
        }
    }

    public ToolDefinition withPresetHitInterval(Integer ticks) {
        var tempo = ticks != null && attackSpeed.materialBased() && attackSpeed.hitInterval().isEmpty()
                ? new AttackSpeed(attackSpeed.baseModifier(), true, Optional.of(ticks)) : attackSpeed;
        return tempo == attackSpeed ? this : withCombat(attack, tempo, harvest, wearPerBlock);
    }

    public ToolDefinition withPresetCombat(Integer ticks, ClassicAttack damage) {
        var timed = withPresetHitInterval(ticks);
        var hit = damage != null && attack.classic().isEmpty() ? new Attack(attack.fixedDamage(), attack.materialBase(), Optional.of(damage)) : attack;
        var dig = kind().hasClassicBladeMining() ? new Harvest(harvest.fallback(), harvest.materialBased(), true) : harvest;
        if (hit == attack && dig == harvest) return timed;
        int wear = kind().hasClassicBladeMining() ? 1 : wearPerBlock;
        return withCombat(hit, timed.attackSpeed(), dig, wear);
    }

    private ToolDefinition withCombat(Attack hit, AttackSpeed tempo, Harvest dig, int wear) {
        return new ToolDefinition(headModels, handleModels, bindingModels, mineable, dig, defaultMiningSpeed, wear,
                hit, tempo, type, assemblyHeads,
                plateModels, toughBindingModels, diamondUpgrade, classicModifiers, secondaryHead);
    }

    public ToolKind kind() {
        return type.isEmpty() ? ToolKind.PICKAXE : ToolKind.byType(type.get());
    }

    ToolDefinition forWorkshop(Set<ResourceLocation> heads, Set<ResourceLocation> headModels,
                               Set<ResourceLocation> secondaryHeads) {
        var resolvedKind = kind();
        var workshopSecondaryHead = secondaryHead.map(extra -> new SecondaryHead(
                appended(extra.parts(), secondaryHeads), extra.mineable(), extra.incorrectForDrops()));
        boolean paired = resolvedKind.secondaryHeadSlot() >= 0;
        boolean shared = paired || resolvedKind == ToolKind.SHORTBOW || resolvedKind == ToolKind.LONGBOW;
        return new ToolDefinition(appended(shared ? this.headModels : List.of(), headModels),
                handleModels, bindingModels,
                mineable, harvest.forWorkshop(resolvedKind), defaultMiningSpeed, wearPerBlock, attack, attackSpeed,
                Optional.of(resolvedKind.typeId()), appended(shared ? assemblyHeads : List.of(), heads),
                plateModels, toughBindingModels,
                diamondUpgrade, classicModifiers, workshopSecondaryHead);
    }

    ToolDefinition withWorkshopAccessories(Map<ToolPattern, Set<ResourceLocation>> models, Set<ResourceLocation> arrowShafts) {
        var kind = kind();
        var handles = switch (kind) {
            case ARROW -> appended(handleModels, arrowShafts);
            case CROSSBOW -> appended(handleModels, models.getOrDefault(ToolPattern.CROSSBOW_BODY, Set.of()));
            case PLATE_HELMET, PLATE_CHESTPLATE, PLATE_LEGGINGS, PLATE_BOOTS ->
                    appended(handleModels, models.getOrDefault(ToolPattern.MAILLE, Set.of()));
            case PLATE_SHIELD, TRAVELERS_SHIELD -> handleModels;
            default -> switch (kind.roles().get(1)) {
                case HANDLE -> appended(handleModels, models.getOrDefault(ToolPattern.ROD, Set.of()));
                case TOUGH_HANDLE -> appended(handleModels, models.getOrDefault(ToolPattern.TOUGH_ROD, Set.of()));
                default -> handleModels;
            };
        };
        if (kind == ToolKind.SPEAR) {
            handles = appended(handles, models.getOrDefault(ToolPattern.BOW_LIMB, Set.of()));
            handles = appended(handles, models.getOrDefault(ToolPattern.BOW_GRIP, Set.of()));
        }
        var bindings = kind == ToolKind.PICKAXE
                ? appended(bindingModels, models.getOrDefault(ToolPattern.BINDING, Set.of())) : bindingModels;
        var plates = plateModels.isEmpty() ? plateModels : appended(plateModels, models.getOrDefault(ToolPattern.LARGE_PLATE, Set.of()));
        var toughBindings = toughBindingModels.isEmpty() ? toughBindingModels
                : appended(toughBindingModels, models.getOrDefault(ToolPattern.TOUGH_BINDING, Set.of()));
        return new ToolDefinition(headModels, handles, bindings, mineable, harvest, defaultMiningSpeed, wearPerBlock, attack,
                attackSpeed, type, assemblyHeads, plates, toughBindings, diamondUpgrade, classicModifiers, secondaryHead);
    }

    private static List<ResourceLocation> appended(List<ResourceLocation> original, Set<ResourceLocation> extra) {
        if (extra.isEmpty()) return original;
        var combined = new LinkedHashSet<>(original);
        combined.addAll(extra);
        return List.copyOf(combined);
    }

    ToolDefinition forShieldWorkshop(Set<ResourceLocation> heads, Set<ResourceLocation> models, Set<ResourceLocation> plates) {
        return new ToolDefinition(appended(headModels, models), appended(handleModels, plates), bindingModels,
                mineable, harvest, defaultMiningSpeed, wearPerBlock, attack, attackSpeed,
                type, appended(assemblyHeads, heads), plateModels, toughBindingModels, diamondUpgrade, classicModifiers, secondaryHead);
    }

    public record SecondaryHead(List<ResourceLocation> parts, Optional<TagKey<Block>> mineable,
                                Optional<TagKey<Block>> incorrectForDrops) {
        public SecondaryHead {
            parts = ImmutableSet.copyOf(parts).asList();
        }
        static final Codec<SecondaryHead> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                MODELS.fieldOf("parts").forGetter(SecondaryHead::parts),
                BLOCK_TAG.optionalFieldOf("mineable").forGetter(SecondaryHead::mineable),
                BLOCK_TAG.optionalFieldOf("incorrect_for_drops").forGetter(SecondaryHead::incorrectForDrops)
        ).apply(instance, SecondaryHead::new));
    }

    private DataResult<ToolDefinition> validateKind() {
        var shape = kind();
        if (shape == null) {
            return DataResult.error(() -> "Unknown tool type " + type.orElseThrow());
        }
        var secondRole = shape.roles().get(1);
        boolean hasHandle = secondRole == ToolPartDefinition.Role.HANDLE || secondRole == ToolPartDefinition.Role.TOUGH_HANDLE;
        if (hasHandle == handleModels.isEmpty()) {
            return DataResult.error(() -> "Tool type and handle_models do not match");
        }
        if ((shape.secondaryHeadSlot() >= 0) != secondaryHead.isPresent()) {
            return DataResult.error(() -> "Tool type and secondary_head do not match");
        }
        if (shape == ToolKind.MATTOCK && (secondaryHead.orElseThrow().mineable().isEmpty()
                || secondaryHead.orElseThrow().incorrectForDrops().isEmpty())) {
            return DataResult.error(() -> "Mattocks require secondary mining and harvest tags");
        }
        if (shape.requiresBinding() && bindingModels.isEmpty()) {
            return DataResult.error(() -> "This tool type requires binding_models");
        }
        if (!shape.requiresBinding() && !bindingModels.isEmpty()) {
            return DataResult.error(() -> "This tool type does not use binding_models");
        }
        if (shape.roles().contains(ToolPartDefinition.Role.PLATE) != !plateModels.isEmpty()
                || shape.roles().contains(ToolPartDefinition.Role.TOUGH_BINDING) != !toughBindingModels.isEmpty()) {
            return DataResult.error(() -> "Incorrect plate or tough binding models for tool type " + type);
        }
        if (diamondUpgrade.isPresent() && classicModifiers.isPresent()
                && diamondUpgrade.get().slots() != classicModifiers.get().slots()) {
            return DataResult.error(() -> "Diamond and classic modifiers must share the same initial slot count");
        }
        return DataResult.success(this);
    }

    int initialModifierSlots() {
        return classicModifiers.map(ClassicModifiers.Configuration::slots)
                .orElseGet(() -> diamondUpgrade.map(DiamondUpgrade.Configuration::slots).orElse(3));
    }

    boolean accepts(ToolPart part) {
        return switch (part.role()) {
            case HEAD -> headModels.contains(part.model());
            case HANDLE, TOUGH_HANDLE, LIMB, GRIP -> handleModels.contains(part.model());
            case BINDING -> bindingModels.contains(part.model());
            case PLATE -> plateModels.contains(part.model());
            case TOUGH_BINDING -> toughBindingModels.contains(part.model());
            case STRING, FLETCHING -> kind().isRanged();
        };
    }

    boolean accepts(ToolPart part, int slot) {
        if (slot == kind().secondaryHeadSlot()) {
            return part.role() == ToolPartDefinition.Role.HEAD && secondaryHead.orElseThrow().parts().contains(part.id());
        }
        var named = namedParts(slot,part.role());
        if (named.isPresent() && !named.orElseThrow().contains(part.id())) return false;
        return accepts(part);
    }

    Optional<List<ResourceLocation>> namedParts(int slot,ToolPartDefinition.Role role) {
        var kind = kind();
        if (slot == kind.secondaryHeadSlot()) return Optional.of(secondaryHead.orElseThrow().parts());
        if (slot == 0 && (kind.hasDedicatedHead() || !assemblyHeads.isEmpty())
                || kind.isRanged() && role == ToolPartDefinition.Role.HEAD) return Optional.of(assemblyHeads);
        return Optional.empty();
    }

    public boolean acceptsPart(ResourceLocation id, ToolPartDefinition definition, int slot) {
        return definition.role() == kind().roles().get(slot) && accepts(new ToolPart(id, definition, true), slot);
    }

    static boolean hasBladeMining(Tool tool) {
        return tool != null && !tool.rules().isEmpty() && tool.rules().getFirst().blocks().unwrapKey().filter(BLADE_BLOCKS::equals).isPresent();
    }

    boolean refreshMining(ItemStack stack, ToolAssemblyStats stats, Registry<Block> blocks) {
        var old = stack.get(DataComponents.TOOL);
        var proposed = stack.copy();
        applyMining(proposed, stats, blocks);
        var next = proposed.get(DataComponents.TOOL);
        var displayType = EquipmentContent.DUAL_HARVEST_TIERS.get();
        var display = proposed.get(displayType);
        boolean displayChanged = !java.util.Objects.equals(stack.get(displayType), display);
        if (displayChanged) stack.set(displayType, display);
        if (old.equals(next)) return displayChanged;
        var merged = new ArrayList<Tool.Rule>();
        int position = 0;
        for (var existing : old.rules()) {
            var key = existing.blocks().unwrapKey();
            boolean owned = next.rules().stream().anyMatch(rule -> rule.blocks().equals(existing.blocks()))
                    || key.filter(tag -> HarvestTiers.level(tag) >= 0 || tag.equals(BLADE_BLOCKS)).isPresent();
            if (!owned && kind() == ToolKind.MATTOCK && key.isEmpty() && existing.correctForDrops().equals(Optional.of(false))
                    && existing.speed().equals(Optional.of(0.1F))) {
                var second = secondaryHead.orElseThrow().mineable().orElseThrow();
                owned = existing.blocks().stream().allMatch(holder -> holder.is(mineable) || holder.is(second));
            }
            if (!owned) merged.add(existing);
            else if (position < next.rules().size()) merged.add(next.rules().get(position++));
        }
        merged.addAll(next.rules().subList(position, next.rules().size()));
        var updated = new Tool(merged, next.defaultMiningSpeed(), next.damagePerBlock());
        if (updated.equals(old)) return displayChanged;
        stack.set(DataComponents.TOOL, updated);
        return true;
    }

    void applyMining(ItemStack output, ToolAssemblyStats stats, Registry<Block> blocks) {
        int minimum = harvestFloor(output);
        var denied = HarvestTiers.raise(harvest.tagFor(stats.primaryHarvest(), incorrectForDrops()), minimum);
        Tool tool = switch (kind()) {
            case SHEARS -> ShearsItem.createToolProperties();
            case MATTOCK -> {
                var extra = secondaryHead.orElseThrow();
                var otherDenied = HarvestTiers.raise(harvest.tagFor(stats.secondaryHarvest(), extra.incorrectForDrops().orElseThrow()), minimum);
                output.set(EquipmentContent.DUAL_HARVEST_TIERS.get(),
                        new HarvestTiers.DualHead(HarvestTiers.level(denied), HarvestTiers.level(otherDenied)));
                List<Tool.Rule> rules = new ArrayList<>();
                addHeadRules(rules, blocks, mineable, denied, stats.speed());
                addHeadRules(rules, blocks, extra.mineable().orElseThrow(), otherDenied, stats.secondarySpeed());
                yield new Tool(rules, defaultMiningSpeed, wearPerBlock);
            }
            default -> harvest.bladeMining()
                    ? new Tool(List.of(Tool.Rule.minesAndDrops(BLADE_BLOCKS, 15F), Tool.Rule.deniesDrops(denied),
                    new Tool.Rule(blocks.getOrCreateTag(mineable), Optional.empty(), Optional.of(true))), 1.5F, wearPerBlock)
                    : new Tool(List.of(Tool.Rule.deniesDrops(denied), Tool.Rule.minesAndDrops(mineable, stats.speed())), defaultMiningSpeed, wearPerBlock);
        };
        output.set(DataComponents.TOOL, tool);
        ClassicModifiers.get(output).applyMining(output, kind(), ClassicModifiers.EMPTY);
    }

    int minimumHarvestTier(ItemStack stack, ToolAssemblyStats stats) {
        int tier = HarvestTiers.level(harvest.tagFor(stats.primaryHarvest(), incorrectForDrops()));
        if (kind() == ToolKind.MATTOCK) {
            var secondary = secondaryHead.orElseThrow().incorrectForDrops().orElseThrow();
            int secondTier = HarvestTiers.level(harvest.tagFor(stats.secondaryHarvest(), secondary));
            tier = tier < 0 ? secondTier : secondTier < 0 ? tier : Math.min(tier, secondTier);
        }
        if (tier < 0) return Integer.MAX_VALUE;
        return Math.max(tier, harvestFloor(stack));
    }

    int harvestFloor(ItemStack stack) {
        int level = HarvestFortification.applied(stack);
        var diamond = stack.get(EquipmentContent.DIAMOND_UPGRADE.get());
        var configured = diamondUpgrade().map(DiamondUpgrade.Configuration::raiseHarvestLevel);
        if (diamond != null && configured.orElse(diamond.raiseHarvestLevel())) level = Math.max(level, 3);
        if (ClassicExtras.get(stack).emerald() && configured.orElse(false)) level = Math.max(level, 2);
        return level;
    }

    void applyStats(ItemStack output, ToolAssemblyStats stats, Registry<Block> blocks) {
        applyMining(output, stats, blocks);
        if (attack.classic().isPresent()) output.set(EquipmentContent.CLASSIC_ATTACK.get(), attack.classic().get().fitted(stats));
        else output.remove(EquipmentContent.CLASSIC_ATTACK.get());
        output.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE, new AttributeModifier(Item.BASE_ATTACK_DAMAGE_ID,
                        attack.modifier(stats), AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ATTACK_SPEED, new AttributeModifier(Item.BASE_ATTACK_SPEED_ID,
                        attackSpeed.modifier(stats.attackSpeedMultiplier()), AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                .build());
        if (attackSpeed.materialBased() || attackSpeed.hitInterval().isPresent() || kind().isLauncher()
                || kind() == ToolKind.MATTOCK || kind() == ToolKind.BATTLEAXE)
            EquipmentStatMigration.markCurrent(output);
        ClassicModifiers.get(output).applyAttack(output, kind());
    }

    // DualHarvestTool uses the first matching head's speed and harvest level.
    private static void addHeadRules(List<Tool.Rule> rules, Registry<Block> blocks, TagKey<Block> targets,
                                     TagKey<Block> denied, float speed) {
        var restricted = blocks.getTag(targets).stream().flatMap(HolderSet.Named::stream)
                .filter(block -> block.is(denied)).toList();
        if (!restricted.isEmpty()) rules.add(new Tool.Rule(HolderSet.direct(restricted), Optional.of(0.1F), Optional.of(false)));
        rules.add(Tool.Rule.minesAndDrops(targets, speed));
    }
}
