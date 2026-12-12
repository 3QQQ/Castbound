package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import dev.forgebound.material.TraitAction.ToolInteraction;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.enchanting.GetEnchantmentLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Shares the server's current rules with vanilla hooks that have no resource-manager context. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MaterialUtilities {
    record Mining(int width, int height, boolean treeFell, boolean followFace, double reach, boolean streak,
                  BlastMining.Profile blast, boolean switchMode) {
        private static final Mining EMPTY = new Mining(0, 0, false, false, 0, false,BlastMining.Profile.NONE,false);
        private static final Codec<Mining> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0, TraitAction.MAX_AREA_BONUS).optionalFieldOf("width", 0).forGetter(Mining::width),
                Codec.intRange(0, TraitAction.MAX_AREA_BONUS).optionalFieldOf("height", 0).forGetter(Mining::height),
                Codec.BOOL.optionalFieldOf("tree_fell", false).forGetter(Mining::treeFell),
                Codec.BOOL.optionalFieldOf("follow_face", false).forGetter(Mining::followFace),
                Codec.doubleRange(0, TraitAction.MAX_REACH_BONUS).optionalFieldOf("reach", 0d).forGetter(Mining::reach),
                Codec.BOOL.optionalFieldOf("streak",false).forGetter(Mining::streak),
                BlastMining.Profile.CODEC.optionalFieldOf("blast",BlastMining.Profile.NONE).forGetter(Mining::blast),
                Codec.BOOL.optionalFieldOf("switch_mode",false).forGetter(Mining::switchMode)
        ).apply(fields, Mining::new));
    }

    record Guard(boolean blocking, double capacity, double scaleBonus, int reflectTicks) {
        private static final Guard EMPTY = new Guard(false,0,0,0);
        private static final Codec<Guard> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.BOOL.optionalFieldOf("blocking",false).forGetter(Guard::blocking),
                Codec.doubleRange(0,TraitAction.MAX_BLOCK_BONUS).optionalFieldOf("capacity",0d).forGetter(Guard::capacity),
                Codec.doubleRange(0,TraitAction.MAX_BLOCK_SCALE).optionalFieldOf("scale_bonus",0d).forGetter(Guard::scaleBonus),
                Codec.intRange(0,TraitAction.MAX_REFLECT_TICKS).optionalFieldOf("reflect_ticks",0).forGetter(Guard::reflectTicks)
        ).apply(fields,Guard::new));
    }

    record HandUse(double dualPenalty,double throwSpeed,boolean ballista,boolean slimeLauncher,int punchCooldown,int returnRank,
                   int throwHarvestTicks) {
        static final HandUse NONE = new HandUse(0,0,false,false,0,0,0);
        private static final Codec<HandUse> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(0,.9).optionalFieldOf("dual_penalty",0d).forGetter(HandUse::dualPenalty),
                Codec.doubleRange(0,3).optionalFieldOf("throw_speed",0d).forGetter(HandUse::throwSpeed),
                Codec.BOOL.optionalFieldOf("ballista",false).forGetter(HandUse::ballista),
                Codec.BOOL.optionalFieldOf("slime_launcher",false).forGetter(HandUse::slimeLauncher),
                Codec.intRange(0,100).optionalFieldOf("punch_cooldown",0).forGetter(HandUse::punchCooldown),
                Codec.intRange(0,4).optionalFieldOf("return_rank",0).forGetter(HandUse::returnRank),
                Codec.intRange(0,120).optionalFieldOf("throw_harvest_ticks",0).forGetter(HandUse::throwHarvestTicks)
        ).apply(fields,HandUse::new));
    }

    record State(int enchantLevel, int buildTicks, boolean heatResist, boolean blink,
                 boolean snowBoots, boolean fishing, boolean charge, Map<ResourceLocation,Integer> enchantments,
                 Map<ToolInteraction,Integer> interactions, Mining mining, Guard guard, HandUse hands, double itemUseSpeed,
                 boolean prioritizesCharge,Optional<TraitAction.Meal> meal,int lootLuck) {
        private static final State EMPTY = new State(0,0,false,false,false,false,false,Map.of(),Map.of(),Mining.EMPTY,Guard.EMPTY,HandUse.NONE,0,false,
                Optional.empty(),0);
        static final Codec<State> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0,3).optionalFieldOf("enchant_level",0).forGetter(State::enchantLevel),
                Codec.intRange(0,3).optionalFieldOf("build_ticks",0).forGetter(State::buildTicks),
                Codec.BOOL.optionalFieldOf("heat_resist",false).forGetter(State::heatResist),
                Codec.BOOL.optionalFieldOf("blink",false).forGetter(State::blink),
                Codec.BOOL.optionalFieldOf("snow_boots",false).forGetter(State::snowBoots),
                Codec.BOOL.optionalFieldOf("fishing",false).forGetter(State::fishing),
                Codec.BOOL.optionalFieldOf("charge",false).forGetter(State::charge),
                Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(1,64)).optionalFieldOf("enchantments",Map.of()).forGetter(State::enchantments),
                Codec.unboundedMap(ToolInteraction.CODEC,Codec.intRange(1,64)).optionalFieldOf("interactions",Map.of()).forGetter(State::interactions),
                Mining.CODEC.optionalFieldOf("mining",Mining.EMPTY).forGetter(State::mining),
                Guard.CODEC.optionalFieldOf("guard",Guard.EMPTY).forGetter(State::guard),
                HandUse.CODEC.optionalFieldOf("hands",HandUse.NONE).forGetter(State::hands),
                Codec.doubleRange(0,1).optionalFieldOf("item_use_speed",0d).forGetter(State::itemUseSpeed),
                Codec.BOOL.optionalFieldOf("prioritizes_charge",false).forGetter(State::prioritizesCharge),
                TraitAction.Meal.CODEC.optionalFieldOf("meal").forGetter(State::meal),
                Codec.intRange(0,TraitAction.MAX_LOOT_LUCK).optionalFieldOf("loot_luck",0).forGetter(State::lootLuck)
        ).apply(fields,State::new));

        State {
            enchantments = Map.copyOf(enchantments);
            interactions = Map.copyOf(interactions);
        }
    }

    private MaterialUtilities() {}

    static boolean refresh(ItemStack stack, MaterialTraits rules, List<ForgeboundApi.Part> parts) {
        var component = EquipmentContent.MATERIAL_UTILITIES.get();
        int enchantment = 0;
        int construction = 0;
        boolean heat = false;
        boolean blink = false;
        boolean snowBoots = false;
        boolean fishing = false;
        boolean charge = false;
        boolean prioritizesCharge = false;
        double dualPenalty = 0;
        Optional<TraitAction.Meal> meal = Optional.empty();
        int punchCooldown = 0;
        double throwSpeed = 0;
        boolean ballista = false;
        boolean slimeLauncher = false;
        int width = 0;
        int height = 0;
        boolean treeFell = false;
        boolean followFace = false;
        boolean switchMode = false;
        double reach = 0;
        boolean streak = false;
        boolean blocking = false;
        double capacity = 0;
        double blockScale = 0;
        double itemUseSpeed = 0;
        int reflectTicks = 0;
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null) {
            boolean changed = GearCoatings.storeLimits(stack,GearCoatings.Points.EMPTY);
            return stack.remove(component) != null || changed;
        }
        var enchantments = new TreeMap<ResourceLocation,Integer>();
        var interactions = new java.util.EnumMap<ToolInteraction,Integer>(ToolInteraction.class);
        var foodBonuses = EdibleEquipment.MealBonuses.NONE;
        int returnRank = 0;
        int throwHarvestTicks = 0;
        int lootLuck = 0;
        var blast = BlastMining.Profile.NONE;
        var active = TraitUpgrades.combine(rules,stack,rules.resolve(parts),false);
        for (var binding : active.entrySet()) {
            var action = rules.action(binding.getKey()).orElse(null);
            if (action == null) continue;
            switch (action.kind()) {
                case ENCHANT_LEVEL -> enchantment = Math.max(enchantment,(int)action.amount()*Math.min(binding.getValue(),action.levelCap()));
                case BUILD_SPEED -> construction = Math.max(construction,(int)action.amount()*Math.min(binding.getValue(),action.levelCap()));
                case LAVA_MINING -> heat = true;
                case TELEPORT -> blink = true;
                case SNOW_BOOTS -> snowBoots = kind == ToolKind.PLATE_BOOTS;
                case FISHING -> fishing |= EquipmentActions.supportsAction(kind,action);
                case LOOT_LUCK -> {
                    if (EquipmentActions.supportsAction(kind,action))
                        lootLuck = Math.max(lootLuck,(int)TriggeredMaterialTraits.fittedAmount(rules,stack,parts,binding.getKey(),action,binding.getValue()));
                }
                case FLINGING, SPRINGING, BONKING, DRILL_ATTACK -> charge |= EquipmentActions.supportsAction(kind,action);
                case SPITTING, WARPING -> {
                    if (EquipmentActions.supportsAction(kind,action)) {
                        charge = true;
                        prioritizesCharge = true;
                    }
                }
                case DUAL_WIELDING -> {
                    if (EquipmentActions.supportsAction(kind,action)) dualPenalty = Math.max(dualPenalty,action.equippedAmount(binding.getValue()));
                }
                case UNARMED_OFFHAND -> {
                    if (EquipmentActions.supportsAction(kind,action) && (punchCooldown == 0 || action.duration() < punchCooldown))
                        punchCooldown = action.duration();
                }
                case EDIBLE_STOCK -> {
                    if (!kind.isPlateArmor() && EquipmentActions.supportsAction(kind,action)) {
                        var candidate = action.equipped().meal().orElseThrow();
                        if (meal.isEmpty() || candidate.nutrition() > meal.get().nutrition()) meal = Optional.of(candidate);
                    }
                }
                case FOOD_NUTRITION, FOOD_SATURATION -> foodBonuses = foodBonuses.add(action,binding.getValue());
                case THROWING -> {
                    if (EquipmentActions.supportsAction(kind,action)) {
                        throwSpeed = Math.max(throwSpeed,action.equippedAmount(binding.getValue()));
                        throwHarvestTicks = Math.max(throwHarvestTicks,action.equipped().throwHarvestTicks());
                    }
                }
                case BALLISTA -> {
                    if (EquipmentActions.supportsAction(kind,action)) {
                        ballista = true;
                        throwHarvestTicks = Math.max(throwHarvestTicks,action.equipped().throwHarvestTicks());
                    }
                }
                case SLIME_LAUNCHER -> slimeLauncher |= EquipmentActions.supportsAction(kind,action);
                case ENCHANTMENT -> enchantments.merge(action.equipped().enchantment().orElseThrow(),
                        Math.min(binding.getValue(), action.levelCap()), Math::max);
                case TOOL_INTERACTION -> interactions.merge(action.equipped().toolInteraction().orElseThrow(),
                        Math.min(binding.getValue(), action.levelCap()), Math::max);
                case AREA_WIDTH, AREA_HEIGHT, AREA_EXPAND -> {
                    if (!kind.hasAreaMining()) continue;
                    int extra = (int)TriggeredMaterialTraits.fittedAmount(rules,stack,parts,binding.getKey(),action,binding.getValue());
                    if (action.kind() != TraitAction.Kind.AREA_HEIGHT) width += extra;
                    if (action.kind() != TraitAction.Kind.AREA_WIDTH) height += extra;
                }
                case TREE_FELL -> treeFell |= kind.isSmallAxe();
                case FOLLOW_MINE -> followFace |= EquipmentActions.supportsAction(kind, action);
                case MINING_MODE -> switchMode |= EquipmentActions.supportsAction(kind, action);
                case MINING_STREAK -> streak |= EquipmentActions.supportsAction(kind,action);
                case RETURNING -> {
                    if (EquipmentActions.supportsAction(kind,action))
                        returnRank = Math.max(returnRank,Math.min(4,Math.min(action.levelCap(),binding.getValue())));
                }
                case BLAST_MINING -> {
                    if (EquipmentActions.supportsAction(kind,action)) blast = blast.with(action,binding.getValue());
                }
                case INTERACTION_REACH -> {
                    if (EquipmentActions.supportsAction(kind, action))
                        reach += TriggeredMaterialTraits.fittedAmount(rules,stack,parts,binding.getKey(),action,binding.getValue());
                }
                case BLOCKING -> blocking |= kind.canAddBlocking();
                case BLOCK_CAPACITY -> {
                    if (EquipmentActions.supportsAction(kind,action))
                        capacity += TriggeredMaterialTraits.fittedAmount(rules, stack, parts, binding.getKey(), action, binding.getValue());
                }
                case BLOCK_CAPACITY_SCALE -> {
                    if (EquipmentActions.supportsAction(kind,action))
                        blockScale += TriggeredMaterialTraits.fittedAmount(rules, stack, parts, binding.getKey(), action, binding.getValue());
                }
                case REFLECT_WINDOW -> {
                    if (kind.isShield()) reflectTicks = Math.max(reflectTicks,action.duration() * Math.min(binding.getValue(),action.levelCap()));
                }
                case ITEM_USE_SPEED -> {
                    if (EquipmentActions.supportsAction(kind,action)) itemUseSpeed = Math.max(itemUseSpeed,
                            TriggeredMaterialTraits.fittedAmount(rules,stack,parts,binding.getKey(),action,binding.getValue()));
                }
                default -> { }
            }
        }
        var mining = new Mining(Math.min(TraitAction.MAX_AREA_BONUS, width), Math.min(TraitAction.MAX_AREA_BONUS, height),
                treeFell, followFace, Math.min(TraitAction.MAX_REACH_BONUS, reach),streak,blast,switchMode);
        var guard = new Guard(blocking,Math.min(TraitAction.MAX_BLOCK_BONUS,capacity),Math.min(TraitAction.MAX_BLOCK_SCALE,blockScale),
                Math.min(TraitAction.MAX_REFLECT_TICKS,reflectTicks));
        var hands = new HandUse(Math.min(.9,dualPenalty),Math.min(3,throwSpeed),ballista,slimeLauncher,punchCooldown,returnRank,throwHarvestTicks);
        var next = new State(Math.min(3,enchantment),Math.min(3,construction),heat,blink,snowBoots,fishing,charge,enchantments,interactions,
                mining,guard,hands,itemUseSpeed,prioritizesCharge,meal.map(foodBonuses::apply),lootLuck);
        boolean coatingChanged = GearCoatings.storeLimits(stack,GearCoatings.capacities(rules,stack,parts,active));
        if (next.equals(State.EMPTY)) return stack.remove(component) != null || coatingChanged;
        if (next.equals(stack.get(component))) return coatingChanged;
        stack.set(component,next);
        return true;
    }

    private static State effects(ItemStack stack) {
        var state = stack.getOrDefault(EquipmentContent.MATERIAL_UTILITIES.get(),State.EMPTY);
        return state != State.EMPTY && EquipmentContent.isWorkingGear(stack) ? state : State.EMPTY;
    }

    public static int placementDelay(ItemStack helpingHand, int normalDelay) {
        return Math.max(1,normalDelay-effects(helpingHand).buildTicks());
    }

    static boolean canBlink(ItemStack stack) { return effects(stack).blink(); }

    static boolean snowBoots(ItemStack stack) { return effects(stack).snowBoots(); }

    static boolean canFish(ItemStack stack) { return effects(stack).fishing(); }

    static int lootLuck(ItemStack stack) { return effects(stack).lootLuck(); }

    static boolean canCharge(ItemStack stack) { return effects(stack).charge(); }

    static boolean prioritizesCharge(ItemStack stack) { return effects(stack).prioritizesCharge(); }

    static HandUse hands(ItemStack stack) { return effects(stack).hands(); }
    static Optional<TraitAction.Meal> meal(ItemStack stack) { return effects(stack).meal(); }

    static boolean grantsEnchant(ItemStack stack, ResourceLocation enchantment) { return effects(stack).enchantments().containsKey(enchantment); }

    static int interaction(ItemStack stack, ToolInteraction action) { return effects(stack).interactions().getOrDefault(action,0); }

    static Mining mining(ItemStack stack) { return effects(stack).mining(); }

    static Guard guard(ItemStack stack) { return effects(stack).guard(); }

    static double itemUseSpeed(ItemStack stack) {
        return EquipmentContent.isWorkingGear(stack) ? effects(stack).itemUseSpeed() : 0;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void enhance(GetEnchantmentLevelEvent event) {
        var stack = event.getStack();
        var effects = effects(stack);
        if (effects == State.EMPTY && EquipmentWear.acceptsExternalRepair(stack) && PickaxeCondition.get(stack).broken()) {
            int mending = stack.getOrDefault(EquipmentContent.MATERIAL_UTILITIES.get(),State.EMPTY).enchantments()
                    .getOrDefault(Enchantments.MENDING.location(),0);
            if (mending > 0) grantEnchantment(event,Enchantments.MENDING,mending);
            return;
        }
        int bonus = effects.enchantLevel();
        var active = event.getEnchantments();
        if (bonus > 0) {
            for (var enchantment : event.getStack().getTagEnchantments().keySet()) {
                if (!event.isTargetting(enchantment) || enchantment.is(EnchantmentTags.CURSE)) continue;
                int level = active.getLevel(enchantment);
                if (level > 0) active.set(enchantment,Math.min(255,level+bonus));
            }
        }
        effects.enchantments().forEach((id, rank) -> grantEnchantment(event,ResourceKey.create(Registries.ENCHANTMENT,id),rank));
        if (effects.lootLuck() == 0) return;
        var kind = EquipmentContent.gearKind(event.getStack());
        if (kind != null && TraitUpgradeDefinition.Target.HARVEST.supports(kind) && !ToolHarvestModifiers.hasSilkTouch(event.getStack()))
            grantEnchantment(event,Enchantments.FORTUNE,effects.lootLuck());
        if (effects.fishing()) grantEnchantment(event,Enchantments.LUCK_OF_THE_SEA,effects.lootLuck());
    }

    private static void grantEnchantment(GetEnchantmentLevelEvent event,ResourceKey<Enchantment> key,int rank) {
        if (!event.isTargetting(key)) return;
        var active = event.getEnchantments();
        event.getHolder(key).ifPresent(enchantment -> active.set(enchantment,Math.max(rank,active.getLevel(enchantment))));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void lavaMining(PlayerEvent.BreakSpeed event) {
        var player = event.getEntity();
        var stack = player.getMainHandItem();
        if (ToolAreaMining.thrown(player)==null && player.isInLava() && !player.onGround() && effects(stack).heatResist()
                && EquipmentActions.canHarvest(stack,event.getState()) && event.getNewSpeed() > 0) {
            event.setNewSpeed(5 * event.getNewSpeed());
        }
    }
}
