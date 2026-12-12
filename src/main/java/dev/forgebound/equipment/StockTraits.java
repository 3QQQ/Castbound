package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.WeakHashMap;

/** Behaviors used by the default stock bindings and by opt-in data packs. */
public final class StockTraits {
    static final ResourceLocation ACTION_MODEL = EquipmentContent.id("stock_actions");
    static final int FULL_CHARGE = 100;
    static final ResourceLocation CHRYSOPHILITE = EquipmentContent.id("chrysophilite");
    public static final ResourceLocation TRANSCENDENT = EquipmentContent.id("transcendent");
    private static final ResourceLocation FIRE = EquipmentContent.id("fire");
    static final ResourceLocation BLAST = EquipmentContent.id("blast_protection");
    static final ResourceLocation AQUA = EquipmentContent.id("aqua");
    private static final ResourceLocation REDSTONE = EquipmentContent.id("redstone_link");
    private static final ResourceLocation HOLY = EquipmentContent.id("holy");
    private static final ResourceLocation SHARP = EquipmentContent.id("sharp");
    static final ResourceLocation CONDUCTIVE = EquipmentContent.id("conductive");
    private static final ResourceLocation DARK = EquipmentContent.id("dark");
    private static final ResourceLocation STARLIGHT = EquipmentContent.id("starlight");
    static final ResourceLocation ELASTIC = EquipmentContent.id("slimey");
    private static final ResourceLocation CRYSTAL = EquipmentContent.id("crystal");
    private static final ResourceLocation ESSENCE = EquipmentContent.id("essence");
    static final ResourceLocation CHARGED = EquipmentContent.id("charged");
    private static final TraitAction.HeldCharge LEGACY_CHARGE = new TraitAction.HeldCharge(0,1,
            Optional.of(new TraitAction.ModelStat(ACTION_MODEL,"charge_per_second")),
            Optional.of(new TraitAction.ModelStat(ACTION_MODEL,"charged_damage_multiplier")));
    private static final TraitAction.WornReduction LEGACY_BLAST = new TraitAction.WornReduction(TraitAction.WornChannel.EXPLOSION,
            .10,Optional.of(new TraitAction.ModelStat(ACTION_MODEL,"blast_damage_reduction")),4);
    private static final TraitAction.WornReduction LEGACY_KNOCKBACK = new TraitAction.WornReduction(TraitAction.WornChannel.KNOCKBACK,
            .10,Optional.of(new TraitAction.ModelStat(ACTION_MODEL,"slime_knockback_reduction")),3);
    private static final TraitAction.WornReduction LEGACY_FALL = new TraitAction.WornReduction(TraitAction.WornChannel.FALL,
            0,Optional.of(new TraitAction.ModelStat(ACTION_MODEL,"slime_fall_reduction")),1);
    private static final Map<LivingEntity, TeleportWard> TELEPORT_WARDS = new WeakHashMap<>();

    private record TeleportWard(ResourceKey<Level> dimension, long expires) {}

    private StockTraits() {}

