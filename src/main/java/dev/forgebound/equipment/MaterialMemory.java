package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MaterialMemory {
    private static final String RETAINED = "forgebound:memory_points";
    private MaterialMemory() {}

    public static void confirmDeath(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || player.hasInfiniteMaterials() || player.isSpectator()) return;
        var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        persisted.remove(RETAINED);
        if (!player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
            double fraction = WearerMaterialTraits.protection(player).stream()
                    .filter(action -> action.rule().kind() == TraitAction.Kind.DEATH_XP)
                    .mapToDouble(TriggeredMaterialTraits.Applied::amount).max().orElse(0);
            int retained = (int)Math.floor(points(player)*Math.min(1,fraction));
            if (retained > 0) persisted.putInt(RETAINED,retained);
        }
        if (!persisted.isEmpty()) player.getPersistentData().put(Player.PERSISTED_NBT_TAG,persisted);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void drop(LivingExperienceDropEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            int retained = state(player).getInt(RETAINED);
            if (retained > 0) event.setDroppedExperience(Math.max(0,event.getDroppedExperience()-retained));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) restore(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) restore(player);
    }

    private static void restore(ServerPlayer player) {
        if (!player.isAlive()) return;
        var persisted = state(player);
        int retained = persisted.getInt(RETAINED);
        if (retained <= 0) return;
        int missing = retained - points(player);
        persisted.remove(RETAINED);
        if (missing > 0) player.giveExperiencePoints(missing);
    }

    private static CompoundTag state(ServerPlayer player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
    }

    // The level and fractional bar stay accurate when enchanting takes levels from a player.
    private static int points(ServerPlayer player) {
        double level = Math.max(0,player.experienceLevel);
        double complete = level >= 32 ? 4.5*level*level - 162.5*level + 2220
                : level >= 17 ? 2.5*level*level - 40.5*level + 360 : level*level + 6*level;
        return Math.clamp(Math.round(complete + player.experienceProgress * Math.max(0,player.getXpNeededForNextLevel())),0,Integer.MAX_VALUE);
    }
}
