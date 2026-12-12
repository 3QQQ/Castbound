package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class ModularProjectile extends AbstractArrow implements ItemSupplier {
    private static final int MAX_PIERCE_HITS = 6;
    private static final EntityDataAccessor<ItemStack> ITEM =
            SynchedEntityData.defineId(ModularProjectile.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<Boolean> FINS =
            SynchedEntityData.defineId(ModularProjectile.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Byte> PIERCING =
            SynchedEntityData.defineId(ModularProjectile.class, EntityDataSerializers.BYTE);
    private int airTicks;
    private LivingEntity impactTarget;
    private boolean impactDealtDamage;
    private int returnRank;
    private boolean returningFlight;
    private long nextExpiryDropTick;
    private int returnSlot = -1;
    private UUID originalOwner;
    private boolean carriedGear;
    private boolean carriedHit;
    private float carriedDamageScale = 1F;
    private int throwHarvestTicks;
    private int fuseTicks;
    private int reclaimHits;
    private boolean reclaim;
    private double impactSurvival;
    private float breakOnBlockChance = -1;
    private boolean rebounded;
    private boolean retainForRecovery;
    // Vanilla ignores transient entity IDs during flight. UUIDs preserve that limit across a save.
    private final Set<UUID> recoveryTargets = new HashSet<>();

    ModularProjectile(EntityType<? extends ModularProjectile> type, Level level) {
        super(type, level);
    }

    ModularProjectile(Level level, LivingEntity shooter, ItemStack source, ItemStack weapon) {
        this(level, shooter, source, weapon, RangedTraitEffects.get(source));
    }

    ModularProjectile(Level level, LivingEntity shooter, ItemStack source, ItemStack weapon, RangedTraitEffects effects) {
        super(projectileType(source), shooter, level, source.copyWithCount(1), weapon);
        entityData.set(ITEM, getPickupItemStackOrigin().copy());
        entityData.set(FINS, effects.fins());
        entityData.set(PIERCING, (byte)effects.pierce());
        returnRank = Math.max(effects.returning() ? 1 : 0,MaterialUtilities.hands(source).returnRank());
        if (level instanceof ServerLevel server) {
            returnRank = Math.max(returnRank, EnchantmentHelper.getTridentReturnToOwnerAcceleration(server, source, shooter));
        }
        if (returnRank>0) originalOwner = shooter.getUUID();
        fuseTicks = effects.fuseTicks();
        impactSurvival = effects.impactSurvival();
        var kind = EquipmentContent.gearKind(source);
        reclaim = kind != null && kind.hasReserve() && EquipmentTraitStats.get(source).equipment().unbreakable();
        if (kind != null && kind.hasReserve()) {
            var stats = RangedStats.effective(source);
            if (stats != null) breakOnBlockChance = stats.breakChance();
        }
    }

    private static EntityType<ModularProjectile> projectileType(ItemStack source) {
        var kind = EquipmentContent.gearKind(source);
        return kind == ToolKind.ARROW || kind == ToolKind.BOLT
                ? EquipmentContent.ARROW_PROJECTILE.get() : EquipmentContent.PROJECTILE.get();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(ITEM, ItemStack.EMPTY);
        data.define(FINS, false);
        data.define(PIERCING, (byte)0);
    }

    @Override
    public ItemStack getItem() {
        return entityData.get(ITEM);
    }

    void markCarriedGear(boolean fins) {
        carriedGear = true;
        entityData.set(FINS,fins);
    }

    void setThrowHarvestTicks(int ticks) { throwHarvestTicks = Math.clamp(ticks,0,120); }

    void setCarriedDamageScale(float scale) { carriedDamageScale = Float.isFinite(scale) ? Math.clamp(scale,0,32) : 1F; }

    void rememberThrowSlot(Player player,boolean offhand) {
        if (returnRank>0) returnSlot = offhand ? Inventory.SLOT_OFFHAND : player.getInventory().selected;
    }

    boolean carriedGear() { return carriedGear; }

    boolean carriesEquipment() { return carriedGear || EquipmentContent.gearKind(getItem()) == ToolKind.DAGGER; }

    boolean thrownByHand(ItemStack launcher) {
        return carriesEquipment() && (launcher.isEmpty() || launcher == carriedItem());
    }

    void recordThrowSource(ItemStack launcher) {
        if (thrownByHand(launcher)) getPersistentData().putBoolean("ForgeboundHandThrown",true);
        else getPersistentData().remove("ForgeboundHandThrown");
    }

    boolean isHandThrown() { return getPersistentData().getBoolean("ForgeboundHandThrown"); }

    ItemStack carriedItem() { return getPickupItemStackOrigin(); }

    void syncCarriedItem() { entityData.set(ITEM,carriedItem().copy()); }

    @Override
    protected ItemStack getDefaultPickupItem() {
        return ItemStack.EMPTY;
    }

    @Override
    protected ItemStack getPickupItem() {
        if (carriesEquipment()) {
            var dagger = getPickupItemStackOrigin().copy();
            ProjectileFluid.returnToCarrier(dagger);
            return dagger;
        }
        // Modular ammunition returns to a matching reserve through tryPickup.
        return ItemStack.EMPTY;
    }

    @Override
    public void tick() {
        if (level() instanceof ServerLevel server) {
            if (returningFlight) {
                if (!advanceReturn(server)) {
                    super.tick();
                    MagneticEffect.pullFlight(this);
                }
                return;
            }
            if (fuseTicks > 0 && --fuseTicks == 0) {
                server.sendParticles(ParticleTypes.FLAME,getX(),getY(),getZ(),4,.08,.08,.08,.01);
                discard();
                return;
            }
            if (inGround) airTicks = 0;
            else if (airTicks < Integer.MAX_VALUE) airTicks++;
            if (airTicks > 2 && !isCritArrow() && EquipmentContent.gearKind(getItem()) == ToolKind.BOLT) setCritArrow(true);
        }
        super.tick();
        MagneticEffect.pullFlight(this);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (airTicks > 0) tag.putInt("ForgeboundAirTicks", airTicks);
        if (entityData.get(FINS)) tag.putBoolean("ForgeboundFins", true);
        if (entityData.get(PIERCING) > 0) tag.putByte("ForgeboundPiercing", entityData.get(PIERCING));
        if (returnRank>0) {
            tag.putBoolean("ForgeboundReturning",true);
            tag.putInt("ForgeboundReturnRank",returnRank);
            if (returnSlot>=0) tag.putInt("ForgeboundReturnSlot",returnSlot);
            if (originalOwner!=null) tag.putUUID("ForgeboundReturnOwner",originalOwner);
            if (returningFlight) tag.putBoolean("ForgeboundReturnFlight",true);
        }
        if (carriedGear) tag.putBoolean("ForgeboundCarriedGear",true);
        if (carriedHit) tag.putBoolean("ForgeboundCarriedHit",true);
        if (carriedDamageScale != 1F) tag.putFloat("ForgeboundCarriedDamageScale",carriedDamageScale);
        if (throwHarvestTicks>0) tag.putInt("ForgeboundThrowHarvestTicks",throwHarvestTicks);
        if (fuseTicks > 0) tag.putInt("ForgeboundFuseTicks",fuseTicks);
        if (reclaim) tag.putBoolean("ForgeboundReclaim",true);
        if (impactSurvival > 0) tag.putDouble("ForgeboundImpactSurvival",impactSurvival);
        if (breakOnBlockChance >= 0) tag.putFloat("ForgeboundBreakOnBlockChance",breakOnBlockChance);
        if (reclaimHits > 0) tag.putInt("ForgeboundReclaimHits",reclaimHits);
        if (!recoveryTargets.isEmpty()) {
            var hits = new ListTag();
            for (var target : recoveryTargets) hits.add(NbtUtils.createUUID(target));
            tag.put("ForgeboundRecoveryTargets", hits);
        }
        if (rebounded) tag.putBoolean("ForgeboundRebounded",true);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        airTicks = tag.contains("ForgeboundAirTicks") ? Math.max(0, tag.getInt("ForgeboundAirTicks"))
                : Math.clamp(tag.getByte("ForgeboundBoltAirTicks"), 0, 2);
        entityData.set(FINS, tag.getBoolean("ForgeboundFins"));
        entityData.set(PIERCING, (byte)Math.clamp(tag.getByte("ForgeboundPiercing"), 0, 5));
        returnRank = tag.contains("ForgeboundReturnRank") ? Math.clamp(tag.getInt("ForgeboundReturnRank"),0,4)
                : tag.getBoolean("ForgeboundReturning") ? 1 : 0;
        returnSlot = tag.contains("ForgeboundReturnSlot") ? tag.getInt("ForgeboundReturnSlot") : -1;
        originalOwner = tag.hasUUID("ForgeboundReturnOwner") ? tag.getUUID("ForgeboundReturnOwner") : null;
        returningFlight = returnRank>0 && tag.getBoolean("ForgeboundReturnFlight");
        if (returningFlight) {
            inGround = false;
            setNoPhysics(true);
        }
        carriedGear = tag.getBoolean("ForgeboundCarriedGear");
        carriedHit = tag.getBoolean("ForgeboundCarriedHit");
        setCarriedDamageScale(tag.contains("ForgeboundCarriedDamageScale", Tag.TAG_ANY_NUMERIC)
                ? tag.getFloat("ForgeboundCarriedDamageScale") : 1F);
        throwHarvestTicks = Math.clamp(tag.getInt("ForgeboundThrowHarvestTicks"),0,120);
        fuseTicks = Math.clamp(tag.getInt("ForgeboundFuseTicks"),0,1200);
        reclaim = tag.getBoolean("ForgeboundReclaim");
        impactSurvival = Math.clamp(tag.getDouble("ForgeboundImpactSurvival"),0,1);
        float savedChance = tag.contains("ForgeboundBreakOnBlockChance",Tag.TAG_ANY_NUMERIC)
                ? tag.getFloat("ForgeboundBreakOnBlockChance") : -1;
        breakOnBlockChance = Float.isFinite(savedChance) ? Math.clamp(savedChance,-1,1) : -1;
        reclaimHits = Math.clamp(tag.getInt("ForgeboundReclaimHits"),0,MAX_PIERCE_HITS);
        recoveryTargets.clear();
        var hits = tag.getList("ForgeboundRecoveryTargets", Tag.TAG_INT_ARRAY);
        for (int index = 0; index < Math.min(MAX_PIERCE_HITS, hits.size()); index++) {
            if (hits.getIntArray(index).length == 4) recoveryTargets.add(NbtUtils.loadUUID(hits.get(index)));
        }
        rebounded = tag.getBoolean("ForgeboundRebounded");
        entityData.set(ITEM, getPickupItemStackOrigin().copy());
    }

    void migrateSavedAmmunition(ServerLevel level) {
        var ammunition = getPickupItemStackOrigin();
        if (EquipmentMigration.refreshProjectile(level,ammunition)) entityData.set(ITEM,ammunition.copy());
    }

    @Override
    protected boolean tryPickup(Player player) {
        if (returningFlight) return false;
        if (carriesEquipment()) return super.tryPickup(player);
        if (pickup == Pickup.CREATIVE_ONLY) return player.hasInfiniteMaterials();
        if (pickup != Pickup.ALLOWED) return false;
        return RangedUse.recover(player, getPickupItemStackOrigin());
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        if (!level().isClientSide) {
            int budget = throwHarvestTicks;
            throwHarvestTicks = 0;
            if (carriedGear && !carriedHit && !returningFlight && pickup==Pickup.ALLOWED
                    && getOwner() instanceof ServerPlayer player && player.level()==level()
                    && ToolAreaMining.mineThrown(player,this,hit,budget)) {
                finishCarriedImpact();
                return;
            }
        }
        super.onHitBlock(hit);
        if (!level().isClientSide) entityData.set(PIERCING, (byte)0);
        if (!level().isClientSide && returnRank>0) {
            if (carriesEquipment()) returnFromLanding();
            else returnToOwner();
        }
        if (!level().isClientSide && !carriedGear && !reclaim && returnRank==0) {
            float chance = breakOnBlockChance;
            if (chance < 0) {
                var stats = RangedStats.effective(getItem());
                if (stats == null) return;
                chance = stats.breakChance();
            }
            if (random.nextFloat() < chance) discard();
        }
    }

    @Override
    protected void onBelowWorld() {
        if (!(carriesEquipment() && returnFromLanding())) super.onBelowWorld();
    }

    boolean releaseExpiredEquipment() {
        if (!carriesEquipment() || pickup != Pickup.ALLOWED || isRemoved() || !(level() instanceof ServerLevel level)) return true;
        var payload = getPickupItem();
        if (payload.isEmpty()) return true;
        long now = level.getGameTime();
        if (now < nextExpiryDropTick) return false;
        if (EquipmentDelivery.drop(level, position(), payload, null)) return true;
        nextExpiryDropTick = now + 20;
        return false;
    }

    @Override
    protected double getDefaultGravity() {
        if (carriesEquipment()) return 0.1;
        if (getItem().getItem() instanceof ModularToolItem item) {
            var stats = RangedStats.effective(getItem());
            if (stats != null && stats.mass() > 0) return stats.mass() / 36F;
            if (item.kind() == ToolKind.JAVELIN) return 0.07;
            if (item.kind() == ToolKind.SHURIKEN) return (tickCount / 8) * 0.018;
        }
        return super.getDefaultGravity();
    }

    @Override public byte getPierceLevel() { return (byte)Math.max(super.getPierceLevel(), entityData.get(PIERCING)); }

    boolean retainSuccessfulImpact() { return retainForRecovery && impactDealtDamage; }

    @Override protected boolean canHitEntity(Entity target) {
        return !returningFlight && !carriedHit && !rebounded && recoveryTargets.size() < recoveryHitLimit()
                && !recoveryTargets.contains(target.getUUID()) && super.canHitEntity(target);
    }

    @Override protected float getWaterInertia() { return entityData.get(FINS) ? 1F : super.getWaterInertia(); }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        if (carriesEquipment()) {
            if (level() instanceof ServerLevel server && getOwner() instanceof LivingEntity owner && hit.getEntity() instanceof LivingEntity target) {
                var blade = getPickupItemStackOrigin();
                if (returningFlight || carriedHit || owner == target || !EquipmentContent.isWorkingGear(blade)
                        || owner instanceof ServerPlayer player && !EquipmentActions.canAffect(player,target)) return;
                var source = damageSources().arrow(this, owner);
                float base = (float)(EquipmentStats.struckDamage(blade) * carriedDamageScale);
                float damage = EnchantmentHelper.modifyDamage(server, blade, target, source, base);
                if (target.hurt(source, damage)) {
                    burstDose(target);
                    EquipmentWear.apply(blade, owner, 1);
                    finishCarriedImpact();
                }
            }
            return;
        }
        var victim = hit.getEntity() instanceof LivingEntity target ? target : null;
        boolean recoverable = (reclaim || returnRank>0 || impactSurvival>0) && pickup == Pickup.ALLOWED && !level().isClientSide;
        int hitLimit = recoveryHitLimit();
        boolean trackTargets = recoverable && hitLimit > 1;
        if (trackTargets && (recoveryTargets.size() >= hitLimit || !recoveryTargets.add(hit.getEntity().getUUID()))) return;
        var incoming = getDeltaMovement();
        impactTarget = victim;
        impactDealtDamage = false;
        // Keep an ordinary recoverable round alive through vanilla's successful impact path.
        retainForRecovery = recoverable && hitLimit == 1;
        try {
            super.onHitEntity(hit);
        } finally {
            impactTarget = null;
            retainForRecovery = false;
        }
        if (impactDealtDamage && victim != null) burstDose(victim);
        if (!recoverable || isRemoved()) return;
        if (impactDealtDamage) reclaimHits++;
        if (Math.max(reclaimHits, recoveryTargets.size()) < hitLimit) return;
        if (reclaimHits > 0) returnToOwner();
        if (!isRemoved()) {
            if (!reclaim && returnRank == 0) {
                if (reclaimHits == 0) return;
                if (impactSurvival < 1 && random.nextDouble() >= impactSurvival) {
                    discard();
                    return;
                }
            }
            rebounded = true;
            setCritArrow(false);
            setDeltaMovement(incoming.scale(-.25).add(0,.15,0));
        }
    }

    private int recoveryHitLimit() {
        return Math.min(MAX_PIERCE_HITS, 1 + getPierceLevel());
    }

    private void burstDose(LivingEntity victim) {
        if (!(getOwner() instanceof ServerPlayer owner)) return;
        var payload = getPickupItemStackOrigin();
        var type = EquipmentContent.PROJECTILE_DOSE.get();
        var dose = payload.get(type);
        if (dose != null && EquipmentActions.canAffect(owner,victim)
                && EquipmentFluidEffects.apply(dose,this,owner,victim)) {
            payload.remove(type);
            if (!carriesEquipment()) syncCarriedItem();
        }
    }

    @Override
    protected void doPostHurtEffects(LivingEntity target) {
        super.doPostHurtEffects(target);
        if (!level().isClientSide) {
            for (var effect : TippedAmmunition.effects(getPickupItemStackOrigin())) {
                target.addEffect(effect, getEffectSource());
            }
        }
    }

    private void returnToOwner() {
        var owner = returnOwner();
        if (owner == null) return;
        if (carriesEquipment()) beginReturn();
        else if (RangedUse.recover(owner,getPickupItemStackOrigin())) finishReturn();
    }

    private void finishCarriedImpact() {
        carriedHit = true;
        syncCarriedItem();
        setDeltaMovement(getDeltaMovement().multiply(-.05,-.1,-.05));
        returnToOwner();
    }

    private ServerPlayer returnOwner() {
        if (returnRank<=0 || pickup!=Pickup.ALLOWED || !(getOwner() instanceof ServerPlayer owner)
                || owner.level()!=level() || !owner.isAlive() || owner.isSpectator()
                || originalOwner!=null && !originalOwner.equals(owner.getUUID())) return null;
        return owner;
    }

    private boolean returnFromLanding() {
        if (returningFlight) return true;
        var owner = returnOwner();
        if (owner==null) return false;
        if (!carriedHit) {
            EquipmentWear.apply(carriedItem(),owner,1);
            carriedHit = true;
            syncCarriedItem();
        }
        beginReturn();
        return true;
    }

    private void beginReturn() {
        if (returningFlight) return;
        returningFlight = true;
        inGround = false;
        setNoPhysics(true);
        setDeltaMovement(Vec3.ZERO);
        playSound(SoundEvents.TRIDENT_RETURN,1F,1F);
    }

    private boolean advanceReturn(ServerLevel level) {
        var owner = returnOwner();
        if (owner == null) {
            returningFlight = false;
            setNoPhysics(false);
            setDeltaMovement(Vec3.ZERO);
            return false;
        }
        var toOwner = owner.getEyePosition().subtract(position());
        if (toOwner.lengthSqr()>2.25) {
            setDeltaMovement(getDeltaMovement().scale(.95).add(toOwner.normalize().scale(.05*returnRank)));
            return false;
        }
        var payload = getPickupItem();
        if (payload.isEmpty()) {
            finishReturn();
            return true;
        }
        if (EquipmentDelivery.restoreSlot(owner, payload, returnSlot)) {
            finishReturn();
            return true;
        }
        int previousCount = payload.getCount();
        EquipmentDelivery.fillInventory(owner, payload);
        if (payload.isEmpty() || EquipmentDelivery.drop(level, owner.position().add(0,.15,0), payload, owner.getUUID())) {
            finishReturn();
            return true;
        }
        if (payload.getCount() != previousCount) {
            carriedItem().setCount(payload.getCount());
            syncCarriedItem();
        }
        setDeltaMovement(Vec3.ZERO);
        return false;
    }

    private void finishReturn() {
        pickup = Pickup.DISALLOWED;
        discard();
    }

    @SubscribeEvent
    public static void confirmImpact(LivingDamageEvent.Post event) {
        if (event.getNewDamage() > 0 && event.getSource().getDirectEntity() instanceof ModularProjectile projectile
                && projectile.impactTarget == event.getEntity()) projectile.impactDealtDamage = true;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void projectileDamage(LivingIncomingDamageEvent event) {
        if (!(event.getSource().getDirectEntity() instanceof ModularProjectile shot) || shot.impactTarget != event.getEntity()) return;
        var ammo = shot.getItem();
        var stats = RangedStats.effective(ammo);
        if (stats == null || event.getAmount() <= 0) return;
        var kind = EquipmentContent.gearKind(ammo);
        var target = event.getEntity();
        float speed = (float) shot.getDeltaMovement().length();
        // The 1.7 projectile estimates the last partial tick from the previous coordinates.
        float distance = speed * Math.max(0, shot.airTicks - 1) + (float) Math.sqrt(Math.abs(target.xo - shot.xo)
                + Math.abs(target.yo - shot.yo) + Math.abs(target.zo - shot.zo));
        float base = (float) shot.getBaseDamage();
        var weapon = shot.getWeaponItem();
        if (weapon != null && shot.level() instanceof ServerLevel server) {
            base = EnchantmentHelper.modifyDamage(server, weapon, target, event.getSource(), base);
        }
        event.setAmount(RangedStats.impactDamage(speed, base, ClassicModifiers.get(ammo).attackBonus(),
                kind == ToolKind.ARROW || kind == ToolKind.BOLT, distance, shot.isCritArrow() ? shot.random.nextFloat() : -1));
    }

    @SubscribeEvent
    public static void penetrateArmor(LivingIncomingDamageEvent event) {
        var attack = EquipmentActions.attack(event.getSource());
        if (attack == null || !(attack.projectile() instanceof ModularProjectile)
                || !(attack.gear().getItem() instanceof ModularToolItem item)) return;
        var stats = RangedStats.effective(attack.gear());
        if (stats == null || stats.mass() <= 0.7F) return;
        float piercing = (stats.mass() - 0.7F) * (item.kind() == ToolKind.BOLT ? 1.5F : 1F);
        var target = event.getEntity();
        event.addReductionModifier(DamageContainer.Reduction.ARMOR, (container, reduction) -> {
            float regularDamage = Math.max(0F, container.getNewDamage() - piercing);
            return regularDamage - CombatRules.getDamageAfterAbsorb(target, regularDamage, event.getSource(),
                    target.getArmorValue(), (float) target.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        });
    }
}
