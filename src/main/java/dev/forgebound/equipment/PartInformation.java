package dev.forgebound.equipment;

import dev.forgebound.api.v1.CoreApi;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialSync;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

public final class PartInformation {
    private static final List<String> ORDER = List.of("durability", "durability_add", "handle_multiplier", "durability_multiplier",
            "mining_speed", "harvest_level", "attack", "attack_speed_multiplier", "draw_ticks", "draw_multiplier",
            "projectile_velocity", "velocity_multiplier", "projectile_damage", "ammo_mass", "accuracy", "break_chance",
            "fragility", "ammo_break_factor", "armor", "armor_toughness", "knockback_resistance");

    private record PreviewKey(java.util.UUID revision, ResourceLocation id, ToolPartDefinition part) {}
    private static final com.google.common.cache.Cache<PreviewKey, Map<ResourceLocation,Integer>> PREVIEWS =
            com.google.common.cache.CacheBuilder.newBuilder().maximumSize(4096).build();
    private static final com.google.common.cache.Cache<UUID,PartUseIndex> USES =
            com.google.common.cache.CacheBuilder.newBuilder().maximumSize(4).build();

    private PartInformation() {}

    public record Evaluation(Map<String, MaterialCatalog.Calculation> stats, Optional<String> unavailable) {}
    public record Core(ResourceLocation material, Evaluation evaluation) {}
    public record Description(Optional<MaterialCatalog.Blocker> blocker, Evaluation evaluation, Optional<Core> core,
                              Map<ResourceLocation, Integer> traits) {}

    public static Evaluation evaluate(MaterialCatalog catalog, ResourceLocation material, ResourceLocation model) {
        try {
            return new Evaluation(catalog.calculate(material, model), Optional.empty());
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return new Evaluation(Map.of(), Optional.ofNullable(exception.getMessage()));
        }
    }

    public static Description describe(ServerPlayer player, ResourceLocation id, ToolPartDefinition definition) {
        var resources = player.server.getResourceManager();
        var catalog = MaterialReload.get(resources);
        var material = definition.material();
        var model = definition.model();
        var core = definition.core().map(insert -> new Core(insert.material(),evaluate(catalog,insert.material(),insert.model())));
        var visible = looseTraits(resources,id,definition);
        return new Description(catalog.blocker(material, model, advancement -> MaterialSync.hasAdvancement(player, advancement)),
                evaluate(catalog, material, model), core, visible);
    }

    static Map<ResourceLocation,Integer> looseTraits(ResourceManager resources,ResourceLocation id,ToolPartDefinition definition) {
        var revision = MaterialReload.revision(resources);
        var key = new PreviewKey(revision,id,definition);
        var uses = partUses(resources);
        return PREVIEWS.asMap().computeIfAbsent(key,ignored->visibleTraits(MaterialReload.traitRules(resources),uses,id,definition));
    }

    static PartUseIndex partUses(ResourceManager resources) {
        return USES.asMap().computeIfAbsent(MaterialReload.revision(resources),
                ignored->new PartUseIndex(MaterialReload.tools(resources).values()));
    }

    static Map<ResourceLocation,Integer> visibleTraits(MaterialTraits rules,PartUseIndex uses,
                                                        ResourceLocation id, ToolPartDefinition definition) {
        var visible = new TreeMap<ResourceLocation,Integer>();
        var bySlots = new HashMap<Set<Integer>,Map<ResourceLocation,Integer>>();
        uses.slots(id,definition).forEach((kind, accepted) -> {
            var levels = bySlots.computeIfAbsent(accepted, slots -> preview(rules,id,definition,slots));
            mergeSupported(rules,kind,levels,visible);
        });
        return Collections.unmodifiableMap(visible);
    }

    private static Map<ResourceLocation,Integer> preview(MaterialTraits rules,ResourceLocation id,
                                                        ToolPartDefinition definition,Set<Integer> slots) {
        var part = new ForgeboundApi.Part(id,definition.role().getSerializedName(),definition.material(),definition.model());
        var insert = definition.core().map(value -> new ForgeboundApi.Part(id,"bolt_core",value.material(),value.model()));
        return rules.preview(part,slots,insert);
    }

    /** Use a single legal slot rather than the union shown for an unfitted part. */
    public static Optional<Map<ResourceLocation,Integer>> fittedTraits(MaterialCatalog catalog, MaterialTraits rules,
            ToolDefinition tool, int slot, ResourceLocation id, ToolPartDefinition definition) {
        if (tool == null || definition == null || slot < 0 || slot >= tool.kind().roles().size()
                || !tool.acceptsPart(id,definition,slot)
                || !EffectiveAssemblyCatalog.allowed(catalog,definition,ignored -> true)) return Optional.empty();
        var result = new TreeMap<ResourceLocation,Integer>();
        mergeSupported(rules,tool.kind(),preview(rules,id,definition,Set.of(slot)),result);
        return Optional.of(Collections.unmodifiableMap(result));
    }

    private static void mergeSupported(MaterialTraits rules, ToolKind kind, Map<ResourceLocation,Integer> levels,
                                       Map<ResourceLocation,Integer> visible) {
        levels.forEach((trait,rank) -> {
            if (EquipmentActions.supports(kind,trait,rules)) visible.merge(trait,rank,Math::max);
        });
    }

    /** Evaluate each available part and slot once, even when many assemblies share it. */
    public static Map<ResourceLocation,Map<ResourceLocation,Integer>> formableMaterialTraits(
            MaterialTraits rules, Map<ResourceLocation,ToolPartDefinition> definitions,
            List<EffectiveAssemblyCatalog.Recipe> assemblies, List<ItemStack> castEquipment) {
        record Position(ResourceLocation id, int slot) {}
        var uses = new HashMap<Position,EnumSet<ToolKind>>();
        for (var assembly : assemblies) {
            for (int slot = 0; slot < assembly.choices().size(); slot++) {
                for (var part : assembly.choices().get(slot)) {
                    uses.computeIfAbsent(new Position(part,slot), ignored -> EnumSet.noneOf(ToolKind.class))
                            .add(assembly.tool().kind());
                }
            }
        }
        for (var equipment : castEquipment) {
            var kind = EquipmentContent.gearKind(equipment);
            if (kind == null) continue;
            var parts = EquipmentContent.gearPartIds(equipment);
            for (int slot = 0; slot < parts.size(); slot++) {
                uses.computeIfAbsent(new Position(parts.get(slot),slot), ignored -> EnumSet.noneOf(ToolKind.class)).add(kind);
            }
        }
        var byMaterial = new HashMap<ResourceLocation,Map<ResourceLocation,Integer>>();
        uses.forEach((position,kinds) -> {
            var part = definitions.get(position.id());
            if (part == null) return;
            var outer = new ForgeboundApi.Part(position.id(),part.role().getSerializedName(),part.material(),part.model());
            var outerTraits = rules.partTraits(outer,position.slot());
            var visible = byMaterial.computeIfAbsent(part.material(),ignored -> new TreeMap<>());
            for (var kind : kinds) mergeSupported(rules,kind,outerTraits,visible);
            if (position.slot() == 0 && kinds.contains(ToolKind.BOLT)) {
                part.core().ifPresent(insert -> {
                    var core = new ForgeboundApi.Part(position.id(),"bolt_core",insert.material(),insert.model());
                    var coreTraits = byMaterial.computeIfAbsent(core.material(),ignored -> new TreeMap<>());
                    mergeSupported(rules,ToolKind.BOLT,rules.partTraits(core,2),coreTraits);
                });
            }
        });
        byMaterial.replaceAll((material, levels) -> Collections.unmodifiableMap(levels));
        return Map.copyOf(byMaterial);
    }

    static List<Component> looseNames(dev.forgebound.material.MaterialTraits rules,ResourceLocation id,
                                       ToolPartDefinition part,Map<ResourceLocation,Integer> ranks) {
        var result = new ArrayList<Component>();
        ranks.forEach((trait,rank)->result.add(traitName(trait,rank,looseColor(rules,id,part,trait))));
        return List.copyOf(result);
    }

    static Integer looseColor(dev.forgebound.material.MaterialTraits rules,ResourceLocation id,
                              ToolPartDefinition part,ResourceLocation trait) {
        var core = part.core().orElse(null);
        if (core != null && !rules.partTraits(new ForgeboundApi.Part(id,part.role().getSerializedName(),part.material(),part.model()),0).containsKey(trait)
                && rules.partTraits(new ForgeboundApi.Part(id,"bolt_core",core.material(),core.model()),2).containsKey(trait)) {
            return TraitColors.material(core.material());
        }
        return TraitColors.material(part.material());
    }

    public static List<Component> lines(Map<String, MaterialCatalog.Calculation> stats) {
        var sorted = new TreeMap<>(stats);
        var lines = new ArrayList<Component>();
        for (String key : ORDER) {
            var value = sorted.remove(key);
            if (value != null) lines.add(stat(key, value.result()));
        }
        sorted.forEach((key, value) -> lines.add(stat(key, value.result())));
        return lines;
    }

    /** List the inputs that matter to this fitted slot, in the same order as the loose part card. */
    static List<Component> fittedLines(Evaluation evaluation,ToolKind kind,ToolPartDefinition.Role role) {
        var stats = evaluation.stats();
        List<String> keys;
        if (kind.isPlateArmor() || kind.isShield()) {
            keys = List.of("durability", "armor", "armor_toughness", "knockback_resistance", "equipment_performance", "block_limit");
        } else if (kind.isRanged()) {
            keys = List.of("durability", "durability_multiplier", "handle_multiplier", "draw_ticks", "draw_multiplier",
                    "projectile_velocity", "velocity_multiplier", "projectile_damage", "ammo_mass", "accuracy", "break_chance", "fragility");
        } else {
            keys = switch (role) {
                case HEAD, PLATE -> List.of("durability", "mining_speed", "harvest_level", "attack", "classic_attack");
                case HANDLE, TOUGH_HANDLE, GRIP, LIMB -> List.of("durability", "durability_add", "handle_multiplier", "attack_speed_multiplier");
                default -> List.of("durability", "durability_add", "handle_multiplier", "durability_multiplier");
            };
        }
        return keys.stream().filter(stats::containsKey).map(key->stat(key,stats.get(key).result())).toList();
    }

    public static Component stat(String key, double value) {
        Object display = switch (key) {
            case "harvest_level", "axe_harvest_level", "shovel_harvest_level" -> harvestTier((int) value);
            case "draw_ticks" -> Component.translatable("tooltip.forgebound.seconds", EquipmentStats.number(value / 20));
            case "accuracy", "break_chance", "fragility", "knockback_resistance" -> EquipmentStats.number(value * 100) + "%";
            default -> key.endsWith("_multiplier") || key.endsWith("_factor")
                    ? EquipmentStats.number(value) + "×" : EquipmentStats.number(value);
        };
        return Component.translatable("guide.forgebound.stat_value",
                Component.translatableWithFallback("guide.forgebound.stat." + key, key.replace('_', ' ')), display);
    }

