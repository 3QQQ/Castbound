package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import dev.forgebound.material.TraitBonuses;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/** Resolves the equipment that actually performed an action before application of an effect. */
public final class EquipmentActions {
    private EquipmentActions() {}

    public static Map<ResourceLocation,Integer> nativeTraits(ServerLevel level, ItemStack stack) {
        return equipmentTraits(level, stack, true);
    }

    public static Map<ResourceLocation,Integer> equipmentTraits(ServerLevel level,
                                                              ItemStack stack, boolean nativeOnly) {
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        return equipmentTraits(rules,stack,EquipmentContent.traitParts(stack),nativeOnly);
    }

    static Map<ResourceLocation,Integer> equipmentTraits(MaterialTraits rules,ItemStack stack,
            List<ForgeboundApi.Part> parts,boolean nativeOnly) {
        if (parts.isEmpty() && !(stack.getItem() instanceof TravelerArmorItem)) return Map.of();
        var levels = TraitUpgrades.combine(rules, stack, nativeOnly ? rules.nativeLevels(parts) : rules.resolve(parts), nativeOnly);
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null) return Map.of();
        if (levels.keySet().stream().allMatch(id -> supports(kind, id, rules))) return levels;
        var active = new TreeMap<>(levels);
        active.keySet().removeIf(id -> !supports(kind, id, rules));
        return Collections.unmodifiableMap(active);
    }

    static OptionalDouble actionStat(MaterialTraits rules,ItemStack gear,List<ForgeboundApi.Part> parts,
                                     ResourceLocation trait,ResourceLocation model,String stat) {
        var materialValue = rules.actionStat(parts,trait,model,stat,MaterialEmbossing.actionSource(rules,gear,trait));
        if (materialValue.isPresent() || parts.isEmpty() || !TraitUpgrades.hasActiveGrant(rules,gear,trait)) return materialValue;
        return primaryActionStat(rules,gear,parts,model,stat);
    }

    static OptionalDouble primaryActionStat(MaterialTraits rules,ItemStack gear,List<ForgeboundApi.Part> parts,
                                             ResourceLocation model,String stat) {
        int slot = EquipmentContent.primaryPartSlot(EquipmentContent.gearKind(gear));
        if (slot >= parts.size()) return OptionalDouble.empty();
        try {
            return rules.modelStat(parts.get(slot),model,stat);
        } catch (IllegalArgumentException unavailable) {
            // A model may require observations that the chosen primary part does not have.
            return OptionalDouble.empty();
        }
    }

    static OptionalDouble actionStat(MaterialTraits rules, ItemStack gear, List<ForgeboundApi.Part> parts,
                                     ResourceLocation trait, Optional<TraitAction.ModelStat> source) {
        return source.map(stat -> actionStat(rules, gear, parts, trait, stat.model(), stat.stat()))
                .orElseGet(OptionalDouble::empty);
    }

    static boolean supports(ToolKind kind, ResourceLocation trait, MaterialTraits rules) {
        if (rules.assemblyMode(trait) == MaterialTraits.AssemblyStatMode.FITTED_BOLT_CORE && kind != ToolKind.BOLT) return false;
        var action = rules.action(trait).orElse(null);
        var stat = rules.statBonus(trait, 1);
        if (action != null) return supportsAction(kind, action)
                || stat.filter(stats -> !stats.equals(TraitBonuses.NONE) && (!stats.wornOnly() || kind.isPlateArmor())).isPresent();
        if (stat.filter(TraitBonuses::wornOnly).isPresent()) return kind.isPlateArmor();
        if (trait.equals(StockTraits.CHARGED)) return StockTraits.supportsCharge(kind);
        if (trait.equals(StockTraits.ELASTIC) || trait.equals(StockTraits.BLAST)) return kind.isPlateArmor();
        if (trait.equals(StockTraits.AQUA)) return supportsChannel(kind, TraitAction.Channel.MINING);
        if (trait.equals(StockTraits.CONDUCTIVE)) return !kind.isPlateArmor() && !kind.isShield();
        if (trait.equals(ConditionalMaterialCombat.QUANTUM)) return !kind.isPlateArmor() && !kind.isShield();
        if (trait.equals(ConditionalMaterialCombat.POWER)) return ConditionalMaterialCombat.supportsPower(kind);
        return true;
    }

    static boolean supportsAction(ToolKind kind, TraitAction action) {
        if (action.scope().target().filter(target -> !target.supports(kind)).isPresent()) return false;
        if (action.kind() == TraitAction.Kind.POWERED_DAMAGE) return ConditionalMaterialCombat.supportsPower(kind);
        var targetFilter = action.combat().targetFilter();
        if (action.kind() == TraitAction.Kind.TARGET_DAMAGE && targetFilter.meleeOnly()
                && !kind.isMeleeWeapon() && !kind.isSmallAxe()) return false;
        if (action.kind() == TraitAction.Kind.STATUS && (action.combat().hitStatus().meleeOnly() || targetFilter.meleeOnly())
                && (kind.isRanged() || kind.isShield() || kind.isPlateArmor())) return false;
        if ((action.when() == TraitAction.When.SPRINTING_MELEE || action.kind().meleeOnly()
                || action.kind() == TraitAction.Kind.STATUS_BUNDLE && action.when() == TraitAction.When.MELEE_DAMAGE) && kind.isRanged()) return false;
        if (action.kind() == TraitAction.Kind.OLYMPIC) return kind.isLauncher() || kind.hasReserve() || kind == ToolKind.DAGGER;
        if (action.kind() == TraitAction.Kind.ATTACKER_FREEZE)
            return action.when() == TraitAction.When.BLOCK ? kind.isShield() : kind.isPlateArmor();
        if (action.kind() == TraitAction.Kind.BLOCK_ARROW_REPAIR || action.kind() == TraitAction.Kind.BLOCK_PROJECTILE_REFLECT
                || action.kind() == TraitAction.Kind.SHIELD_RECOVERY) return kind.isShield();
        return switch (action.kind().trigger()) {
            case EQUIPPED -> switch (action.kind()) {
                case CONTEXT_STATS -> action.equipped().statConditions().stream().anyMatch(rule -> rule.channels().stream().anyMatch(channel -> supportsChannel(kind,channel)));
                case ENERGY_CAPACITY, ENERGY_RESERVE -> !kind.isPlateArmor() && !kind.hasReserve();
                case HELD_LIGHT -> !kind.hasReserve() && (action.when() != TraitAction.When.WORN || kind == ToolKind.PLATE_HELMET);
                case QUICK_CHARGE -> kind.isLauncher();
                case HELD_CHARGE -> StockTraits.supportsCharge(kind);
                case MAGNETIC_PULL -> !kind.isPlateArmor() && !kind.isShield();
                case WEAR_CURVE -> ClassicWearTraits.supports(kind);
                case BLOCK_INSPECTION -> EquipmentInspection.supports(kind);
                case DURABILITY_PROTECTION -> !kind.hasReserve();
                case PRECISE_SHOT, SCOPE, CRYSTALSHOT, BAREBOW -> kind == ToolKind.SHORTBOW || kind == ToolKind.LONGBOW;
                case ERRATIC_SHOT -> kind == ToolKind.SHORTBOW || kind == ToolKind.LONGBOW || kind.hasReserve();
                case PROJECTILE_STATS -> kind.hasReserve() || (kind.isLauncher() || kind == ToolKind.DAGGER)
                        && action.equipped().projectile().orElseThrow().fuseTicks() == 0;
                case PROJECTILE_BOUNCE -> kind.isLauncher() || kind.hasReserve() || kind == ToolKind.DAGGER;
                case REDIRECTED -> kind.isLauncher();
                case COATING_CAPACITY -> !kind.hasReserve();
                case MULTISHOT -> action.scope().ammoMultishot() ? kind == ToolKind.ARROW || kind == ToolKind.BOLT : kind == ToolKind.CROSSBOW;
                case WAR_CHARGE, SINISTRAL -> kind == ToolKind.CROSSBOW;
                case FLUID_CAPACITY -> true;
                case SMASHING -> TraitUpgradeDefinition.Target.PROJECTILE.supports(kind);
                case SPITTING -> TraitUpgradeDefinition.Target.HANDHELD.supports(kind) || kind.isLauncher();
                case BUCKETING, FISHING, FISHING_COLLECTION, FIREPRIMER, FLINGING, SPRINGING, BONKING, DRILL_ATTACK, WARPING,
                        TOOL_POUCH, PORTABLE_CRAFTING ->
                        TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                case SLURPING, FIREBREATH -> kind == ToolKind.PLATE_HELMET;
                case HELMET_MAP, HELMET_DISPLAY, NEARSIGHTED, FARSIGHTED, HELMET_ZOOM -> kind == ToolKind.PLATE_HELMET;
                case FIRE_TRAIL, SNOW_TRAIL -> kind == ToolKind.PLATE_BOOTS;
                case FINS -> kind.hasReserve() || kind == ToolKind.DAGGER || TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                case RETURNING -> kind.hasReserve() || TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                case IMPALING -> kind.hasReserve();
                case SNOW_BOOTS -> kind == ToolKind.PLATE_BOOTS;
                case IMMUNITY, WORN_SPEED, WORN_SLOWNESS, WORN_GRAVITY, ARMOR_POWER, SELF_STATUS, SWIM_SPEED, CRITICAL_DAMAGE -> kind.isPlateArmor();
                case ITEM_USE_SPEED -> kind.isPlateArmor() || kind.isShield();
                case DEFENSE_ATTRIBUTE -> kind.isPlateArmor() || kind.isShield() && action.heldOrWorn();
                case HELD_STATUS -> !kind.isPlateArmor() && !kind.hasReserve();
                case WORN_STATUS -> action.when() == TraitAction.When.HELMET_TOGGLE ? kind == ToolKind.PLATE_HELMET : kind.isPlateArmor();
                case HOTBAR_RETENTION -> kind == ToolKind.PLATE_LEGGINGS;
                case BULK_QUIVER, TRICK_QUIVER -> TraitUpgradeDefinition.Target.BOW.supports(kind);
                case BALLISTA -> TraitUpgradeDefinition.Target.BOW.supports(kind);
                case LOOT_LUCK -> TraitUpgradeDefinition.Target.HANDHELD.supports(kind)
                        || kind.isLauncher() || kind.hasReserve() || kind.isPlateArmor();
                case LUCK, STAT_SHIFT, STAT_FLUCTUATION -> true;
                case DUAL_WIELDING -> TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                case UNARMED_OFFHAND -> kind == ToolKind.PLATE_CHESTPLATE;
                case EDIBLE_STOCK -> !kind.hasReserve()
                        && (!kind.isPlateArmor() || action.equipped().meal().orElseThrow().counterChance() > 0);
                case GEAR_SMELTING, GRAPPLE -> TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                case SLIME_MAGAZINE, SLIME_LAUNCHER -> TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                case THROWING -> TraitUpgradeDefinition.Target.HANDHELD.supports(kind) && kind != ToolKind.DAGGER;
                case EQUIPMENT_POCKETS, TOOL_BELT, SHIELD_STRAP -> kind == ToolKind.PLATE_LEGGINGS;
                case SLEEVES -> kind == ToolKind.PLATE_CHESTPLATE;
                case AIR_JUMPS -> kind == ToolKind.PLATE_BOOTS || kind == ToolKind.PLATE_LEGGINGS;
                case WATER_WALK -> kind == ToolKind.PLATE_BOOTS;
                case GLIDING_WINGS -> kind == ToolKind.PLATE_CHESTPLATE;
                case FEATHER_DESCENT -> kind == ToolKind.PLATE_LEGGINGS;
                case GROUND_JUMP -> kind.isPlateArmor();
                case TOOL_INTERACTION -> TraitUpgradeDefinition.Target.HANDHELD.supports(kind) || kind.isShield()
                        && action.equipped().toolInteraction().filter(TraitAction.ToolInteraction.OFFHANDED::equals).isPresent();
                case SHEAR_RECOLOR -> TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                case PROJECTILE_LIGHT -> kind.isLauncher() || TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                case AREA_WIDTH, AREA_HEIGHT, AREA_EXPAND -> kind.hasAreaMining();
                case MINING_MODE -> kind.hasPlanarMining();
                case TREE_FELL -> kind.isSmallAxe();
                case FOLLOW_MINE, INTERACTION_REACH -> TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                case BLOCKING -> kind.canAddBlocking();
                case BLOCK_CAPACITY, BLOCK_CAPACITY_SCALE -> TraitUpgradeDefinition.Target.GUARD.supports(kind);
                case REFLECT_WINDOW -> kind.isShield();
                default -> !kind.hasReserve();
            };
            case DEFENSE -> action.when() == TraitAction.When.BLOCK
                    ? TraitUpgradeDefinition.Target.GUARD.supports(kind)
                        || kind.isPlateArmor() && action.kind() == TraitAction.Kind.HURT_STATUS && action.scope().target().isPresent()
                    : switch (action.kind()) {
                case LANDING_BOUNCE -> kind == ToolKind.PLATE_BOOTS;
                case WORN_REDUCTION -> kind.isPlateArmor();
                case WETTING, BURSTING -> kind.isPlateArmor();
                default -> kind.isPlateArmor() || action.heldOrWorn();
            };
            case WEAR, TICK -> switch (action.kind()) {
                case REPAIR_TICK, MOSS_XP, WET_WEAR_SAVING, SUPPLIED_REPAIR -> true;
                case SAVE_WEAR, REDUCE_WEAR -> !kind.hasReserve()
                        || action.when() == TraitAction.When.ALWAYS && action.scope().extraWearChance() == 0;
                case AUTO_LIGHT -> action.when() == TraitAction.When.WORN
                        ? kind == ToolKind.PLATE_BOOTS : TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                default -> !kind.hasReserve() && (action.kind() != TraitAction.Kind.LOW_WEAR_STATUS || !kind.isPlateArmor());
            };
            case REWARD -> kind.isPlateArmor()
                    ? action.kind() == TraitAction.Kind.SPAWN_SLIME && action.when() == TraitAction.When.BLOCK_KILL_OR_WORN_DAMAGE
                    : !kind.isShield() && (!kind.isRanged() || action.kind() != TraitAction.Kind.SPAWN_SLIME
                    && (action.when() == TraitAction.When.KILL || action.when() == TraitAction.When.BLOCK_OR_KILL
                    || action.when() == TraitAction.When.ALL_DROPS || action.when() == TraitAction.When.GATHER_OR_KILL));
            case MAINTENANCE -> action.kind() == TraitAction.Kind.PART_SLOTS || !kind.hasReserve();
            case MINING -> !kind.isPlateArmor() && !kind.isShield() && (!kind.isRanged()
                    || !targetFilter.meleeOnly() && targetFilter.damageAdjustment().flatMap(TraitAction.DamageAdjustment::condition)
                            .filter(condition -> condition != TraitAction.When.MELEE_DAMAGE && condition != TraitAction.When.FIRE_VULNERABLE_TARGET)
                            .isPresent());
            case HIT -> action.kind() == TraitAction.Kind.PROJECTILE_KNOCKBACK
                    ? kind.isLauncher() || kind.hasReserve() || TraitUpgradeDefinition.Target.HANDHELD.supports(kind)
                    : action.combat().hitStatus().heldLight().isPresent() || !kind.isPlateArmor() && !kind.isShield();
            case USE -> switch (action.kind()) {
                case SPLASHING, INVENTORY_CHARGE -> TraitUpgradeDefinition.Target.HANDHELD.supports(kind);
                case TILL_RESULT -> kind == ToolKind.HOE || kind == ToolKind.MATTOCK;
                default -> !kind.isPlateArmor() && !kind.isShield();
            };
            default -> !kind.isPlateArmor() && !kind.isShield();
        };
    }

    static boolean supportsChannel(ToolKind kind, TraitAction.Channel channel) {
        return switch (channel) {
            case ATTACK, ATTACK_SPEED, MINING -> !kind.isRanged() && !kind.isPlateArmor() && !kind.isShield();
            case RANGED, PROJECTILE_VELOCITY -> kind.isRanged();
            case ARMOR -> kind.isPlateArmor();
            case GUARD -> kind.isShield() || kind.hasSwordGuard();
        };
    }

    public static boolean meleeTool(ItemStack stack) {
        var kind = EquipmentContent.gearKind(stack);
        return kind != null && !kind.isRanged() && !kind.isPlateArmor() && !kind.isShield()
                && EquipmentContent.isWorkingGear(stack);
    }

    public static boolean canHarvest(ItemStack stack, BlockState state) {
        return meleeTool(stack) && stack.isCorrectToolForDrops(state);
    }

    public static boolean canMineEffectively(ItemStack stack, BlockState state) {
        if (!meleeTool(stack)) return false;
        if (stack.isCorrectToolForDrops(state)) return true;
        // Some native tools speed up a block that already drops without a required tool.
        var tool = stack.get(net.minecraft.core.component.DataComponents.TOOL);
        return !state.requiresCorrectToolForDrops() && tool != null && tool.getMiningSpeed(state) > tool.defaultMiningSpeed();
    }

    static boolean canAffect(ServerPlayer player,LivingEntity target) {
        return target != player && target.isAlive() && !target.isSpectator() && !target.isAlliedTo(player)
                && (!(target instanceof OwnableEntity pet) || !player.getUUID().equals(pet.getOwnerUUID()))
                && (!(target instanceof Player other) || player.canHarmPlayer(other));
    }

    /** Direct attacks and projectile impacts never borrow the stack from one another. */
    public record Attack(LivingEntity attacker, ItemStack gear, Projectile projectile) {
        public boolean ranged() { return projectile != null; }

        ItemStack weaponState() {
            if (!ranged() || projectile instanceof ModularFishingHook) return gear;
            var thrown = handThrown();
            return thrown == null ? ItemStack.EMPTY : thrown.carriedItem();
        }

        void syncWeaponState() {
            var thrown = handThrown();
            if (thrown != null) thrown.syncCarriedItem();
        }

        private ModularProjectile handThrown() {
            return projectile instanceof ModularProjectile thrown && thrown.isHandThrown() ? thrown : null;
        }
    }

    public static Attack attack(DamageSource source) {
        if (source.getDirectEntity() instanceof Projectile projectile && source.is(DamageTypeTags.IS_PROJECTILE)
                && source.getEntity() instanceof LivingEntity attacker) {
            if (projectile instanceof ModularFishingHook hook) {
                var tool = attacker instanceof ServerPlayer player ? hook.equippedTool(player) : ItemStack.EMPTY;
                return EquipmentContent.isWorkingGear(tool) ? new Attack(attacker,tool,hook) : null;
            }
            var ammo = projectile instanceof ModularProjectile thrown && thrown.carriesEquipment() ? thrown.carriedItem()
                    : projectile instanceof ItemSupplier carrier ? carrier.getItem() : ItemStack.EMPTY;
            return new Attack(attacker, EquipmentContent.isWorkingGear(ammo) ? ammo : ItemStack.EMPTY, projectile);
        }
        if ((source.is(DamageTypeTags.IS_PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK))
                && source.getDirectEntity() instanceof LivingEntity attacker && attacker == source.getEntity()) {
            var held = HandheldCombat.offhandFor(source).orElse(attacker.getMainHandItem());
            return new Attack(attacker, meleeTool(held) ? held : ItemStack.EMPTY, null);
        }
        return null;
    }

    public static Attack playerAttack(DamageSource source) {
        var attack = attack(source);
        return attack != null && attack.attacker() instanceof ServerPlayer ? attack : null;
    }

    public static Stream<ItemStack> armor(LivingEntity wearer) {
        return StreamSupport.stream(wearer.getArmorSlots().spliterator(), false).filter(stack -> {
            var kind = EquipmentContent.gearKind(stack);
            return kind != null && kind.isPlateArmor() && EquipmentContent.isWorkingGear(stack);
        });
    }

    /** An effect shared by a successful direct hit and a successful hit with modular ammunition. */
    public static ForgeboundApi.Trait impactTrait(BiConsumer<LivingEntity, Integer> effect) {
        return new ForgeboundApi.Trait() {
            @Override public void afterMelee(ForgeboundApi.Melee context, int rank) { effect.accept(context.target(), rank); }
            @Override public void afterProjectileHit(ForgeboundApi.ProjectileHit context, int rank) { effect.accept(context.target(), rank); }
        };
    }
}
