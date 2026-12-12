package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;

/** Pull and trigger rules adapted from Tinkers' Construct 3, copyright SlimeKnights, MIT. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class MagneticEffect extends MobEffect {
    static final ResourceLocation TRAIT = EquipmentContent.id("magnetic");
    private static final int DURATION = 40;
    private static final double BASE_RADIUS = 3, BASE_STRENGTH = 0.05F;
    private static final TraitAction.MagneticPull LEGACY = new TraitAction.MagneticPull(DURATION,BASE_RADIUS,BASE_STRENGTH,
            Optional.of(new TraitAction.ModelStat(StockTraits.ACTION_MODEL,"magnetic_duration_ticks")),
            Optional.of(new TraitAction.ModelStat(StockTraits.ACTION_MODEL,"magnetic_base_radius")),
            Optional.of(new TraitAction.ModelStat(StockTraits.ACTION_MODEL,"magnetic_pull_strength")));
    private static final String PROFILES = "ForgeboundMagneticProfiles";
    private static final String FLIGHT = "ForgeboundFlightMagnet";
    private static final Map<ServerPlayer, PendingAttack> ATTACKS = new WeakHashMap<>();

    private record PendingAttack(int tick, int targetId, ItemStack tool, Profile profile) {}
    record Profile(int rank,int duration,double radius,double strength) {}
    private static final Profile NONE = new Profile(0,0,0,0);
    private static final Comparator<Profile> PROFILE_ORDER = Comparator.comparingInt(Profile::rank)
            .thenComparingDouble(Profile::strength).thenComparingDouble(Profile::radius).thenComparingInt(Profile::duration);

    MagneticEffect() {
        super(MobEffectCategory.BENEFICIAL, 0x720000);
    }

    static void activate(ServerPlayer holder,ItemStack tool) {
        activate(holder,profile(holder,tool));
    }

    private static void activate(ServerPlayer holder,Profile profile) {
        if (profile.rank()<=0 || !holder.addEffect(new MobEffectInstance(EquipmentContent.MAGNETIC,profile.duration(),profile.rank()-1))) return;
        var data=holder.getPersistentData().getCompound(PROFILES);
        var state=new CompoundTag();
        state.putDouble("radius",profile.radius());
        state.putDouble("strength",profile.strength());
        state.putLong("expires",holder.serverLevel().getGameTime()+profile.duration());
        data.put(Integer.toString(profile.rank()-1),state);
        holder.getPersistentData().put(PROFILES,data);
    }

    private static Profile profile(ServerPlayer player,ItemStack tool) {
        if (!EquipmentContent.isWorkingGear(tool)) return NONE;
        var rules = MaterialReload.traitRules(player.server.getResourceManager());
        var parts = EquipmentContent.traitParts(tool);
        Profile material = NONE;
        for (var entry : EquipmentActions.equipmentTraits(rules,tool,parts,false).entrySet()) {
            var id = entry.getKey();
            var action = rules.action(id).orElse(null);
            var pull = action == null ? id.equals(TRAIT) ? LEGACY : null : action.scope().magneticPull().orElse(null);
            if (pull == null) continue;
            int rank = Math.min(entry.getValue(),action == null ? 3 : action.levelCap());
            if (rank < material.rank()) continue;
            double duration = value(rules,tool,parts,id,pull.durationStat().orElse(null),pull.duration());
            double radius = value(rules,tool,parts,id,pull.radiusStat().orElse(null),pull.baseRadius());
            double strength = value(rules,tool,parts,id,pull.strengthStat().orElse(null),pull.strength());
            var candidate = modeledProfile(rank,duration,radius,strength);
            if (PROFILE_ORDER.compare(candidate,material) > 0) material = candidate;
        }
        int classic = ClassicModifiers.get(tool).magnetic();
        if (material.rank() >= classic) return material;
        var modeledClassic = modeledProfile(classic,
                EquipmentActions.primaryActionStat(rules,tool,parts,StockTraits.ACTION_MODEL,"magnetic_duration_ticks").orElse(DURATION),
                EquipmentActions.primaryActionStat(rules,tool,parts,StockTraits.ACTION_MODEL,"magnetic_base_radius").orElse(BASE_RADIUS),
                EquipmentActions.primaryActionStat(rules,tool,parts,StockTraits.ACTION_MODEL,"magnetic_pull_strength").orElse(BASE_STRENGTH));
        return PROFILE_ORDER.compare(modeledClassic,material) > 0 ? modeledClassic : material;
    }

    static Profile modeledProfile(int rank,double duration,double radius,double strength) {
        if (!(duration > 0 && radius > 0 && strength > 0)) return NONE;
        return new Profile(rank,(int)Math.clamp(Math.round(duration),1,1200),Math.min(48,radius)+rank-1,Math.min(2,strength));
    }

    private static double value(MaterialTraits rules,ItemStack tool,List<ForgeboundApi.Part> parts,ResourceLocation id,
                                TraitAction.ModelStat source,double fallback) {
        return source == null ? fallback : EquipmentActions.actionStat(rules,tool,parts,id,source.model(),source.stat()).orElse(fallback);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void rememberChargedAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            prepareAttack(player,player.getMainHandItem(),event.getTarget(),player.getAttackStrengthScale(.5F)>.9F);
        }
    }

    static void prepareAttack(ServerPlayer player,ItemStack tool,Entity target,boolean charged) {
        ATTACKS.remove(player);
        if (!charged || player.hasInfiniteMaterials() || !(tool.getItem() instanceof ModularToolItem)) return;
        var pull = profile(player,tool);
        if (pull.rank()>0) ATTACKS.put(player,new PendingAttack(player.tickCount,target.getId(),tool,pull));
    }

    static void afterHit(ItemStack tool, Entity target, LivingEntity attacker) {
        if (attacker instanceof ServerPlayer player) {
            var pending = ATTACKS.get(player);
            if (pending != null && pending.tick() == player.tickCount && pending.targetId() == target.getId()
                    && pending.tool() == tool) {
                ATTACKS.remove(player);
                activate(player,pending.profile());
            }
        }
    }

    static void captureFlight(Player user,ModularProjectile flight) {
        if (!(user instanceof ServerPlayer owner) || owner.hasInfiniteMaterials() || !flight.carriesEquipment()) return;
        var pull = profile(owner,flight.carriedItem());
        if (pull.rank()<=0) return;
        var saved = new CompoundTag();
        saved.putUUID("owner",owner.getUUID());
        saved.putInt("rank",pull.rank());
        saved.putDouble("radius",pull.radius());
        saved.putDouble("strength",pull.strength());
        flight.getPersistentData().put(FLIGHT,saved);
    }

    static void pullFlight(ModularProjectile flight) {
        if (flight.isRemoved() || !(flight.level() instanceof ServerLevel level)
                || !flight.carriesEquipment() || !(flight.getOwner() instanceof ServerPlayer owner)
                || owner.level()!=level || !owner.isAlive() || owner.isSpectator()) return;
        var data = flight.getPersistentData().getCompound(FLIGHT);
        if (!data.hasUUID("owner") || !data.getUUID("owner").equals(owner.getUUID())
                || !EquipmentContent.isWorkingGear(flight.carriedItem())) return;
        int rank = Math.clamp(data.getInt("rank"),0,64);
        if (rank>0) pull(level,flight.position(),owner.getUUID(),Math.min(111,data.getDouble("radius")),
                Math.min(2,data.getDouble("strength"))*rank,32,false);
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return (duration & 1) == 0;
    }

    @Override
    public boolean applyEffectTick(LivingEntity holder, int amplifier) {
        if (!(holder.level() instanceof ServerLevel level)) return true;
        var state=holder.getPersistentData().getCompound(PROFILES).getCompound(Integer.toString(amplifier));
        double radius=BASE_RADIUS+amplifier;
        double strength=BASE_STRENGTH;
        if (state.getLong("expires")>holder.level().getGameTime()) {
            radius=state.getDouble("radius");
            strength=state.getDouble("strength");
        }
        pull(level,holder.position(),holder.getUUID(),radius,strength*(amplifier+1),100,true);
        return true;
    }

    private static void pull(ServerLevel level,Vec3 origin,UUID owner,double radius,double force,int limit,boolean waitForPickup) {
        if (!Double.isFinite(radius) || radius<=0 || !Double.isFinite(force) || force<=0) return;
        var area = new AABB(origin, origin).inflate(radius);
        int pulled = 0;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class,area)) {
            var target=item.getTarget();
            if (item.isRemoved() || waitForPickup && item.hasPickUpDelay() || target!=null && !target.equals(owner)
                    || item.position().distanceToSqr(origin)<0.25F) {
                continue;
            }
            var velocity = origin.subtract(item.position()).normalize().scale(force);
            if (!item.isNoGravity()) {
                velocity = velocity.add(0, 0.04F, 0);
            }
            item.setDeltaMovement(item.getDeltaMovement().add(velocity));
            if (++pulled >= limit) {
                break;
            }
        }
    }
}
