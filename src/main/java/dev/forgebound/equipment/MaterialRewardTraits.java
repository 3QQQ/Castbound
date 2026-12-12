package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MaterialRewardTraits {
    record SmeltBonus(int extraRolls,double extraChance) {
        static @Nullable SmeltBonus strongest(@Nullable SmeltBonus first,@Nullable SmeltBonus second) {
            if (first == null) return second;
            if (second == null) return first;
            return first.extraRolls*first.extraChance >= second.extraRolls*second.extraChance ? first : second;
        }
    }

    record SmeltPlan(@Nullable SmeltBonus ingots,@Nullable SmeltBonus other) {
        private static final SmeltBonus BASE = new SmeltBonus(0,0);
        static final SmeltPlan NONE = new SmeltPlan(null,null);
        static final SmeltPlan ALL = new SmeltPlan(BASE,BASE);

        boolean active() { return ingots != null || other != null; }
        @Nullable SmeltBonus bonus(ItemStack result) { return result.is(Tags.Items.INGOTS) ? ingots : other; }
        SmeltPlan merge(SmeltPlan other) {
            return new SmeltPlan(SmeltBonus.strongest(ingots,other.ingots),SmeltBonus.strongest(this.other,other.other));
        }
    }
    enum Source { BLOCK, CROP, KILL, MELEE_HIT, SHEARING, FISHING }

    private record Kill(UUID player, List<TriggeredMaterialTraits.Applied> rules, double luck, int parts) {}
    private static final Map<LivingEntity, Kill> KILLS = new WeakHashMap<>();
    private MaterialRewardTraits() {}

    static boolean ripe(BlockState state) {
        return state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)
                || state.getBlock() instanceof NetherWartBlock && state.getValue(NetherWartBlock.AGE) == NetherWartBlock.MAX_AGE;
    }

    private static boolean matches(TraitAction.When when, Source source, boolean ore, boolean ripe) {
        boolean block = source == Source.BLOCK || source == Source.CROP;
        return switch (when) {
            case ORE, ORE_ITEMS -> ore;
            case CROP -> ripe || source == Source.CROP;
            case BLOCK -> block;
            case KILL -> source == Source.KILL;
            case MELEE_HIT -> source == Source.MELEE_HIT;
            case BLOCK_OR_MELEE_HIT -> block || source == Source.MELEE_HIT;
            case SHEARING -> source == Source.SHEARING;
            case FISHING -> source == Source.FISHING;
            case GATHER_OR_KILL -> ripe || source == Source.CROP || source == Source.SHEARING || source == Source.FISHING || source == Source.KILL;
            case BLOCK_OR_KILL, BLOCK_KILL_OR_WORN_DAMAGE -> block || source == Source.KILL;
            case ALL_DROPS -> true;
            default -> false;
        };
    }

    static SmeltPlan smelting(ServerPlayer player, ItemStack tool, BlockState state) {
        return smelting(player, TriggeredMaterialTraits.select(player,tool,TraitAction.Trigger.REWARD),
                Source.BLOCK, ore(state), MaterialLuck.equipped(player));
    }

    private static SmeltPlan smelting(ServerPlayer player, List<TriggeredMaterialTraits.Applied> actions,
                                     Source source, boolean ore, double luck) {
        var plan = SmeltPlan.NONE;
        for (var action : actions) {
            var when = action.rule().when();
            if (action.rule().kind() != TraitAction.Kind.SMELT || !matches(when, source, ore, false)
                    || !action.rolls(player,luck)) continue;
            var bonus = new SmeltBonus(action.rank()-1,action.rule().amount());
            plan = plan.merge(new SmeltPlan(bonus,when == TraitAction.When.ORE ? null : bonus));
        }
        return plan;
    }

    /** Runs when the native drop event has survived all listeners. */
    public static void confirmBlockDrops(BlockDropsEvent event) {
        ToolInteractionEffects.exchange(event);
        var tool = event.getTool();
        var state = event.getState();
        boolean effective = EquipmentActions.canMineEffectively(tool, state);
        boolean handheld = EquipmentActions.meleeTool(tool);
        if (event.getBreaker() instanceof ServerPlayer player && !player.hasInfiniteMaterials() && (effective || handheld)) {
            boolean ore = ore(state);
            boolean ripe = ripe(state);
            var active = TriggeredMaterialTraits.select(player,tool,TraitAction.Trigger.REWARD).stream()
                    .filter(action -> matches(action.rule().when(),Source.BLOCK,ore,ripe)).toList();
            if (handheld && active.stream().anyMatch(action -> action.rule().kind().dropsItem())) {
                itemRewards(player, event.getDrops(), event.getPos().getCenter(), null, active,
                        MaterialLuck.equipped(player), EquipmentContent.gearPartIds(tool).size());
            }
            if (effective) InventoryCharge.onUse(player,tool);
            if (effective && !ToolAreaMining.isExtraBreak()) {
                MagneticEffect.activate(player,tool);
                for (var action : active) {
                    var rule = action.rule();
                    if (rule.kind() != TraitAction.Kind.MINING_STATUS) continue;
                    int duration = action.durationTicks();
                    if (duration <= 0) continue;
                    var effect = BuiltInRegistries.MOB_EFFECT.getHolder(rule.effect().orElseThrow()).orElseThrow();
                    if (!player.hasEffect(effect) && action.rolls(player)) {
                        player.addEffect(new MobEffectInstance(effect,duration,rule.statusAmplifier(action.rank())));
                    }
                }
            }
            var summons = active.stream().filter(action -> action.rule().kind() == TraitAction.Kind.SPAWN_SLIME).toList();
            if (effective && !summons.isEmpty()) {
                var level = event.getLevel();
                var pos = event.getPos();
                if (!level.getBlockState(pos).getCollisionShape(level,pos).isEmpty()) pos = pos.above();
                spawnSlimes(player,level,EquipmentContent.gearPartIds(tool).size(),summons,Vec3.atBottomCenterOf(pos));
            }
        }
        BlastMining.acceptedDrops(event);
    }

    static void meleeRewards(ServerPlayer player, ItemStack tool, LivingEntity target) {
        var active = TriggeredMaterialTraits.select(player, tool, TraitAction.Trigger.REWARD).stream()
                .filter(action -> action.rule().kind().dropsItem() && matches(action.rule().when(), Source.MELEE_HIT, false, false)).toList();
        if (active.isEmpty()) return;
        var items = new ArrayList<ItemEntity>();
        itemRewards(player, items, target.position(), target, active, MaterialLuck.equipped(player), EquipmentContent.gearPartIds(tool).size());
        items.forEach(player.serverLevel()::addFreshEntity);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void block(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return;
        var tool = event.getTool();
        var state = event.getState();
        var actions = TriggeredMaterialTraits.select(player,tool,TraitAction.Trigger.REWARD);
        boolean goldOre = state.is(Tags.Blocks.ORES_GOLD);
        if (actions.isEmpty() && !goldOre) return;
        boolean ripe = ripe(state);
        boolean ore = ore(state);
        var active = actions.stream().filter(action -> matches(action.rule().when(),Source.BLOCK,ore,ripe)).toList();
        boolean effective = EquipmentActions.canMineEffectively(tool,state);
        boolean existingStackOnly = event.getBlockEntity() != null || !effective && !(ripe && EquipmentActions.meleeTool(tool))
                || ToolHarvestModifiers.hasSilkTouch(tool,player);
        if (existingStackOnly && !ripe) return;
        double luck = MaterialLuck.equipped(player);
        if (!existingStackOnly) event.setDroppedExperience(experience(player,active,event.getDroppedExperience(),luck));
        if (event.getDrops().isEmpty()) return;
        var originals = event.getDrops().stream().map(ItemEntity::getItem).toList();
        var output = extra(player,active,originals,luck,existingStackOnly);
        if (existingStackOnly) return;
        if (ore || goldOre) nuggetRewards(player,tool,state,originals,active,luck,goldOre,output);
        append(player,event.getDrops(),event.getPos().getCenter(),output);
    }

    private static void nuggetRewards(ServerPlayer player, ItemStack tool, BlockState state, List<ItemStack> originals,
                                      List<TriggeredMaterialTraits.Applied> active, double luck, boolean goldOre, List<ItemStack> output) {
        var rewards = active.stream().filter(action -> action.rule().kind() == TraitAction.Kind.NUGGET).toList();
        if (!goldOre && rewards.isEmpty()) return;
        var family = oreFamily(state,originals);
        if (family == null) return;
        var results = new java.util.LinkedHashMap<Item,Long>();
        if (family.equals("gold")) {
            long legacy = StockTraits.goldNuggets(player,tool);
            if (legacy > 0) results.put(Items.GOLD_NUGGET,legacy);
        }
        for (var action : rewards) {
            var rule = action.rule();
            var reward = rule.scope().nugget().orElse(TraitAction.NuggetRule.DEFAULT);
            if (reward.oreFamily().filter(required -> !required.equals(family)).isPresent() || !action.rolls(player,luck)) continue;
            var model = reward.countStat().orElse(null);
            long count = model == null ? (long)action.amount() : modeledNuggetCount(TriggeredMaterialTraits
                    .modeledValue(player.serverLevel(),tool,action,model).orElse(rule.amount()),action.rank());
            if (count <= 0) continue;
            var item = reward.resultItem().isPresent() ? BuiltInRegistries.ITEM.getOptional(reward.resultItem().orElseThrow()).orElse(null)
                    : nugget(family,state,originals);
            if (item != null) results.merge(item,count,Long::sum);
        }
        results.forEach((item,count) -> split(output,item.getDefaultInstance(),count));
    }

    static long modeledNuggetCount(double amount,int rank) { return Math.clamp((long)Math.floor(amount*rank),0,64); }

    /** The agriculture station has already replanted and reserved its seed. */
    public static void harvested(ServerPlayer player, ItemStack tool, List<ItemStack> drops) {
        gathered(player, tool, drops, Source.CROP);
    }

    static void gathered(ServerPlayer player, ItemStack tool, List<ItemStack> drops, Source source) {
        if (drops.isEmpty() || player.hasInfiniteMaterials()) return;
        StockTraits.increaseHarvestDrops(player, tool, drops);
        var active = TriggeredMaterialTraits.select(player,tool,TraitAction.Trigger.REWARD).stream()
                .filter(action -> matches(action.rule().when(),source,false,false)).toList();
        drops.addAll(extra(player,active,drops,MaterialLuck.equipped(player),source == Source.CROP && ToolHarvestModifiers.hasSilkTouch(tool,player)));
    }

    public static void confirmDeath(LivingEntity victim, DamageSource source) {
        KILLS.remove(victim);
        if (!(victim instanceof Mob) || !(victim.level() instanceof ServerLevel level)) return;
        var attack = EquipmentActions.playerAttack(source);
        if (attack == null || !(attack.attacker() instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return;
        var actions = TriggeredMaterialTraits.killRewards(player,attack).stream()
                .filter(action -> matches(action.rule().when(),Source.KILL,false,false)).toList();
        if (actions.isEmpty()) return;
        double luck = MaterialLuck.attack(player,attack.projectile());
        collectGearRewards(player,level,attack,actions,victim.position(),luck);
        double healing = actions.stream().filter(action -> action.rule().kind() == TraitAction.Kind.KILL_HEAL && action.rolls(player,luck))
                .mapToDouble(TriggeredMaterialTraits.Applied::amount).sum();
        if (healing > 0) player.heal((float)healing);
        KILLS.put(victim, new Kill(player.getUUID(), actions, luck, EquipmentContent.gearPartIds(attack.weaponState()).size()));
    }

    private static void collectGearRewards(ServerPlayer player, ServerLevel level, EquipmentActions.Attack attack,
                                           List<TriggeredMaterialTraits.Applied> actions, Vec3 position, double luck) {
        var gear = attack.weaponState();
        boolean working = EquipmentContent.isWorkingGear(gear);
        if (working && MaterialSouls.collect(player,gear,actions,luck)) attack.syncWeaponState();
        int parts = working ? EquipmentContent.gearPartIds(gear).size() : 0;
        spawnSlimes(player,level,parts,actions,position);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void killExperience(LivingExperienceDropEvent event) {
        var kill = KILLS.get(event.getEntity());
        if (kill != null && event.getAttackingPlayer() instanceof ServerPlayer player && kill.player().equals(player.getUUID()))
            event.setDroppedExperience(experience(player,kill.rules(),event.getDroppedExperience(),kill.luck()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void killDrops(LivingDropsEvent event) {
        var kill = KILLS.get(event.getEntity());
        if (kill != null && event.getSource().getEntity() instanceof ServerPlayer player && kill.player().equals(player.getUUID())) {
            var smelt = smelting(player, kill.rules(), Source.KILL, false, kill.luck());
            ToolHarvestModifiers.smeltLoot(player.serverLevel(), event.getDrops(), smelt);
            var stacks = event.getDrops().stream().map(ItemEntity::getItem).toList();
            append(player,event.getDrops(),event.getEntity().position(),extra(player,kill.rules(),stacks,kill.luck()));
            itemRewards(player, event.getDrops(), event.getEntity().position(), event.getEntity(), kill.rules(), kill.luck(), kill.parts());
            append(player,event.getDrops(),event.getEntity().position(),SeveringDrops.drops(player,event,kill.rules()));
        }
    }

    public static void finishDrops(LivingEntity victim, DamageSource source, Collection<ItemEntity> drops, boolean permitted) {
        KILLS.remove(victim);
        if (permitted) GearProcessing.meltDrops(victim, source, drops);
    }

    private static void itemRewards(ServerPlayer player, Collection<ItemEntity> drops, Vec3 position, @Nullable LivingEntity target,
                                    List<TriggeredMaterialTraits.Applied> actions, double luck, int parts) {
        for (var action : actions) {
            var rule = action.rule();
            if (!rule.kind().dropsItem() || target != null && !TriggeredMaterialTraits.targetMatches(rule, target)) continue;
            var item = BuiltInRegistries.ITEM.getOptional(rule.combat().rewardItem().orElseThrow()).orElse(Items.AIR);
            if (item == Items.AIR) continue;
            var settings = rule.scope().itemDrop().orElse(TraitAction.ItemDrop.DEFAULT);
            boolean awarded = rule.usesPartWeightedReward()
                    ? ClassicMaterials.roll(player, action.sourcePartCount().orElse(parts), action.rank(), action.chance())
                    : action.rolls(player, luck);
            if (!awarded) continue;
            var stacks = new ArrayList<ItemStack>();
            long count = (long)action.amount();
            split(stacks, item.getDefaultInstance(), count);
            append(player, drops, settings.atPlayer() ? player.position() : position, stacks);
        }
    }

    static void wornDamage(ServerPlayer wearer) {
        var level = wearer.serverLevel();
        EquipmentActions.armor(wearer).forEach(armor -> {
            var actions = TriggeredMaterialTraits.select(wearer, armor, TraitAction.Trigger.REWARD).stream()
                    .filter(action -> action.rule().when() == TraitAction.When.BLOCK_KILL_OR_WORN_DAMAGE).toList();
            spawnSlimes(wearer, level, EquipmentContent.gearPartIds(armor).size(), actions, wearer.position());
        });
    }

    private static void spawnSlimes(ServerPlayer player,ServerLevel level,int parts,
                                    List<TriggeredMaterialTraits.Applied> actions,Vec3 position) {
        if (level.getDifficulty() == Difficulty.PEACEFUL) return;
        for (var action : actions) {
            var rule = action.rule();
            if (rule.kind() != TraitAction.Kind.SPAWN_SLIME
                    || !ClassicMaterials.roll(player, action.sourcePartCount().orElse(parts), action.rank(), action.chance())) continue;
            var type = BuiltInRegistries.ENTITY_TYPE.getOptional(rule.combat().rewardEntity().orElseThrow()).orElse(null);
            if (type != null && type.create(level) instanceof Slime slime) {
                slime.setSize(1,true);
                slime.setPos(position);
                level.addFreshEntity(slime);
            }
        }
    }

    private static int experience(ServerPlayer player, List<TriggeredMaterialTraits.Applied> actions, int base, double luck) {
        if (base < 0) return base;
        double extra = 0;
        for (var action : actions) {
            if (action.rule().kind() != TraitAction.Kind.EXPERIENCE) continue;
            if (base > 0) {
                if (action.rolls(player,luck)) extra += action.amount()*base;
            } else {
                var empty = action.rule().scope().emptyExperience().orElse(null);
                if (empty != null && MaterialLuck.roll(player.getRandom(),empty.chance(),luck)) extra += action.emptyExperiencePoints();
            }
        }
        long whole = (long)extra;
        if (extra > whole && player.getRandom().nextDouble() < extra - whole) whole++;
        return (int)Math.min(Integer.MAX_VALUE,base + whole);
    }

    private static ArrayList<ItemStack> extra(ServerPlayer player, List<TriggeredMaterialTraits.Applied> actions, List<ItemStack> originals, double luck) {
        return extra(player,actions,originals,luck,false);
    }

    private static ArrayList<ItemStack> extra(ServerPlayer player, List<TriggeredMaterialTraits.Applied> actions, List<ItemStack> originals,
                                              double luck, boolean existingStackOnly) {
        var result = new ArrayList<ItemStack>();
        long units = 0, copies = 0, itemCopies = 0, firstStackUnits = 0;
        for (var action : actions) {
            var rule = action.rule();
            if (rule.kind() == TraitAction.Kind.EXTRA_DROPS) {
                boolean firstStack = rule.scope().itemDrop().filter(TraitAction.ItemDrop::firstExistingStack).isPresent();
                if ((firstStack || !existingStackOnly) && action.rolls(player,luck)) {
                    if (firstStack) firstStackUnits += (long)action.amount();
                    else units += (long)action.amount();
                }
            }
            if (!existingStackOnly && rule.kind() == TraitAction.Kind.COPY_DROPS && action.rolls(player,luck)) {
                if (action.rule().when() == TraitAction.When.ORE_ITEMS) itemCopies += (long)action.amount();
                else copies += (long)action.amount();
            }
        }
        growFirstExistingStack(originals,firstStackUnits);
        if (units != 0 || copies != 0 || itemCopies != 0) {
            var counted = new ArrayList<ItemStack>();
            for (var stack : originals) {
                if (stack.isEmpty() || stack.getMaxStackSize() <= 1 || !canCopy(stack)) continue;
                boolean first = counted.stream().noneMatch(other -> ItemStack.isSameItemSameComponents(other,stack));
                if (first) counted.add(stack);
                long extraCopies = stack.getItem() instanceof net.minecraft.world.item.BlockItem ? copies : copies + itemCopies;
                split(result,stack,extraCopies * stack.getCount() + (first ? units : 0));
            }
        }
        return result;
    }

    static void growFirstExistingStack(List<ItemStack> drops, long units) {
        if (units <= 0) return;
        drops.stream().filter(stack -> !stack.isEmpty() && stack.getCount() < stack.getMaxStackSize() && canCopy(stack))
                .findFirst().ifPresent(stack -> stack.grow((int)Math.min(units,stack.getMaxStackSize() - stack.getCount())));
    }

    static boolean canCopy(ItemStack stack) {
        return !stack.has(DataComponents.CONTAINER) && !stack.has(DataComponents.BUNDLE_CONTENTS)
                && !stack.has(EquipmentContent.STORED_ITEMS.get())
                && !stack.has(EquipmentContent.TANK_FLUID.get())
                && !stack.has(DataComponents.BLOCK_ENTITY_DATA) && !stack.has(DataComponents.ENTITY_DATA)
                && !stack.has(DataComponents.CUSTOM_DATA);
    }

    private static void split(List<ItemStack> output, ItemStack sample, long count) {
        for (long left = count; left > 0; left -= sample.getMaxStackSize())
            output.add(sample.copyWithCount((int)Math.min(left,sample.getMaxStackSize())));
    }

    private static void append(ServerPlayer player, Collection<ItemEntity> drops, Vec3 position, List<ItemStack> bonus) {
        for (var stack : bonus) {
            var item = new ItemEntity(player.serverLevel(),position.x,position.y,position.z,stack);
            item.setDefaultPickUpDelay();
            drops.add(item);
        }
    }

    private static boolean ore(BlockState state) {
        return state.is(Tags.Blocks.ORES) || state.getTags().anyMatch(tag -> oreTag(tag.location()));
    }

    private static boolean oreTag(ResourceLocation tag) { return tag.getNamespace().equals("c") && tag.getPath().startsWith("ores/"); }

    @org.jetbrains.annotations.Nullable
    private static String oreFamily(BlockState state,List<ItemStack> drops) {
        var families = state.getTags().map(TagKey::location).filter(MaterialRewardTraits::oreTag)
                .map(id -> id.getPath().substring("ores/".length())).distinct().toList();
        if (families.size() <= 1) return families.isEmpty() ? null : families.getFirst();
        var matching = families.stream().filter(family -> drops.stream().anyMatch(drop -> matchesFamily(drop,family))).toList();
        if (!matching.isEmpty()) return matching.size() == 1 ? matching.getFirst() : null;
        var available = families.stream().filter(family -> family.equals("gold") || !nuggets(family).isEmpty()).toList();
        return available.size() == 1 ? available.getFirst() : null;
    }

    private static boolean matchesFamily(ItemStack drop,String family) {
        return !drop.isEmpty() && drop.getTags().map(TagKey::location).anyMatch(id -> {
            if (!id.getNamespace().equals("c")) return false;
            String path = id.getPath();
            int slash = path.indexOf('/');
            if (slash < 0 || !path.substring(slash + 1).equals(family)) return false;
            String category = path.substring(0,slash);
            return category.equals("raw_materials") || category.equals("ingots") || category.equals("nuggets") || category.equals("gems");
        });
    }

    private static List<Item> nuggets(String family) {
        var tag = TagKey.create(Registries.ITEM,ResourceLocation.fromNamespaceAndPath("c","nuggets/"+family));
        return BuiltInRegistries.ITEM.getTag(tag).stream().flatMap(set -> set.stream()).map(holder -> holder.value()).toList();
    }

    @org.jetbrains.annotations.Nullable
    private static Item nugget(String family,BlockState state,List<ItemStack> drops) {
        var members = nuggets(family);
        if (members.size() == 1) return members.getFirst();
        if (members.isEmpty()) return null;
        var productNamespaces = drops.stream().filter(drop -> matchesFamily(drop,family))
                .map(drop -> BuiltInRegistries.ITEM.getKey(drop.getItem()).getNamespace()).distinct().toList();
        var productItems = members.stream().filter(item -> productNamespaces.contains(BuiltInRegistries.ITEM.getKey(item).getNamespace())).toList();
        if (productItems.size() == 1) return productItems.getFirst();
        var owner = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace();
        var nativeItems = members.stream().filter(item -> BuiltInRegistries.ITEM.getKey(item).getNamespace().equals(owner)).toList();
        return nativeItems.size() == 1 ? nativeItems.getFirst() : null;
    }
}
