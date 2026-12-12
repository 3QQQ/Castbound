package dev.forgebound.equipment;

import dev.forgebound.material.TraitAction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Optional;

final class SlimeProjectile extends Snowball {
    private SlimeShots.Behavior behavior;
    private int remainingBounces;
    private int fluidLife;

    SlimeProjectile(EntityType<? extends Snowball> type,Level level) { super(type,level); }

    SlimeProjectile(Level level,ServerPlayer owner,ItemStack ammo,SlimeShots.Behavior behavior) {
        this(EquipmentContent.SLIME_PROJECTILE.get(),level);
        this.behavior = behavior;
        remainingBounces = behavior.bounces();
        setOwner(owner);
        setPos(owner.getX(),owner.getEyeY()-.1,owner.getZ());
        setItem(ammo.copyWithCount(1));
    }

    static SlimeProjectile fluidShot(Level level,ServerPlayer owner,FluidDose dose,int life) {
        var shot = new SlimeProjectile(EquipmentContent.SLIME_PROJECTILE.get(),level);
        shot.fluidLife = life;
        shot.setOwner(owner);
        shot.setPos(owner.getX(),owner.getEyeY()-.1,owner.getZ());
        var icon = (dose.contents().copy().is(FluidTags.LAVA) ? Items.MAGMA_CREAM : Items.SNOWBALL).getDefaultInstance();
        icon.set(EquipmentContent.PROJECTILE_DOSE.get(),dose);
        shot.setItem(icon);
        return shot;
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && fluidLife > 0 && --fluidLife == 0) discard();
    }

    @Override
    protected void onHit(HitResult hit) {
        if (!level().isClientSide && remainingBounces > 0 && hit instanceof BlockHitResult block) {
            remainingBounces--;
            super.onHitBlock(block);
            ProjectileRebounds.bounceNow(this,block);
            return;
        }
        super.onHit(hit);
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        if (!(getOwner() instanceof ServerPlayer owner)
                || !(hit.getEntity() instanceof LivingEntity target) || !EquipmentActions.canAffect(owner,target)) return;
        var dose = finishDose();
        if (dose != null) {
            EquipmentFluidEffects.apply(dose,this,owner,target);
            return;
        }
        if (behavior == null) return;
        var source = behavior.magic() ? damageSources().indirectMagic(this,owner) : damageSources().thrown(this,owner);
        if (behavior.damage() > 0 && !target.hurt(source,behavior.damage())) return;
        if (target.isAlive() && behavior.pull() > 0) {
            var towards = owner.position().subtract(target.position()).multiply(1,0,1).normalize();
            target.setDeltaMovement(target.getDeltaMovement().add(towards.scale(behavior.pull())));
            target.hurtMarked = true;
        }
        behavior.impact().ifPresent(rule -> impact(owner,target,rule));
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        super.onHitBlock(hit);
        if (!(getOwner() instanceof ServerPlayer owner)) return;
        var dose = finishDose();
        if (dose == null) return;
        var context = new UseOnContext(level(),owner,InteractionHand.MAIN_HAND,getItem(),hit);
        EquipmentBlockEffects.splash(owner,context,dose.outcome().outcome());
    }

    private FluidDose finishDose() {
        if (fluidLife <= 0) return null;
        fluidLife = 0;
        var icon = getItem().copy();
        var dose = icon.remove(EquipmentContent.PROJECTILE_DOSE.get());
        setItem(icon);
        return dose;
    }

    private static void impact(ServerPlayer owner,LivingEntity target,TraitAction rule) {
        var action = new TriggeredMaterialTraits.Applied(rule,1,Optional.empty());
        if (!action.rolls(owner)) return;
        if (rule.kind() == TraitAction.Kind.AREA_DAMAGE) {
            MaterialAreaCombat.apply(owner,ItemStack.EMPTY,target,action);
            return;
        }
        if (!target.isAlive()) return;
        switch (rule.kind()) {
            case FREEZE -> MaterialFreezing.apply(target,action);
            case IGNITE -> target.igniteForTicks(rule.duration());
            case STATUS -> rule.effect().flatMap(BuiltInRegistries.MOB_EFFECT::getHolder)
                    .ifPresent(effect -> target.addEffect(new MobEffectInstance(effect,rule.duration()),owner));
            default -> { }
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("ForgeboundSlimeBounces",remainingBounces);
        if (fluidLife > 0) tag.putInt("ForgeboundFluidLife",fluidLife);
        if (behavior != null) SlimeShots.Behavior.CODEC.encodeStart(NbtOps.INSTANCE,behavior).result()
                .ifPresent(data -> tag.put("ForgeboundSlimeBehavior",data));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        remainingBounces = Math.clamp(tag.getInt("ForgeboundSlimeBounces"),0,3);
        fluidLife = Math.clamp(tag.getInt("ForgeboundFluidLife"),0,30);
        behavior = tag.contains("ForgeboundSlimeBehavior")
                ? SlimeShots.Behavior.CODEC.parse(NbtOps.INSTANCE,tag.getCompound("ForgeboundSlimeBehavior")).result().orElse(null) : null;
    }
}
