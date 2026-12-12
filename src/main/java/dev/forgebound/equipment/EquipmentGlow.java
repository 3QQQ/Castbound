package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class EquipmentGlow {
    static final int DARKNESS = 7;
    static final int LIGHT_LEVEL = 8;
    private static final int WALK_DARKNESS = 3;
    private static final String SHOT_OWNER = "ForgeboundGlowOwner";

    private EquipmentGlow() {}

    @SubscribeEvent
    public static void automatic(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAlive() || player.isSpectator()) return;
        var level = player.serverLevel();
        var pos = player.blockPosition();
        if (level.getGameTime()%4 != 0 || !level.hasChunkAt(pos) || !level.isEmptyBlock(pos)) return;
        int brightness = level.getMaxLocalRawBrightness(pos);
        if (brightness > DARKNESS || automatic(player,player.getMainHandItem(),pos,TraitAction.When.LOW_LIGHT)) return;
        if (brightness <= WALK_DARKNESS && player.onGround() && !player.isPassenger() && !player.getAbilities().flying) {
            automatic(player,player.getItemBySlot(EquipmentSlot.FEET),pos,TraitAction.When.WORN);
        }
    }

    private static boolean automatic(ServerPlayer player,ItemStack gear,BlockPos pos,TraitAction.When when) {
        int wear = wear(player,gear,TraitAction.Trigger.TICK,TraitAction.Kind.AUTO_LIGHT,when);
        if (wear == 0 || !player.hasInfiniteMaterials() && gear.isDamageableItem() && gear.getMaxDamage() - gear.getDamageValue() < wear
                || !place(player,gear,pos,Direction.UP)) return false;
        EquipmentWear.apply(gear,player,wear);
        return true;
    }

    static int shotWear(Player user,ItemStack launcher) {
        if (!(user instanceof ServerPlayer player) || player.hasInfiniteMaterials()) return 0;
        int wear = wear(player,launcher,TraitAction.Trigger.EQUIPPED,TraitAction.Kind.PROJECTILE_LIGHT,TraitAction.When.ALWAYS);
        return !launcher.isDamageableItem() || launcher.getMaxDamage()-launcher.getDamageValue() > wear ? wear : 0;
    }

    static void armShot(Player user,ItemStack launcher,Projectile projectile,int wear,boolean primary) {
        if (wear <= 0) return;
        projectile.getPersistentData().putUUID(SHOT_OWNER,user.getUUID());
        if (primary) EquipmentWear.apply(launcher,user,wear);
    }

    static boolean hookImpact(ServerPlayer player,ItemStack tool,HitResult hit) {
        int wear = shotWear(player,tool);
        if (wear<=0 || player.isSpectator() || !placeImpact(player,tool,hit)) return false;
        EquipmentWear.apply(tool,player,wear);
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void impact(ProjectileImpactEvent event) {
        var projectile = event.getProjectile();
        var data = projectile.getPersistentData();
        if (!data.hasUUID(SHOT_OWNER) || !(projectile.getOwner() instanceof ServerPlayer player)
                || projectile.level() != player.serverLevel() || player.isSpectator()
                || !data.getUUID(SHOT_OWNER).equals(player.getUUID())) return;
        if (placeImpact(player,Items.LIGHT.getDefaultInstance(),event.getRayTraceResult())) data.remove(SHOT_OWNER);
    }

    private static boolean placeImpact(ServerPlayer player,ItemStack source,HitResult hit) {
        return switch (hit) {
            case BlockHitResult block -> block.getType() == HitResult.Type.BLOCK && !block.isInside()
                    && place(player,source,block.getBlockPos().relative(block.getDirection()),block.getDirection());
            case EntityHitResult target -> place(player,source,target.getEntity().blockPosition(),Direction.UP);
            default -> false;
        };
    }

    private static int wear(ServerPlayer player,ItemStack gear,TraitAction.Trigger trigger,TraitAction.Kind kind,TraitAction.When when) {
        if (gear.getMaxDamage() <= 0) return 0;
        return TriggeredMaterialTraits.select(player,gear,trigger).stream()
                .filter(action -> action.rule().kind() == kind && action.rule().when() == when)
                .mapToInt(action -> Math.min(64,(int)action.amount())).max().orElse(0);
    }

    private static boolean place(ServerPlayer player,ItemStack gear,BlockPos pos,Direction face) {
        var level = player.serverLevel();
        return !level.isOutsideBuildHeight(pos) && level.hasChunkAt(pos) && level.isEmptyBlock(pos)
                && level.getMaxLocalRawBrightness(pos) <= DARKNESS
                && EquipmentBlockEffects.change(player,gear,pos,face,Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL,LIGHT_LEVEL));
    }
}
