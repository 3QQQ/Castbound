package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Map;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class GearMobility {
    private static final String USED_JUMPS = "forgebound:air_jumps_used";
    private static final String LAST_JUMP = "forgebound:last_air_jump";

    record Properties(int jumps,boolean water,boolean wings,double descentSpeed,boolean fireTrail,boolean snowTrail,double groundJump) {
        static final Properties NONE = new Properties(0,false,false,0,false,false,0);
        static final Codec<Properties> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0,3).optionalFieldOf("jumps",0).forGetter(Properties::jumps),
                Codec.BOOL.optionalFieldOf("water",false).forGetter(Properties::water),
                Codec.BOOL.optionalFieldOf("wings",false).forGetter(Properties::wings),
                Codec.doubleRange(0,.8).optionalFieldOf("descent_speed",0d).forGetter(Properties::descentSpeed),
                Codec.BOOL.optionalFieldOf("fire_trail",false).forGetter(Properties::fireTrail),
                Codec.BOOL.optionalFieldOf("snow_trail",false).forGetter(Properties::snowTrail),
                Codec.doubleRange(0,TraitAction.MAX_GROUND_JUMP_BONUS).optionalFieldOf("ground_jump",0d).forGetter(Properties::groundJump)
        ).apply(fields,Properties::new));
    }

    private GearMobility() {}

    static boolean refresh(ItemStack stack,MaterialTraits rules,Map<ResourceLocation,Integer> active) {
        int jumps = 0;
        boolean water = false;
        boolean wings = false;
        double descent = 0;
        boolean fireTrail = false;
        boolean snowTrail = false;
        double groundJump = 0;
        for (var entry : active.entrySet()) {
            var action = rules.action(entry.getKey()).orElse(null);
            if (action == null) continue;
            switch (action.kind()) {
                case AIR_JUMPS -> jumps = Math.min(3,jumps + (int)action.equippedAmount(entry.getValue()));
                case WATER_WALK -> water = true;
                case GLIDING_WINGS -> wings = true;
                case FEATHER_DESCENT -> descent = descent == 0 ? action.amount() : Math.min(descent,action.amount());
                case GROUND_JUMP -> groundJump += action.equippedAmount(entry.getValue());
                case FIRE_TRAIL -> fireTrail = true;
                case SNOW_TRAIL -> snowTrail = true;
                default -> {}
            }
        }
        var next = new Properties(jumps,water,wings,descent,fireTrail,snowTrail,Math.min(TraitAction.MAX_GROUND_JUMP_BONUS,groundJump));
        if (next.equals(properties(stack))) return false;
        if (Properties.NONE.equals(next)) stack.remove(EquipmentContent.MOBILITY.get());
        else stack.set(EquipmentContent.MOBILITY.get(),next);
        return true;
    }

    private static Properties properties(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.MOBILITY.get(),Properties.NONE);
    }

    private static Properties workable(ItemStack stack) {
        return EquipmentContent.isWorkingGear(stack) ? properties(stack) : Properties.NONE;
    }

    public static boolean showsWings(ItemStack chestplate) { return properties(chestplate).wings(); }

    static boolean canGlide(ItemStack chestplate,LivingEntity wearer) {
        return wearer.getItemBySlot(EquipmentSlot.CHEST) == chestplate && workable(chestplate).wings();
    }

    public static boolean canStandOnWater(LivingEntity entity,FluidState fluid) {
        return fluid.is(FluidTags.WATER) && entity instanceof Player player && player.isAlive() && !player.isSpectator()
                && !player.isShiftKeyDown() && !player.isSwimming() && !player.getAbilities().flying
                && workable(player.getItemBySlot(EquipmentSlot.FEET)).water();
    }

    private static int extraJumps(Player player) {
        return Math.min(3, workable(player.getItemBySlot(EquipmentSlot.FEET)).jumps()
                + workable(player.getItemBySlot(EquipmentSlot.LEGS)).jumps());
    }

    static boolean canAttemptJump(Player player) {
        return player.isAlive() && !player.isSpectator() && !player.isPassenger() && !player.isSleeping()
                && !player.getAbilities().flying && !player.onGround() && !player.onClimbable()
                && !player.isInWaterOrBubble() && !player.isInLava() && !player.isFallFlying()
                && !player.hasEffect(MobEffects.LEVITATION) && extraJumps(player) > 0;
    }

    /** With both abilities equipped, sneaking selects an extra jump instead of opening the wings. */
    public static boolean prefersAirJump(Player player) {
        return player.isShiftKeyDown() && canAttemptJump(player);
    }

    @SubscribeEvent
    public static void groundJump(LivingEvent.LivingJumpEvent event) {
        var entity = event.getEntity();
        if (!entity.onGround()) return;
        if (entity instanceof ServerPlayer player) clearJumps(player);
        double bonus = 0;
        for (var stack : entity.getArmorSlots()) bonus += workable(stack).groundJump();
        if (bonus > 0) entity.setDeltaMovement(entity.getDeltaMovement().add(0,Math.min(TraitAction.MAX_GROUND_JUMP_BONUS,bonus),0));
    }

    @SubscribeEvent
    public static void updateMovement(PlayerTickEvent.Post event) {
        var player = event.getEntity();
        if (player instanceof ServerPlayer server) {
            if (player.onGround() || player.isInWaterOrBubble() || player.onClimbable() || !player.isAlive()) clearJumps(server);
            var boots = player.getItemBySlot(EquipmentSlot.FEET);
            var movement = workable(boots);
            EquipmentBlockEffects.step(server,boots,movement.fireTrail(),movement.snowTrail());
        }
        double descent = featherSpeed(player);
        if (descent <= 0 || player.onGround()) return;
        player.fallDistance = Math.min(player.fallDistance,2.5F);
        var velocity = player.getDeltaMovement();
        double terminal = player.isShiftKeyDown() ? -.8 : -descent;
        if (velocity.y < terminal) player.setDeltaMovement(velocity.x,terminal,velocity.z);
    }

    @SubscribeEvent
    public static void softenLanding(LivingFallEvent event) {
        if (event.getEntity() instanceof Player player && featherSpeed(player) > 0)
            event.setDistance(Math.min(event.getDistance(),2.5F));
    }

    private static double featherSpeed(Player player) {
        if (!player.isAlive() || player.isSpectator() || player.getAbilities().flying || player.isPassenger()
                || player.isFallFlying() || player.isInWaterOrBubble() || player.isInLava() || player.onClimbable()) return 0;
        return workable(player.getItemBySlot(EquipmentSlot.LEGS)).descentSpeed();
    }

    private static void clearJumps(ServerPlayer player) {
        player.getPersistentData().remove(USED_JUMPS);
    }

    static boolean requestJump(ServerPlayer player) {
        if (player.containerMenu != player.inventoryMenu) return false;
        EquipmentTraitStats.refresh(player.serverLevel(),player.getItemBySlot(EquipmentSlot.FEET));
        EquipmentTraitStats.refresh(player.serverLevel(),player.getItemBySlot(EquipmentSlot.LEGS));
        if (!canAttemptJump(player)) return false;
        if (player.getItemBySlot(EquipmentSlot.CHEST).canElytraFly(player) && !player.isShiftKeyDown()) return false;
        long now = player.level().getGameTime();
        var session = player.getPersistentData();
        int count = session.getInt(USED_JUMPS);
        if (count >= extraJumps(player) || session.contains(LAST_JUMP) && session.getLong(LAST_JUMP) == now) return false;
        player.jumpFromGround();
        if (player.getDeltaMovement().y <= 0) return false;
        player.resetFallDistance();
        player.hurtMarked = true;
        session.putInt(USED_JUMPS,count+1);
        session.putLong(LAST_JUMP,now);
        return true;
    }

    enum Jump implements CustomPacketPayload {
        INSTANCE;
        static final Type<Jump> TYPE = new Type<>(EquipmentContent.id("air_jump"));
        static final StreamCodec<ByteBuf,Jump> CODEC = StreamCodec.unit(INSTANCE);
        @Override public Type<Jump> type() { return TYPE; }
    }

    static void registerPackets(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Jump.TYPE,Jump.CODEC,(input,context) -> {
            if (context.player() instanceof ServerPlayer player) requestJump(player);
        });
    }
}
