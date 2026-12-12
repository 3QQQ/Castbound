package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class ScytheSweep {
    private static final float DAMAGE_FACTOR = 0.75F;
    private static final ThreadLocal<Boolean> SWEEPING = ThreadLocal.withInitial(() -> false);

    private ScytheSweep() {}

    @SubscribeEvent
    public static void scaleDamage(LivingIncomingDamageEvent event) {
        var player = attacker(event.getSource());
        if (!SWEEPING.get() && player != null && !player.getMainHandItem().has(EquipmentContent.CLASSIC_ATTACK.get())) {
            event.setAmount(event.getAmount() * DAMAGE_FACTOR);
        }
    }

    @SubscribeEvent
    public static void afterHit(LivingDamageEvent.Post event) {
        if (SWEEPING.get() || event.getNewDamage() <= 0) {
            return;
        }
        var player = attacker(event.getSource());
        if (player == null) {
            return;
        }
        ItemStack scythe = player.getMainHandItem();
        var weapon = (ModularToolItem) scythe.getItem();
        var target = event.getEntity();
        var level = player.serverLevel();
        // The original scythe uses a target-centered cube. Nearby target filtering
        // and sweep feedback follow Neo Tinkers' SweepWeaponAttack.
        var bounds = new AABB(target.getX(), target.getY(), target.getZ(),
                target.getX() + 1, target.getY() + 1, target.getZ() + 1).inflate(1);
        float damage = event.getOriginalDamage() * (scythe.has(EquipmentContent.CLASSIC_ATTACK.get()) ? 1F : DAMAGE_FACTOR);
        float angle = player.getYRot() * Mth.DEG_TO_RAD;
        boolean hit = false;
        SWEEPING.set(true);
        try {
            for (LivingEntity nearby : level.getEntitiesOfClass(LivingEntity.class, bounds,
                    entity -> validTarget(player, target, entity))) {
                if (player.getMainHandItem() != scythe || PickaxeCondition.get(scythe).broken()) {
                    break;
                }
                if (nearby.hurt(player.damageSources().playerAttack(player), damage)) {
                    nearby.knockback(0.4F, Mth.sin(angle), -Mth.cos(angle));
                    weapon.postHurtEnemy(scythe, nearby, player);
                    hit = true;
                }
            }
        } finally {
            SWEEPING.remove();
        }
        if (hit) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.PLAYER_ATTACK_SWEEP, player.getSoundSource(), 1.0F, 1.0F);
            player.sweepAttack();
        }
    }

    private static boolean validTarget(ServerPlayer attacker, LivingEntity primary, LivingEntity candidate) {
        return candidate != attacker && candidate != primary && candidate.isAlive()
                && !attacker.isAlliedTo(candidate)
                && !(candidate instanceof ArmorStand stand && stand.isMarker())
                && (!(candidate instanceof Player player) || attacker.canHarmPlayer(player));
    }

    @Nullable
    private static ServerPlayer attacker(DamageSource source) {
        var attack = EquipmentActions.playerAttack(source);
        if (attack != null && !attack.ranged() && EquipmentContent.gearKind(attack.gear()) == ToolKind.SCYTHE
                && attack.attacker() instanceof ServerPlayer player) return player;
        return null;
    }
}