    static Component harvestTier(int tier) {
        return tier >= 0 && tier <= HarvestTiers.MAX_LEVEL
                ? Component.translatable("tooltip.forgebound.harvest_tier", tier, Component.translatable("tooltip.forgebound.tier." + tier))
                : Component.literal(Integer.toString(tier));
    }

    public static Component trait(dev.forgebound.material.MaterialTraits rules, ResourceLocation id, int level) {
        return trait(rules,id,level,null,null);
    }

    public static Component materialTrait(dev.forgebound.material.MaterialTraits rules,ResourceLocation id,int level,ResourceLocation material) {
        return trait(rules,id,level,null,TraitColors.material(material));
    }

    static Component traitName(ResourceLocation id,int level,Integer materialColor) {
        var name = Component.translatableWithFallback("trait."+id.toLanguageKey(),id.getPath().replace('_',' '));
        return (level <= 1 ? name : Component.translatable("tooltip.forgebound.trait_rank",name,level)).withStyle(TraitColors.style(id,materialColor));
    }

    static Component trait(dev.forgebound.material.MaterialTraits rules,ResourceLocation id,int level,
            @org.jetbrains.annotations.Nullable ToolKind kind,Integer materialColor) {
        return trait(rules,id,level,kind,materialColor,EdibleEquipment.MealBonuses.NONE);
    }

    static Component trait(dev.forgebound.material.MaterialTraits rules,ResourceLocation id,int level,
            @org.jetbrains.annotations.Nullable ToolKind kind,Integer materialColor,EdibleEquipment.MealBonuses meals) {
        return trait(rules,id,level,kind,materialColor,meals,null,0,1);
    }

    static Component equippedTrait(dev.forgebound.material.MaterialTraits rules,ResourceLocation id,int level,
            ToolKind kind,Integer materialColor,EdibleEquipment.MealBonuses meals,ItemStack gear,List<ForgeboundApi.Part> parts) {
        double energyEfficiency = rules.action(id).filter(rule -> rule.kind() == TraitAction.Kind.POWER_PULSE).isPresent()
                ? FluxUpgrade.efficiency(rules,parts) : 1;
        return trait(rules,id,level,kind,materialColor,meals,
                stat -> EquipmentActions.actionStat(rules,gear,parts,id,stat.model(),stat.stat()),
                EquipmentContent.gearPartIds(gear).size(),energyEfficiency);
    }

    private static Component trait(dev.forgebound.material.MaterialTraits rules,ResourceLocation id,int level,
            @org.jetbrains.annotations.Nullable ToolKind kind,Integer materialColor,EdibleEquipment.MealBonuses meals,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models,int partCount,double energyEfficiency) {
        var line = Component.empty().append(traitName(id,level,materialColor)).withStyle(ChatFormatting.GRAY);
        var bonus = rules.statBonus(id, level);
        var triggered = rules.action(id);
        var details = rules.details(id,level);
        if (triggered.isPresent()) {
            var action = triggered.get();
            if (kind == null || EquipmentActions.supportsAction(kind, action)) {
                line.append(" · ").append(actionText(action,level,kind,meals,models,partCount,energyEfficiency));
                action.combat().hitStatus().heldLight()
                        .ifPresent(light -> line.append(" ").append(hitHeldLight(light, Math.min(level, action.levelCap()), models)));
                if (action.equipped().unequipDamage() > 0)
                    line.append(" · ").append(Component.translatable("tooltip.forgebound.unequip_damage",
                            displayNumber(action.equipped().unequipDamage())));
            }
        }
        else if (details.isEmpty()) line.append(Component.translatableWithFallback("trait." + id.toLanguageKey() + ".effect", ""));
        details.forEach(detail -> line.append(" · ").append(detail));
        if (bonus.isPresent()) {
            switch (rules.assemblyMode(id)) {
                case MATCHING_MATERIAL -> line.append(Component.translatable("tooltip.forgebound.matching_material"));
                case DUPLICATE_MATERIAL -> line.append(Component.translatable("tooltip.forgebound.duplicate_material"));
                case FITTED_BOLT_CORE -> line.append(Component.translatable("tooltip.forgebound.fitted_bolt_core"));
                case FULL_SET -> line.append(Component.translatable("tooltip.forgebound.full_material_set"));
                case PRIMARY_MATERIAL -> line.append(Component.translatable("tooltip.forgebound.primary_material"));
                default -> { }
            }
            var stats = bonus.get();
            if (stats.equals(dev.forgebound.material.TraitBonuses.NONE)) line.append(Component.translatable("tooltip.forgebound.trait_stat_inactive"));
            appendBonus(line, "guide.forgebound.stat.durability", stats.durability());
            boolean handheld = kind == null || !kind.isRanged() && !kind.isPlateArmor() && !kind.isShield();
            if (handheld) appendBonus(line, "guide.forgebound.stat.mining_speed", stats.miningSpeed());
            if (handheld || kind.hasReserve()) appendBonus(line, "attribute.name.generic.attack_damage", stats.attack());
            if (handheld || kind == ToolKind.JAVELIN) appendBonus(line, "attribute.name.generic.attack_speed", stats.attackSpeed());
            appendBonus(line, "guide.forgebound.stat.repair_yield", stats.repair());
            appendBonus(line, "tooltip.forgebound.held_movement", stats.heldMovement());
            if (kind == null || kind.isPlateArmor()) appendBonus(line, "tooltip.forgebound.worn_jump", stats.wornJump());
            if (kind == null || kind.isPlateArmor()) {
                points(line,"worn_armor",stats.wornArmor());
                points(line,"worn_health",stats.wornHealth());
                points(line,"worn_oxygen",stats.wornOxygen());
            }
            if (kind == null || kind.isRanged() || kind.isPlateArmor() || kind.isShield() || kind.hasSwordGuard())
                appendBonus(line, "tooltip.forgebound.equipment_performance", stats.performance());
            var equipment = stats.equipment();
            if (equipment.glint()) line.append(" · ").append(Component.translatable("tooltip.forgebound.modifier_glint"));
            if (equipment.suppressMelee()) line.append(" · ").append(Component.translatable("tooltip.forgebound.modifier_suppress_melee"));
            if (equipment.protectedDrop()) line.append(" · ").append(Component.translatable("tooltip.forgebound.protected_drop"));
            if (equipment.unbreakable() && (kind == null || !kind.hasReserve()))
                line.append(" · ").append(Component.translatable("tooltip.forgebound.trait_unbreakable"));
            if (equipment.minimumHarvestLevel() > 0 && (kind == null || HarvestFortification.supports(kind)))
                line.append(" · ").append(Component.translatable("tooltip.forgebound.minimum_harvest_level",
                        harvestTier(equipment.minimumHarvestLevel())));
            if (kind == null || kind.isPlateArmor()) {
                if (equipment.armorToughness() != 0) line.append(" · ").append(stat("armor_toughness", equipment.armorToughness()));
                appendBonus(line, "guide.forgebound.stat.knockback_resistance", equipment.knockbackResistance());
                points(line,"worn_step_height",equipment.stepHeight());
                points(line,"safe_fall_distance",equipment.safeFallDistance());
                if (equipment.piglinNeutral()) line.append(" · ").append(Component.translatable("tooltip.forgebound.piglin_neutral"));
            }
            if (kind == null || kind.isRanged()) appendBonus(line, "guide.forgebound.stat.projectile_velocity", equipment.projectileVelocity());
            points(line,"attack_knockback",equipment.attackKnockback());
        }
        return line;
    }

