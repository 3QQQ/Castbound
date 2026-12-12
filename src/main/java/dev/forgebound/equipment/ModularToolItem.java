package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction.ToolInteraction;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;

import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class ModularToolItem extends Item implements ModularEquipment {
    private final ToolKind kind;
    private final Set<ItemAbility> abilities;
    private final int wearPerHit;

    ModularToolItem(ToolKind kind, Set<ItemAbility> abilities, int wearPerHit) {
        super(new Item.Properties().stacksTo(1));
        this.kind = kind;
        this.abilities = Set.copyOf(abilities);
        this.wearPerHit = wearPerHit;
    }

    public ToolKind kind() {
        return kind;
    }

    @Override
    public boolean canPerformAction(ItemStack stack, ItemAbility action) {
        if (action == ItemAbilities.SHIELD_BLOCK && stack.has(EquipmentContent.ACTIVE_CHARGE.get())) return false;
        return usable(stack) && (abilities.contains(action) || action == ItemAbilities.SHIELD_BLOCK && DefenseCombat.hasGuard(stack)
                || ToolInteractionEffects.supports(stack,action));
    }

    @Override
    public boolean canDisableShield(ItemStack stack, ItemStack shield, LivingEntity defender, LivingEntity attacker) {
        return usable(stack) && abilities.contains(ItemAbilities.AXE_DIG);
    }

    @Override
    public boolean isRepairable(ItemStack stack) {
        return false;
    }

    @SubscribeEvent
    public static void preventAnvilCombining(AnvilUpdateEvent event) {
        var left = event.getLeft();
        if ((left.getItem() instanceof ModularEquipment || left.getItem() instanceof TravelerArmorItem)
                && left.is(event.getRight().getItem())) {
            event.setCanceled(true);
        }
    }

    @Override
    public float getDestroySpeed(ItemStack stack, BlockState block) {
        if (PickaxeCondition.get(stack).broken()) return 0.1F;
        float speed = super.getDestroySpeed(stack, block);
        var tool = stack.get(DataComponents.TOOL);
        var extras = ClassicExtras.get(stack);
        if (tool != null && (extras.silky() || ClassicWearTraits.bonus(stack) != 0 || EquipmentTraitStats.get(stack).miningSpeed()!=0
                || EquipmentOverrides.has(stack,EquipmentOverrides.Stat.MINING_SPEED))) {
            for (var rule : tool.rules()) {
                if (rule.speed().isPresent() && rule.blocks().contains(block.getBlock().builtInRegistryHolder())) {
                    return rule.correctForDrops().orElse(true) ? ClassicWearTraits.miningSpeed(stack, speed) : speed;
                }
            }
        }
        return speed;
    }

    @Override
    public boolean isCorrectToolForDrops(ItemStack stack, BlockState block) {
        return usable(stack) && super.isCorrectToolForDrops(stack, block);
    }

    @Override
    public boolean mineBlock(ItemStack stack, Level level, BlockState block, BlockPos pos, LivingEntity user) {
        if (!usable(stack)) {
            return false;
        }
        if ((kind == ToolKind.LUMBER_AXE || kind == ToolKind.HATCHET || kind == ToolKind.BATTLEAXE) && block.is(BlockTags.LEAVES)) {
            return false;
        }
        ServerPlayer areaMiner = user instanceof ServerPlayer player && !ToolAreaMining.isExtraBreak() ? player : null;
        if (areaMiner != null) {
            EquipmentTraitStats.refresh(areaMiner.serverLevel(),stack);
        }
        var mining = MaterialUtilities.mining(stack);
        float centerProgress = areaMiner == null ? 0 : ToolAreaMining.centerProgress(stack, areaMiner, pos, block, kind, mining);
        boolean shear = kind == ToolKind.SHEARS;
        if (shear) {
            if (!block.is(BlockTags.FIRE)) applyWear(stack, user, 1);
        } else if (block.getDestroySpeed(level, pos) != 0.0F) {
            applyWear(stack, user, stack.get(DataComponents.TOOL).damagePerBlock());
        }
        if (areaMiner != null && centerProgress > 0) ToolAreaMining.mineNeighbors(stack, areaMiner, pos, block, kind, mining, centerProgress);
        return !shear || block.is(BlockTags.LEAVES) || block.is(BlockTags.WOOL) || block.is(Blocks.COBWEB)
                || block.is(Blocks.SHORT_GRASS) || block.is(Blocks.FERN) || block.is(Blocks.DEAD_BUSH)
                || block.is(Blocks.HANGING_ROOTS) || block.is(Blocks.VINE) || block.is(Blocks.TRIPWIRE);
    }

    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        return usable(stack);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var tool = player.getItemInHand(hand);
        if (level instanceof ServerLevel server) EquipmentTraitStats.refresh(server,tool);
        if (!ToolInteractionEffects.permitsUse(tool,player,hand)) return InteractionResultHolder.pass(tool);
        if (hand == InteractionHand.MAIN_HAND && player.isShiftKeyDown() && !player.isUsingItem() && MaterialUtilities.canCharge(tool)) {
            return ChargedGear.start(player,tool) ? InteractionResultHolder.consume(tool) : InteractionResultHolder.fail(tool);
        }
        if (EdibleEquipment.start(player,hand,tool)) return InteractionResultHolder.consume(tool);
        boolean fishing = MaterialUtilities.canFish(tool);
        if (fishing && player.fishing != null) return ModularFishingHook.use(level,player,hand);
        if ((GearStorage.limits(tool).smeltingUses() > 0 || GearStorage.limits(tool).slime() > 0) && GearStorage.triesUse(player,hand))
            return InteractionResultHolder.sidedSuccess(tool,level.isClientSide);
        if (EquipmentTank.bucketing(tool) && !player.isShiftKeyDown() && EquipmentTank.pickup(player,tool,
                getPlayerPOVHitResult(level,player,net.minecraft.world.level.ClipContext.Fluid.SOURCE_ONLY)))
            return InteractionResultHolder.sidedSuccess(tool,level.isClientSide);
        if (!player.isShiftKeyDown() && MaterialUtilities.hands(tool).slimeLauncher()
                && (level.isClientSide || player instanceof ServerPlayer server && SlimeShots.fire(server,tool,hand)))
            return InteractionResultHolder.sidedSuccess(tool,level.isClientSide);
        if (fishing) return ModularFishingHook.use(level,player,hand);
        if (kind.isRanged()) return RangedUse.use(this, level, player, hand);
        if (kind == ToolKind.CHISEL) {
            var stack = player.getItemInHand(hand);
            if (!usable(stack)) return InteractionResultHolder.fail(stack);
            if (player.hasInfiniteMaterials()) {
                if (level instanceof ServerLevel server) Chiseling.carve(this, stack, server, player);
                return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
            }
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
        if (DefenseCombat.hasGuard(tool)) {
            var stack = player.getItemInHand(hand);
            if (!usable(stack)) return InteractionResultHolder.fail(stack);
            return EquipmentUseTime.start(player,hand,stack) ? InteractionResultHolder.consume(stack) : InteractionResultHolder.fail(stack);
        }
        if (kind.isMeleeWeapon() && usable(player.getItemInHand(hand))) {
            return WeaponCombat.use(kind, level, player, hand);
        }
        return super.use(level, player, hand);
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        if (stack.has(EquipmentContent.EATING_STOCK.get())) return UseAnim.EAT;
        if (stack.has(EquipmentContent.BRUSHING.get())) return UseAnim.BRUSH;
        if (stack.has(EquipmentContent.ACTIVE_CHARGE.get())) return UseAnim.BOW;
        if (DefenseCombat.hasGuard(stack)) return UseAnim.BLOCK;
        return switch (kind) {
            case LONGSWORD, BATTLEAXE, SHORTBOW, LONGBOW, THROWING_KNIFE -> UseAnim.BOW;
            case CHISEL -> UseAnim.EAT;
            default -> super.getUseAnimation(stack);
        };
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity living) {
        if (stack.has(EquipmentContent.EATING_STOCK.get())) return MaterialUtilities.meal(stack).map(meal -> meal.ticks()).orElse(32);
        if (stack.has(EquipmentContent.BRUSHING.get())) return Items.BRUSH.getUseDuration(stack,living);
        if (stack.has(EquipmentContent.ACTIVE_CHARGE.get())) return WeaponCombat.USE_TIME;
        if (DefenseCombat.hasGuard(stack)) return WeaponCombat.USE_TIME;
        return switch (kind) {
            case LONGSWORD, BATTLEAXE, SHORTBOW, LONGBOW, THROWING_KNIFE -> WeaponCombat.USE_TIME;
            case CHISEL -> Math.max(1, 20 - (int) stack.getDestroySpeed(Blocks.STONE.defaultBlockState()));
            default -> super.getUseDuration(stack, living);
        };
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity living, int remaining) {
        if (stack.remove(EquipmentContent.EATING_STOCK.get()) != null) return;
        if (stack.remove(EquipmentContent.BRUSHING.get()) != null) return;
        if (stack.remove(EquipmentContent.ACTIVE_CHARGE.get()) != null) {
            if (living instanceof ServerPlayer player && usable(stack))
                ChargedGear.release(stack,player,remaining);
            return;
        }
        if (level instanceof ServerLevel server && living instanceof Player player && usable(stack)) {
            var hand = player.getUsedItemHand();
            int elapsed = EquipmentUseTime.elapsed(player,stack,remaining);
            if (elapsed < 0 || player.getItemInHand(hand) != stack || !ToolInteractionEffects.permitsUse(stack,player,hand)) return;
            if (kind == ToolKind.SHORTBOW || kind == ToolKind.LONGBOW) {
                RangedUse.releaseBow(this, stack, server, player, elapsed);
            } else if (kind == ToolKind.THROWING_KNIFE) {
                RangedUse.releaseKnife(stack, server, player, elapsed);
            } else WeaponCombat.release(kind, player, elapsed);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity living) {
        if (stack.remove(EquipmentContent.EATING_STOCK.get()) != null) {
            if (level instanceof ServerLevel server && living instanceof Player player) EdibleEquipment.finish(server,player,stack);
            return stack;
        }
        if (stack.remove(EquipmentContent.BRUSHING.get()) != null) return stack;
        if (kind != ToolKind.CHISEL) return super.finishUsingItem(stack, level, living);
        if (level instanceof ServerLevel server && living instanceof Player player && usable(stack)) {
            Chiseling.carve(this, stack, server, player);
        }
        return stack;
    }

    @Override public void onUseTick(Level level, LivingEntity living, ItemStack stack, int remaining) {
        if (!stack.has(EquipmentContent.BRUSHING.get())) return;
        if (living instanceof Player player && usable(stack) && ToolInteractionEffects.has(stack,ToolInteraction.BRUSH)
                && ToolInteractionEffects.permitsUse(stack,player,living.getUsedItemHand())) {
            ToolInteractionEffects.brushTick(level,player,stack,remaining);
        } else living.stopUsingItem();
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var stack = context.getItemInHand();
        if (context.getLevel() instanceof ServerLevel server) EquipmentTraitStats.refresh(server,stack);
        if (!usable(stack) || !ToolInteractionEffects.permitsUse(stack,context.getPlayer(),context.getHand())) return InteractionResult.PASS;
        if (EquipmentTank.interact(context)) return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        var placement = switch (kind) {
            case FRYING_PAN -> PlacedFryingPan.place(context);
            case BATTLESIGN -> PlacedBattleSign.place(context);
            default -> InteractionResult.PASS;
        };
        return placement == InteractionResult.PASS ? ToolInteractionEffects.useOn(this, context) : placement;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack,UseOnContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer player) || player.isShiftKeyDown()
                || !usable(stack) || !ToolInteractionEffects.permitsUse(stack,player,context.getHand())) return InteractionResult.PASS;
        return EquipmentFluidEffects.splash(player,context) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (player.level() instanceof ServerLevel server) EquipmentTraitStats.refresh(server,stack);
        if (!usable(stack) || !ToolInteractionEffects.permitsUse(stack,player,hand)) {
            return super.interactLivingEntity(stack,player,target,hand);
        }
        if (player instanceof ServerPlayer actor && EquipmentFluidEffects.splash(actor,stack,target)) return InteractionResult.CONSUME;
        return ToolInteractionEffects.shear(stack) ? ToolInteractionEffects.shear(this,stack,player,target,hand)
                : super.interactLivingEntity(stack,player,target,hand);
    }

    @Override
    public boolean onLeftClickEntity(ItemStack stack, Player player, Entity target) {
        if (!(target instanceof LivingEntity)) return super.onLeftClickEntity(stack, player, target);
        if (player.level() instanceof ServerLevel server) EquipmentTraitStats.refresh(server, stack);
        return EquipmentTraitStats.get(stack).equipment().suppressMelee() || super.onLeftClickEntity(stack, player, target);
    }

    @Override
    public boolean canBeHurtBy(ItemStack stack, net.minecraft.world.damagesource.DamageSource source) {
        return EquipmentTraitStats.allowsDropDamage(stack, source) && super.canBeHurtBy(stack, source);
    }

    @Override
    public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        if (usable(stack)) {
            switch (kind) {
                case RAPIER -> {
                    target.setDeltaMovement(target.getDeltaMovement().multiply(1D, 0.8D, 1D));
                }
                case FRYING_PAN -> {
                    if (!target.level().isClientSide) {
                        target.knockback(1.7, attacker.getX() - target.getX(), attacker.getZ() - target.getZ());
                        target.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, 100));
                    }
                }
                case BATTLEAXE -> {
                    target.setDeltaMovement(target.getDeltaMovement().multiply(1.5D, 1D, 1.5D));
                    target.hurtMarked = true;
                }
                default -> {}
            }
        }
        MagneticEffect.afterHit(stack, target, attacker);
        if ((kind == ToolKind.SCYTHE || kind.isMeleeWeapon()) && attacker instanceof ServerPlayer player && !player.hasInfiniteMaterials()) {
            ToolHarvestModifiers.advanceLuck(stack, player, false, true);
        }
        applyWear(stack, attacker, wearPerHit);
    }

    @Override
    public boolean supportsEnchantment(ItemStack stack, Holder<Enchantment> enchantment) {
        var modifiers = ClassicModifiers.get(stack);
        if (enchantment.is(Enchantments.SILK_TOUCH) && (modifiers.luck().units() > 0 || modifiers.autosmelt())) return false;
        if (enchantment.is(Enchantments.FORTUNE) && ClassicExtras.get(stack).silky()) return false;
        return super.supportsEnchantment(stack, enchantment)
                || EquipmentCompatibility.supportsEnchantment(stack, enchantment, false);
    }

    @Override
    public boolean isPrimaryItemFor(ItemStack stack, Holder<Enchantment> enchantment) {
        return supportsEnchantment(stack, enchantment) && (super.isPrimaryItemFor(stack, enchantment)
                || EquipmentCompatibility.supportsEnchantment(stack, enchantment, true));
    }

    @Override
    public int getEnchantmentValue(ItemStack stack) {
        return EquipmentCompatibility.enchantability(stack, super.getEnchantmentValue(stack));
    }

    @Override
    public int getEnchantmentLevel(ItemStack stack, Holder<Enchantment> enchantment) {
        int vanilla = super.getEnchantmentLevel(stack, enchantment);
        if (enchantment.is(Enchantments.SILK_TOUCH) && ClassicExtras.get(stack).silky() && usable(stack)) {
            return Math.max(vanilla, 1);
        }
        if (kind == ToolKind.WARHAMMER && enchantment.is(Enchantments.SMITE) && usable(stack)) {
            return Math.max(vanilla, 2);
        }
        var luck = ClassicModifiers.get(stack).luck();
        if (luck.units() > 0 && usable(stack) && !ToolHarvestModifiers.hasSilkTouch(stack)) {
            if (enchantment.is(Enchantments.FORTUNE)) {
                return Math.max(vanilla, luck.fortune());
            }
            if ((kind == ToolKind.SCYTHE || kind.isMeleeWeapon()) && enchantment.is(Enchantments.LOOTING)) {
                return Math.max(vanilla, luck.looting());
            }
        }
        return vanilla;
    }

    @Override
    public ItemEnchantments getAllEnchantments(ItemStack stack, HolderLookup.RegistryLookup<Enchantment> lookup) {
        var vanilla = super.getAllEnchantments(stack, lookup);
        var luck = ClassicModifiers.get(stack).luck();
        boolean lucky = luck.units() > 0 && !ToolHarvestModifiers.hasSilkTouch(stack);
        boolean silky = ClassicExtras.get(stack).silky();
        if (!usable(stack) || !lucky && !silky && kind != ToolKind.WARHAMMER) return vanilla;
        var levels = new ItemEnchantments.Mutable(vanilla);
        if (silky) lookup.get(Enchantments.SILK_TOUCH).ifPresent(holder -> levels.set(holder, getEnchantmentLevel(stack, holder)));
        if (lucky) {
            lookup.get(Enchantments.FORTUNE).ifPresent(holder -> levels.set(holder, getEnchantmentLevel(stack, holder)));
            if (kind == ToolKind.SCYTHE || kind.isMeleeWeapon()) {
                lookup.get(Enchantments.LOOTING).ifPresent(holder -> levels.set(holder, getEnchantmentLevel(stack, holder)));
            }
        }
        if (kind == ToolKind.WARHAMMER) lookup.get(Enchantments.SMITE).ifPresent(holder -> levels.set(holder, getEnchantmentLevel(stack, holder)));
        return levels.toImmutable();
    }

    private static boolean usable(ItemStack stack) {
        return EquipmentContent.isWorkingGear(stack);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        EquipmentMigration.inventoryTick(level, entity, stack);
        if (stack.has(EquipmentContent.EATING_STOCK.get()) && (!(entity instanceof LivingEntity living)
                || !living.isUsingItem() || living.getUseItem() != stack)) stack.remove(EquipmentContent.EATING_STOCK.get());
        if (stack.has(EquipmentContent.BRUSHING.get()) && (!(entity instanceof LivingEntity living)
                || !living.isUsingItem() || living.getUseItem() != stack)) stack.remove(EquipmentContent.BRUSHING.get());
        if (stack.has(EquipmentContent.ACTIVE_CHARGE.get()) && (!(entity instanceof LivingEntity living)
                || !living.isUsingItem() || living.getUseItem() != stack)) stack.remove(EquipmentContent.ACTIVE_CHARGE.get());
        if (selected && entity instanceof ServerPlayer player) StockTraits.chargeWhileHeld(player, stack);
        if (kind.isShield() && entity instanceof ServerPlayer player) GuardMaterialTraits.repairFromArrow(player, stack);
        if (kind.isRanged() && level instanceof ServerLevel server && stack.has(EquipmentContent.RANGED_WINDUP.get())) {
            if (entity instanceof Player player) RangedUse.tick(this, stack, server, player);
            else RangedUse.cancelWindup(stack);
        }
        if (kind == ToolKind.CLEAVER && selected && level instanceof ServerLevel
                && entity instanceof LivingEntity holder && usable(stack)) {
            holder.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 2, 2, true, false));
        }
        if (stack.has(DataComponents.TOOL)) ClassicModifiers.tickMoss(stack, level, entity, kind);
    }

    @Override
    public Component getName(ItemStack stack) {
        var name = EquipmentContent.defaultGearName(stack);
        if (name != null) return name;
        if (EquipmentContent.isDataTool(stack)) {
            var definition = stack.get(EquipmentContent.TOOL_DEFINITION.get());
            if (definition != null) {
                return Component.translatableWithFallback(Util.makeDescriptionId("tool", definition), definition.toString());
            }
        }
        return super.getName(stack);
    }

    void applyWear(ItemStack stack, LivingEntity user, int amount) {
        EquipmentWear.apply(stack, user, amount);
    }

    @SubscribeEvent
    public static void equipmentAttributes(ItemAttributeModifierEvent event) {
        var stack = event.getItemStack();
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null) return;
        if (PickaxeCondition.get(stack).broken()) {
            event.clearModifiers();
            return;
        }
        var bonuses = EquipmentTraitStats.get(stack);
        double reach = MaterialUtilities.mining(stack).reach();
        if (reach > 0) {
            for (var hand : List.of(EquipmentSlotGroup.MAINHAND, EquipmentSlotGroup.OFFHAND)) {
                var modifier = new AttributeModifier(EquipmentContent.id("trait_reach/" + hand.getSerializedName()),
                        reach, AttributeModifier.Operation.ADD_VALUE);
                event.addModifier(Attributes.BLOCK_INTERACTION_RANGE, modifier, hand);
                event.addModifier(Attributes.ENTITY_INTERACTION_RANGE, modifier, hand);
            }
        }
        if (bonuses.heldMovement() != 0) {
            for (var hand : java.util.List.of(EquipmentSlotGroup.MAINHAND, EquipmentSlotGroup.OFFHAND)) {
                event.addModifier(Attributes.MOVEMENT_SPEED, new AttributeModifier(EquipmentContent.id("trait_movement/" + hand.getSerializedName()),
                        bonuses.heldMovement(), AttributeModifier.Operation.ADD_MULTIPLIED_BASE), hand);
            }
        }
        if (kind.isPlateArmor()) DefenseContent.materialAttributes(event, stack, kind, bonuses);
        double knockback = bonuses.equipment().attackKnockback();
        if (knockback > 0 && (kind.isPlateArmor() || EquipmentActions.meleeTool(stack))) {
            var slot = kind.isPlateArmor() ? DefenseContent.armorType(kind).getSlot() : EquipmentSlot.MAINHAND;
            event.addModifier(Attributes.ATTACK_KNOCKBACK,new AttributeModifier(
                    EquipmentContent.id("trait_attack_knockback/" + slot.getName()),knockback,AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.bySlot(slot));
        }
        if (!kind.isPlateArmor() && !kind.isShield() && (!kind.isRanged() || kind==ToolKind.JAVELIN)) {
            if (bonuses.attack()!=0) event.addModifier(Attributes.ATTACK_DAMAGE,new AttributeModifier(EquipmentContent.id("material_trait_attack"),
                    bonuses.attack(),AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),EquipmentSlotGroup.MAINHAND);
            if (bonuses.attackSpeed()!=0) event.addModifier(Attributes.ATTACK_SPEED,new AttributeModifier(EquipmentContent.id("material_trait_speed"),
                    bonuses.attackSpeed(),AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),EquipmentSlotGroup.MAINHAND);
            double streakSpeed = MaterialStrikeTraits.attackSpeed(stack);
            if (streakSpeed > 0) event.addModifier(Attributes.ATTACK_SPEED,new AttributeModifier(EquipmentContent.id("material_streak_speed"),
                    streakSpeed,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL),EquipmentSlotGroup.MAINHAND);
        }
        EquipmentOverrides.attributes(event,stack,kind);
        if (ClassicWearTraits.bonus(stack) == 0) return;
        double change = ClassicWearTraits.meleeDelta(stack, EquipmentStats.baseMeleeDamage(stack));
        if (change != 0) {
            event.addModifier(Attributes.ATTACK_DAMAGE, new AttributeModifier(EquipmentContent.id("classic_wear_attack"),
                    change, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        EquipmentStats.overview(stack,lines);
        var mining = MaterialUtilities.mining(stack);
        if (mining.switchMode()) lines.add(MiningModes.label(MiningModes.precision(stack,mining)));
        var effects = TippedAmmunition.effects(stack);
        if (!effects.isEmpty()) PotionContents.addPotionTooltip(effects, lines::add, 1F, context.tickRate());
    }

    @Override
    public boolean overrideStackedOnOther(ItemStack gear,Slot slot,ClickAction click,Player player) {
        return EquipmentTank.transferInventory(gear,slot.getItem(),slot,click,player,null)
                || super.overrideStackedOnOther(gear,slot,click,player);
    }

    @Override
    public boolean overrideOtherStackedOnMe(ItemStack gear,ItemStack other,Slot slot,ClickAction click,Player player,SlotAccess cursor) {
        return EquipmentTank.transferInventory(gear,other,slot,click,player,cursor)
                || super.overrideOtherStackedOnMe(gear,other,slot,click,player,cursor);
    }

}
