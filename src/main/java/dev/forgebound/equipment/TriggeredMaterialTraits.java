package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** Resolves a rule from the same server snapshot used by the part and equipment descriptions. */
final class TriggeredMaterialTraits {
    private static final TagKey<Biome> WOODLAND = TagKey.create(Registries.BIOME, EquipmentContent.id("woodland_or_grassland"));
    private static final String SHOT_DAMAGE = "ForgeboundConditionalDamage", SHOT_EFFECTS = "ForgeboundImpactTraits";
    private static final String SHOT_REWARDS = "ForgeboundRewardTraits", SHOT_PIERCE = "ForgeboundArmorPenetration";
    private static final String SHOT_PIERCE_RULES = "ForgeboundProjectilePiercingTraits";
    private static final String SHOT_TARGETS = "ForgeboundTargetTraits", SHOT_DIRECT = "ForgeboundDirectTraits";
    private static final String SHOT_STRIKES = "ForgeboundThrownStrikeTraits";
    private static final String SHOT_FLUCTUATION = "ForgeboundRangedFluctuation";
    private static final String SHOT_CRITICAL_RULES = "ForgeboundCriticalTraits";
    private static final Comparator<Applied> CHANCE_ORDER = Comparator.comparingDouble(Applied::chance);
    private static final Comparator<Applied> EFFECT_ORDER = CHANCE_ORDER.thenComparingDouble(Applied::amount)
            .thenComparingInt(Applied::emptyExperiencePoints);
    static final Comparator<Applied> AREA_ORDER = Comparator.comparingDouble((Applied action) -> action.area().radius())
            .thenComparingInt(action -> action.area().targets());
    private static final Comparator<Applied> HIT_ORDER = CHANCE_ORDER.thenComparingInt(Applied::durationTicks)
            .thenComparingDouble(Applied::amount).thenComparing(AREA_ORDER);
    private static final Comparator<Applied> WEIGHTED_REWARD_ORDER = Comparator.<Applied>comparingDouble(action ->
            ClassicMaterials.partWeightedProbability(action.sourcePartCount().orElse(0), action.rank(), action.chance()))
            .thenComparingDouble(Applied::amount);

