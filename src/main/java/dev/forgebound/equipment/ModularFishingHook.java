package dev.forgebound.equipment;

import dev.forgebound.material.TraitAction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Uses the vanilla bobber type, renderer, fishing loot and reel action. */
final class ModularFishingHook extends FishingHook {
    private final ItemStack tool;
    private final InteractionHand hand;
    private final float damage;
    private final boolean collecting;
    private BlockHitResult anchor;
    private boolean placedGlow;

    private ModularFishingHook(ServerPlayer player,ServerLevel level,ItemStack tool,InteractionHand hand,
                               int luck,int lure,float damage,boolean collecting) {
        super(player,level,luck,lure);
        this.tool = tool;
        this.hand = hand;
        this.damage = damage;
        this.collecting = collecting;
    }

    static InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
        var tool = player.getItemInHand(hand);
        if (player.fishing != null) return Items.FISHING_ROD.use(level,player,hand);
        if (player instanceof ServerPlayer owner && level instanceof ServerLevel server) {
            var rules = TriggeredMaterialTraits.select(owner,tool,TraitAction.Trigger.EQUIPPED);
            var fishing = rules.stream().filter(action -> action.rule().kind() == TraitAction.Kind.FISHING).findFirst();
            if (fishing.isEmpty()) return InteractionResultHolder.pass(tool);
            var rule = fishing.orElseThrow();
            boolean collects = rules.stream().anyMatch(action -> action.rule().kind() == TraitAction.Kind.FISHING_COLLECTION);
            int lure = (int)(EnchantmentHelper.getFishingTimeReduction(server,tool,player) * 20);
            int luck = EnchantmentHelper.getFishingLuckBonus(server,tool,player);
            var hook = new ModularFishingHook(owner,server,tool,hand,luck,lure,(float)rule.equippedAmount(),collects);
            if (!server.addFreshEntity(hook)) {
                hook.discard();
                return InteractionResultHolder.fail(tool);
            }
            TriggeredMaterialTraits.launch(owner,tool,ItemStack.EMPTY,hook);
        }
        level.playSound(null,player.getX(),player.getY(),player.getZ(),SoundEvents.FISHING_BOBBER_THROW,
                SoundSource.NEUTRAL,.5f,.4f/(level.getRandom().nextFloat()*.4f+.8f));
        player.awardStat(Stats.ITEM_USED.get(tool.getItem()));
        player.gameEvent(GameEvent.ITEM_INTERACT_START);
        return InteractionResultHolder.sidedSuccess(tool,level.isClientSide());
    }

    private boolean equipped(ServerPlayer owner) {
        if (owner.level() != level() || owner.getItemInHand(hand) != tool || !owner.isAlive()) return false;
        EquipmentTraitStats.refresh(owner.serverLevel(),tool);
        return MaterialUtilities.canFish(tool);
    }

    ItemStack equippedTool(ServerPlayer owner) {
        return getPlayerOwner()==owner && equipped(owner) ? tool : ItemStack.EMPTY;
    }

    @Override
    public void tick() {
        if (!(getPlayerOwner() instanceof ServerPlayer owner) || !equipped(owner)) {
            discard();
            return;
        }
        if (anchor != null) {
            var world = owner.serverLevel();
            var pos = anchor.getBlockPos();
            if (distanceToSqr(owner) <= 1024 && world.hasChunkAt(pos)
                    && !world.getBlockState(pos).getCollisionShape(world,pos).isEmpty()) return;
            anchor = null;
        }
        super.tick();
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        if (target instanceof ExperienceOrb || target instanceof AbstractArrow)
            return collecting && target.isAlive() && !target.isSpectator();
        return super.canHitEntity(target);
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        anchor = null;
        super.onHitEntity(hit);
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        super.onHitBlock(hit);
        if (!(getPlayerOwner() instanceof ServerPlayer owner) || !equipped(owner)) return;
        if (glow(owner,hit)) {
            discard();
            return;
        }
        if (grapplePower(owner) > 0) {
            anchor = hit;
            setPos(hit.getLocation().x,hit.getLocation().y,hit.getLocation().z);
            setDeltaMovement(Vec3.ZERO);
        }
    }

    private boolean glow(ServerPlayer owner,HitResult hit) {
        if (placedGlow || !EquipmentGlow.hookImpact(owner,tool,hit)) return false;
        placedGlow = true;
        return true;
    }

    @Override
    protected void pullEntity(Entity target) {
        var previous = target.getDeltaMovement();
        super.pullEntity(target);
        if (target instanceof AbstractArrow arrow)
            arrow.move(MoverType.PLAYER,arrow.getDeltaMovement().subtract(previous));
        // Vanilla invokes this during a successful reel of the attached entity, before discarding the bobber.
        if (damage > 0 && getPlayerOwner() instanceof ServerPlayer owner && target instanceof LivingEntity living
                && equipped(owner) && EquipmentActions.canAffect(owner,living)
                && living.hurt(damageSources().thrown(this,owner),damage)) {
            glow(owner,new EntityHitResult(living));
        }
    }

    @Override
    public int retrieve(ItemStack held) {
        if (!(getPlayerOwner() instanceof ServerPlayer owner) || !equipped(owner)) {
            discard();
            return 0;
        }
        if (held != tool) return 0;
        if (getHookedIn() == null && grapple(owner)) {
            discard();
            return 1;
        }
        if (getHookedIn() != null) return super.retrieve(held);
        var world = owner.serverLevel();
        var position = blockPosition();
        var caught = NativeHarvestDrops.collect(world, item -> item.blockPosition().equals(position), () -> super.retrieve(held));
        if (!caught.drops().isEmpty()) {
            var original = caught.drops().getFirst();
            caught.reward(owner, held, MaterialRewardTraits.Source.FISHING, drop -> {
                var item = new ItemEntity(world, original.getX(), original.getY(), original.getZ(), drop);
                item.setDeltaMovement(original.getDeltaMovement());
                world.addFreshEntity(item);
            });
            if (!owner.hasInfiniteMaterials()) MagneticEffect.activate(owner, held);
        }
        return caught.value();
    }

    private boolean grapple(ServerPlayer owner) {
        if (anchor == null || owner.isPassenger() || owner.isSpectator()) return false;
        var world = owner.serverLevel();
        var pos = anchor.getBlockPos();
        if (!world.hasChunkAt(pos) || world.getBlockState(pos).getCollisionShape(world,pos).isEmpty()) return false;
        var eye = owner.getEyePosition();
        var velocity = anchor.getLocation().subtract(eye);
        double distance = velocity.lengthSqr();
        if (distance < 1 || distance > 1024) return false;
        var intoSurface = anchor.getLocation().subtract(Vec3.atLowerCornerOf(anchor.getDirection().getNormal()).scale(.01));
        var facing = world.clip(new ClipContext(eye,intoSurface,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,owner));
        if (facing.getType() != HitResult.Type.BLOCK || !facing.getBlockPos().equals(pos)) return false;
        double pull = grapplePower(owner);
        if (pull <= 0) return false;
        owner.setDeltaMovement(velocity.normalize().scale(pull));
        owner.hurtMarked = true;
        ChargedGear.grappleRush(owner,tool,hand);
        return true;
    }

    private double grapplePower(ServerPlayer owner) {
        return TriggeredMaterialTraits.select(owner,tool,TraitAction.Trigger.EQUIPPED).stream()
                .filter(action -> action.rule().kind() == TraitAction.Kind.GRAPPLE)
                .mapToDouble(TriggeredMaterialTraits.Applied::equippedAmount).max().orElse(0);
    }
}
