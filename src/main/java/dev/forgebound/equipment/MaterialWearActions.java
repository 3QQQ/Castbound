package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.CoreApi;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.ArmorHurtEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MaterialWearActions {
    private record RecoveryTick(ResourceKey<Level> dimension, long tick) {}
    private static final Map<ServerPlayer,RecoveryTick> RECOVERY_TICKS = new WeakHashMap<>();
    private static final String LAST_COMBAT = "forgebound:last_material_combat";
    private static final int SUPPLY_STEP = 20;
    private static final ResourceLocation STEELEAF_REFILL = EquipmentContent.id("steeleaf_refill");
    private static final TraitAction.RepairSupply LEGACY_STEELEAF = new TraitAction.RepairSupply(
            Optional.of(EquipmentContent.id("steeleaf_repair_sources")),Optional.of(EquipmentContent.id("steeleaf_repair_blocks")),
            Optional.of(EquipmentContent.id("stock/steeleaf")),256,9,0,
            Optional.of(new TraitAction.ModelStat(StockTraits.ACTION_MODEL,"steeleaf_ticks_per_point")),
            Optional.of(new TraitAction.ModelStat(StockTraits.ACTION_MODEL,"steeleaf_block_units")),
            Optional.of(new TraitAction.ModelStat(StockTraits.ACTION_MODEL,"steeleaf_repair_threshold")));
    private static final TagKey<DamageType> CORROSIVE = TagKey.create(Registries.DAMAGE_TYPE, EquipmentContent.id("is_corrosive"));
    private static final TagKey<Fluid> CORROSIVE_FLUIDS = TagKey.create(Registries.FLUID, EquipmentContent.id("corrosive_fluids"));
    private MaterialWearActions() {}

    static int reduceWetWear(ServerLevel level, ItemStack gear, int wear, LivingEntity holder) {
        if (wear <= 1 || !holder.isInWaterOrRain()) return wear;
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var parts = EquipmentContent.traitParts(gear);
        double saving = 0;
        for (var id : EquipmentActions.equipmentTraits(rules,gear,parts,false).keySet()) {
            var action = rules.action(id).orElse(null);
            if (action == null) {
                if (id.equals(EquipmentContent.id("sealed_surface"))) saving = Math.max(saving,
                        EquipmentActions.actionStat(rules,gear,parts,id,StockTraits.ACTION_MODEL,"wet_wear_saving").orElse(1));
            } else if (action.kind() == TraitAction.Kind.WET_WEAR_SAVING) {
                var model = action.equipped().maintenance().wetWearStat().orElse(null);
                double points = model == null ? action.amount()
                        : EquipmentActions.actionStat(rules,gear,parts,id,model.model(),model.stat()).orElse(action.amount());
                saving = Math.max(saving,points);
            }
        }
        return wear - (int)Math.min(wear - 1, Math.round(saving));
    }

    static int limit(ServerLevel level,ItemStack stack,int amount) {
        if (amount <= 1 || !EquipmentContent.isWorkingGear(stack) || EquipmentContent.gearKind(stack).hasReserve()) return amount;
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        for (var id : ForgeboundApi.traitLevels(level,stack).keySet()) {
            var action = rules.action(id).orElse(null);
            if (action != null && action.kind() == TraitAction.Kind.WEAR_LIMIT) amount = Math.min(amount,(int)action.amount());
        }
        return amount;
    }

    public static int preserve(ServerLevel level, ItemStack stack, int wear, RandomSource random) {
        return preserve(level,stack,wear,random,TraitAction.When.ALWAYS,1,Wetness.NONE);
    }

    static int preserveForHolder(ServerLevel level, ItemStack stack, int wear, LivingEntity holder) {
        if (wear <= 0) return wear;
        if (level.dimensionType().hasSkyLight()) {
            int light = Math.max(0,level.getBrightness(LightLayer.SKY,holder.blockPosition()) - level.getSkyDarken());
            if (light > 0) wear = preserve(level,stack,wear,holder.getRandom(),TraitAction.When.SKY_LIGHT,light / 15d,Wetness.NONE);
        }
        if (!(holder instanceof ServerPlayer player)) return wear;
        if (wear > 1 && (level.isRainingAt(player.blockPosition()) || touchingCorrosiveFluid(level, player))) {
            wear -= (int) Math.round((wear - 1) * corrosionResistance(level, stack));
        }
        if (!player.isInWaterRainOrBubble()) return wear;
        var wetness = player.isEyeInFluid(FluidTags.WATER) ? Wetness.SUBMERGED : player.isInWater() ? Wetness.WADING : Wetness.RAIN;
        return preserve(level,stack,wear,player.getRandom(),TraitAction.When.WET,1,wetness);
    }

    private static boolean touchingCorrosiveFluid(ServerLevel level, ServerPlayer player) {
        var pos = player.blockPosition();
        var fluid = level.getFluidState(pos);
        return (fluid.is(CORROSIVE_FLUIDS) || fluid.getType() instanceof FlowingFluid current
                && current.getSource().defaultFluidState().is(CORROSIVE_FLUIDS))
                && player.getY() < pos.getY() + fluid.getHeight(level, pos);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void corrosiveArmorWear(ArmorHurtEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level) || !event.getDamageSource().is(CORROSIVE)) return;
        for (var slot : event.getArmorMap().keySet()) {
            double resistance = corrosionResistance(level, event.getArmorItemStack(slot));
            if (resistance > 0) event.setNewDamage(slot, (float) (event.getNewDamage(slot) * (1 - resistance)));
        }
    }

    private static double corrosionResistance(ServerLevel level, ItemStack stack) {
        if (!EquipmentContent.isWorkingGear(stack)) return 0;
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        double resistance = 0;
        for (var entry : ForgeboundApi.traitLevels(level, stack).entrySet()) {
            var rule = rules.action(entry.getKey()).orElse(null);
            if (rule != null && rule.kind() == TraitAction.Kind.CORROSION_RESISTANCE) {
                resistance = Math.max(resistance, rule.equippedAmount(entry.getValue()));
            }
        }
        return resistance;
    }

    private enum Wetness { NONE, SUBMERGED, WADING, RAIN }

    private static int preserve(ServerLevel level, ItemStack stack, int wear, RandomSource random, TraitAction.When when,
                                double strength, Wetness wetness) {
        if (wear <= 0 || !EquipmentContent.isWorkingGear(stack) || EquipmentContent.gearKind(stack).hasReserve()) return wear;
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var parts = EquipmentContent.traitParts(stack);
        var levels = EquipmentActions.equipmentTraits(rules,stack,parts,false);
        double reduction = 0;
        boolean doubleWear = false;
        for (var entry : levels.entrySet()) {
            var rule = rules.action(entry.getKey()).orElse(null);
            if (rule == null) continue;
            boolean worn = when == TraitAction.When.ALWAYS && rule.when() == TraitAction.When.WORN_DURABILITY;
            if (rule.when() != when && !worn) continue;
            if (rule.kind() == TraitAction.Kind.SAVE_WEAR) {
                double chance = TriggeredMaterialTraits.fittedChance(rules, stack, parts, entry.getKey(), rule, entry.getValue());
                double extraChance = rule.scope().extraWearChance();
                if (extraChance > 0) {
                    // One roll makes the no-wear and double-wear outcomes mutually exclusive.
                    double roll = random.nextDouble();
                    if (roll < chance) return 0;
                    doubleWear |= roll >= 1 - extraChance;
                } else if (MaterialLuck.roll(random,chance * strength,MaterialLuck.stack(rules,stack,levels))) {
                    return 0;
                }
            }
            if (rule.kind() == TraitAction.Kind.REDUCE_WEAR) {
                var wet = rule.scope().wetWear().orElse(null);
                int rank = Math.min(entry.getValue(),rule.levelCap());
                double adjusted = switch (wet == null ? Wetness.NONE : wetness) {
                    case WADING -> Math.min(1, wet.wading() * rank);
                    case RAIN -> Math.min(1, wet.rain() * rank);
                    default -> TriggeredMaterialTraits.fittedChance(rules, stack, parts, entry.getKey(), rule, rank);
                };
                double factor = worn ? Math.clamp((double) stack.getDamageValue() / Math.max(1, stack.getMaxDamage()), 0, 1) : strength;
                reduction = Math.max(reduction, adjusted * factor);
            }
        }
        if (reduction >= 1) return 0;
        if (doubleWear) wear = (int) Math.min(Integer.MAX_VALUE, 2L * wear);
        if (reduction == 0) return wear;
        double luck = MaterialLuck.stack(rules,stack,levels);
        int remaining = wear;
        for (int point=0;point<wear;point++) if (MaterialLuck.roll(random,reduction,luck)) remaining--;
        return remaining;
    }

    /** One damage point can be saved by the classic roll, a whole-use trait or the strongest per-point trait. */
    static double projectileSurvival(MaterialTraits rules, ItemStack stock, Map<ResourceLocation,Integer> levels,
                                     Map<ResourceLocation,Integer> nativeTraits) {
        double failure = 1 - CoreApi.reinforcement(stock, nativeTraits) / 10d;
        double reduction = 0;
        double luck = MaterialLuck.stack(rules,stock,levels);
        var parts = EquipmentContent.traitParts(stock);
        for (var entry : levels.entrySet()) {
            var rule = rules.action(entry.getKey()).orElse(null);
            if (rule == null || rule.when() != TraitAction.When.ALWAYS) continue;
            if (rule.kind() == TraitAction.Kind.SAVE_WEAR && rule.scope().extraWearChance() == 0) {
                double chance = TriggeredMaterialTraits.fittedChance(rules, stock, parts, entry.getKey(), rule, entry.getValue());
                failure *= 1 - MaterialLuck.chance(chance, luck);
            } else if (rule.kind() == TraitAction.Kind.REDUCE_WEAR) {
                reduction = Math.max(reduction, TriggeredMaterialTraits.fittedChance(rules, stock, parts, entry.getKey(), rule, entry.getValue()));
            }
        }
        return Math.clamp(1 - failure * (1 - MaterialLuck.chance(Math.min(1,reduction), luck)), 0, 1);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAlive() || player.hasInfiniteMaterials()) return;
        var level = player.serverLevel();
        long time = level.getGameTime();
        var current = new RecoveryTick(level.dimension(),time);
        if (current.equals(RECOVERY_TICKS.put(player,current))) return;
        var rules = MaterialReload.traitRules(player.server.getResourceManager());
        var hand = player.getMainHandItem();
        for (var stack : player.getInventory().items) {
            recover(player, stack, time);
            if (stack != hand && repairsInInventory(stack,rules)) apply(player,stack,time,rules,false);
        }
        for (var stack : player.getAllSlots()) {
            if (stack != hand) recover(player, stack, time);
            apply(player,stack,time,rules,true);
        }
        MendingMoss.tick(player,rules);
        suppliedRepair(player,rules,time);
    }

    static boolean canRecover(ItemStack stack) {
        return EquipmentContent.isWorkingGear(stack)
                && (!EquipmentContent.gearKind(stack).hasReserve() || stack.getDamageValue() < stack.getMaxDamage());
    }

    public static void afterMining(ServerPlayer player,ItemStack tool,BlockState mined,BlockPos pos) {
        if (!ToolAreaMining.isExtraBreak() && mined.getDestroySpeed(player.serverLevel(),pos) > 0) MiningStreak.record(player,tool,mined);
        int wear = tool.getDamageValue();
        if (wear == 0 || player.hasInfiniteMaterials() || !EquipmentActions.canMineEffectively(tool,mined)) return;
        int restored = 0;
        for (var action : TriggeredMaterialTraits.select(player,tool,TraitAction.Trigger.REWARD)) {
            if (action.rule().kind() == TraitAction.Kind.MINED_REPAIR && mined.is(TagKey.create(
                    Registries.BLOCK,action.rule().scope().minedBlockTag().orElseThrow()))
                    && action.rolls(player)) restored = Math.max(restored,(int)action.amount());
        }
        if (restored > 0) EquipmentWear.restoreAutomatically(player.serverLevel(),tool,restored);
    }

    private static void suppliedRepair(ServerPlayer player,MaterialTraits rules,long time) {
        if (time % SUPPLY_STEP != 0 || player instanceof FakePlayer) return;
        var stock = player.getInventory().items.subList(0,Inventory.getSelectionSize());
        if (stock.stream().allMatch(ItemStack::isEmpty)) return;
        var level = player.serverLevel();
        for (var gear : stock) repairFromSupplies(level,gear,stock,rules,time);
        repairFromSupplies(level,player.getOffhandItem(),stock,rules,time);
        EquipmentActions.armor(player).forEach(gear -> repairFromSupplies(level,gear,stock,rules,time));
    }

    private static void repairFromSupplies(ServerLevel level,ItemStack gear,List<ItemStack> stock,MaterialTraits rules,long time) {
        if (gear.getDamageValue() <= 0 || !canRecover(gear)) return;
        var parts = EquipmentContent.traitParts(gear);
        long restored = 0;
        for (var entry : EquipmentActions.equipmentTraits(rules,gear,parts,false).entrySet()) {
            var id = entry.getKey();
            var action = rules.action(id).orElse(null);
            var supply = action == null ? id.equals(STEELEAF_REFILL) ? LEGACY_STEELEAF : null
                    : action.equipped().maintenance().repairSupply().orElse(null);
            if (supply == null) continue;
            int rank = action == null ? entry.getValue() : Math.min(action.levelCap(),entry.getValue());
            double threshold = supplyValue(rules,gear,parts,id,supply.minimumWearStat(),supply.minimumWear());
            if (gear.getDamageValue() < gear.getMaxDamage()*threshold) continue;
            double ticks = supplyValue(rules,gear,parts,id,supply.rateStat(),supply.ticksPerPoint());
            if (ticks <= 0) continue;
            long period = supplyPeriod(ticks);
            long blockUnits = supplyBlockUnits(supplyValue(rules,gear,parts,id,supply.blockUnitsStat(),supply.blockUnits()));
            long power = supplyUnits(gear,stock,supply,blockUnits)*rank;
            long phase = Math.floorMod(time - SUPPLY_STEP,period);
            // Count complete points in this interval without storing a separate timer on each item.
            long fraction = power % period;
            long points = SUPPLY_STEP*(power/period) + ((phase+SUPPLY_STEP)*fraction)/period - (phase*fraction)/period;
            restored = Math.max(restored,points);
        }
        if (restored > 0) EquipmentWear.restoreAutomatically(level,gear,(int)Math.min(restored,Integer.MAX_VALUE));
    }

    static long supplyPeriod(double ticks) { return Math.clamp(Math.round(ticks),1,Integer.MAX_VALUE); }

    static long supplyBlockUnits(double units) { return Math.clamp(Math.round(units),0,Integer.MAX_VALUE); }

    private static long supplyUnits(ItemStack gear,List<ItemStack> stock,TraitAction.RepairSupply supply,long blockUnits) {
        var loose = supply.itemTag().map(id -> TagKey.create(Registries.ITEM,id));
        var blocks = supply.blockTag().map(id -> TagKey.create(Registries.ITEM,id));
        var equipmentMaterial = supply.equipmentMaterial().orElse(null);
        long units = 0;
        for (var item : stock) {
            if (item.isEmpty() || item == gear) continue;
            if (blocks.filter(item::is).isPresent()) units += blockUnits*item.getCount();
            else if (loose.filter(item::is).isPresent() || equipmentMaterial != null && EquipmentContent.traitParts(item).stream()
                    .anyMatch(part -> part.material().equals(equipmentMaterial))) units += item.getCount();
        }
        return units;
    }

    private static double supplyValue(MaterialTraits rules,ItemStack gear,List<ForgeboundApi.Part> parts,ResourceLocation id,
                                      Optional<TraitAction.ModelStat> stat,double fallback) {
        if (stat.isEmpty()) return fallback;
        var source = stat.orElseThrow();
        return EquipmentActions.actionStat(rules,gear,parts,id,source.model(),source.stat()).orElse(fallback);
    }

    @SubscribeEvent public static void combat(LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0 || !(event.getSource().getEntity() instanceof LivingEntity attacker)
                || attacker == event.getEntity()) return;
        if (attacker instanceof ServerPlayer player) rememberCombat(player);
        if (event.getEntity() instanceof ServerPlayer player) rememberCombat(player);
    }

    private static void rememberCombat(ServerPlayer player) {
        if (!player.hasInfiniteMaterials()) player.getPersistentData().putLong(LAST_COMBAT,player.serverLevel().getGameTime());
    }

    private static boolean repairDue(ServerPlayer player, ItemStack stack, TraitAction rule, int interval, long time, long previous) {
        if (rule.equipped().maintenance().repairOnlyWhenIdle() && player.getUseItem() == stack) return false;
        if (rule.when() == TraitAction.When.OUT_OF_COMBAT) {
            long last = player.getPersistentData().getLong(LAST_COMBAT);
            long elapsed = Math.max(0,time-last);
            return elapsed >= interval && RepairTiming.ready(time, previous, elapsed, interval);
        }
        return RepairTiming.ready(time, previous, time, interval)
                && TriggeredMaterialTraits.strength(rule.when(),player,player.blockPosition(),null,stack) > 0;
    }

    static int recoveryPoints(TraitAction rule, int rank, OptionalDouble value) {
        return Math.clamp(Math.round(value.orElse(rule.amount())), 0, 64) * Math.min(rank, rule.levelCap());
    }

    static double recoveryFraction(TraitAction rule, int rank, OptionalDouble value) {
        return Math.clamp(value.orElse(rule.amount()) * Math.min(rank, rule.levelCap()), 0, 1);
    }

    /** Pauses a tool at the cooling threshold and records when it can recover. */
    static boolean beginCooling(ServerLevel level, ItemStack stack, long nextDamage) {
        var kind = EquipmentContent.gearKind(stack);
        var timer = EquipmentContent.MATERIAL_COOLING.get();
        if (kind == null || kind.hasReserve() || stack.getMaxDamage() <= 0 || nextDamage < stack.getMaxDamage()) return false;
        if (stack.has(timer)) return PickaxeCondition.get(stack).broken();
        if (!EquipmentContent.isWorkingGear(stack)) return false;
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var parts = EquipmentContent.traitParts(stack);
        int interval = 0;
        for (var entry : EquipmentActions.equipmentTraits(rules, stack, parts, false).entrySet()) {
            var id = entry.getKey();
            var rule = rules.action(id).orElse(null);
            if (rule == null || rule.kind() != TraitAction.Kind.COOLING) continue;
            var amount = EquipmentActions.actionStat(rules, stack, parts, id, rule.scope().amountStat());
            if (recoveryFraction(rule, entry.getValue(), amount) > 0) {
                interval = Math.max(interval, rule.fittedInterval(EquipmentActions.actionStat(rules, stack, parts, id, rule.scope().intervalStat())));
            }
        }
        if (interval == 0) return false;
        stack.setDamageValue(stack.getMaxDamage()-1);
        EquipmentWear.markBroken(stack);
        stack.set(timer,level.getGameTime()+interval);
        return true;
    }

    private static void recover(ServerPlayer player, ItemStack stack, long time) {
        var type = EquipmentContent.MATERIAL_COOLING.get();
        var until = stack.get(type);
        if (until == null) return;
        if (!PickaxeCondition.get(stack).broken()) {stack.remove(type);return;}
        if (until > time) return;
        stack.remove(type);
        var rules = MaterialReload.traitRules(player.server.getResourceManager());
        var parts = EquipmentContent.traitParts(stack);
        double fraction = 0;
        for (var entry : EquipmentActions.equipmentTraits(rules, stack, parts, false).entrySet()) {
            var id = entry.getKey();
            var rule = rules.action(id).orElse(null);
            if (rule != null && rule.kind() == TraitAction.Kind.COOLING) {
                var amount = EquipmentActions.actionStat(rules, stack, parts, id, rule.scope().amountStat());
                fraction = Math.max(fraction, recoveryFraction(rule, entry.getValue(), amount));
            }
        }
        if (fraction <= 0) return;
        int restored = Math.max(1,(int)Math.floor(stack.getMaxDamage()*fraction));
        stack.setDamageValue(Math.max(0,stack.getMaxDamage()-restored));
        stack.set(EquipmentContent.PICKAXE_CONDITION.get(),PickaxeCondition.get(stack).repaired(0));
    }

    private static boolean repairsInInventory(ItemStack stack,MaterialTraits rules) {
        if (!stack.isDamaged()) return false;
        var summary = stack.get(EquipmentContent.EQUIPMENT_TRAITS.get());
        return summary != null && summary.levels().keySet().stream()
                .anyMatch(id -> rules.action(id).filter(rule -> rule.equipped().maintenance().repairInInventory()).isPresent());
    }

    private static void apply(ServerPlayer player, ItemStack stack, long time,MaterialTraits rules,boolean equipped) {
        var marker = EquipmentContent.LOW_WEAR_TRAITS.get();
        if (stack.isEmpty() || stack.getDamageValue() == 0 && !stack.has(marker) && !GearCoatings.canRefill(stack)
                || !canRecover(stack) || stack.getMaxDamage() <= 0) return;
        var previous = stack.getOrDefault(marker,List.of());
        var below = new ArrayList<ResourceLocation>();
        double remaining = 1 - (double)stack.getDamageValue()/stack.getMaxDamage();
        var timing = RepairTiming.get(stack);
        TreeMap<ResourceLocation,Long> repairs = null;
        var parts = EquipmentContent.traitParts(stack);
        for (var entry : EquipmentActions.equipmentTraits(rules, stack, parts, false).entrySet()) {
            var rule = rules.action(entry.getKey()).orElse(null);
            if (rule == null || !equipped && !rule.equipped().maintenance().repairInInventory()) continue;
            int rank = Math.min(rule.levelCap(),entry.getValue());
            if (rule.kind() == TraitAction.Kind.LOW_WEAR_STATUS && remaining < rule.threshold()) {
                below.add(entry.getKey());
                if (!previous.contains(entry.getKey())) WearerMaterialTraits.status(player,new TriggeredMaterialTraits.Applied(rule,rank));
            }
            boolean ordinaryRepair = rule.kind() == TraitAction.Kind.REPAIR_TICK;
            if (ordinaryRepair && stack.getDamageValue() <= 0 || !ordinaryRepair && rule.kind() != TraitAction.Kind.COATING_GROWTH) continue;
            var id = entry.getKey();
            int interval = rule.fittedInterval(EquipmentActions.actionStat(rules, stack, parts, id, rule.scope().intervalStat()));
            if (!repairDue(player, stack, rule, interval, time, timing.periodic().getOrDefault(id, -1L))) continue;
            int points = recoveryPoints(rule, rank, EquipmentActions.actionStat(rules, stack, parts, id, rule.scope().amountStat()));
            if (points == 0) continue;
            if (ordinaryRepair) {
                int restored = Math.min(EquipmentWear.automaticRepairRoom(player.serverLevel(),stack),points);
                if (restored <= 0) continue;
                double chance = TriggeredMaterialTraits.fittedChance(rules, stack, parts, entry.getKey(), rule, rank);
                if (chance < 1) {
                    if (repairs == null) repairs = new TreeMap<>();
                    repairs.put(entry.getKey(),time);
                    if (!MaterialLuck.roll(player,chance)) continue;
                }
                var payment = rule.equipped().maintenance().repairPayment().orElse(null);
                if (payment == null || CoreApi.tryPayForRepair(payment.provider(), player, stack, restored,
                        payment.fittedCost(stat -> EquipmentActions.actionStat(rules, stack, parts, id, stat.model(), stat.stat())))) {
                    EquipmentWear.restoreAutomatically(player.serverLevel(),stack,restored);
                    if (repairs == null) repairs = new TreeMap<>();
                    repairs.put(entry.getKey(), time);
                }
            } else {
                var coating = rule.equipped().coating().orElseThrow();
                var cap = GearCoatings.limits(stack);
                if (!GearCoatings.canRefill(stack, cap, coating)) continue;
                if (repairs == null) repairs = new TreeMap<>();
                repairs.put(id, time);
                if (MaterialLuck.roll(player, TriggeredMaterialTraits.fittedChance(rules, stack, parts, id, rule, rank)))
                    GearCoatings.refill(stack, cap, coating, points);
            }
        }
        if (equipped && !below.equals(previous)) {
            if (below.isEmpty()) stack.remove(marker); else stack.set(marker,List.copyOf(below));
        }
        if (repairs != null) RepairTiming.recordPeriodic(stack,repairs);
    }
}