    private static Component actionText(dev.forgebound.material.TraitAction rule,int rank,
            @org.jetbrains.annotations.Nullable ToolKind kind,EdibleEquipment.MealBonuses meals,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models,int partCount,double energyEfficiency) {
        int level = Math.min(rank, rule.levelCap());
        var condition = Component.translatable("tooltip.forgebound.when." + rule.when().getSerializedName());
        String key = "tooltip.forgebound.action." + rule.kind().getSerializedName();
        var chanceStat = rule.scope().chanceStat();
        boolean genericChance = models == null && chanceStat.isPresent();
        double resolvedProbability = models != null && chanceStat.isPresent()
                ? TriggeredMaterialTraits.resolvedChance(rule,level,models.apply(chanceStat.orElseThrow())) : rule.chance();
        if (models != null && rule.usesPartWeightedReward())
            resolvedProbability = ClassicMaterials.partWeightedProbability(partCount, level, resolvedProbability);
        String chance = displayNumber(resolvedProbability * 100) + "%";
        Object triggerProbability = genericChance ? Component.translatable("tooltip.forgebound.hit_chance_from_material") : chance;
        String seconds = displayNumber(rule.duration() / 20d);
        String amount = displayNumber(rule.amount() * level);
        String percent = displayNumber(rule.amount() * level * 100) + "%";
        var amountStat = rule.scope().amountStat();
        boolean genericAmount = models == null && amountStat.isPresent();
        var combat = rule.combat();
        var area = rule.fittedArea(modelValue(models,rule.scope().areaRadiusStat()),
                modelValue(models,rule.scope().areaTargetsStat()));
        String radius = displayNumber(area.radius());
        int targets = area.targets();
        int intervalTicks = rule.fittedInterval(modelValue(models,rule.scope().intervalStat()));
        var scope = Component.translatable("tooltip.forgebound.scope." + (rule.heldOrWorn() ? "held_or_worn" : "worn"));
        return switch (rule.kind()) {
            case TOOL_INTERACTION -> Component.translatable(key + "." + rule.equipped().toolInteraction().orElseThrow().getSerializedName(), level);
            case AREA_WIDTH, AREA_HEIGHT, AREA_EXPAND -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key,displayNumber(combatAmount(rule,level,models)));
            case INTERACTION_REACH, PICKUP_REACH -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key,displayNumber(combatAmount(rule,level,models)));
            case TREE_FELL, FOLLOW_MINE -> Component.translatable(key);
            case MINING_MODE -> Component.translatable(key, Component.keybind("key.swapOffhand"));
            case BLOCKING -> Component.translatable(key);
            case BLOCK_CAPACITY -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, displayNumber(combatAmount(rule, level, models)));
            case BLOCK_CAPACITY_SCALE -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, displayNumber(combatAmount(rule, level, models) * 100) + "%");
            case COATING_CAPACITY -> coatingCapacityText(key,rule,level,models);
            case COATING_GROWTH -> {
                var coating = coatingName(rule);
                if (unfittedRecovery(rule, models)) yield Component.translatable(key + ".modeled", coating);
                int points = MaterialWearActions.recoveryPoints(rule, level, modelValue(models, rule.scope().amountStat()));
                yield Component.translatable(key, coating, displayNumber(intervalTicks / 20d), triggerProbability, points);
            }
            case REFLECT_WINDOW -> Component.translatable(key,displayNumber(Math.min(dev.forgebound.material.TraitAction.MAX_REFLECT_TICKS,
                    rule.duration() * level) / 20d));
            case KNOCKBACK_BOOST -> Component.translatable(key,displayNumber(Math.min(1,rule.amount()*level)*100)+"%");
            case LANDING_BOUNCE -> {
                String strength = displayNumber(Math.min(1,rule.amount()*level)*100) + "%";
                var landing = rule.scope().landing().orElse(null);
                yield landing == null ? Component.translatable(key,strength)
                        : Component.translatable(key + (landing.preventsFallDamage() ? ".impact_protection" : ".impact"),
                        strength,displayNumber(landing.minimumImpactSpeed()));
            }
            case DODGE_STEP -> Component.translatable(key,condition,triggerProbability);
            case DAMPEN_KNOCKBACK -> Component.translatable(key,chance,displayNumber(rule.equippedAmount(level)*100)+"%");
            case KILL_HEAL -> {
                if (genericAmount) yield Component.translatable(key + ".modeled", triggerProbability);
                var healing = displayNumber(combatAmount(rule, level, models));
                yield chanceStat.isEmpty() && rule.chance() == 1 ? Component.translatable(key, healing)
                        : Component.translatable(key + ".chance", triggerProbability, healing);
            }
            case SEVERING -> Component.translatable(key);
            case ENCHANTMENT -> {
                var enchantment = rule.equipped().enchantment().orElseThrow();
                if (kind != null && kind.isPlateArmor()
                        && enchantment.equals(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH.location()))
                    yield Component.translatable(key + ".worn_silk");
                yield Component.translatable(key, Component.translatableWithFallback(enchantment.toLanguageKey("enchantment"), enchantment.toString()), level);
            }
            case IMMUNITY -> Component.translatable(key,immunityText(rule));
            case SNOW_BOOTS -> Component.translatable(key);
            case WORN_SPEED, WORN_SLOWNESS, ARMOR_POWER -> genericAmount ? Component.translatable(key + ".modeled",condition)
                    : Component.translatable(key,condition,equippedPercent(rule,level,models));
            case SWIM_SPEED, CRITICAL_DAMAGE, ITEM_USE_SPEED, SHORTEN_HARMFUL, CONSUMED_DURATION ->
                    equippedPercentText(key,rule,level,models,genericAmount);
            case DEFENSE_ATTRIBUTE -> equippedPercentText(key + "." + rule.scope().defenseAttribute().orElseThrow().getSerializedName(),
                    rule,level,models,genericAmount);
            case WORN_GRAVITY -> equippedPercentText(rule.when() == TraitAction.When.SUBMERGED_NOT_SNEAKING
                    ? key+".submerged" : key,rule,level,models,genericAmount);
            case PROJECTILE_KNOCKBACK -> {
                String context = kind != null && TraitUpgradeDefinition.Target.HANDHELD.supports(kind) ? key + ".thrown" : key;
                yield genericAmount ? Component.translatable(context + ".modeled")
                        : Component.translatable(context, displayNumber(combatAmount(rule, level, models)));
            }
            case SELF_STATUS, ATTACKER_STATUS -> Component.translatable(effectDurationKey(key,rule,models),condition,
                    Component.translatable(rule.effect().orElseThrow().toLanguageKey("effect")),level,effectDuration(rule,level,models));
            case REFLECT_DAMAGE -> combat.flatReflection().<Component>map(counter -> {
                Object probability = genericChance ? triggerProbability : displayNumber(TriggeredMaterialTraits.resolvedChance(rule,level,
                        modelValue(models,chanceStat))*100)+"%";
                if (models == null && counter.hasModel()) return Component.translatable(key + ".flat.modeled",probability);
                var fitted = counter.fitted(stat -> models == null ? OptionalDouble.empty() : models.apply(stat));
                String minimum = displayNumber(fitted.constant());
                String maximum = displayNumber(fitted.constant() + fitted.random());
                return fitted.wear() == 0
                        ? Component.translatable(key + ".flat_damage", probability, minimum.equals(maximum) ? minimum : minimum + "–" + maximum)
                        : Component.translatable(key + ".flat", probability, minimum, maximum, fitted.wear());
            }).orElseGet(() -> {
                String reflectKey = rule.when() == TraitAction.When.BLOCK ? key + ".block" : key;
                return genericAmount ? Component.translatable(reflectKey + ".modeled")
                        : Component.translatable(reflectKey, displayNumber(combatAmount(rule, level, models) * 100) + "%");
            });
            case BLOCK_DRAIN -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, displayNumber(combatAmount(rule, level, models)));
            case BLOCK_IGNITE -> {
                var duration = effectDuration(rule,level,models);
                var description = combat.targetTag().<Component>map(target -> Component.translatable(
                        effectDurationKey(key + ".target",rule,models),
                        Component.translatableWithFallback(target.toLanguageKey("tag.entity_type"), target.toString()), duration))
                        .orElseGet(() -> Component.translatable(effectDurationKey(key,rule,models), duration));
                yield withTriggerChance(description,rule,triggerProbability);
            }
            case BLOCK_ARROW_REPAIR -> withTriggerChance(genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, displayNumber(combatAmount(rule, level, models))),rule,triggerProbability);
            case BLOCK_PROJECTILE_REFLECT -> {
                var tag = combat.targetTag().orElseThrow();
                var target = Component.translatableWithFallback(tag.toLanguageKey("tag.entity_type"), tag.toString());
                var description = genericAmount ? Component.translatable(key + ".modeled",target)
                        : Component.translatable(key,target,displayNumber(combatAmount(rule,level,models)));
                yield withTriggerChance(description,rule,triggerProbability);
            }
            case SHIELD_RECOVERY -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, displayNumber(combatAmount(rule, level, models) * 100) + "%");
            case UNDYING -> Component.translatable(key,displayNumber(Math.min(1,combatAmount(rule,level,models))*100)+"%",
                    displayNumber(intervalTicks/20d));
            case QUICK_CHARGE, PRECISE_SHOT, ERRATIC_SHOT, SCOPE -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, displayNumber(combatAmount(rule, level, models) * 100) + "%");
            case MULTISHOT -> {
                if (genericAmount) yield rule.scope().ammoMultishot()
                        ? Component.translatable(key + ".ammo.modeled", triggerProbability) : Component.translatable(key + ".modeled");
                int count = Math.min(2, (int)rangedAmount(rule, level, models));
                yield rule.scope().ammoMultishot() ? Component.translatable(key + ".ammo", triggerProbability, count)
                        : Component.translatable(key, 2 * count);
            }
            case IMPALING -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, Math.min(5, (int)rangedAmount(rule, level, models)));
            case FINS -> Component.translatable(kind == null || TraitUpgradeDefinition.Target.HANDHELD.supports(kind)
                    ? key + ".tool" : key);
            case BAREBOW, REDIRECTED -> Component.translatable(key);
            case RETURNING -> rule.levelCap()>1 || kind!=null && !kind.hasReserve()
                    ? Component.translatable(key+".tool",Math.min(4,level)) : Component.translatable(key);
            case CRYSTALSHOT -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, displayNumber(rangedAmount(rule, level, models)));
            case PROJECTILE_STATS -> projectileTuning(rule, key, level, models);
            case PROJECTILE_BOUNCE -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, (int)rangedAmount(rule, level, models));
            case DAMAGE -> Component.translatable(key, condition, percent);
            case CRITICAL_STRIKE -> genericChance ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, chance);
            case SPELL_DAMAGE, POWERED_DAMAGE -> {
                var source = rule.scope().damageStat();
                yield models == null && source.isPresent() ? Component.translatable(key + ".modeled")
                        : Component.translatable(key, displayNumber(TriggeredMaterialTraits.resolvedConditionalDamage(
                                rule, level, modelValue(models, source)) * 100) + "%");
            }
            case SHIELD_PIERCE -> Component.translatable(key,genericChance
                    ? Component.translatable("tooltip.forgebound.action.from_material") : Component.literal(chance));
            case HELD_CHARGE -> {
                var charge = rule.reserve().heldCharge().orElseThrow();
                var rate = models == null && charge.rateStat().isPresent() ? Component.translatable(key + ".from_material")
                        : Component.literal(Integer.toString(StockTraits.chargeRate(modelValue(models,charge.rateStat())
                                .orElse(charge.pointsPerSecond()) * level)));
                var damage = models == null && charge.damageStat().isPresent() ? Component.translatable(key + ".from_material")
                        : Component.literal(displayNumber(StockTraits.chargeMultiplier(modelValue(models,charge.damageStat())
                                .orElse(charge.damageMultiplier()))) + "×");
                yield Component.translatable(key,rate,StockTraits.FULL_CHARGE,damage);
            }
            case MINING -> {
                boolean addsDamage = combat.targetFilter().damageAdjustment().isPresent();
                if (kind != null && kind.isRanged() && addsDamage) yield attackAdjustmentText(rule,level,models);
                var miningStat = rule.scope().miningStat();
                var description = miningStat.isPresent() ? miningModelText(key,condition,rule,level,models,miningStat)
                        : rule.when() == TraitAction.When.LOW_BLAST_RESISTANCE
                        ? Component.translatable(key + ".low_blast_resistance", percent) : Component.translatable(key, condition, percent);
                if (addsDamage) description.append(" ").append(attackAdjustmentText(rule,level,models));
                yield description;
            }
            case AQUATIC_MINING -> aquaticMiningText(key, rule, level, models);
            case MINING_STATUS -> Component.translatable(effectDurationKey(key,rule,models), condition, triggerProbability,
                    Component.translatable(rule.effect().orElseThrow().toLanguageKey("effect")),rule.statusAmplifier(level)+1,
                    effectDuration(rule,level,models));
            case CORROSION_RESISTANCE -> Component.translatable(key, displayNumber(rule.equippedAmount(level)*100)+"%");
            case STATUS -> {
                String effect = rule.effect().orElseThrow().toLanguageKey("effect");
                int weaponBonus = combat.hitStatus().weaponAmplifierBonus();
                int amplifier = rule.statusAmplifier(level) + (kind != null && (kind.isMeleeWeapon() || kind.isSmallAxe()) ? weaponBonus : 0);
                var statusKey = key + (combat.hitStatus().onAttacker() ? ".attacker" : "");
                var description = Component.translatable(effectDurationKey(statusKey,rule,models),
                                triggerProbability,Component.translatable(effect),Math.min(255,amplifier)+1,
                                effectDuration(rule,level,models))
                        .append(Component.translatableWithFallback(effect + ".description", ""));
                if (rule.when() == dev.forgebound.material.TraitAction.When.MELEE_DAMAGE || combat.hitStatus().meleeOnly())
                    description = Component.translatable(key + ".melee",description);
                if (kind == null && weaponBonus > 0) description.append(" ").append(
                        Component.translatable(key+".weapon_bonus",Math.min(255,amplifier+weaponBonus)+1));
                var target = combat.targetTag().orElse(null);
                if (target != null) description = Component.translatable(key + ".target",
                        Component.translatableWithFallback(target.toLanguageKey("tag.entity_type"),target.toString()),description);
                if (combat.hitStatus().freezableTarget()) description = Component.translatable(key + ".freezable",description);
                if (combat.targetFilter().damageAdjustment().isPresent()) description.append(" ").append(attackAdjustmentText(rule,level,models));
                var maxLight = combat.targetFilter().maxTargetLight();
                if (maxLight.isPresent()) description = Component.translatable(key + ".target_light", maxLight.orElseThrow(), description);
                yield description;
            }
            case HEAL -> genericAmount ? Component.translatable(key + ".modeled", triggerProbability)
                    : Component.translatable(key, triggerProbability, displayNumber(combatAmount(rule, level, models)));
            case IGNITE, TELEPORT_WARD -> {
                var line = Component.translatable(effectDurationKey(key,rule,models),triggerProbability,effectDuration(rule,level,models));
                if (combat.targetFilter().damageAdjustment().isPresent()) line.append(" ").append(attackAdjustmentText(rule,level,models));
                yield line;
            }
            case FREEZE, ATTACKER_FREEZE -> freezingText(key,rule,level,triggerProbability,models);
            case PIERCE -> {
                if (genericAmount) yield Component.translatable(key + ".modeled", triggerProbability);
                String ignored = displayNumber(combatAmount(rule, level, models) * 100) + "%";
                yield chanceStat.isEmpty() && rule.chance() == 1 ? Component.translatable(key,ignored)
                        : Component.translatable(key+".chance",triggerProbability,ignored);
            }
            case DAMAGE_ARMOR -> genericAmount ? Component.translatable(key + ".modeled", triggerProbability)
                    : Component.translatable(key, triggerProbability, displayNumber(combatAmount(rule, level, models)));
            case GUARD -> {
                String reduction = displayNumber(Math.min(1, combatAmount(rule, level, models)) * 100) + "%";
                yield switch (rule.when()) {
                    case ATTACKER_HELD_ITEMS -> genericAmount ? Component.translatable(key + ".per_hand.modeled", scope)
                            : Component.translatable(key + ".per_hand", scope, reduction);
                    case BURNING_NON_FIRE -> genericAmount ? Component.translatable(key + ".burning.modeled", scope)
                            : Component.translatable(key + ".burning", scope, reduction);
                    default -> genericAmount ? Component.translatable(key + ".modeled", scope, condition)
                            : Component.translatable(key, scope, condition, reduction);
                };
            }
            case PROTECTION -> genericAmount ? Component.translatable(key + ".modeled", scope, condition)
                    : Component.translatable(key, scope, condition, displayNumber(combatAmount(rule, level, models) * WearerMaterialTraits.PROTECTION_POINTS));
            case WORN_REDUCTION -> {
                var line = Component.empty();
                for (var reduction : rule.scope().wornReductions()) {
                    if (!line.getSiblings().isEmpty()) line.append(" ");
                    var perRank = reduction.amountStat().isPresent() && models == null ? Component.translatable(key + ".from_material")
                            : Component.literal(displayNumber(modelValue(models,reduction.amountStat()).orElse(reduction.amount()) * 100) + "%");
                    line.append(Component.translatable(key + "." + reduction.channel().getSerializedName(),perRank,reduction.maxRanks()));
                }
                yield line;
            }
            case PROTECTION_CAP -> genericAmount ? Component.translatable(key + ".modeled", scope)
                    : Component.translatable(key, scope, displayNumber(combatAmount(rule, level, models) * 100));
            case EVADE -> Component.translatable(key,scope,condition,triggerProbability);
            case KNOCKBACK -> Component.translatable(key,scope,displayNumber(Math.min(1,rule.amount()*level)*100)+"%");
            case HURT_STATUS -> {
                var status = Component.translatable(rule.effect().orElseThrow().toLanguageKey("effect"));
                var duration = effectDuration(rule,level,models);
                var description = rule.when() == dev.forgebound.material.TraitAction.When.BLOCK
                        ? Component.translatable(effectDurationKey(key + ".block",rule,models), status, level, duration)
                        : Component.translatable(effectDurationKey(key,rule,models), scope, condition, status, level, duration);
                yield withTriggerChance(description,rule,triggerProbability);
            }
            case EXTRA_DROPS -> {
                boolean firstStack = rule.scope().itemDrop().filter(TraitAction.ItemDrop::firstExistingStack).isPresent();
                String mode = firstStack ? key + ".first_existing" : key;
                var rewardCondition = kind != null && kind.isRanged() && rule.when() == TraitAction.When.GATHER_OR_KILL
                        ? Component.translatable("tooltip.forgebound.when.kill") : condition;
                if (genericAmount) yield Component.translatable(mode + ".modeled_amount",rewardCondition,triggerProbability);
                long units = (long)combatAmount(rule,level,models);
                yield genericChance ? Component.translatable(mode + ".modeled",rewardCondition,units)
                        : Component.translatable(mode,rewardCondition,chance,units);
            }
            case COPY_DROPS -> genericAmount ? Component.translatable(key + ".modeled_amount",condition,triggerProbability)
                    : Component.translatable(key,condition,triggerProbability,(long)combatAmount(rule,level,models));
            case NUGGET -> {
                var reward = rule.scope().nugget().orElse(null);
                if (reward == null) yield Component.translatable(key,condition,triggerProbability,amount);
                var mining = reward.oreFamily().map(family -> Component.translatable(key + ".family",
                        Component.translatableWithFallback("tag.block.c.ores." + family.replace('/','.'),family.replace('_',' '))))
                        .orElse(condition);
                var units = reward.countStat().isEmpty() ? Component.literal(amount)
                        : models == null ? Component.translatable(key + ".material_yield")
                        : Component.literal(Long.toString(MaterialRewardTraits.modeledNuggetCount(
                                modelValue(models,reward.countStat()).orElse(rule.amount()),level)));
                var description = Component.translatable(key + ".configured",mining,triggerProbability,units);
                reward.resultItem().flatMap(BuiltInRegistries.ITEM::getOptional).ifPresent(item -> description.append(" ")
                        .append(Component.translatable(key + ".result",item.getDefaultInstance().getHoverName())));
                yield description;
            }
            case EXPERIENCE -> {
                var text = genericAmount ? Component.translatable(key + ".modeled_amount",condition,triggerProbability)
                        : Component.translatable(key,condition,triggerProbability,displayNumber(combatAmount(rule,level,models)*100)+"%");
                rule.scope().emptyExperience().ifPresent(empty -> {
                    var emptyChance = displayNumber(empty.chance()*100)+"%";
                    var line = models == null && empty.pointsStat().isPresent()
                            ? Component.translatable(key + ".empty.modeled_amount",emptyChance)
                            : Component.translatable(key + ".empty",emptyChance,empty.fittedPoints(level,modelValue(models,empty.pointsStat())));
                    text.append(" ").append(line);
                });
                yield text;
            }
            case SMELT -> {
                var line = Component.translatable(key + switch (rule.when()) {
                    case ORE -> ".ore";
                    case BLOCK_OR_KILL -> ".block_or_kill";
                    default -> "";
                }, chance);
                if (level > 1 && rule.amount() > 0) {
                    line.append(" ").append(Component.translatable(key + ".extra", level - 1, displayNumber(rule.amount() * 100)));
                }
                yield line;
            }
            case KILL_DROP -> {
                var item = Component.translatable(rule.combat().rewardItem().orElseThrow().toLanguageKey("item"));
                yield genericAmount ? Component.translatable(key + ".modeled_amount",triggerProbability,item)
                        : Component.translatable(key,triggerProbability,(long)combatAmount(rule,level,models),item);
            }
            case ITEM_DROP -> {
                var item = Component.translatable(rule.combat().rewardItem().orElseThrow().toLanguageKey("item"));
                if (genericAmount) yield rule.usesPartWeightedReward()
                        ? Component.translatable(key + ".weighted.modeled_amount",condition,triggerProbability,item)
                        : Component.translatable(key + ".modeled_amount",condition,triggerProbability,item);
                long units = (long)combatAmount(rule,level,models);
                if (rule.usesPartWeightedReward() && models == null) {
                    yield genericChance ? Component.translatable(key + ".weighted.modeled", condition, units, item)
                            : Component.translatable(key + ".weighted", condition, chance, units, item);
                }
                yield Component.translatable(key, condition, triggerProbability, units, item);
            }
            case SPAWN_SLIME -> {
                var entity = Component.translatable(rule.combat().rewardEntity().orElseThrow().toLanguageKey("entity"));
                if (genericChance) yield Component.translatable(key + ".modeled", condition, entity);
                yield Component.translatable(models == null ? key : key + ".equipped", condition, entity, chance);
            }
            case SAVE_WEAR -> rule.scope().extraWearChance() > 0
                    ? Component.translatable(key + ".variable", triggerProbability, displayNumber(rule.scope().extraWearChance() * 100) + "%")
                    : Component.translatable(wearDescription(key, rule, kind), triggerProbability);
            case WET_WEAR_SAVING -> {
                var source = rule.equipped().maintenance().wetWearStat();
                yield models == null && source.isPresent() ? Component.translatable(key + ".modeled")
                        : Component.translatable(key,Math.round(Math.max(0,modelValue(models,source).orElse(rule.amount()))));
            }
            case MAGNETIC_PULL -> magneticText(key,rule.scope().magneticPull().orElseThrow(),level,models);
            case BLOCK_INSPECTION -> Component.translatable(key);
            case DURABILITY_PROTECTION -> Component.translatable("tooltip.forgebound.trait_unbreakable");
            case WEAR_CURVE -> {
                double curve = rule.equipped().maintenance().wearCurve().orElseThrow();
                yield Component.translatable(key + (curve > 0 ? ".mining" : curve < 0 ? ".melee" : ""));
            }
            case REDUCE_WEAR -> {
                var wet = rule.scope().wetWear().orElse(null);
                Object probability = chanceStat.isPresent() ? triggerProbability : displayNumber(rule.equippedAmount(level)*100)+"%";
                if (wet != null) yield Component.translatable(key+".water_levels",probability,
                        displayNumber(Math.min(1,wet.wading()*level)*100)+"%",displayNumber(Math.min(1,wet.rain()*level)*100)+"%");
                if (rule.when() == TraitAction.When.WORN_DURABILITY) yield Component.translatable(key + ".worn_durability", probability);
                yield Component.translatable(rule.when() == TraitAction.When.WET ? key+".wet" : wearDescription(key,rule,kind),probability);
            }
            case SHARE_DURABILITY -> Component.translatable(key, displayNumber(rule.amount() + level - 1));
            case WEAR_LIMIT -> Component.translatable(key,(int)rule.amount());
            case REPAIR_MATERIAL -> rule.equipped().repairItem().<Component>map(item -> Component.translatable(key + ".item",
                    Component.translatable(item.toLanguageKey("item")),(int)rule.amount())).orElseGet(() -> Component.translatable(key,(int)rule.amount()));
            case EDIBLE_STOCK -> edibleText(key,meals.apply(rule.equipped().meal().orElseThrow()),level,kind);
            case FOOD_NUTRITION, FOOD_SATURATION -> Component.translatable(key,amount);
            case AUTO_LIGHT -> Component.translatable(rule.when() == dev.forgebound.material.TraitAction.When.WORN ? key+".worn" : key,amount);
            case PROJECTILE_LIGHT -> Component.translatable(key,amount);
            case BLAST_MINING -> Component.translatable(key,displayNumber(Math.min(1,rule.chance()*level)*100)+"%");
            case LOOT_LUCK -> genericAmount ? Component.translatable(key+".modeled")
                    : Component.translatable(key + (kind != null && kind.isPlateArmor() ? ".worn" : ""),
                    (int)combatAmount(rule,level,models));
            case PART_SLOTS -> {
                var maintenance = rule.equipped().maintenance();
                int parts = kind == null ? maintenance.partsPerSlot() : maintenance.partsPerSlot(kind.roles().size());
                var description = parts == 1 ? Component.translatable(key,(int)rule.amount())
                        : Component.translatable(key+".grouped",parts,(int)rule.amount());
                if (kind == null) maintenance.twoPartEquipment().filter(count -> count != parts).ifPresent(count ->
                        description.append(" ").append(Component.translatable(key+".two_part",count,(int)rule.amount())));
                maintenance.fullSetSlots().ifPresent(total ->
                        description.append(" ").append(Component.translatable(key+".full_set",total)));
                if (maintenance.twoPartHeadBonus() > 0)
                    description.append(" ").append(Component.translatable(key+".two_part_head",maintenance.twoPartHeadBonus()));
                yield description;
            }
            case LOW_WEAR_STATUS -> Component.translatable(key,displayNumber(rule.threshold()*100)+"%",
                    Component.translatable(rule.effect().orElseThrow().toLanguageKey("effect")),level,seconds);
            case MINED_REPAIR -> {
                var tag = rule.scope().minedBlockTag().orElseThrow();
                var block = Component.translatableWithFallback(tag.toLanguageKey("tag.block"),tag.toString());
                yield genericAmount ? Component.translatable(key + ".modeled_amount",block,triggerProbability)
                        : Component.translatable(key,block,triggerProbability,(int)combatAmount(rule,level,models));
            }
            case SUPPLIED_REPAIR -> supplyRepairText(key,rule.equipped().maintenance().repairSupply().orElseThrow(),level,models);
            case REPAIR_TICK -> {
                var maintenance = rule.equipped().maintenance();
                var repairCondition = rule.when() == TraitAction.When.ALWAYS
                        ? Component.translatable(key+(maintenance.repairOnlyWhenIdle() ? ".idle" : ".passive")) : condition;
                String placementKey = key + (maintenance.repairInInventory() ? ".inventory" : "");
                int points = MaterialWearActions.recoveryPoints(rule, level, modelValue(models, rule.scope().amountStat()));
                var description = unfittedRecovery(rule, models) ? Component.translatable(placementKey + ".modeled", repairCondition)
                        : Component.translatable(placementKey, repairCondition, displayNumber(intervalTicks / 20d), points);
                if (maintenance.repairOnlyWhenIdle() && rule.when() != TraitAction.When.ALWAYS)
                    description.append(" ").append(Component.translatable(key+".idle_requirement"));
                if (genericChance || resolvedProbability < 1) description.append(" ").append(Component.translatable(key+".chance",triggerProbability));
                maintenance.repairPayment().ifPresent(payment -> description.append(" ").append(repairPaymentText(key, payment, models)));
                yield description;
            }
            case MINING_STREAK -> rule.scope().countMinedBlocks()
                    ? Component.translatable(key + ".blocks",percent,rule.equipped().miningSteps(),displayNumber(MiningStreak.GRACE_TICKS/20d))
                    : Component.translatable(key,displayNumber(rule.interval()/20d),percent,
                    rule.equipped().miningSteps(),displayNumber(MiningStreak.GRACE_TICKS/20d));
            case MOSS_XP -> Component.translatable(key,rule.mossCapacity(level,modelValue(models,rule.reserve().capacityStat())),
                    displayNumber(intervalTicks/20d),MaterialWearActions.recoveryPoints(rule,level,modelValue(models,rule.scope().amountStat())));
            case TARGET_DAMAGE -> {
                if (combat.targetFilter().damageAdjustment().isPresent()) yield attackAdjustmentText(rule,level,models);
                double fittedAmount = combatAmount(rule,level,models);
                String fittedPercent = displayNumber(fittedAmount*100)+"%";
                String lineKey = switch (rule.when()) {
                    case PROJECTILE_SUBMERGED -> key + ".submerged";
                    case FIRE_IMMUNE_TARGET -> key + ".fire_immune";
                    case UNARMORED_TARGET -> key + ".unarmored";
                    case FULL_HEALTH_TARGET -> key + ".full_health";
                    default -> key;
                };
                var tag = combat.targetTag().orElse(null);
                var filter = combat.targetFilter();
                var description = genericAmount ? Component.translatable(key + ".modeled_amount",condition)
                        : rule.when() == TraitAction.When.FIRE_VULNERABLE_TARGET ? Component.translatable(key + ".fire_vulnerable",displayNumber(fittedAmount))
                        : rule.when() == TraitAction.When.ARMOR_COVERAGE ? Component.translatable(key + ".armored",
                                displayNumber(fittedAmount),displayNumber(fittedAmount*.5))
                        : !filter.namespaces().isEmpty() ? Component.translatable(lineKey.equals(key) ? key + ".namespaces" : lineKey + ".tag",
                        net.minecraft.network.chat.ComponentUtils.formatList(filter.namespaces(),
                                name -> Component.translatableWithFallback("mod."+name,name)),fittedPercent)
                        : tag == null ? Component.translatable(lineKey.equals(key) ? key + ".any" : lineKey,fittedPercent)
                        : Component.translatable(lineKey.equals(key) ? key : lineKey + ".tag",
                                Component.translatableWithFallback(tag.toLanguageKey("tag.entity_type"),tag.toString()),fittedPercent);
                if (genericAmount && tag != null) description.append(" ").append(Component.translatable(key+".only_target",
                        Component.translatableWithFallback(tag.toLanguageKey("tag.entity_type"),tag.toString())));
                if (genericAmount && !filter.namespaces().isEmpty()) description.append(" ").append(Component.translatable(key+".only_target",
                        net.minecraft.network.chat.ComponentUtils.formatList(filter.namespaces(),
                                name -> Component.translatableWithFallback("mod."+name,name))));
                filter.excludedTag().ifPresent(excluded -> description.append(" ").append(Component.translatable(key+".excluded",
                        Component.translatableWithFallback(excluded.toLanguageKey("tag.entity_type"),excluded.getPath().replace('_',' ')))));
                describeAttackerBlock(description,filter);
                if (filter.meleeOnly()) description.append(" ").append(Component.translatable(key+".melee_only"));
                yield description;
            }
            case DIRECT_DAMAGE -> genericAmount ? Component.translatable(key + ".modeled")
                    : Component.translatable(key, displayNumber(combatAmount(rule, level, models)));
            case STORE_ENERGY, INVENTORY_CHARGE -> Component.translatable(key,amount);
            case CHANCE_DAMAGE -> rule.scope().fixedStrikeDamage()
                    ? Component.translatable(key + ".fixed", chance, amount) : Component.translatable(key, chance, percent);
            case BLOOD_DAMAGE -> Component.translatable(key,displayNumber(combat.health()*level),percent);
            case DRAIN_HEALTH -> {
                String cap = displayNumber(combat.health() * level);
                var line = genericAmount ? Component.translatable(key + ".modeled", triggerProbability, cap)
                        : Component.translatable(key, triggerProbability, displayNumber(combatAmount(rule, level, models) * 100) + "%", cap);
                int wear = Math.min(64,combat.drain().wearPerLevel()*level);
                if (wear>0) line.append(" ").append(Component.translatable(key+".wear",wear));
                if (combat.drain().meleeCritical()) line.append(" ").append(Component.translatable(key+".critical"));
                yield line;
            }
            case AREA_PUSH, AREA_DAMAGE, CHAIN_DAMAGE -> Component.translatable(key,chance,radius,targets,amount);
            case SPREAD_EFFECTS -> Component.translatable(key,chance,radius,targets,seconds);
            case COPY_HARMFUL -> rule.duration() == 0 ? Component.translatable(key + ".remaining",chance)
                    : Component.translatable(key,chance,seconds);
            case TRANSFER_FIRE -> Component.translatable(key,chance,seconds);
            case STEAL_AIR -> Component.translatable(key,chance,displayNumber(Math.min(300,rule.amount()*level)));
            case AREA_STATUS -> Component.translatable(effectDurationKey(key,rule,models),chance,
                    Component.translatable(rule.effect().orElseThrow().toLanguageKey("effect")),level,effectDuration(rule,level,models),radius,targets);
            case POWER_PULSE -> Component.translatable(models == null ? key+".base" : key,radius,targets,amount,
                    FluxUpgrade.pulseCost(rule,level,energyEfficiency));
            case COMBO_DAMAGE, COMBO_SPEED -> {
                String description = rule.scope().targetStreak() ? key + ".target" : key;
                if (rule.scope().fixedStrikeDamage()) description += ".fixed";
                var line = Component.translatable(description, displayNumber(combat.window() / 20d), combat.hits(),
                        rule.scope().fixedStrikeDamage() ? amount : percent);
                if (rule.scope().wearEveryHits() > 0) {
                    line.append(" ").append(Component.translatable(key + ".wear_every_hits", rule.scope().wearEveryHits()));
                }
                yield line;
            }
            case CHARGE_STRIKE -> Component.translatable(key,combat.hits(),percent);
            case CHARGE_RUSH -> Component.translatable(key,combat.hits(),percent,displayNumber(combat.window()/20d));
            case CHARGE_ARC -> Component.translatable(key,combat.hits(),radius,targets,amount);
            case CONTEXT_STATS -> contextual(rule,kind,level,models);
            case CLEANSE -> Component.translatable(key,(int)combatAmount(rule,level,models),displayNumber(intervalTicks/20d));
            case HELD_LIGHT -> {
                int brightness = HeldMaterialLight.lightLevel(rule.equippedAmount(level));
                yield rule.when() == TraitAction.When.WORN ? Component.translatable(key + ".helmet", brightness)
                        : Component.translatable(key, condition, brightness);
            }
            case RADIANCE -> Component.translatable(key,displayNumber(rule.equippedAmount(level)),displayNumber(rule.equipped().burnTicks()/20d));
            case IGNORE_HASTE -> Component.translatable(key);
            case DODGE_ONCE -> Component.translatable(key,scope,condition,displayNumber(intervalTicks/20d));
            case SOUL_COLLECT -> rule.reserve().repairBatch() > 0
                    ? Component.translatable(key + ".automatic", amount, rule.reserve().capacity(),
                            rule.reserve().repairBatch(), rule.reserve().repairPoints() * level)
                    : Component.translatable(key+(rule.reserve().repairPoints()>0?".repair":".store"),
                            amount,rule.reserve().capacity(),rule.reserve().repairPoints()*level);
            case DEATH_XP -> Component.translatable(key,scope,displayNumber(Math.min(1,rule.amount()*level)*100)+"%");
            case ENERGY_CAPACITY -> models == null && rule.scope().amountStat().isPresent() ? Component.translatable(key+".modeled")
                    : Component.translatable(key,displayNumber(Math.min(8,rule.energyCapacityBoost(level,modelValue(models,rule.scope().amountStat())))*100)+"%");
            case ENERGY_RESERVE -> models == null && rule.reserve().capacityStat().isPresent() ? Component.translatable(key+".modeled")
                    : Component.translatable(key,rule.energyReserve(level,modelValue(models,rule.reserve().capacityStat())));
            case COOLING -> {
                if (unfittedRecovery(rule, models)) yield Component.translatable(key + ".modeled");
                double fraction = MaterialWearActions.recoveryFraction(rule, level, modelValue(models, rule.scope().amountStat()));
                yield Component.translatable(key, displayNumber(intervalTicks / 20d), displayNumber(fraction * 100) + "%");
            }
            case CONSUMPTION_COPY -> Component.translatable(key,chance);
            case PROJECTILE_DEFLECT -> Component.translatable(key,scope,triggerProbability);
            case REFLECT_KNOCKBACK -> {
                var block = rule.when() == TraitAction.When.BLOCK;
                if (genericAmount) yield block ? Component.translatable(key + ".block.modeled",triggerProbability)
                        : Component.translatable(key + ".modeled",scope,triggerProbability);
                double force = combatAmount(rule,level,models);
                if (block) yield Component.translatable(key + ".block",triggerProbability,displayNumber(force));
                var value = displayNumber(force*100)+"%";
                yield !genericChance && resolvedProbability == 1 ? Component.translatable(key,scope,value)
                        : Component.translatable(key + ".chance",scope,triggerProbability,value);
            }
            case HIT_VARIANT, STATUS_BUNDLE -> {
                var effects = Component.empty();
                for (var variant : rule.variants()) {
                    if (effects.getSiblings().size() > 0) effects.append(" / ");
                    var variantKey = "tooltip.forgebound.variant."+variant.impact().getSerializedName();
                    effects.append(variant.effect().map(effect->Component.translatable(variantKey,Component.translatable(effect.toLanguageKey("effect")),
                            displayNumber(variant.duration()/20d))).orElseGet(()->Component.translatable(variantKey,
                            displayNumber(Math.min(32,variant.amount()*level)),displayNumber(variant.duration()/20d))));
                }
                if (rule.kind() == dev.forgebound.material.TraitAction.Kind.STATUS_BUNDLE)
                    yield Component.translatable(rule.when() == dev.forgebound.material.TraitAction.When.MELEE_DAMAGE
                            ? key + ".melee" : key, chance, effects);
                if (rule.variants().size()==1 && rule.when() == dev.forgebound.material.TraitAction.When.ALWAYS)
                    yield Component.translatable(key+".single",chance,effects);
                yield rule.when() == dev.forgebound.material.TraitAction.When.THUNDER_OPEN_SKY
                        ? Component.translatable(key + ".thunder_open_sky", chance, effects) : Component.translatable(key,chance,effects);
            }
            case SHEAR_RECOLOR -> {
                var palette = rule.combat().shearedWoolPalette().orElseThrow();
                yield Component.translatable(key, Component.translatableWithFallback(palette.toLanguageKey("tag.item"), palette.toString()));
            }
            case VOID_PULL -> Component.translatable(key,chance,displayNumber(Math.min(1,rule.amount()*level)));
            case HELD_STATUS -> Component.translatable(key + (rule.when() == dev.forgebound.material.TraitAction.When.MAIN_HAND ? ".main_hand" : ""),
                    Component.translatable(rule.effect().orElseThrow().toLanguageKey("effect")),level);
            case WORN_STATUS -> Component.translatable(key,Component.translatable(rule.effect().orElseThrow().toLanguageKey("effect")),condition);
            case HOTBAR_RETENTION -> Component.translatable(key);
            case BACKPACK_RETENTION -> Component.translatable(key,(int)rule.equippedAmount(level));
            case BULK_QUIVER, TRICK_QUIVER, EQUIPMENT_POCKETS -> Component.translatable(key,
                    Math.min(rule.kind() == dev.forgebound.material.TraitAction.Kind.EQUIPMENT_POCKETS ? 36 : 9,(int)(rule.amount()*level)));
            case SLEEVES, TOOL_BELT -> Component.translatable(key,Math.min(9,(int)(rule.amount()*level)));
            case SHIELD_STRAP -> Component.translatable(key,Math.min(4,(int)(rule.amount()*level)));
            case AIR_JUMPS -> Component.translatable(key,Math.min(3,(int)(rule.amount()*level)));
            case WATER_WALK, GLIDING_WINGS -> Component.translatable(key);
            case FEATHER_DESCENT -> Component.translatable(key,displayNumber(rule.amount()));
            case GROUND_JUMP -> Component.translatable(key,displayNumber(Math.min(TraitAction.MAX_GROUND_JUMP_BONUS,rule.equippedAmount(level))));
            case WAR_CHARGE -> Component.translatable(key,rule.reserve().capacity(),percent);
            case OLYMPIC -> Component.translatable(key,displayNumber(Math.min(1,rule.chance()*level)*100)+"%");
            case SINISTRAL -> Component.translatable(key);
            case FLUID_CAPACITY -> models == null && rule.reserve().capacityStat().isPresent() ? Component.translatable(key+".modeled")
                    : Component.translatable(key,rule.fluidCapacity(level,modelValue(models,rule.reserve().capacityStat())));
            case BUCKETING -> Component.translatable(key);
            case SLURPING -> Component.translatable(key,Component.keybind("key.forgebound.helmet_interaction"),
                    fluidDose(rule,models));
            case SPILLING, WETTING, BURSTING -> Component.translatable(key,fluidDose(rule,models),chance);
            case SPLASHING -> Component.translatable(key,fluidDose(rule,models));
            case TILL_RESULT -> Component.translatable(key,Component.translatable(rule.scope().tilledBlock().orElseThrow().toLanguageKey("block")));
            case FIREBREATH -> Component.translatable(key,Component.keybind("key.forgebound.helmet_interaction"),
                    fluidDose(rule,models),displayNumber(rule.combat().radius()));
            case FIRE_TRAIL, SNOW_TRAIL -> Component.translatable(key);
            case FISHING -> genericAmount ? Component.translatable(key+".modeled")
                    : Component.translatable(key,displayNumber(combatAmount(rule,level,models)));
            case FISHING_COLLECTION -> Component.translatable(key);
            case SMASHING -> Component.translatable(key,fluidDose(rule,models));
            case FIREPRIMER -> Component.translatable(key,(int)rule.equippedAmount(level));
            case FLINGING, SPRINGING, BONKING, DRILL_ATTACK, SPITTING, WARPING ->
                    chargeText(key,rule,level,amount,models);
            case PARRYING -> Component.translatable(key,displayNumber(Math.min(40,rule.duration()*level)/20d));
            case TOOL_POUCH -> Component.translatable(key,Math.min(9,(int)rule.equippedAmount(level)),
                    Component.keybind("key.forgebound.held_equipment"));
            case PORTABLE_CRAFTING -> Component.translatable(key,Component.keybind("key.forgebound.held_equipment"),
                    (int)rule.amount());
            case HELMET_MAP, HELMET_DISPLAY -> Component.translatable(key,Math.min(3,(int)rule.equippedAmount(level)),
                    Component.keybind("key.forgebound.helmet_interaction"));
            case NEARSIGHTED, FARSIGHTED -> Component.translatable(key,displayNumber(Math.min(.5,rule.equippedAmount(level))*100)+"%");
            case HELMET_ZOOM -> Component.translatable(key,
                    Component.keybind("key.forgebound.helmet_interaction"),
                    displayNumber(Math.min(.75,rule.equippedAmount(level))*100)+"%");
            case DUAL_WIELDING -> Component.translatable(key,displayNumber(Math.min(.9,rule.equippedAmount(level))*100)+"%");
            case UNARMED_OFFHAND -> Component.translatable(key,displayNumber(rule.duration()/20d));
            case THROWING, BALLISTA -> {
                var text = rule.kind() == dev.forgebound.material.TraitAction.Kind.THROWING
                        ? Component.translatable(key,Component.keybind("key.forgebound.held_equipment"))
                        : Component.translatable(key);
                int ticks = rule.equipped().throwHarvestTicks();
                if (ticks>0) text.append(" ").append(Component.translatable("tooltip.forgebound.throw_harvest",displayNumber(ticks/20d)));
                yield text;
            }
            case GEAR_SMELTING -> Component.translatable(key,(int)rule.amount());
            case GEAR_MELTING -> Component.translatable(key);
            case GRAPPLE -> genericAmount ? Component.translatable(key+".modeled")
                    : Component.translatable(key,displayNumber(combatAmount(rule,level,models)));
            case SLIME_MAGAZINE -> Component.translatable(key,Math.min(3,(int)rule.equippedAmount(level)),
                    Component.keybind("key.forgebound.held_equipment"));
            case SLIME_LAUNCHER -> Component.translatable(key);
            case DISPLACE -> Component.translatable(key,chance,displayNumber(Math.min(12,rule.amount()*level)));
            case ATTACKER_DISPLACE -> genericAmount ? Component.translatable(key + ".modeled",triggerProbability)
                    : Component.translatable(key,triggerProbability,displayNumber(combatAmount(rule,level,models)));
            case REACTIVE_BLAST -> genericAmount ? Component.translatable(key + ".modeled",scope,triggerProbability,radius,targets)
                    : Component.translatable(key,scope,triggerProbability,radius,targets,displayNumber(combatAmount(rule,level,models)));
            case AURA -> {
                var aura = rule.aura().orElseThrow();
                yield Component.translatable(key+"."+aura.effect().getSerializedName(),radius,targets,
                        displayNumber(intervalTicks/20d),displayNumber(combatAmount(rule,level,models)));
            }
            case BUILD_SPEED, ENCHANT_LEVEL -> Component.translatable(key,Math.min(3,(int)rule.amount()*level));
            case LAVA_MINING, CRIT_WARNING -> Component.translatable(key);
            case LUCK -> genericAmount ? Component.translatable(key+".modeled")
                    : Component.translatable(key,displayNumber(combatAmount(rule,level,models)*100)+"%");
            case STAT_SHIFT, STAT_FLUCTUATION -> Component.translatable(key,displayNumber(rule.equippedAmount(level)*100)+"%",
                    displayNumber(rule.interval()/20d));
            case TELEPORT -> Component.translatable(key,displayNumber(Math.min(12,rule.amount()*level)),displayNumber(rule.interval()/20d));
            case METEOR -> Component.translatable(key,chance,displayNumber(rule.duration()/20d),radius,targets,amount);
            case MOMENTUM -> Component.translatable(key,displayNumber(rule.movement().orElseThrow().distance()),
                    displayNumber(rule.movement().orElseThrow().settleTicks()/20d),radius,targets,amount,displayNumber(intervalTicks/20d));
        };
    }

    private static Component freezingText(String key,TraitAction rule,int rank,Object triggerProbability,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        var counter = rule.kind() == dev.forgebound.material.TraitAction.Kind.ATTACKER_FREEZE;
        Object probability = counter && rule.scope().chanceStat().isEmpty()
                ? displayNumber(rule.counterFreezeChance(rank)*100)+"%" : triggerProbability;
        if (rule.when() == dev.forgebound.material.TraitAction.When.BLOCK) key += ".block";
        var source = rule.combat().hitStatus().durationStat();
        Object duration;
        if (models == null && source.isPresent()) {
            duration = Component.translatable("tooltip.forgebound.freeze_duration_from_material");
        } else {
            int minimum = TriggeredMaterialTraits.resolvedDuration(rule,rank,modelValue(models,source));
            int maximum = rule.freezeDurationUpperBound(minimum);
            duration = maximum == minimum ? displayNumber(minimum/20d) : displayNumber(minimum/20d) + "–" + displayNumber(maximum/20d);
        }
        var description = Component.translatable(effectDurationKey(key,rule,models),probability,duration);
        int durability = rule.combat().freezing().durability();
        if (durability > 0) description.append(" ").append(Component.translatable("tooltip.forgebound.action.attacker_freeze.wear",durability));
        return description;
    }

    private static Component edibleText(String key,dev.forgebound.material.TraitAction.Meal meal,int level,
                                        @org.jetbrains.annotations.Nullable ToolKind kind) {
        double chance = meal.counterChance(level);
        boolean worn = chance > 0 && (kind == null || kind.isPlateArmor());
        var description = worn
                ? Component.translatable(key+".worn",displayNumber(chance*100)+"%",meal.nutrition(),meal.wear())
                : Component.translatable(key,meal.nutrition(),meal.wear());
        description.append(" ").append(Component.translatable(key+".saturation",
                displayNumber(2 * meal.nutrition() * meal.saturation())));
        meal.clearEffect().ifPresent(effect -> description.append(" ").append(Component.translatable(key+".cure",
                Component.translatable(effect.toLanguageKey("effect")))));
        if (meal.cureHarmful()) description.append(" ").append(Component.translatable(key+".cure_harmful"));
        return description;
    }

    private static Component projectileTuning(TraitAction rule, String key, int level,
                                               @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        var values = rule.equipped().projectile().orElseThrow();
        var computed = RangedTraitEffects.projectileAmounts(values, level,
                models == null ? stat -> OptionalDouble.empty() : models);
        var lines = new java.util.ArrayList<Component>(5);
        if (models == null && values.velocityStat().isPresent()) lines.add(Component.translatable(key + ".velocity.modeled"));
        else if (computed.velocity() != 0)
            lines.add(Component.translatable(key + ".velocity", signedNumber(Math.clamp(computed.velocity(), -.75, 2) * 100) + "%"));
        if (models == null && values.spreadStat().isPresent()) lines.add(Component.translatable(key + ".spread.modeled"));
        else if (computed.spread() != 0)
            lines.add(Component.translatable(key + ".spread", signedNumber(Math.clamp(computed.spread(), -.95, 3) * 100) + "%"));
        if (models == null && values.damageStat().isPresent()) lines.add(Component.translatable(key + ".damage.modeled"));
        else if (computed.damage() > 0)
            lines.add(Component.translatable(key + ".damage", signedNumber(Math.min(16, computed.damage()))));
        if (values.fuseTicks() > 0)
            lines.add(Component.translatable(key + ".fuse",displayNumber(values.fuseTicks()/20d)));
        if (values.shooterDamage() > 0)
            lines.add(Component.translatable(key + ".shooter_damage",displayNumber(Math.min(8,values.shooterDamage()*level))));
        if (lines.isEmpty()) return Component.translatable(key + ".inactive");
        var text = Component.empty();
        for (var line : lines) {
            if (!text.getSiblings().isEmpty()) text.append(" · ");
            text.append(line);
        }
        return text;
    }

    private static String signedNumber(double value) {
        return (value > 0 ? "+" : "") + displayNumber(value);
    }

    private static Component immunityText(dev.forgebound.material.TraitAction rule) {
        if (rule.effect().isPresent()) return Component.translatable(rule.effect().orElseThrow().toLanguageKey("effect"));
        var result = Component.empty();
        new java.util.TreeMap<>(rule.equipped().immunityLimits()).forEach((effect,rank) -> {
            if (!result.getSiblings().isEmpty()) result.append(Component.translatable("tooltip.forgebound.channel_separator"));
            result.append(Component.translatable("tooltip.forgebound.immunity_rank",Component.translatable(effect.toLanguageKey("effect")),rank));
        });
        return result;
    }

    private static Component coatingCapacityText(String key,TraitAction rule,int level,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        var text = models == null && rule.scope().amountStat().isPresent() ? Component.translatable(key+".modeled",coatingName(rule))
                : Component.translatable(key,coatingName(rule),displayNumber(rule.coatingCapacity(level,modelValue(models,rule.scope().amountStat()))));
        rule.equipped().coatingCharge().ifPresent(charge -> {
            var tag = charge.damageTag();
            var source = Component.translatableWithFallback("tooltip.forgebound.damage_tag."+tag.toLanguageKey(),tag.toString());
            text.append(" ").append(Component.translatable(key+".charge",source,displayNumber(charge.pointsPerDamage())));
        });
        return text;
    }

    private static String wearDescription(String key, dev.forgebound.material.TraitAction rule,
                                          @org.jetbrains.annotations.Nullable ToolKind kind) {
        if (kind != null && kind.hasReserve()) return key + ".impact";
        return rule.when() == dev.forgebound.material.TraitAction.When.SKY_LIGHT ? key + ".sky_light" : key;
    }

    private static OptionalDouble modelValue(@org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models,
                                             Optional<TraitAction.ModelStat> source) {
        return models == null || source.isEmpty() ? OptionalDouble.empty() : models.apply(source.orElseThrow());
    }

    private static Object fluidDose(TraitAction rule,@org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        var use = rule.reserve().fluidUse().orElseThrow();
        if (models == null && use.doseStat().isPresent())
            return Component.translatable("tooltip.forgebound.fluid_base_dose",use.dose());
        return use.fittedDose(modelValue(models,use.doseStat()));
    }

    private static Component chargeText(String key,TraitAction rule,int rank,String amount,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        var base = rule.equipped().charge().orElseThrow();
        var settings = models == null ? base : base.fitted(models);
        var seconds = displayNumber(settings.ticks()/20d);
        var reach = displayNumber(settings.reach());
        var text = switch (rule.kind()) {
            case FLINGING, WARPING -> Component.translatable(key,seconds,reach);
            case SPRINGING -> Component.translatable(key,seconds);
            case BONKING, DRILL_ATTACK -> Component.translatable(key,seconds,reach,amount);
            case SPITTING -> Component.translatable(key,seconds,Math.min(3,rank),fluidDose(rule,models));
            default -> throw new IllegalArgumentException("Action does not use a held charge: " + rule.kind());
        };
        return models == null && base.modeled() ? Component.translatable("tooltip.forgebound.action.charge_base",text) : text;
    }

    private static boolean unfittedRecovery(TraitAction rule,
                                            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        return models == null && (rule.scope().amountStat().isPresent() || rule.scope().intervalStat().isPresent());
    }

    private static Component repairPaymentText(String key, TraitAction.RepairPayment payment,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat, OptionalDouble> models) {
        var cost = models == null ? payment.cost() : payment.fittedCost(models);
        boolean modelledTotal = models == null && payment.costMultiplierStat().isPresent();
        var resources = cost.entrySet().stream().sorted(Map.Entry.comparingByKey()).<Component>map(entry -> {
            var id = entry.getKey();
            var name = Component.translatableWithFallback(id.toLanguageKey("repair_resource"), id.toString());
            if (modelledTotal) return name;
            if (models == null && payment.costStats().containsKey(id))
                return Component.translatable("tooltip.forgebound.repair_resource_modeled", name);
            var formatted = CoreApi.repairAmountText(payment.provider(),id,entry.getValue());
            return Component.translatable("tooltip.forgebound.repair_resource_amount", name,
                    formatted.<Object>map(amount -> amount).orElse(entry.getValue()));
        }).toList();
        String paymentKey = key + (payment.perWear() ? ".payment.per_wear" : ".payment");
        return Component.translatable(paymentKey + (modelledTotal ? ".modeled" : ""),
                ComponentUtils.formatList(resources, Component.literal(" · ")));
    }

    private static double combatAmount(TraitAction rule, int rank,
                                       @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        return TriggeredMaterialTraits.resolvedAmount(rule, rank, modelValue(models, rule.scope().amountStat()));
    }

    private static String equippedPercent(TraitAction rule,int rank,@org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        return displayNumber(combatAmount(rule,rank,models)*100) + "%";
    }

    private static Component equippedPercentText(String key,TraitAction rule,int rank,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models,boolean genericAmount) {
        return genericAmount ? Component.translatable(key + ".modeled") : Component.translatable(key,equippedPercent(rule,rank,models));
    }

    private static double rangedAmount(TraitAction rule, int rank,
                                       @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        return rule.scope().amountStat().isEmpty() ? rule.equippedAmount(rank) : combatAmount(rule, rank, models);
    }

    private static Component aquaticMiningText(String key, TraitAction rule, int level,
                                               @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        var source = rule.scope().miningStat();
        boolean modeled = models == null && source.isPresent();
        double rain = rule.scope().rainMiningBonus();
        String rainPercent = displayNumber(rain * 100) + "%";
        if (modeled) return rain > 0 ? Component.translatable(key + ".modeled.rain", rainPercent)
                : Component.translatable(key + ".modeled");
        String recovery = displayNumber(StockTraits.aquaticRecovery(rule, level, modelValue(models, source)) * 100) + "%";
        return rain > 0 ? Component.translatable(key + ".rain", recovery, rainPercent) : Component.translatable(key, recovery);
    }

    private static Component hitHeldLight(TraitAction.HeldLight light, int rank,
                                          @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        String key = "tooltip.forgebound.hit_held_light";
        if (models == null) return Component.translatable(key);
        double brightness = models.apply(light.brightnessStat()).orElse(0);
        int level = HeldMaterialLight.lightLevel(EquippedMaterialTraits.modeledLight(light, rank, brightness));
        return level > 0 ? Component.translatable(key + ".resolved", level) : Component.translatable(key + ".inactive");
    }

    private static net.minecraft.network.chat.MutableComponent miningModelText(String key,Component condition,TraitAction rule,int level,
                                             @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models,
                                             Optional<TraitAction.ModelStat> source) {
        if (models == null) return Component.translatable(key + ".modeled",condition);
        double bonus = modelValue(models,source).orElse(rule.amount()) * level;
        return Component.translatable(key + ".resolved",condition,(bonus >= 0 ? "+" : "") + displayNumber(bonus * 100) + "%");
    }

    private static Component magneticText(String key,TraitAction.MagneticPull pull,int level,
                                          @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        if (models == null) return Component.translatable(key);
        var profile = MagneticEffect.modeledProfile(level,modelValue(models,pull.durationStat()).orElse(pull.duration()),
                modelValue(models,pull.radiusStat()).orElse(pull.baseRadius()),modelValue(models,pull.strengthStat()).orElse(pull.strength()));
        if (profile.rank() == 0) return Component.translatable(key + ".inactive");
        return Component.translatable(key).append(" ").append(Component.translatable(key + ".profile",
                displayNumber(profile.radius()),displayNumber(profile.duration() / 20d)));
    }

    private static Component supplyRepairText(String key,TraitAction.RepairSupply supply,int level,
                                              @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        if (models == null) return Component.translatable(key);
        double ticks = modelValue(models,supply.rateStat()).orElse(supply.ticksPerPoint());
        if (ticks <= 0) return Component.translatable(key + ".inactive");
        double interval = MaterialWearActions.supplyPeriod(ticks) / (20d * level);
        long blockUnits = MaterialWearActions.supplyBlockUnits(modelValue(models,supply.blockUnitsStat()).orElse(supply.blockUnits()));
        double threshold = modelValue(models,supply.minimumWearStat()).orElse(supply.minimumWear());
        var text = Component.translatable(key).append(" ").append(Component.translatable(key + ".profile",displayNumber(interval),blockUnits));
        if (threshold > 0) text.append(" ").append(Component.translatable(key + ".minimum_wear",displayNumber(threshold * 100) + "%"));
        return text;
    }

    private static Component withTriggerChance(Component description,TraitAction rule,Object probability) {
        if (rule.chance() == 1 && rule.scope().chanceStat().isEmpty()) return description;
        return description.copy().append(" ").append(Component.translatable("tooltip.forgebound.action.proc_chance",probability));
    }

    private static String effectDurationKey(String key,TraitAction rule,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        return models == null && rule.combat().hitStatus().durationStat().isPresent() ? key + ".modeled_duration" : key;
    }

    private static Object effectDuration(TraitAction rule,int level,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        var source = rule.combat().hitStatus().durationStat();
        if (models == null && source.isPresent()) return Component.translatable("tooltip.forgebound.hit_duration_from_material");
        int ticks = TriggeredMaterialTraits.resolvedDuration(rule,level,modelValue(models,source));
        return displayNumber(ticks / 20d);
    }

    private static Component attackAdjustmentText(TraitAction rule,int level,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        String key = "tooltip.forgebound.action.damage_adjustment";
        var filter = rule.combat().targetFilter();
        var modifier = filter.damageAdjustment().orElseThrow();
        int rank = Math.min(level, modifier.levelCap());
        double amount = TriggeredMaterialTraits.resolvedDamage(rule,modifier,level,modelValue(models,modifier.amountStat()));
        var line = modifier.amountStat().isPresent() && models == null
                ? Component.translatable(key + (modifier.flat() ? ".modeled_flat" : ".modeled_multiplier"))
                : Component.translatable(key + (modifier.flat() ? ".flat" : ".multiplier"),
                        modifier.flat() ? displayNumber(amount) : displayNumber(amount * 100) + "%");
        rule.combat().targetTag().ifPresent(tag -> line.append(" ").append(Component.translatable(key + ".target",
                Component.translatableWithFallback(tag.toLanguageKey("tag.entity_type"), tag.getPath().replace('_', ' ')))));
        modifier.condition().filter(condition -> condition != TraitAction.When.ALWAYS).ifPresent(condition -> line.append(" (")
                .append(Component.translatable("tooltip.forgebound.when." + condition.getSerializedName())).append(")"));
        if (modifier.burningAttacker()) line.append(" ").append(Component.translatable(key + ".burning"));
        if (modifier.rainMultiplier() != 1) {
            line.append(" ").append(Component.translatable(key + ".rain", displayNumber(modifier.rainMultiplier())));
        }
        if (modifier.armorPiercePerLevel() > 0) {
            line.append(" ").append(Component.translatable(key + ".pierce",
                    displayNumber(Math.min(1, modifier.armorPiercePerLevel() * rank) * 100) + "%"));
        }
        if (filter.meleeOnly()) line.append(" ").append(Component.translatable("tooltip.forgebound.action.target_damage.melee_only"));
        describeAttackerBlock(line,filter);
        return line;
    }

    private static void describeAttackerBlock(net.minecraft.network.chat.MutableComponent description,TraitAction.TargetFilter filter) {
        if (!filter.attackerBlockNamespaces().isEmpty()) description.append(" ").append(
                Component.translatable("tooltip.forgebound.action.target_damage.attacker_block",
                        net.minecraft.network.chat.ComponentUtils.formatList(filter.attackerBlockNamespaces(),
                                name -> Component.translatableWithFallback("mod."+name,name))));
    }

    private static Component coatingName(dev.forgebound.material.TraitAction rule) {
        return Component.translatable("tooltip.forgebound.coating." + rule.equipped().coating().orElseThrow().getSerializedName());
    }

    private static Component contextual(TraitAction rule,@org.jetbrains.annotations.Nullable ToolKind kind,int rank,
            @org.jetbrains.annotations.Nullable Function<TraitAction.ModelStat,OptionalDouble> models) {
        var result = Component.empty();
        double base = rule.equippedAmount(rank);
        String percent = displayNumber(base*100)+"%";
        var separator = Component.translatable("tooltip.forgebound.channel_separator");
        for (var branch : rule.equipped().statConditions()) {
            var channels = branch.channels().stream().filter(channel -> kind == null || EquipmentActions.supportsChannel(kind,channel)).toList();
            if (channels.isEmpty()) continue;
            boolean climate = branch.climateWeights().isPresent();
            var common = new ArrayList<Component>();
            var materialDependent = new ArrayList<Component>();
            var grouped = new LinkedHashMap<String,List<Component>>();
            for (var channel : channels) {
                var name = Component.translatable("tooltip.forgebound.channel."+channel.getSerializedName());
                var model = branch.amountStats().get(channel);
                if (model != null && models == null) {
                    materialDependent.add(name);
                    continue;
                }
                double amount = model == null ? base : EquippedMaterialTraits.contextAmount(rule,rank,models.apply(model));
                var flat = branch.flatValues().get(channel);
                var ratio = branch.ratioValues().get(channel);
                if (flat == null && ratio == null && !climate && amount == base) common.add(name);
                else {
                    double points = amount * (flat == null ? (ratio == null ? 1 : ratio) * 100 : flat);
                    String value = branch.temperatureNeutral().isPresent() ? "±" + displayNumber(Math.abs(points))
                            : (points > 0 ? "+" : "") + displayNumber(points);
                    grouped.computeIfAbsent(value + (flat == null ? "%" : ""),ignored -> new ArrayList<>()).add(name);
                }
            }
            var values = new ArrayList<Component>();
            grouped.forEach((amount,attributes) -> values.add(Component.translatable("tooltip.forgebound.context_flat_value",
                    net.minecraft.network.chat.ComponentUtils.formatList(attributes,separator),amount)));
            if (!materialDependent.isEmpty()) values.add(Component.translatable("tooltip.forgebound.context_model_value",
                    net.minecraft.network.chat.ComponentUtils.formatList(materialDependent,separator)));
            var valuedAttributes = net.minecraft.network.chat.ComponentUtils.formatList(values,separator);
            if (!result.getSiblings().isEmpty()) result.append(" · ");
            Component condition = Component.translatable("tooltip.forgebound.when."+branch.when().getSerializedName(),
                    displayNumber(rule.threshold()*100)+"%");
            if (!branch.dimensions().isEmpty()) {
                var dimensions = net.minecraft.network.chat.ComponentUtils.formatList(branch.dimensions(),id ->
                        Component.translatableWithFallback(id.toLanguageKey("dimension"),id.getPath().replace('_',' ')));
                condition = branch.when() == dev.forgebound.material.TraitAction.When.ALWAYS
                        ? Component.translatable("tooltip.forgebound.context_dimensions",dimensions)
                        : Component.translatable("tooltip.forgebound.context_dimensions_when",dimensions,condition);
            }
            if (!branch.excludedDimensions().isEmpty()) {
                var dimensions = net.minecraft.network.chat.ComponentUtils.formatList(branch.excludedDimensions(),id ->
                        Component.translatableWithFallback(id.toLanguageKey("dimension"),id.getPath().replace('_',' ')));
                condition = branch.when() == TraitAction.When.ALWAYS && branch.dimensions().isEmpty()
                        ? Component.translatable("tooltip.forgebound.context_outside_dimensions",dimensions)
                        : Component.translatable("tooltip.forgebound.context_outside_dimensions_when",dimensions,condition);
            }
            if (!branch.blockNamespaces().isEmpty()) {
                var names = net.minecraft.network.chat.ComponentUtils.formatList(branch.blockNamespaces(),
                        name -> Component.translatableWithFallback("mod."+name,name));
                condition = branch.when() == dev.forgebound.material.TraitAction.When.ALWAYS
                        ? Component.translatable("tooltip.forgebound.context_block_namespaces",names)
                        : Component.translatable("tooltip.forgebound.context_block_namespaces_when",names,condition);
            }
            if (climate) {
                result.append(Component.translatable("tooltip.forgebound.action.context_climate", condition, valuedAttributes));
                continue;
            }
            if (!values.isEmpty()) {
                result.append(branch.temperatureNeutral().isPresent()
                        ? Component.translatable("tooltip.forgebound.action.context_temperature_values",condition,valuedAttributes,
                                displayNumber(branch.temperatureNeutral().orElseThrow()))
                        : Component.translatable("tooltip.forgebound.action.context_flat",condition,valuedAttributes));
                if (common.isEmpty()) continue;
                result.append(" · ");
            }
            var attributes = net.minecraft.network.chat.ComponentUtils.formatList(common,separator);
            if (branch.temperatureNeutral().isPresent()) {
                result.append(Component.translatable("tooltip.forgebound.action.context_temperature",condition,attributes,
                        percent,displayNumber(branch.temperatureNeutral().orElseThrow())));
            } else {
                result.append(Component.translatable("tooltip.forgebound.action.context_stats",condition,attributes,percent));
            }
        }
        return result;
    }

    private static void points(net.minecraft.network.chat.MutableComponent line,String key,double value) {
        if (value != 0) line.append(" · ").append(Component.translatable("tooltip.forgebound."+key,
                (value > 0 ? "+" : "") + displayNumber(value)));
    }

    private static String displayNumber(double value) {
        return java.math.BigDecimal.valueOf(value).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static void appendBonus(net.minecraft.network.chat.MutableComponent line, String key, double value) {
        if (value == 0) return;
        String percent = java.math.BigDecimal.valueOf(value).movePointRight(2)
                .setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        line.append(" · ").append(Component.translatable("tooltip.forgebound.trait_stat_bonus",
                Component.translatable(key), (value > 0 ? "+" : "") + percent));
    }

}