    record Applied(TraitAction rule, int rank, Optional<ResourceLocation> id, Optional<Integer> resolvedDuration,
                   Optional<Double> resolvedAmount, Optional<Double> resolvedChance, Optional<Integer> sourcePartCount,
                   Optional<Integer> resolvedEmptyExperience, Optional<TraitAction.Area> resolvedArea, Optional<Integer> resolvedInterval) {
        Applied(TraitAction rule, int rank, Optional<ResourceLocation> id) {
            this(rule, rank, id, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        }
        Applied(TraitAction rule, int rank) { this(rule,rank,Optional.empty()); }
        static final Codec<List<Applied>> LIST = RecordCodecBuilder.<Applied>create(fields -> fields.group(
                TraitAction.CODEC.fieldOf("rule").forGetter(Applied::rule), Codec.intRange(1,64).fieldOf("rank").forGetter(Applied::rank),
                ResourceLocation.CODEC.optionalFieldOf("id").forGetter(Applied::id),
                Codec.intRange(0,Integer.MAX_VALUE).optionalFieldOf("resolved_duration").forGetter(Applied::resolvedDuration),
                Codec.DOUBLE.optionalFieldOf("resolved_amount").forGetter(Applied::resolvedAmount),
                Codec.doubleRange(0,1).optionalFieldOf("resolved_chance").forGetter(Applied::resolvedChance),
                Codec.intRange(0,64).optionalFieldOf("source_part_count").forGetter(Applied::sourcePartCount),
                Codec.intRange(0,1024).optionalFieldOf("resolved_empty_experience").forGetter(Applied::resolvedEmptyExperience),
                TraitAction.Area.CODEC.optionalFieldOf("resolved_area").forGetter(Applied::resolvedArea),
                Codec.intRange(1,72000).optionalFieldOf("resolved_interval").forGetter(Applied::resolvedInterval)
        ).apply(fields, Applied::new)).listOf();
        double amount() {
            if (resolvedAmount.isPresent()) return resolvedAmount.orElseThrow();
            if (rule.kind() == TraitAction.Kind.AURA) return rule.aura().orElseThrow().scaledAmount(rank);
            return rule.amount() * (rule.fixedRewardQuantity() ? 1 : rank);
        }
        double equippedAmount() { return resolvedAmount.orElseGet(() -> rule.equippedAmount(rank)); }
        double chance() { return resolvedChance.orElse(rule.chance()); }
        boolean rolls(ServerPlayer player) { return MaterialLuck.roll(player,chance()); }
        boolean rolls(ServerPlayer player, double luck) { return MaterialLuck.roll(player.getRandom(),chance(),luck); }
        int durationTicks() { return resolvedDuration.orElseGet(() -> TriggeredMaterialTraits.resolvedDuration(rule,rank,OptionalDouble.empty())); }
        int emptyExperiencePoints() {
            return resolvedEmptyExperience.orElseGet(() -> rule.scope().emptyExperience().map(empty -> empty.points()*rank).orElse(0));
        }
        TraitAction.Area area() {
            return resolvedArea.orElseGet(() -> rule.fittedArea(OptionalDouble.empty(),OptionalDouble.empty()));
        }
        int intervalTicks() { return resolvedInterval.orElse(rule.interval()); }
        Applied withDuration(int ticks) { return new Applied(rule, rank, id, Optional.of(ticks), resolvedAmount, resolvedChance, sourcePartCount, resolvedEmptyExperience, resolvedArea, resolvedInterval); }
        Applied withAmount(double amount) { return new Applied(rule, rank, id, resolvedDuration, Optional.of(amount), resolvedChance, sourcePartCount, resolvedEmptyExperience, resolvedArea, resolvedInterval); }
        Applied withChance(double chance) { return new Applied(rule, rank, id, resolvedDuration, resolvedAmount, Optional.of(chance), sourcePartCount, resolvedEmptyExperience, resolvedArea, resolvedInterval); }
        Applied withRewardSource(int parts) {
            return new Applied(rule, rank, id, resolvedDuration, resolvedAmount, resolvedChance, Optional.of(parts), resolvedEmptyExperience, resolvedArea, resolvedInterval);
        }
        Applied withEmptyExperience(int points) {
            return new Applied(rule,rank,id,resolvedDuration,resolvedAmount,resolvedChance,sourcePartCount,Optional.of(points),resolvedArea,resolvedInterval);
        }
        Applied withArea(TraitAction.Area area) {
            return new Applied(rule,rank,id,resolvedDuration,resolvedAmount,resolvedChance,sourcePartCount,resolvedEmptyExperience,Optional.of(area),resolvedInterval);
        }
        Applied withInterval(int ticks) {
            return new Applied(rule,rank,id,resolvedDuration,resolvedAmount,resolvedChance,sourcePartCount,resolvedEmptyExperience,resolvedArea,Optional.of(ticks));
        }
    }

    private record ShotSources(ItemStack launcher, Map<ResourceLocation,Integer> launcherLevels,
                               ItemStack ammo, Map<ResourceLocation,Integer> ammoLevels) {
        Applied strongest(Applied effect, BiFunction<ItemStack,Applied,Applied> resolve, Comparator<Applied> order) {
            var id = effect.id().orElseThrow();
            int cap = effect.rule().levelCap();
            int launcherRank = Math.min(cap,launcherLevels.getOrDefault(id,0));
            int ammoRank = Math.min(cap,ammoLevels.getOrDefault(id,0));
            if (launcherRank <= 0) return resolve.apply(ammo,new Applied(effect.rule(),ammoRank,effect.id()));
            var launched = resolve.apply(launcher,new Applied(effect.rule(),launcherRank,effect.id()));
            if (ammoRank <= 0) return launched;
            var fitted = resolve.apply(ammo,new Applied(effect.rule(),ammoRank,effect.id()));
            int comparison = order.compare(launched, fitted);
            return comparison > 0 || comparison == 0 && launcherRank >= ammoRank ? launched : fitted;
        }
    }

    private TriggeredMaterialTraits() {}

    static double bonus(ServerPlayer player, Map<ResourceLocation,Integer> levels, TraitAction.Kind kind,
                        BlockPos pos, @org.jetbrains.annotations.Nullable BlockState block, ItemStack gear) {
        return bonus(player, levels, kind, pos, block, gear, false);
    }

    private static double bonus(ServerPlayer player, Map<ResourceLocation,Integer> levels, TraitAction.Kind kind,
                        BlockPos pos, @org.jetbrains.annotations.Nullable BlockState block, ItemStack gear, boolean launching) {
        if (levels.isEmpty()) return 0;
        var rules = MaterialReload.traitRules(player.server.getResourceManager());
        double total = 0;
        for (var entry : levels.entrySet()) {
            var rule = rules.action(entry.getKey()).orElse(null);
            if (rule != null && rule.kind() == kind && !rule.multipliesMiningSpeed()
                    && !(launching && rule.when() == TraitAction.When.SPRINTING_MELEE)) {
                total += rule.amount() * Math.min(entry.getValue(), rule.levelCap()) * strength(rule.when(), player, pos, block, gear);
            }
        }
        return total;
    }

    static double miningMultiplier(ServerPlayer player, Map<ResourceLocation,Integer> levels, BlockPos position,
                                   BlockState block, ItemStack gear) {
        double multiplier = 1;
        for (var action : select(player, levels, TraitAction::multipliesMiningSpeed)) {
            var rule = action.rule();
            double intensity = strength(rule.when(), player, position, block, gear);
            if (intensity <= 0) continue;
            var stat = rule.scope().miningStat();
            double amount = stat.isPresent() ? modeledValue(player.serverLevel(), gear, action, stat.orElseThrow()).orElse(rule.amount())
                    : rule.amount();
            multiplier *= Math.max(0, 1 + amount * action.rank() * intensity);
        }
        return multiplier;
    }

    static double strength(TraitAction.When when, ServerPlayer player, BlockPos pos, BlockState block, ItemStack gear) {
        var level = player.serverLevel();
        var shot = ToolAreaMining.thrown(player);
        return switch (when) {
            case ALWAYS -> 1;
            case AIRBORNE -> shot == null
                    ? !player.onGround() && !player.isInWaterOrBubble() && !player.isInLava() ? 1 : 0
                    : !shot.submerged() && !level.getFluidState(shot.origin()).is(FluidTags.LAVA) ? 1 : 0;
            case NETHER -> level.dimension().equals(Level.NETHER) ? 1 : 0;
            case BELOW_ZERO -> pos.getY() < 0 ? 1 : 0;
            case DAY -> level.dimensionType().hasSkyLight() && Math.floorMod(level.getDayTime(), 24000) < 12000 ? 1 : 0;
            case NIGHT, NIGHT_OR_END -> nightByTime(level) || when == TraitAction.When.NIGHT_OR_END && level.dimension().equals(Level.END) ? 1 : 0;
            case OPEN_SKY -> openSky(level, pos) ? 1 : 0;
            case POWERED_BLOCK -> level.getBestNeighborSignal(pos);
            case MOONLIT_BLOCK -> nightByTime(level) && openSky(level, pos) ? 1 : 0;
            case THUNDER -> level.isThundering() ? 1 : 0;
            case SNEAKING -> player.isShiftKeyDown() ? 1 : 0;
            case BRIGHT_LIGHT -> brightLight(level, pos) ? 1 : 0;
            case WET -> (shot == null ? player.isInWaterOrRain() : shot.submerged() || level.isRainingAt(shot.origin())) ? 1 : 0;
            case EYES_IN_WATER -> (shot == null ? player.isEyeInFluid(FluidTags.WATER) : shot.submerged()) ? 1 : 0;
            case SUBMERGED_NOT_SNEAKING -> player.isEyeInFluid(FluidTags.WATER) && !player.isShiftKeyDown() ? 1 : 0;
            case RAIN_EXPOSED -> (shot == null ? !player.isEyeInFluid(FluidTags.WATER) && level.isRainingAt(player.blockPosition())
                    : !shot.submerged() && level.isRainingAt(shot.origin())) ? 1 : 0;
            case SPRINTING_MELEE -> player.isSprinting() ? 1 : 0;
            case ABOVE_128 -> player.getY() > 128 ? 1 : 0;
            case OTHER_DIMENSION -> !level.dimension().equals(Level.OVERWORLD) ? 1 : 0;
            case COLD -> level.getBiome(pos).value().coldEnoughToSnow(pos) ? 1 : 0;
            case HOT -> level.getBiome(pos).value().getBaseTemperature() >= 1.5F ? 1 : 0;
            case MILD -> {
                var biome = level.getBiome(pos).value();
                yield !biome.coldEnoughToSnow(pos) && biome.getBaseTemperature() < 1.5F ? 1 : 0;
            }
            case EXTREME_TEMPERATURE -> {
                var biome = level.getBiome(pos).value();
                yield biome.coldEnoughToSnow(pos) || biome.getBaseTemperature() >= 1.5F ? 1 : 0;
            }
            case WOODLAND -> level.getBiome(pos).is(WOODLAND) ? 1 : 0;
            case MISSING_HEALTH -> 1 - Math.clamp(player.getHealth()/player.getMaxHealth(), 0F, 1F);
            case CURRENT_HEALTH -> Math.clamp(player.getHealth()/player.getMaxHealth(), 0F, 1F);
            case INTACT -> gear.getMaxDamage() > 0 ? 1 - Math.clamp((double) gear.getDamageValue()/gear.getMaxDamage(), 0, 1) : 0;
            case HARD_BLOCK -> block != null && block.getDestroySpeed(level,pos) >= 3 ? 1 : 0;
            case LOW_BLAST_RESISTANCE -> block == null ? 0
                    : Math.min(1, Math.pow(3, (3.0 - block.getBlock().getExplosionResistance()) / 1.5));
            case NEAR_LAVA -> nearLava(level, pos) ? 1 : 0;
            default -> 0;
        };
    }

    private static boolean nightByTime(ServerLevel level) {
        long time = Math.floorMod(level.getDayTime(), 24000L);
        return level.dimensionType().hasSkyLight() && time >= 13000 && time < 23000;
    }

    private static boolean openSky(ServerLevel level, BlockPos position) {
        return level.dimensionType().hasSkyLight()
                && position.getY() + 1 >= level.getHeight(Heightmap.Types.MOTION_BLOCKING, position.getX(), position.getZ());
    }

    private static boolean nearLava(ServerLevel level, BlockPos pos) {
        if (level.getFluidState(pos).is(FluidTags.LAVA)) return true;
        for (var side : Direction.values()) {
            var neighbor = pos.relative(side);
            if (level.hasChunkAt(neighbor) && level.getFluidState(neighbor).is(FluidTags.LAVA)) return true;
        }
        return false;
    }

    private static boolean brightLight(ServerLevel level, BlockPos pos) {
        if (level.getMaxLocalRawBrightness(pos) >= 12) return true;
        for (var side : net.minecraft.core.Direction.values()) {
            if (level.getMaxLocalRawBrightness(pos.relative(side)) >= 12) return true;
        }
        return false;
    }

    static List<Applied> select(ServerPlayer player, ItemStack gear, TraitAction.Trigger trigger) {
        if (!EquipmentContent.isWorkingGear(gear)) return List.of();
        var level = player.serverLevel();
        var actions = select(player, ForgeboundApi.traitLevels(level, gear), trigger);
        if (trigger == TraitAction.Trigger.EQUIPPED) return actions.stream().map(action -> usesModeledEquippedEffect(action.rule())
                ? resolveEffect(level,gear,action) : action).toList();
        if (actions.isEmpty() || trigger != TraitAction.Trigger.ATTACK && trigger != TraitAction.Trigger.REWARD
                && trigger != TraitAction.Trigger.HIT && trigger != TraitAction.Trigger.DEFENSE && trigger != TraitAction.Trigger.STRIKE) return actions;
        return actions.stream().map(action -> resolveEffect(level, gear, action)).toList();
    }

    private static boolean usesModeledEquippedEffect(TraitAction rule) {
        var scope = rule.scope();
        var kind = rule.kind();
        return scope.modelsArea() || scope.intervalStat().isPresent() || scope.amountStat().isPresent()
                && (kind.usesEquippedAmountStat() || kind == TraitAction.Kind.CLEANSE || kind == TraitAction.Kind.AURA);
    }

    static List<Applied> select(ServerPlayer player, Map<ResourceLocation,Integer> levels, TraitAction.Trigger trigger) {
        return select(player, levels, rule -> rule.kind().trigger() == trigger);
    }

    private static List<Applied> select(ServerPlayer player, Map<ResourceLocation,Integer> levels, Predicate<TraitAction> filter) {
        if (levels.isEmpty()) return List.of();
        var rules = MaterialReload.traitRules(player.server.getResourceManager());
        var results = new ArrayList<Applied>();
        levels.forEach((trait, rank) -> rules.action(trait).filter(filter)
                .ifPresent(rule -> results.add(new Applied(rule, Math.min(rank, rule.levelCap()), Optional.of(trait)))));
        return List.copyOf(results);
    }

    static void launch(ServerPlayer player, ItemStack launcher, ItemStack ammo, Projectile projectile) {
        LootLuck.captureShot(player,launcher,ammo,projectile);
        if (player.hasInfiniteMaterials()) return;
        if (projectile instanceof ModularProjectile thrown) thrown.recordThrowSource(launcher);
        var level = player.serverLevel();
        var launcherLevels = ForgeboundApi.traitLevels(level,launcher);
        var ammoLevels = launcher == ammo ? Map.<ResourceLocation,Integer>of()
                : RangedTraitEffects.ammunitionLevels(level,launcher,ammo);
        var launcherEffects = select(player,launcher,TraitAction.Trigger.EQUIPPED);
        var ammoEffects = EquipmentContent.isWorkingGear(ammo)
                ? select(player,ammoLevels,TraitAction.Trigger.EQUIPPED) : List.<Applied>of();
        var rules = MaterialReload.traitRules(player.server.getResourceManager());
        MaterialLuck.launch(player,rules,launcher,launcherLevels,ammo,ammoLevels,projectile);
        LootLuck.applyShotLuck(rules,launcher,launcherLevels,ammo,ammoLevels,projectile);
        int launcherBounces = RangedTraitEffects.get(launcher).blockBounces();
        int ammoBounces = launcher == ammo ? 0 : RangedTraitEffects.launchAmmo(level,launcher,ammo).blockBounces();
        ProjectileRebounds.capture(projectile,Math.max(launcherBounces,ammoBounces));
        var nativeLauncher = EquipmentActions.nativeTraits(level,launcher);
        var nativeAmmo = launcher == ammo ? Map.<ResourceLocation,Integer>of()
                : RangedTraitEffects.ammunitionLevels(level,launcher,ammo,true);
        var combined = new TreeMap<>(launcherLevels);
        ammoLevels.forEach((key, rank) -> combined.merge(key, rank, Math::max));
        var sources = new ShotSources(launcher,launcherLevels,ammo,ammoLevels);
        var attackRules = select(player,combined,TraitAction.Trigger.ATTACK);
        UnaryOperator<Applied> captureEffect = action -> usesModeledEffect(action) ? sources.strongest(action,
                (gear,candidate) -> resolveEffect(level, gear, candidate), EFFECT_ORDER) : action;
        double shieldChance = ofKind(attackRules,TraitAction.Kind.SHIELD_PIERCE).stream().map(captureEffect)
                .mapToDouble(Applied::chance).max().orElse(0);
        ConditionalMaterialCombat.captureLaunchEffects(player,projectile,launcher,ammo,nativeLauncher,nativeAmmo,shieldChance);
        StockTraits.recordShot(player,launcher,ammo,projectile,nativeLauncher,nativeAmmo);
        ProjectileTraitSnapshot.capture(level,projectile,launcher,ammo,nativeLauncher,nativeAmmo);
        if (combined.isEmpty()) return;
        double damage = bonus(player, combined, TraitAction.Kind.DAMAGE, player.blockPosition(), null, launcher, true)
                + EquippedMaterialTraits.rangedBonus(player,launcher,launcherEffects,ammo,ammoEffects);
        if (damage != 0) projectile.getPersistentData().putDouble(SHOT_DAMAGE, damage);
        var channel = TraitAction.Channel.RANGED;
        double launched = MaterialVolatility.fluctuation(player,launcher,channel,launcherEffects);
        double fitted = MaterialVolatility.fluctuation(player,ammo,channel,ammoEffects);
        double shift = Math.abs(launched) >= Math.abs(fitted) ? launched : fitted;
        if (shift != 0) projectile.getPersistentData().putDouble(SHOT_FLUCTUATION,shift);
        store(projectile,SHOT_PIERCE_RULES,ofKind(attackRules,TraitAction.Kind.PIERCE).stream().map(captureEffect).toList());
        store(projectile,SHOT_CRITICAL_RULES,ofKind(attackRules,TraitAction.Kind.CRITICAL_STRIKE).stream().map(captureEffect).toList());
        var impacts = select(player, combined, TraitAction.Trigger.HIT).stream()
                .filter(impact -> impact.rule().when() != TraitAction.When.MELEE_DAMAGE)
                .filter(impact -> projectile instanceof ModularFishingHook || !requiresFundedDrain(impact))
                .map(impact -> captureImpact(level, sources, impact)).toList();
        store(projectile, SHOT_EFFECTS, impacts);
        ProjectileMedals.record(player,projectile,impacts);
        store(projectile, SHOT_REWARDS, select(player, combined, TraitAction.Trigger.REWARD).stream()
                .map(action -> captureReward(level, sources, action, captureEffect)).toList());
        var targetEffects = select(player, combined, rule -> rule.kind() == TraitAction.Kind.TARGET_DAMAGE
                || rule.combat().targetFilter().damageAdjustment().isPresent() && !rule.combat().targetFilter().meleeOnly()).stream()
                .map(action -> {
                    var modifier = action.rule().combat().targetFilter().damageAdjustment().orElse(null);
                    if (modifier == null) return captureEffect.apply(action);
                    if (modifier.amountStat().isEmpty()) return action;
                    return sources.strongest(action,(gear,candidate) -> candidate.withAmount(amountFor(level,gear,candidate,modifier,candidate.rank())),
                            Comparator.comparingDouble(Applied::amount));
                }).toList();
        store(projectile, SHOT_TARGETS, targetEffects);
        var strikes = select(player,combined,TraitAction.Trigger.STRIKE);
        store(projectile, SHOT_DIRECT, ofKind(strikes,TraitAction.Kind.DIRECT_DAMAGE).stream().map(captureEffect).toList());
        if (projectile instanceof ModularProjectile thrown && thrown.isHandThrown()) {
            store(projectile,SHOT_STRIKES,strikes.stream().filter(action -> {
                var kind = action.rule().kind();
                return kind.countsStrikes() || kind == TraitAction.Kind.BLOOD_DAMAGE || kind == TraitAction.Kind.CHANCE_DAMAGE;
            }).map(action -> action.rule().scope().modelsArea() ? captureImpact(level,sources,action) : action).toList());
        }
    }

    private static List<Applied> ofKind(List<Applied> actions, TraitAction.Kind kind) {
        return actions.stream().filter(action -> action.rule().kind() == kind).toList();
    }

    private static boolean requiresFundedDrain(Applied action) {
        return action.rule().kind() == TraitAction.Kind.DRAIN_HEALTH && action.rule().combat().drain().wearPerLevel() > 0;
    }

    static void captureFundedDrain(Projectile projectile, Collection<Applied> paid) {
        var impacts = new java.util.ArrayList<>(load(projectile, SHOT_EFFECTS));
        impacts.removeIf(TriggeredMaterialTraits::requiresFundedDrain);
        impacts.addAll(paid);
        impacts.sort(Comparator.comparing(action -> action.id().orElse(null), Comparator.nullsFirst(Comparator.naturalOrder())));
        store(projectile, SHOT_EFFECTS, impacts);
    }

    private static Applied captureImpact(ServerLevel level, ShotSources sources, Applied impact) {
        return usesModeledEffect(impact) ? sources.strongest(impact, (gear, candidate) -> resolveEffect(level, gear, candidate), HIT_ORDER) : impact;
    }

    private static boolean usesModeledEffect(Applied action) {
        var scope = action.rule().scope();
        return scope.chanceStat().isPresent() || scope.amountStat().isPresent()
                || scope.modelsArea()
                || scope.emptyExperience().flatMap(TraitAction.EmptyExperience::pointsStat).isPresent()
                || action.rule().combat().hitStatus().durationStat().isPresent();
    }

    private static Applied resolveEffect(ServerLevel level, ItemStack gear, Applied action) {
        var scope = action.rule().scope();
        var resolved = scope.chanceStat().isPresent() ? action.withChance(chanceFor(level, gear, action, action.rank())) : action;
        if (scope.amountStat().isPresent()) {
            var amount = modeledValue(level, gear, action, scope.amountStat().orElseThrow());
            resolved = resolved.withAmount(resolvedAmount(action.rule(), action.rank(), amount));
        }
        var duration = action.rule().combat().hitStatus().durationStat();
        if (duration.isPresent()) {
            var base = modeledValue(level, gear, action, duration.orElseThrow());
            resolved = resolved.withDuration(resolvedDuration(action.rule(),action.rank(),base));
        }
        var empty = scope.emptyExperience().orElse(null);
        if (empty != null && empty.pointsStat().isPresent()) {
            resolved = resolved.withEmptyExperience(empty.fittedPoints(action.rank(),modeledValue(level,gear,action,empty.pointsStat().orElseThrow())));
        }
        if (scope.modelsArea()) {
            var radius = scope.areaRadiusStat().map(stat -> modeledValue(level,gear,action,stat)).orElseGet(OptionalDouble::empty);
            var targets = scope.areaTargetsStat().map(stat -> modeledValue(level,gear,action,stat)).orElseGet(OptionalDouble::empty);
            resolved = resolved.withArea(action.rule().fittedArea(radius,targets));
        }
        if (scope.intervalStat().isPresent()) {
            var interval = modeledValue(level,gear,action,scope.intervalStat().orElseThrow());
            resolved = resolved.withInterval(action.rule().fittedInterval(interval));
        }
        return resolved;
    }

    private static Applied captureReward(ServerLevel level, ShotSources sources, Applied action, UnaryOperator<Applied> captureEffect) {
        if (!action.rule().usesPartWeightedReward() || !usesModeledEffect(action)) return captureEffect.apply(action);
        return sources.strongest(action, (gear, candidate) -> resolveEffect(level,gear,candidate)
                .withRewardSource(EquipmentContent.gearPartIds(gear).size()), WEIGHTED_REWARD_ORDER);
    }

    static double criticalChance(ServerPlayer player, ItemStack weapon) {
        return attackChance(player,weapon,TraitAction.Kind.CRITICAL_STRIKE);
    }

    static double attackChance(ServerPlayer player, ItemStack weapon, TraitAction.Kind kind) {
        return ofKind(select(player, weapon, TraitAction.Trigger.ATTACK),kind).stream()
                .mapToDouble(Applied::chance).max().orElse(0);
    }

    static double conditionalDamage(ServerPlayer player, ItemStack gear, TraitAction.Kind kind) {
        if (!EquipmentContent.isWorkingGear(gear)) return 0;
        var level = player.serverLevel();
        return select(player, ForgeboundApi.traitLevels(level,gear), rule -> rule.kind() == kind).stream().mapToDouble(action -> {
            var rule = action.rule();
            var value = rule.scope().damageStat().map(source -> modeledValue(level, gear, action, source))
                    .orElseGet(OptionalDouble::empty);
            return resolvedConditionalDamage(rule, action.rank(), value);
        }).max().orElse(0);
    }

    static double resolvedConditionalDamage(TraitAction rule, int rank, OptionalDouble value) {
        return Math.max(0, value.orElse(rule.amount())) * Math.min(rank, rule.levelCap());
    }

    static double criticalChance(Projectile projectile) {
        return load(projectile,SHOT_CRITICAL_RULES).stream().mapToDouble(Applied::chance).max().orElse(0);
    }

    record TargetDamage(double multiplier, double flat) {
        static final TargetDamage NONE = new TargetDamage(0, 0);
    }

    record AttackAdjustment(double multiplier, double flat, double armorPierce) {}

    /** Apply material damage at the same pre-armor stage as older projectile stock snapshots. */
    static AttackAdjustment attackAdjustment(ServerPlayer player, EquipmentActions.Attack attack, LivingEntity target) {
        var level = player.serverLevel();
        var gear = attack.gear();
        var rules = attack.ranged() ? load(attack.projectile(), SHOT_TARGETS)
                : select(player, ForgeboundApi.traitLevels(level, gear), rule -> rule.combat().targetFilter().damageAdjustment().isPresent());
        double multiplier = 1;
        double flat = 0;
        double pierce = 0;
        for (var action : rules) {
            var rule = action.rule();
            var filter = rule.combat().targetFilter();
            var adjustment = filter.damageAdjustment().orElse(null);
            if (adjustment == null || attack.ranged() && filter.meleeOnly()
                    || adjustment.burningAttacker() && !player.isOnFire() || !targetMatches(rule, target)
                    || !attackerBlockMatches(player,filter)) continue;
            double factor = targetFactor(adjustment.condition().orElse(rule.when()), attack.ranged(), target);
            if (factor <= 0) continue;
            double amount = attack.ranged() ? action.amount() : amountFor(level, gear, action, adjustment, action.rank());
            double rain = adjustment.rainMultiplier();
            if (rain != 1 && level.isRainingAt(target.blockPosition())) amount *= rain;
            if (adjustment.flat()) flat += amount * factor;
            else multiplier *= 1 + Math.max(-.75, amount * factor);
            pierce = Math.max(pierce, adjustment.armorPiercePerLevel() * Math.min(action.rank(), adjustment.levelCap()) * factor);
        }
        return new AttackAdjustment(multiplier, flat, Math.min(1, pierce));
    }

    static TargetDamage targetDamage(ServerPlayer player, EquipmentActions.Attack attack, LivingEntity target) {
        var rules = attack.ranged() ? load(attack.projectile(), SHOT_TARGETS)
                : ofKind(select(player,attack.gear(),TraitAction.Trigger.ATTACK),TraitAction.Kind.TARGET_DAMAGE);
        if (rules.isEmpty()) return TargetDamage.NONE;
        double multiplier = 0;
        double flat = 0;
        for (var action : rules) {
            var rule = action.rule();
            var filter = rule.combat().targetFilter();
            if (filter.damageAdjustment().isPresent() || attack.ranged() && filter.meleeOnly() || !targetMatches(rule, target)
                    || !attackerBlockMatches(player,filter)) continue;
            double amount = action.amount() * targetFactor(rule.when(), attack.ranged(), target);
            if (rule.when() == TraitAction.When.FIRE_VULNERABLE_TARGET || rule.when() == TraitAction.When.ARMOR_COVERAGE) flat += amount;
            else multiplier += amount;
        }
        return new TargetDamage(multiplier, flat);
    }

    private static boolean attackerBlockMatches(ServerPlayer player,TraitAction.TargetFilter filter) {
        var namespaces = filter.attackerBlockNamespaces();
        if (namespaces.isEmpty()) return true;
        var footing = player.serverLevel().getBlockState(player.getOnPos()).getBlock();
        return namespaces.contains(BuiltInRegistries.BLOCK.getKey(footing).getNamespace());
    }

    private static double targetFactor(TraitAction.When when, boolean ranged, LivingEntity target) {
        return switch (when) {
            case ALWAYS -> 1;
            case MELEE_DAMAGE -> ranged ? 0 : 1;
            case NIGHT_OR_END -> nightOrEndAtImpact(target.level()) ? 1 : 0;
            case PROJECTILE_SUBMERGED -> ranged && target.isUnderWater() ? 1 : 0;
            case FIRE_IMMUNE_TARGET -> target.fireImmune() ? 1 : 0;
            case FIRE_VULNERABLE_TARGET -> !ranged && !target.fireImmune() ? 1 : 0;
            case UNARMORED_TARGET -> target.getArmorValue() == 0 ? 1 : 0;
            case FULL_HEALTH_TARGET -> target.getHealth() >= target.getMaxHealth() ? 1 : 0;
            case ARMOR_COVERAGE -> {
                int covered = 0;
                for (var piece : target.getArmorSlots()) if (!piece.isEmpty()) covered++;
                yield covered / 4.0 * (ranged ? .5 : 1);
            }
            default -> 0;
        };
    }

    static boolean nightOrEndAtImpact(Level level) {
        return level.dimension().equals(Level.END) || level.dimensionType().hasSkyLight() && level.isNight();
    }

    static boolean targetMatches(TraitAction rule,LivingEntity target) {
        var filter = rule.combat().targetFilter();
        var type = target.getType();
        return rule.combat().targetTag().map(tag -> type.is(TagKey.create(Registries.ENTITY_TYPE,tag))).orElse(true)
                && (filter.namespaces().isEmpty() || filter.namespaces().contains(BuiltInRegistries.ENTITY_TYPE.getKey(type).getNamespace()))
                && filter.excludedTag().map(tag -> !type.is(TagKey.create(Registries.ENTITY_TYPE,tag))).orElse(true)
                && filter.maxTargetLight().filter(max -> target.level().getMaxLocalRawBrightness(target.blockPosition()) > max).isEmpty();
    }

    static double shotDirect(Projectile projectile) {
        return load(projectile,SHOT_DIRECT).stream().mapToDouble(Applied::amount).sum();
    }

    static List<Applied> strikeRules(ServerPlayer player, EquipmentActions.Attack attack, ItemStack weapon) {
        if (!EquipmentContent.isWorkingGear(weapon)) return List.of();
        return attack.ranged() ? load(attack.projectile(),SHOT_STRIKES) : select(player,weapon,TraitAction.Trigger.STRIKE);
    }

    static double shotDamage(Projectile projectile) {
        var state = projectile.getPersistentData();
        double shift = projectile instanceof AbstractArrow arrow && arrow.isCritArrow() ? state.getDouble(SHOT_FLUCTUATION) : 0;
        return Math.max(-.75,state.getDouble(SHOT_DAMAGE)+shift);
    }
    static double armorPierce(ServerPlayer player, EquipmentActions.Attack attack) {
        var projectile = attack.projectile();
        var effects = attack.ranged() ? load(projectile,SHOT_PIERCE_RULES)
                : ofKind(select(player,attack.gear(),TraitAction.Trigger.ATTACK),TraitAction.Kind.PIERCE);
        double legacy = attack.ranged() ? projectile.getPersistentData().getDouble(SHOT_PIERCE) : 0;
        if (effects.isEmpty()) return legacy;
        double luck = MaterialLuck.attack(player,projectile);
        return legacy + effects.stream().filter(action -> action.rolls(player,luck)).mapToDouble(Applied::amount).sum();
    }

    private static void store(Projectile projectile, String key, List<Applied> actions) {
        if (!actions.isEmpty()) projectile.getPersistentData().put(key, Applied.LIST.encodeStart(NbtOps.INSTANCE, actions).getOrThrow());
    }

    private static List<Applied> load(Projectile projectile, String key) {
        var encoded = projectile.getPersistentData().get(key);
        return encoded == null ? List.of() : Applied.LIST.parse(NbtOps.INSTANCE, encoded).result().orElse(List.of());
    }

    static List<Applied> killRewards(ServerPlayer player, EquipmentActions.Attack attack) {
        return attack.ranged() ? load(attack.projectile(), SHOT_REWARDS) : select(player, attack.gear(), TraitAction.Trigger.REWARD);
    }

    static List<Applied> hitRules(ServerPlayer player, EquipmentActions.Attack attack) {
        return attack.ranged() ? load(attack.projectile(), SHOT_EFFECTS) : select(player, attack.gear(), TraitAction.Trigger.HIT);
    }

    static int resolvedDuration(TraitAction rule,int rank,OptionalDouble base) {
        boolean freezing = rule.kind() == TraitAction.Kind.FREEZE || rule.kind() == TraitAction.Kind.ATTACKER_FREEZE;
        if (base.isEmpty()) return freezing ? rule.freezeTicks(rank) : rule.statusTicks(rank);
        int effectiveRank = Math.min(rank,rule.levelCap());
        if (rule.combat().hitStatus().durationStatBaseOnly()) {
            int extraPerLevel = freezing ? rule.combat().freezing().extraTicksPerLevel() : rule.combat().hitStatus().extraTicksPerLevel();
            double ticks = base.getAsDouble() + extraPerLevel * Math.max(0,effectiveRank - 1);
            return (int)Math.clamp(Math.round(ticks),0,12000);
        }
        return (int)Math.clamp(Math.round(base.getAsDouble() * effectiveRank),0,freezing ? 12000 : Integer.MAX_VALUE);
    }

    private static double amountFor(ServerLevel level, ItemStack gear, Applied action, TraitAction.DamageAdjustment modifier, int rank) {
        if (rank <= 0) return 0;
        var stat = modifier.amountStat();
        var base = stat.isEmpty() ? OptionalDouble.empty() : modeledValue(level,gear,action,stat.orElseThrow());
        return resolvedDamage(action.rule(),modifier,rank,base);
    }

    static double resolvedDamage(TraitAction rule,TraitAction.DamageAdjustment modifier,int rank,OptionalDouble base) {
        double fallback = rule.kind() == TraitAction.Kind.MINING ? 0 : rule.amount();
        return base.orElse(fallback) * Math.min(rank,Math.min(rule.levelCap(),modifier.levelCap()));
    }

    static OptionalDouble modeledValue(ServerLevel level, ItemStack gear, Applied effect, TraitAction.ModelStat stat) {
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        return EquipmentActions.actionStat(rules,gear,EquipmentContent.traitParts(gear),effect.id().orElseThrow(),stat.model(),stat.stat());
    }

    static double strongestEquippedAmount(MaterialTraits rules,ItemStack gear,Map<ResourceLocation,Integer> levels,TraitAction.Kind kind) {
        if (levels.isEmpty()) return 0;
        var parts = EquipmentContent.traitParts(gear);
        return levels.entrySet().stream().mapToDouble(entry -> rules.action(entry.getKey())
                .filter(action -> action.kind() == kind)
                .map(action -> fittedAmount(rules,gear,parts,entry.getKey(),action,entry.getValue()))
                .orElse(0d)).max().orElse(0);
    }

    private static double chanceFor(ServerLevel level, ItemStack gear, Applied action, int rank) {
        if (rank <= 0) return 0;
        var rule = action.rule();
        return resolvedChance(rule,rank,modeledValue(level,gear,action,rule.scope().chanceStat().orElseThrow()));
    }

    static double fittedChance(MaterialTraits rules, ItemStack gear, List<ForgeboundApi.Part> parts,
                               ResourceLocation id, TraitAction rule, int rank) {
        var value = EquipmentActions.actionStat(rules, gear, parts, id, rule.scope().chanceStat());
        return resolvedChance(rule, rank, value);
    }

    static double fittedAmount(MaterialTraits rules, ItemStack gear, List<ForgeboundApi.Part> parts,
                               ResourceLocation id, TraitAction rule, int rank) {
        return resolvedAmount(rule, rank, EquipmentActions.actionStat(rules, gear, parts, id, rule.scope().amountStat()));
    }

    static double resolvedChance(TraitAction rule,int rank,OptionalDouble base) {
        int times = switch (rule.kind()) {
            case EVADE, DODGE_STEP, PROJECTILE_DEFLECT, NUGGET, MINED_REPAIR, MINING_STATUS,
                    ITEM_DROP, KILL_DROP, SPAWN_SLIME, EXPERIENCE, COPY_DROPS, KILL_HEAL,
                    SAVE_WEAR, REPAIR_TICK, COATING_GROWTH, MULTISHOT, REACTIVE_BLAST, ATTACKER_DISPLACE, REFLECT_KNOCKBACK -> 1;
            default -> Math.min(rank, rule.levelCap());
        };
        double fallback = rule.kind() == TraitAction.Kind.REDUCE_WEAR ? rule.amount() : rule.chance();
        return Math.clamp(base.orElse(fallback) * times, 0, 1 - rule.scope().extraWearChance());
    }

    static double resolvedAmount(TraitAction rule, int rank, OptionalDouble value) {
        int level = rule.fixedRewardQuantity() ? 1 : Math.min(rank, rule.levelCap());
        if (rule.kind() == TraitAction.Kind.AURA) return rule.aura().orElseThrow().scaledAmount(level,value);
        double base = Math.clamp(value.orElse(rule.amount()), 0, 64);
        if (rule.kind().usesEquippedAmountStat()) return rule.equippedAmount(rank,base);
        double amount = base * level;
        return switch (rule.kind()) {
            case PIERCE, REFLECT_DAMAGE, REFLECT_KNOCKBACK -> Math.min(1, amount);
            case ATTACKER_DISPLACE -> Math.min(12,amount);
            case DAMAGE_ARMOR -> Math.round(base) * level;
            case PROTECTION -> Math.min(1, base) * level;
            case PROTECTION_CAP -> Math.min(TraitAction.MAX_PROTECTION_CAP_BONUS, amount);
            case BLOCK_CAPACITY -> Math.min(TraitAction.MAX_BLOCK_BONUS, amount);
            case BLOCK_CAPACITY_SCALE -> Math.min(TraitAction.MAX_BLOCK_SCALE, amount);
            case SHIELD_RECOVERY -> Math.min(TraitAction.MAX_SHIELD_RECOVERY, amount);
            case BLOCK_DRAIN -> Math.min(8, amount);
            case BLOCK_ARROW_REPAIR -> Math.min(16, Math.round(base) * level);
            case BLOCK_PROJECTILE_REFLECT -> Math.min(TraitAction.MAX_REFLECTION_WEAR, Math.round(base) * level);
            case QUICK_CHARGE, SCOPE -> Math.min(.75, amount);
            case MULTISHOT -> Math.min(2, Math.round(base) * level);
            case IMPALING -> Math.min(5, Math.round(base) * level);
            case CRYSTALSHOT -> Math.min(20, Math.round(base) * level);
            case PROJECTILE_BOUNCE -> Math.clamp(Math.round(base) * (2L * level - 1), 0, TraitAction.MAX_PROJECTILE_BOUNCES);
            case PROJECTILE_KNOCKBACK -> Math.min(3, amount);
            default -> amount;
        };
    }

    static void hit(ServerPlayer player, EquipmentActions.Attack attack, LivingEntity target, float damage) {
        if (target == player) return;
        boolean critical = LifeDrain.takeCritical(player,target,attack);
        var effects = hitRules(player,attack);
        if (effects.isEmpty()) return;
        var weapon = attack.weaponState();
        boolean working = EquipmentContent.isWorkingGear(weapon);
        boolean changed = false;
        double luck = MaterialLuck.attack(player,attack.projectile());
        double knockback = 0;
        for (var impact : effects) {
            var rule = impact.rule;
            if (rule.kind() == TraitAction.Kind.OLYMPIC) {
                if (attack.ranged()) ProjectileMedals.award(player,attack.projectile(),target,impact,luck);
                continue;
            }
            if (rule.when() == TraitAction.When.THUNDER_OPEN_SKY
                    && (!player.serverLevel().isThundering() || !player.serverLevel().canSeeSky(target.blockPosition()))) continue;
            if (rule.when() == TraitAction.When.MELEE_DAMAGE && attack.ranged()) continue;
            if (rule.kind() == TraitAction.Kind.STATUS && (attack.ranged() && rule.combat().targetFilter().meleeOnly()
                    || !targetMatches(rule,target))) continue;
            if (!impact.rolls(player,luck)) continue;
            if (rule.kind() == TraitAction.Kind.GEAR_MELTING) {
                if (working) changed |= GearProcessing.meltHit(player,weapon,target,damage,impact);
                continue;
            }
            if (rule.kind() == TraitAction.Kind.PARRYING) {
                if (!attack.ranged()) DefenseCombat.openParry(player,attack.gear(),Math.min(40,rule.duration()*impact.rank()));
                continue;
            }
            if (rule.kind() == TraitAction.Kind.HEAL) {
                if (impact.amount() > 0) player.heal((float)impact.amount());
                continue;
            }
            if (rule.kind() == TraitAction.Kind.DRAIN_HEALTH) {
                LifeDrain.hit(player,target,attack,damage,impact,critical);
                continue;
            }
            if (rule.kind() == TraitAction.Kind.STORE_ENERGY) {
                var storage = working ? FluxUpgrade.storage(weapon) : null;
                if (storage != null) changed |= storage.receiveEnergy((int)impact.amount(),false) > 0;
                continue;
            }
            if (rule.kind().usesHitVariants()) {
                MaterialHitVariants.apply(player,target,impact,luck);
                continue;
            }
            if (rule.kind() == TraitAction.Kind.METEOR) {
                MaterialBursts.fall(player,target,impact);
                continue;
            }
            if (rule.kind().area()) {
                boolean usesEnergy = rule.kind() == TraitAction.Kind.POWER_PULSE;
                if (!usesEnergy || working) {
                    changed |= MaterialAreaCombat.apply(player,usesEnergy ? weapon : attack.gear(),target,impact);
                }
                continue;
            }
            if (rule.kind() == TraitAction.Kind.STATUS) {
                var hit = rule.combat().hitStatus();
                if (attack.ranged() && hit.meleeOnly()) continue;
                var recipient = hit.onAttacker() ? player : target;
                var kind = EquipmentContent.gearKind(attack.gear());
                int bonus = !attack.ranged() && kind != null && (kind.isMeleeWeapon() || kind.isSmallAxe()) ? hit.weaponAmplifierBonus() : 0;
                if ((hit.onAttacker() || recipient.isAlive()) && (!hit.freezableTarget() || target.canFreeze())) {
                    applyHitStatus(player, recipient, impact, bonus);
                }
                continue;
            }
            if (!target.isAlive()) continue;
            switch (rule.kind()) {
                case IGNITE -> {
                    if (!target.fireImmune() && impact.durationTicks() > 0) target.igniteForTicks(impact.durationTicks());
                }
                case TELEPORT_WARD -> StockTraits.ward(target, impact.durationTicks());
                case SPILLING -> {
                    if (working) {
                        var direct = attack.ranged() ? attack.projectile() : player;
                        changed |= EquipmentFluidEffects.spend(player,direct,target,weapon,impact);
                    }
                }
                case COPY_HARMFUL -> MaterialAreaCombat.copyHarmful(player,player,List.of(target),rule.duration(),true);
                case STEAL_AIR -> stealAir(player,target,(int)Math.min(300,impact.amount()));
                case DAMPEN_KNOCKBACK -> WearerMaterialTraits.dampen(player,target,rule.equippedAmount(impact.rank()));
                case PROJECTILE_KNOCKBACK -> {
                    if (attack.ranged()) knockback += impact.amount();
                }
                case TRANSFER_FIRE -> {
                    int fromAttacker = Math.min(rule.duration(), player.getRemainingFireTicks());
                    if (fromAttacker > 0 && !target.fireImmune()) {
                        long duration = (long)Math.max(0,target.getRemainingFireTicks()) + fromAttacker;
                        target.igniteForTicks((int)Math.min(12000,duration));
                    }
                }
                case VOID_PULL -> MaterialHitVariants.pullDown(target,impact.amount());
                case DISPLACE -> {
                    if (!attack.ranged()) MaterialBlink.displace(player,target,Math.min(12,impact.amount()));
                }
                case RADIANCE -> {
                    if (target.getType().is(net.minecraft.tags.EntityTypeTags.SENSITIVE_TO_SMITE))
                        target.igniteForTicks(rule.equipped().burnTicks());
                }
                case DAMAGE_ARMOR -> {
                    int wear = (int)impact.amount();
                    if (wear == 0) break;
                    var worn = new ArrayList<net.minecraft.world.entity.EquipmentSlot>();
                    for (var slot : net.minecraft.world.entity.EquipmentSlot.values())
                        if (slot.getType() == net.minecraft.world.entity.EquipmentSlot.Type.HUMANOID_ARMOR
                                && target.getItemBySlot(slot).isDamageableItem()) worn.add(slot);
                    if (!worn.isEmpty()) {
                        var slot = worn.get(player.getRandom().nextInt(worn.size()));
                        target.getItemBySlot(slot).hurtAndBreak(wear, target, slot);
                    }
                }
                case FREEZE -> MaterialFreezing.apply(target,impact);
                default -> { }
            }
        }
        if (changed) attack.syncWeaponState();
        if (knockback > 0 && target.isAlive()) {
            var motion = attack.projectile().getDeltaMovement();
            if (motion.horizontalDistanceSqr() > 1e-6) target.knockback(Math.min(3,knockback),-motion.x,-motion.z);
        }
    }

    private static void applyHitStatus(ServerPlayer source, LivingEntity recipient, Applied impact, int bonus) {
        var rule = impact.rule();
        int duration = impact.durationTicks();
        if (duration <= 0) return;
        rule.effect().flatMap(BuiltInRegistries.MOB_EFFECT::getHolder).ifPresent(effect -> {
            int ticks = duration;
            int amplifier = Math.min(255,rule.statusAmplifier(impact.rank())+bonus);
            var stacking = rule.combat().hitStatus().stacking().orElse(null);
            if (stacking != null) {
                var current = recipient.getEffect(effect);
                if (current != null && !current.isInfiniteDuration()) {
                    ticks = (int) Math.min(stacking.maxTicks(), (long) ticks + current.getDuration());
                    amplifier = Math.max(amplifier,current.getAmplifier()+1);
                }
                ticks = Math.min(ticks,stacking.maxTicks());
                amplifier = Math.min(amplifier,stacking.maxLevel()-1);
            }
            recipient.addEffect(new MobEffectInstance(effect,ticks,amplifier),source);
        });
    }

    private static void stealAir(ServerPlayer player, LivingEntity target, int limit) {
        int air = Math.clamp((long)target.getAirSupply() + 20, 0, limit);
        if (air == 0) return;
        target.setAirSupply(target.getAirSupply() - air);
        player.setAirSupply((int)Math.min(player.getMaxAirSupply(),(long)player.getAirSupply() + air));
    }
}
