package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.TraitAction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class ChargedGear {
    private record Charge(TriggeredMaterialTraits.Applied action,TraitAction.UseCharge settings) {
        boolean ready(int ticks) { return ticks >= settings.ticks(); }
    }

    private record Windup(ServerLevel level, ItemStack gear, UUID revision, EquipmentUseTime.Started use,
                          Map<TraitAction.Kind, Charge> actions) {}
    private record Rush(ServerLevel level,ItemStack gear,InteractionHand hand,UUID revision,Charge charge,
                        Vec3 previous,double remaining,long expires,Set<Integer> struck) {}
    private static final Map<ServerPlayer,Windup> WINDUPS = new WeakHashMap<>();
    private static final Map<ServerPlayer,Rush> RUSHES = new WeakHashMap<>();
    private static final double HIGH_PITCH = -35;
    private static final double LOW_PITCH = 25;

    private ChargedGear() {}

    static boolean start(Player player, ItemStack gear) {
        gear.set(EquipmentContent.ACTIVE_CHARGE.get(),true);
        if (!EquipmentUseTime.start(player,InteractionHand.MAIN_HAND,gear)) {
            gear.remove(EquipmentContent.ACTIVE_CHARGE.get());
            return false;
        }
        if (player instanceof ServerPlayer server) {
            var actions = charges(server,gear);
            if (actions.isEmpty()) {
                stop(player,gear);
                return false;
            }
            var previous = WINDUPS.put(server,new Windup(server.serverLevel(),gear,revision(server),
                    EquipmentUseTime.current(server),actions));
            if (previous != null && previous.gear() != gear) previous.gear().remove(EquipmentContent.ACTIVE_CHARGE.get());
        }
        return true;
    }

    private static void stop(Player player, ItemStack gear) {
        gear.remove(EquipmentContent.ACTIVE_CHARGE.get());
        if (player.getUseItem() == gear) player.stopUsingItem();
    }

    static void release(ItemStack gear,ServerPlayer player,int remaining) {
        var windup = WINDUPS.get(player);
        if (windup == null || windup.gear() != gear) return;
        WINDUPS.remove(player);
        if (windup.use() != EquipmentUseTime.current(player)
                || !current(player,windup.level(),gear,InteractionHand.MAIN_HAND,windup.revision()) || RUSHES.containsKey(player)) return;
        int ticks = EquipmentUseTime.elapsed(player,gear,remaining);
        if (ticks < 0) return;
        var actions = charges(player,gear);
        if (!windup.actions().equals(actions)) return;
        double pitch = player.getXRot();
        var drill = actions.get(TraitAction.Kind.DRILL_ATTACK);
        var spring = actions.get(TraitAction.Kind.SPRINGING);
        if (pitch <= HIGH_PITCH && spring != null && player.onGround()) {
            if (spring.ready(ticks)) {
                launch(player,gear,spring);
                startRush(player,gear,InteractionHand.MAIN_HAND,drill);
            }
            return;
        }

        var bonk = actions.get(TraitAction.Kind.BONKING);
        if (bonk != null) {
            var hit = aimedTarget(player,bonk.settings().reach());
            if (hit != null) {
                if (bonk.ready(ticks) && strike(player,gear,InteractionHand.MAIN_HAND,hit,bonk.action())) {
                    hit.knockback(.8+slingBonus(gear),player.getX()-hit.getX(),player.getZ()-hit.getZ());
                }
                return;
            }
        }

        var spit = actions.get(TraitAction.Kind.SPITTING);
        if (spit != null && pitch > HIGH_PITCH && pitch < LOW_PITCH
                && EquipmentFluidEffects.canSpit(player,gear,spit.action())) {
            if (spit.ready(ticks)) EquipmentFluidEffects.spit(player,gear,spit.action(),spit.settings());
            return;
        }

        if (!player.onGround() || pitch <= HIGH_PITCH) return;
        var fling = actions.get(TraitAction.Kind.FLINGING);
        boolean flingingTarget = fling != null && aimedBlock(player,fling.settings().reach());
        if (pitch >= LOW_PITCH && flingingTarget) {
            fling(player,gear,fling,drill,ticks);
            return;
        }
        if (pitch < LOW_PITCH && drill != null) {
            if (drill.ready(ticks)) {
                startRush(player,gear,InteractionHand.MAIN_HAND,drill);
                launch(player,gear,drill);
            }
            return;
        }
        var warp = actions.get(TraitAction.Kind.WARPING);
        if (warp != null && !player.isVehicle() && !player.getCooldowns().isOnCooldown(gear.getItem())) {
            if (!warp.ready(ticks)) return;
            if (MaterialBlink.warp(player,warp.settings().reach())) {
                EquipmentWear.apply(gear,player,1);
                player.causeFoodExhaustion(.2F);
                player.getCooldowns().addCooldown(gear.getItem(),12);
                return;
            }
        }
        if (flingingTarget) fling(player,gear,fling,drill,ticks);
    }

    private static Map<TraitAction.Kind, Charge> charges(ServerPlayer player, ItemStack gear) {
        var charges = new EnumMap<TraitAction.Kind, Charge>(TraitAction.Kind.class);
        for (var effect : TriggeredMaterialTraits.select(player,gear,TraitAction.Trigger.EQUIPPED)) {
            var kind = effect.rule().kind();
            var settings = effect.rule().equipped().charge().orElse(null);
            if (settings != null && !charges.containsKey(kind)) {
                charges.put(kind,new Charge(effect,settings.fitted(
                        stat -> TriggeredMaterialTraits.modeledValue(player.serverLevel(),gear,effect,stat))));
            }
        }
        return Map.copyOf(charges);
    }

    static void grappleRush(ServerPlayer player,ItemStack gear,InteractionHand hand) {
        startRush(player,gear,hand,charges(player,gear).get(TraitAction.Kind.DRILL_ATTACK));
    }

    private static void startRush(ServerPlayer player,ItemStack gear,InteractionHand hand,@Nullable Charge charge) {
        if (charge == null) {
            RUSHES.remove(player);
            return;
        }
        var world = player.serverLevel();
        RUSHES.put(player,new Rush(world,gear,hand,revision(player),charge,player.position(),charge.settings().reach(),
                world.getGameTime()+charge.settings().travelTicks(),new HashSet<>()));
    }

    private static void fling(ServerPlayer player,ItemStack gear,Charge fling,@Nullable Charge drill,int ticks) {
        if (!fling.ready(ticks)) return;
        launch(player,gear,fling);
        startRush(player,gear,InteractionHand.MAIN_HAND,drill);
    }

    private static double slingBonus(ItemStack gear) {
        return EquipmentTraitStats.get(gear).equipment().attackKnockback() * .25;
    }

    private static void launch(ServerPlayer player,ItemStack gear,Charge charge) {
        var settings = charge.settings();
        var heading = Vec3.directionFromRotation(0,player.getYRot());
        var kind = charge.action().rule().kind();
        double extra = slingBonus(gear) * (1 - player.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
        double forward = kind == TraitAction.Kind.FLINGING ? -(settings.forward()+extra) : settings.forward();
        double lift = settings.lift() + (kind == TraitAction.Kind.SPRINGING ? extra : 0);
        player.setDeltaMovement(heading.x*forward,lift,heading.z*forward);
        player.causeFoodExhaustion(.2F);
        player.hurtMarked = true;
    }

    private static boolean aimedBlock(ServerPlayer player,double reach) {
        var eye = player.getEyePosition();
        return player.serverLevel().clip(new ClipContext(eye,eye.add(player.getLookAngle().scale(reach)),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player)).getType() == HitResult.Type.BLOCK;
    }

    @Nullable
    static LivingEntity aimedTarget(ServerPlayer player,double reach) {
        var world = player.serverLevel();
        var eye = player.getEyePosition();
        var direction = player.getLookAngle().scale(reach);
        var block = world.clip(new ClipContext(eye,eye.add(direction),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        var contact = ProjectileUtil.getEntityHitResult(world,player,eye,block.getLocation(),
                player.getBoundingBox().expandTowards(direction).inflate(.75),
                entity -> entity instanceof LivingEntity target && EquipmentActions.canAffect(player,target));
        return contact != null && contact.getEntity() instanceof LivingEntity target ? target : null;
    }

    @SubscribeEvent
    public static void advance(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var windup = WINDUPS.get(player);
        if (windup != null && (!player.isUsingItem() || player.getUseItem() != windup.gear() || windup.use() != EquipmentUseTime.current(player)
                || !current(player,windup.level(),windup.gear(),InteractionHand.MAIN_HAND,windup.revision()))) {
            WINDUPS.remove(player);
            stop(player,windup.gear());
        }
        var rush = RUSHES.get(player);
        if (rush == null) return;
        var now = player.position();
        var world = player.serverLevel();
        var offset = now.subtract(rush.previous());
        if (!current(player,rush.level(),rush.gear(),rush.hand(),rush.revision())
                || world.getGameTime() >= rush.expires() || offset.lengthSqr() > 9) {
            RUSHES.remove(player);
            return;
        }
        if (offset.lengthSqr() < .0004) return;
        double distance = offset.length();
        boolean reached = distance >= rush.remaining();
        var end = reached ? rush.previous().add(offset.scale(rush.remaining()/distance)) : now;
        var previous = rush.previous().add(0,.75,0);
        var endCenter = end.add(0,.75,0);
        var area = new AABB(previous,endCenter).inflate(.8);
        for (var target : world.getEntitiesOfClass(LivingEntity.class,area,candidate -> MaterialAreaCombat.enemy(candidate,player)
                && player.hasLineOfSight(candidate))) {
            var bounds = target.getBoundingBox().inflate(.35);
            if ((bounds.contains(previous) || bounds.contains(endCenter) || bounds.clip(previous,endCenter).isPresent())
                    && rush.struck().add(target.getId())) {
                strike(player,rush.gear(),rush.hand(),target,rush.charge().action());
                if (!EquipmentContent.isWorkingGear(rush.gear())) break;
            }
        }
        if (reached) RUSHES.remove(player);
        else RUSHES.put(player,new Rush(world,rush.gear(),rush.hand(),rush.revision(),rush.charge(),
                now,rush.remaining()-distance,rush.expires(),rush.struck()));
    }

    private static UUID revision(ServerPlayer player) {
        return MaterialReload.revision(player.getServer().getResourceManager());
    }

    private static boolean current(ServerPlayer player, ServerLevel level, ItemStack gear, InteractionHand hand, UUID revision) {
        return player.serverLevel() == level && player.isAlive() && !player.isSpectator() && !player.isPassenger()
                && gear == player.getItemInHand(hand) && EquipmentContent.isWorkingGear(gear)
                && ToolInteractionEffects.permitsUse(gear,player,hand) && revision.equals(revision(player));
    }

    private static boolean strike(ServerPlayer player,ItemStack gear,InteractionHand hand,LivingEntity target,TriggeredMaterialTraits.Applied action) {
        var damage = (float)(EquipmentStats.struckDamage(gear)+action.amount());
        if (!HandheldCombat.hurtWithHand(player,hand,gear,target,damage)) return false;
        gear.getItem().postHurtEnemy(gear,target,player);
        return true;
    }
}