    public static void register() {
        for (var name : List.of("crystal", "essence", "charged", "self_repair", "steeleaf_refill", "blast_protection", "aqua", "redstone_link", "arcane",
                "sharp", "starlight", "slimey", "sealed_surface", "stonebound", "jagged", "block_inspection",
                "heavy", "ultimate", "transcendent", "quantum", "naquadah")) {
            ForgeboundApi.registerTrait(EquipmentContent.id(name), new ForgeboundApi.Trait() {});
        }
        ForgeboundApi.registerTrait(HOLY, new ForgeboundApi.Trait() {});
        ForgeboundApi.registerTrait(MagneticEffect.TRAIT, new ForgeboundApi.Trait() {});
        ForgeboundApi.registerTrait(CHRYSOPHILITE, new ForgeboundApi.Trait() {});
        Soulbound.register();
        for (var effect : HitEffect.values()) ForgeboundApi.registerTrait(effect.id,effect);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, StockTraits::protectAgainstBlast);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, StockTraits::absorbKnockback);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, StockTraits::weaponDamage);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, StockTraits::crystalCritical);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, StockTraits::essenceMobDrops);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, StockTraits::essenceCropDrops);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, StockTraits::miningConditions);
        NeoForge.EVENT_BUS.addListener(StockTraits::keepEnderMobInPlace);
    }

    private static void weaponDamage(LivingIncomingDamageEvent event) {
        var attack = EquipmentActions.playerAttack(event.getSource());
        if (attack == null || event.getAmount() <= 0
                || !(attack.attacker() instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return;
        var effects = impactEffects(player,attack);
        if (attack.projectile() instanceof AbstractArrow projectile && !projectile.isCritArrow()
                && MaterialLuck.roll(player.getRandom(),Math.max(effects.crystalChance(), TriggeredMaterialTraits.criticalChance(projectile)),
                        MaterialLuck.attack(player,projectile))) {
            event.setAmount(event.getAmount() * 1.5F);
        }
        var level = player.serverLevel();
        var target = event.getEntity();
        var adjustment = TriggeredMaterialTraits.attackAdjustment(player, attack, target);
        double multiplier = adjustment.multiplier();
        if (effects.holy() > 0 && target.getType().is(EntityTypeTags.SENSITIVE_TO_SMITE)) {
            multiplier *= 1F + 0.15F * effects.holy();
        }
        if (multiplier != 1) event.setAmount((float) (event.getAmount() * multiplier));
        double bonus = effects.sharpDamage() + adjustment.flat();
        if (!attack.ranged() && player.isOnFire()) {
            bonus += effect(player,attack.gear(),FIRE,"burning_attacker_damage");
        }
        if (effects.conductiveDamage() != 0) {
            double electric = effects.conductiveDamage();
            bonus += level.isRainingAt(target.blockPosition()) ? electric * 2 : electric;
        }
        if (effects.darkDamage() != 0 && level.getMaxLocalRawBrightness(target.blockPosition()) <= 7) {
            bonus += effects.darkDamage();
        }
        if (effects.starlightDamage() != 0 && TriggeredMaterialTraits.nightOrEndAtImpact(target.level())) {
            bonus += effects.starlightDamage();
        }
        if (bonus > 0) event.setAmount(event.getAmount() + (float) bonus);
        double pierce = Math.max(0.10F * effects.sharp(), adjustment.armorPierce());
        if (pierce > 0 && !event.getSource().is(DamageTypeTags.BYPASSES_ARMOR)) {
            event.addReductionModifier(DamageContainer.Reduction.ARMOR,
                    (container, reduction) -> reduction * (float) (1 - pierce));
        }
    }

    private static RangedStockEffects impactEffects(ServerPlayer player,EquipmentActions.Attack attack) {
        if (attack.ranged()) {
            var snapshot = RangedStockEffects.read(attack.projectile());
            if (snapshot.isPresent()) return snapshot.orElseThrow();
        }
        var gear = attack.gear();
        var level = player.serverLevel();
        return resolveImpact(level,gear,EquipmentActions.nativeTraits(level,gear),attack.ranged());
    }

    private static RangedStockEffects resolveImpact(ServerLevel level,ItemStack gear,Map<ResourceLocation,Integer> traits,boolean ranged) {
        if (!EquipmentContent.isWorkingGear(gear) || traits.isEmpty()) return RangedStockEffects.NONE;
        int sharp = Math.min(3,traits.getOrDefault(SHARP,0));
        return new RangedStockEffects(
                ranged ? effect(level,gear,CRYSTAL,"crystal_critical_chance",traits.getOrDefault(CRYSTAL,0)) : 0,
                Math.min(3,traits.getOrDefault(HOLY,0)),sharp,effect(level,gear,SHARP,"sharp_damage",sharp),
                effect(level,gear,CONDUCTIVE,"conductive_damage",traits.getOrDefault(CONDUCTIVE,0)),
                effect(level,gear,DARK,"dark_damage",traits.getOrDefault(DARK,0)),
                effect(level,gear,STARLIGHT,"starlight_damage",traits.getOrDefault(STARLIGHT,0)),
                ranged ? effect(level,gear,ESSENCE,"essence_drop_chance",traits.getOrDefault(ESSENCE,0)) : 0,0,false);
    }

    static void recordShot(ServerPlayer player,ItemStack launcher,ItemStack ammo,Projectile projectile,
                           Map<ResourceLocation,Integer> launcherTraits,Map<ResourceLocation,Integer> ammunitionTraits) {
        var level = player.serverLevel();
        var held = resolveImpact(level,launcher,launcherTraits,true);
        var ammunition = resolveImpact(level,ammo,ammunitionTraits,true);
        var snapshot = held.merge(ammunition);
        if (projectile instanceof ModularProjectile thrown && thrown.thrownByHand(launcher)) {
            var carried = thrown.carriedItem();
            double multiplier = readyCharge(level,carried);
            if (multiplier > 1) snapshot = snapshot.withCharge(multiplier,true);
        } else {
            var kind = EquipmentContent.gearKind(launcher);
            if (kind != null && (kind.isLauncher() || kind.isThrownReserve())) {
                double multiplier = readyCharge(level,launcher);
                if (multiplier > 1 && spendCharge(launcher)) {
                    snapshot = snapshot.withCharge(multiplier,false);
                }
                if (kind.isThrownReserve() && projectile instanceof ModularProjectile round
                        && round.carriedItem().remove(EquipmentContent.STOCK_CHARGE.get()) != null) {
                    round.syncCarriedItem();
                }
            }
        }
        snapshot.store(projectile);
    }

    private static void crystalCritical(CriticalHitEvent event) {
        if (event.isCriticalHit() || !(event.getEntity() instanceof ServerPlayer player) || player.hasInfiniteMaterials()
                || !(event.getTarget() instanceof LivingEntity)) return;
        var weapon = player.getMainHandItem();
        if (!EquipmentActions.meleeTool(weapon)) return;
        var level = player.serverLevel();
        int rank = EquipmentActions.nativeTraits(level, weapon).getOrDefault(CRYSTAL, 0);
        double legacy = effect(level,weapon,CRYSTAL,"crystal_critical_chance",rank);
        double chance = Math.max(legacy,TriggeredMaterialTraits.criticalChance(player,weapon));
        if (MaterialLuck.roll(player.getRandom(),chance,MaterialLuck.equipped(player))) {
            event.setCriticalHit(true);
            event.setDamageMultiplier(Math.max(1.5F, event.getDamageMultiplier()));
            event.setDisableSweep(true);
        }
    }

    private static void essenceMobDrops(LivingDropsEvent event) {
        var attack = EquipmentActions.playerAttack(event.getSource());
        if (attack != null && attack.attacker() instanceof ServerPlayer player && !player.hasInfiniteMaterials() && event.getEntity() instanceof Mob) {
            var drops = event.getDrops().stream().map(ItemEntity::getItem).toList();
            double luck = MaterialLuck.attack(player,attack.projectile());
            if (attack.ranged()) growFirstDrop(player,drops,impactEffects(player,attack).essenceChance(),luck);
            else increaseHarvestDrops(player,attack.gear(),drops,luck);
        }
    }

    private static void essenceCropDrops(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer player)) return;
        if (MaterialRewardTraits.ripe(event.getState()))
            increaseHarvestDrops(player, event.getTool(), event.getDrops().stream().map(ItemEntity::getItem).toList());
    }

    static int goldNuggets(ServerPlayer player,ItemStack tool) {
        var level = player.serverLevel();
        int rank = EquipmentActions.nativeTraits(level, tool).getOrDefault(CHRYSOPHILITE, 0);
        return (int)Math.clamp(Math.floor(effect(level,tool,CHRYSOPHILITE,"gold_nuggets",rank)),0,64);
    }

    /** Used by ordinary crop breaks and the agriculture add-on's successful harvest and replant operation. */
    public static void increaseHarvestDrops(ServerPlayer player, ItemStack gear, List<ItemStack> drops) {
        increaseHarvestDrops(player,gear,drops,MaterialLuck.equipped(player));
    }

    private static void increaseHarvestDrops(ServerPlayer player, ItemStack gear, List<ItemStack> drops, double luck) {
        if (player.hasInfiniteMaterials() || !EquipmentContent.isWorkingGear(gear)) return;
        var level = player.serverLevel();
        int rank = EquipmentActions.nativeTraits(level, gear).getOrDefault(ESSENCE, 0);
        growFirstDrop(player,drops,effect(level,gear,ESSENCE,"essence_drop_chance",rank),luck);
    }

    private static void growFirstDrop(ServerPlayer player,List<ItemStack> drops,double chance,double luck) {
        if (MaterialLuck.roll(player.getRandom(),chance,luck)) MaterialRewardTraits.growFirstExistingStack(drops,1);
    }

    static void chargeWhileHeld(ServerPlayer player, ItemStack weapon) {
        var level = player.serverLevel();
        var kind = EquipmentContent.gearKind(weapon);
        if (player.hasInfiniteMaterials() || level.getGameTime() % 20 != 0
                || !EquipmentContent.isWorkingGear(weapon) || !supportsCharge(kind)) return;
        var component = EquipmentContent.STOCK_CHARGE.get();
        var charge = chargeValues(level, weapon);
        if (!charge.active()) {
            weapon.remove(component);
            return;
        }
        int stored = weapon.getOrDefault(component, 0);
        if (stored < FULL_CHARGE && charge.pointsPerSecond() > 0) {
            weapon.set(component, Math.min(FULL_CHARGE, stored + charge.pointsPerSecond()));
        }
    }

    static boolean supportsCharge(ToolKind kind) {
        return kind != null && !kind.isPlateArmor() && !kind.isShield() && (!kind.isRanged() || kind.isLauncher() || kind.isThrownReserve());
    }

    static boolean chargesWith(ToolKind kind, MaterialTraits rules, Map<ResourceLocation,Integer> active) {
        return supportsCharge(kind) && active.keySet().stream().anyMatch(id -> chargeRule(rules,id).isPresent());
    }

    private static Optional<TraitAction.HeldCharge> chargeRule(MaterialTraits rules, ResourceLocation id) {
        var action = rules.action(id);
        if (action.isEmpty() && id.equals(CHARGED)) return Optional.of(LEGACY_CHARGE);
        return action.flatMap(rule -> rule.reserve().heldCharge());
    }

    private record ChargeValues(boolean active, int pointsPerSecond, double multiplier) {}

    private static ChargeValues chargeValues(ServerLevel level, ItemStack gear) {
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var parts = EquipmentContent.traitParts(gear);
        var active = EquipmentActions.equipmentTraits(rules,gear,parts,false);
        boolean charges = false;
        double rate = 0;
        double multiplier = 1;
        for (var entry : active.entrySet()) {
            var id = entry.getKey();
            var rule = chargeRule(rules,id).orElse(null);
            if (rule == null) continue;
            charges = true;
            int rank = Math.min(entry.getValue(),rules.action(id).map(TraitAction::levelCap).orElse(3));
            var rateStat = rule.rateStat().orElse(null);
            var damageStat = rule.damageStat().orElse(null);
            double points = rateStat == null ? rule.pointsPerSecond()
                    : EquipmentActions.actionStat(rules,gear,parts,id,rateStat.model(),rateStat.stat()).orElse(rule.pointsPerSecond());
            double damage = damageStat == null ? rule.damageMultiplier()
                    : EquipmentActions.actionStat(rules,gear,parts,id,damageStat.model(),damageStat.stat()).orElse(rule.damageMultiplier());
            rate = Math.max(rate,points * rank);
            multiplier = Math.max(multiplier,damage);
        }
        return new ChargeValues(charges,chargeRate(rate),chargeMultiplier(multiplier));
    }

    static int chargeRate(double points) { return (int)Math.round(Math.clamp(points,0,FULL_CHARGE)); }

    static double chargeMultiplier(double multiplier) { return Math.clamp(multiplier,1,4); }

    record ReadyCharge(double multiplier, ItemStack payer) {
        private static final ReadyCharge NONE = new ReadyCharge(1, ItemStack.EMPTY);
    }

    static ReadyCharge resolveCharge(ServerPlayer player, EquipmentActions.Attack attack) {
        if (attack.ranged()) {
            var shot = RangedStockEffects.read(attack.projectile()).orElse(RangedStockEffects.NONE);
            if (shot.chargedMultiplier() <= 1) return ReadyCharge.NONE;
            if (!shot.chargeFromCarriedItem()) return new ReadyCharge(shot.chargedMultiplier(), ItemStack.EMPTY);
            var carried = attack.projectile() instanceof ModularProjectile thrown ? thrown.carriedItem() : ItemStack.EMPTY;
            return hasCharge(carried) ? new ReadyCharge(shot.chargedMultiplier(), carried) : ReadyCharge.NONE;
        }
        var weapon = attack.gear();
        double multiplier = readyCharge(player.serverLevel(),weapon);
        return multiplier > 1 ? new ReadyCharge(multiplier, weapon) : ReadyCharge.NONE;
    }

    private static boolean hasCharge(ItemStack stack) {
        return EquipmentContent.isWorkingGear(stack) && stack.getOrDefault(EquipmentContent.STOCK_CHARGE.get(),0) >= FULL_CHARGE;
    }

    static boolean spendCharge(ItemStack stack) {
        if (!hasCharge(stack)) return false;
        stack.remove(EquipmentContent.STOCK_CHARGE.get());
        return true;
    }

    private static double readyCharge(ServerLevel level, ItemStack stack) {
        return hasCharge(stack) ? chargeValues(level,stack).multiplier() : 0;
    }

    static double effect(ServerLevel level, ItemStack stack, ResourceLocation trait, String stat, int rank) {
        return effect(level,stack,trait,stat,rank,0);
    }

    static double effect(ServerLevel level, ItemStack stack, ResourceLocation trait, String stat, int rank, double legacyDefault) {
        if (rank <= 0) return 0;
        var parts = EquipmentContent.traitParts(stack);
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        if (rules.action(trait).isPresent()) return 0;
        return EquipmentActions.actionStat(rules,stack,parts,trait,ACTION_MODEL,stat).orElse(legacyDefault) * Math.min(rank, 3);
    }

    static double effect(ServerPlayer holder, ItemStack stack, ResourceLocation trait, String stat) {
        if (!EquipmentContent.isWorkingGear(stack)) return 0;
        int rank = EquipmentActions.nativeTraits(holder.serverLevel(), stack).getOrDefault(trait, 0);
        return effect(holder.serverLevel(), stack, trait, stat, rank);
    }

    private enum HitEffect implements ForgeboundApi.Trait {
        LUMINOUS("luminous","luminous_hit_ticks",5),
        FROST("frost","frost_hit_ticks",3),
        DARK("dark","dark_hit_ticks",3),
        ENDERFERENCE("enderference","enderference_ticks",3);

        private static final int DEFAULT_TICKS_PER_LEVEL = 40;
        private final ResourceLocation id;
        private final String stat;
        private final int levelCap;

        HitEffect(String id,String stat,int levelCap) {
            this.id=EquipmentContent.id(id);
            this.stat=stat;
            this.levelCap=levelCap;
        }

        private int duration(ServerLevel level,ItemStack gear,int rank) {
            if (rank<=0) return 0;
            double ticks=effect(level,gear,id,stat,1,DEFAULT_TICKS_PER_LEVEL)*Math.min(rank,levelCap);
            return (int)Math.max(0,Math.min(Integer.MAX_VALUE,Math.round(ticks)));
        }

        private int legacyDuration(int rank) { return DEFAULT_TICKS_PER_LEVEL*Math.min(rank,levelCap); }

        @Override public void afterMelee(ForgeboundApi.Melee hit,int rank) {
            apply(hit.target(),duration(hit.player().serverLevel(),hit.tool(),rank));
        }

        @Override public void afterProjectileHit(ForgeboundApi.ProjectileHit hit,int rank) {
            apply(hit.target(),legacyDuration(rank));
        }

        private void apply(LivingEntity target,int ticks) {
            if (ticks<=0) return;
            switch (this) {
                case LUMINOUS -> target.addEffect(new MobEffectInstance(MobEffects.GLOWING,ticks,0));
                case FROST -> {
                    if (target.canFreeze()) target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,ticks,0));
                }
                case DARK -> {
                    if (target.level().getMaxLocalRawBrightness(target.blockPosition())<=7)
                        target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,ticks,0));
                }
                case ENDERFERENCE -> ward(target,ticks);
            }
        }
    }

    static Map<ResourceLocation,Integer> hitDurations(ServerLevel level,ItemStack launcher,ItemStack ammo,
                                                      Map<ResourceLocation,Integer> launcherTraits,
                                                      Map<ResourceLocation,Integer> ammoTraits) {
        var durations = new TreeMap<ResourceLocation,Integer>();
        for (var hit : HitEffect.values()) {
            int launcherRank=launcherTraits.getOrDefault(hit.id,0);
            int ammoRank=ammoTraits.getOrDefault(hit.id,0);
            if (launcherRank>0 || ammoRank>0)
                durations.put(hit.id,Math.max(hit.duration(level,launcher,launcherRank),hit.duration(level,ammo,ammoRank)));
        }
        return durations;
    }

    public static void projectileImpact(ForgeboundApi.Trait trait,ForgeboundApi.ProjectileHit hit,int rank,
                                        Map<ResourceLocation,Integer> durations) {
        if (trait instanceof HitEffect stock) stock.apply(hit.target(),durations.getOrDefault(stock.id,stock.legacyDuration(rank)));
        else trait.afterProjectileHit(hit,rank);
    }

    static void ward(LivingEntity target, int ticks) {
        if (ticks <= 0 || !(target.level() instanceof ServerLevel level) || !(target instanceof EnderMan || target instanceof Shulker)) return;
        long until = level.getGameTime() + ticks;
        var previous = TELEPORT_WARDS.get(target);
        if (previous == null || !previous.dimension().equals(level.dimension()) || previous.expires() < until) {
            TELEPORT_WARDS.put(target, new TeleportWard(level.dimension(), until));
        }
    }

    private static void keepEnderMobInPlace(EntityTeleportEvent.EnderEntity event) {
        var ward = TELEPORT_WARDS.get(event.getEntity());
        if (ward == null) return;
        var level = event.getEntity().level();
        if (ward.dimension().equals(level.dimension()) && level.getGameTime() < ward.expires()) {
            event.setCanceled(true);
        } else {
            TELEPORT_WARDS.remove(event.getEntity());
        }
    }

    private static void miningConditions(PlayerEvent.BreakSpeed event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getNewSpeed() <= 0) return;
        var tool = player.getMainHandItem();
        if (!EquipmentActions.canMineEffectively(tool,event.getState())) return;
        var level = player.serverLevel();
        var active = ForgeboundApi.traitLevels(level,tool);
        float speed = EquippedMaterialTraits.mining(player,tool,event.getNewSpeed(),event.getState());
        var pos = event.getPosition().orElse(null);
        if (pos != null) {
            speed *= (float)(1 + TriggeredMaterialTraits.bonus(player,active,TraitAction.Kind.MINING,
                    pos,event.getState(),tool) + MiningStreak.bonus(player,tool,active));
        }
        speed *= aquaticMiningMultiplier(player, tool, active);
        if (pos != null) {
            speed *= (float) TriggeredMaterialTraits.miningMultiplier(player, active, pos, event.getState(), tool);
            var traits = EquipmentActions.nativeTraits(level, tool);
            int redstone = traits.getOrDefault(REDSTONE,0);
            if (redstone > 0) {
                double signal = TriggeredMaterialTraits.strength(TraitAction.When.POWERED_BLOCK,player,pos,event.getState(),tool);
                if (signal > 0) speed *= (float)(1 + signal * effect(level,tool,REDSTONE,"redstone_mining_per_signal",redstone,.01));
            }
            int starlight = traits.getOrDefault(STARLIGHT,0);
            if (starlight > 0 && TriggeredMaterialTraits.strength(TraitAction.When.MOONLIT_BLOCK,player,pos,event.getState(),tool) > 0) {
                speed *= (float)(1 + effect(level,tool,STARLIGHT,"starlight_mining_bonus",starlight,.15));
            }
        }
        event.setNewSpeed(speed);
    }

    private static float aquaticMiningMultiplier(ServerPlayer player, ItemStack tool, Map<ResourceLocation,Integer> traits) {
        var level = player.serverLevel();
        var shot = ToolAreaMining.thrown(player);
        boolean submerged = shot == null ? player.isEyeInFluid(FluidTags.WATER) : shot.submerged();
        if (!submerged && !level.isRainingAt(shot == null ? player.blockPosition() : shot.origin())) return 1;
        double bonus = 0;
        for (var applied : TriggeredMaterialTraits.select(player, traits, TraitAction.Trigger.MINING)) {
            var rule = applied.rule();
            if (rule.kind() != TraitAction.Kind.AQUATIC_MINING) continue;
            double activeBonus = rule.scope().rainMiningBonus();
            if (submerged) {
                var value = rule.scope().miningStat().map(source -> TriggeredMaterialTraits.modeledValue(level, tool, applied, source))
                        .orElseGet(OptionalDouble::empty);
                activeBonus = aquaticRecovery(rule, applied.rank(), value);
            }
            bonus = Math.max(bonus, activeBonus);
        }
        if (!submerged) return (float)(1 + bonus);
        double underwater = shot == null ? player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.SUBMERGED_MINING_SPEED)
                : shot.waterMultiplier();
        if (underwater <= 0 || underwater >= 1) return 1;
        if (traits.containsKey(AQUA)) {
            bonus = Math.max(bonus, effect(level, tool, AQUA, "aqua_mining_recovery", 1, 1));
        }
        return (float)(1 + Mth.clamp(bonus, 0, 1) * (1 / Math.max(underwater, .2) - 1));
    }

    static double aquaticRecovery(TraitAction rule, int rank, OptionalDouble value) {
        return Math.clamp(value.orElse(rule.amount()) * Math.min(rank, rule.levelCap()), 0, 1);
    }

    private static void protectAgainstBlast(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.hasInfiniteMaterials() || event.getAmount() <= 0
                || !event.getSource().is(DamageTypeTags.IS_EXPLOSION) || event.getSource().is(DamageTypeTags.BYPASSES_ARMOR)) return;
        double reduction = wornReduction(player,TraitAction.WornChannel.EXPLOSION);
        if (reduction > 0) event.setAmount(event.getAmount() * (float)(1 - reduction));
    }

    private static void absorbKnockback(LivingKnockBackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.hasInfiniteMaterials() || event.getStrength() <= 0) return;
        double reduction = wornReduction(player,TraitAction.WornChannel.KNOCKBACK);
        if (reduction > 0) event.setStrength(event.getStrength() * (float)(1 - reduction));
    }

    private record ArmorReduction(int ranks,double perRank,int maxRanks) {}

    static double wornReduction(ServerPlayer player,TraitAction.WornChannel channel) {
        var level = player.serverLevel();
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var contributions = new TreeMap<ResourceLocation,List<ArmorReduction>>();
        EquipmentActions.armor(player).forEach(stack -> {
            var parts = EquipmentContent.traitParts(stack);
            EquipmentActions.equipmentTraits(rules,stack,parts,false).forEach((id,rank) -> {
                var action = rules.action(id).orElse(null);
                var reduction = action == null ? legacyReduction(id,channel) : action.scope().wornReductions().stream()
                        .filter(value -> value.channel() == channel).findFirst().orElse(null);
                if (reduction == null) return;
                var source = reduction.amountStat().orElse(null);
                double strength = source == null ? reduction.amount()
                        : EquipmentActions.actionStat(rules,stack,parts,id,source.model(),source.stat()).orElse(reduction.amount());
                int ranks = action == null ? rank : Math.min(rank, action.levelCap());
                if (strength > 0) contributions.computeIfAbsent(id,ignored -> new ArrayList<>(4))
                        .add(new ArmorReduction(ranks,strength,reduction.maxRanks()));
            });
        });
        double remaining = 1;
        for (var pieces : contributions.values()) remaining *= 1 - strongestArmorReduction(pieces);
        return 1 - remaining;
    }

    private static TraitAction.WornReduction legacyReduction(ResourceLocation id,TraitAction.WornChannel channel) {
        return switch (channel) {
            case EXPLOSION -> id.equals(BLAST) ? LEGACY_BLAST : null;
            case KNOCKBACK -> id.equals(ELASTIC) ? LEGACY_KNOCKBACK : null;
            case FALL -> id.equals(ELASTIC) ? LEGACY_FALL : null;
        };
    }

    private static double strongestArmorReduction(List<ArmorReduction> pieces) {
        pieces.sort(Comparator.comparingDouble(ArmorReduction::perRank).reversed());
        double reduction = 0;
        int remaining = pieces.getFirst().maxRanks();
        for (var piece : pieces) {
            int ranks = Math.min(remaining,piece.ranks());
            reduction += ranks * piece.perRank();
            remaining -= ranks;
            if (remaining == 0) break;
        }
        return Mth.clamp(reduction,0,1);
    }

}
