package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.monster.WitherSkeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class WeaponCombat {
    static final int USE_TIME = 72000;

    private WeaponCombat() {}

    static InteractionResultHolder<ItemStack> use(ToolKind kind, Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (kind == ToolKind.DAGGER) {
            if (level instanceof net.minecraft.server.level.ServerLevel server && !RangedUse.launchDagger(server,player,stack,hand)) {
                return InteractionResultHolder.fail(stack);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (kind == ToolKind.RAPIER && player.onGround()) {
            if (!level.isClientSide) {
                player.causeFoodExhaustion(0.1F);
                var look = player.getLookAngle();
                player.setDeltaMovement(-look.x * 0.5D, player.getDeltaMovement().y + 0.32D, -look.z * 0.5D);
                player.hurtMarked = true;
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if ((kind == ToolKind.LONGSWORD && player.onGround()) || kind == ToolKind.BATTLEAXE) {
            return EquipmentUseTime.start(player,hand,stack) ? InteractionResultHolder.consume(stack) : InteractionResultHolder.fail(stack);
        }
        return InteractionResultHolder.pass(stack);
    }

    static void release(ToolKind kind, Player player, int time) {
        if (kind == ToolKind.BATTLEAXE && time > 0) {
            int boost = Math.min(time / 100, 2);
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, time * 4, boost));
            player.addEffect(new MobEffectInstance(MobEffects.JUMP, time * 4, boost));
            player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, time * 4, 0));
            player.addEffect(new MobEffectInstance(MobEffects.HUNGER, time * 2, 0));
        }
        if (time > 5 && (kind == ToolKind.LONGSWORD || kind == ToolKind.BATTLEAXE && player.onGround())) {
            player.causeFoodExhaustion(0.2F);
            player.setSprinting(true);
            double horizontal = Math.min(0.925D, (kind == ToolKind.BATTLEAXE ? 0.025D : 0.05D) * time);
            double rise = Math.min(0.56D, 0.02D * time + 0.2D);
            var look = player.getLookAngle();
            player.setDeltaMovement(look.x * horizontal, player.getDeltaMovement().y + rise, look.z * horizontal);
            player.hurtMarked = true;
        }
    }

    @SubscribeEvent
    public static void modifyHit(LivingIncomingDamageEvent event) {
        var attack = EquipmentActions.attack(event.getSource());
        if (attack == null || attack.ranged()) return;
        var attacker = attack.attacker();
        var kind = EquipmentContent.gearKind(attack.gear());
        if (attacker instanceof ServerPlayer player) {
            var factor = HandheldCombat.damageMultiplier(player);
            if (factor < 1) event.setAmount((float)(event.getAmount()*factor));
        }
        if (kind != null && attacker.level() instanceof net.minecraft.server.level.ServerLevel level) {
            var id = EquipmentContent.definitionOf(attack.gear());
            var tool = id == null ? null : dev.forgebound.material.MaterialReload.tools(level.getServer().getResourceManager()).get(id);
            int interval = tool == null ? 10 : tool.attackSpeed().hitInterval()
                    .orElse(kind == ToolKind.RAPIER ? 5 : kind == ToolKind.CLEAVER ? 17 : 10);
            int ticks = event.getContainer().getPostAttackInvulnerabilityTicks();
            int delta = interval - 10;
            if (delta != 0 && (delta > 0 || ticks > 18))
                event.setInvulnerabilityTicks((int) Math.clamp((long) ticks + delta, 0, Integer.MAX_VALUE));
        }
        if (kind == ToolKind.RAPIER) {
            event.addReductionModifier(DamageContainer.Reduction.ARMOR, (container, reduction) -> 0F);
        } else if (kind == ToolKind.LONGSWORD && attacker.isSprinting()) {
            event.setAmount(event.getAmount() * 1.5F);
        }
    }

    @SubscribeEvent
    public static void behead(LivingDropsEvent event) {
        var attack = EquipmentActions.playerAttack(event.getSource());
        var target = event.getEntity();
        if (event.isRecentlyHit() && target.getClass() == WitherSkeleton.class) {
            int looting = LootLuck.effectiveLooting(event.getSource());
            if (target.getRandom().nextInt(Math.max(1, 5 - looting)) == 0) drop(event, new ItemStack(EquipmentContent.NECROTIC_BONE.get()));
        }
        if (attack == null || attack.ranged() || attack.gear().isEmpty() || !(attack.attacker() instanceof ServerPlayer player)) return;
        boolean cleaver = EquipmentContent.gearKind(attack.gear()) == ToolKind.CLEAVER;
        int rank = Math.min(20, ClassicCombatModifiers.get(attack.gear()).units(ClassicCombatModifiers.Kind.BEHEADING)) + (cleaver ? 2 : 0);
        if (rank == 0) return;
        var random = player.getRandom();
        if (event.isRecentlyHit() && target.getClass() == Skeleton.class && random.nextInt(100) < 10 * rank) {
            drop(event, new ItemStack(Items.SKELETON_SKULL));
        } else if (event.isRecentlyHit() && target.getClass() == WitherSkeleton.class && random.nextInt(100) < 10 * rank) {
            drop(event, new ItemStack(Items.WITHER_SKELETON_SKULL));
        } else if (event.isRecentlyHit() && target.getClass() == Zombie.class) {
            if (random.nextInt(100) < 10 * rank) drop(event, new ItemStack(Items.ZOMBIE_HEAD));
            if (cleaver && random.nextInt(100) < 10) drop(event, new ItemStack(Items.ZOMBIE_HEAD));
        } else if (event.isRecentlyHit() && target.getClass() == Creeper.class && random.nextInt(100) < 5 * rank) {
            drop(event, new ItemStack(Items.CREEPER_HEAD));
        } else if (target instanceof ServerPlayer victim && random.nextInt(100) < 50 * rank) {
            var head = new ItemStack(Items.PLAYER_HEAD);
            head.set(DataComponents.PROFILE, new ResolvableProfile(victim.getGameProfile()));
            drop(event, head);
        }
    }

    private static void drop(LivingDropsEvent event, ItemStack stack) {
        LivingEntity target = event.getEntity();
        var drop = new ItemEntity(target.level(), target.getX(), target.getY(), target.getZ(), stack);
        drop.setDefaultPickUpDelay();
        event.getDrops().add(drop);
    }
}
