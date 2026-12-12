package dev.forgebound.equipment;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.Connection;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/** Publishes a new meter sample when readiness, equipment, or the shared attack timer changes. */
final class OffhandCooldown {
    enum Mode { NONE, WEAPON, PUNCH }

    private static final Map<ServerPlayer,State> SENT = new WeakHashMap<>();
    private static final Map<Connection,Received> RECEIVED = new WeakHashMap<>();
    private static final long READY = Long.MIN_VALUE;
    static final double READY_FRACTION = .95;
    private static final double ATTACK_TICK_OFFSET = .5;

    private OffhandCooldown() {}

    record State(Mode mode,double duration,long start,boolean usable) {
        private static final State NONE = new State(Mode.NONE,1,READY,false);

        Sample sample(long now) {
            double age = start == READY ? duration : Math.clamp(now - start + (mode == Mode.WEAPON ? ATTACK_TICK_OFFSET : 0),0,duration);
            return new Sample(mode,duration,age,usable);
        }
    }

    record Sample(Mode mode,double duration,double elapsed,boolean usable) implements CustomPacketPayload {
        static final Type<Sample> TYPE = new Type<>(EquipmentContent.id("offhand_cooldown"));
        private static final StreamCodec<ByteBuf,Mode> MODE = ByteBufCodecs.VAR_INT.map(
                id -> id >= 0 && id < Mode.values().length ? Mode.values()[id] : Mode.NONE,Mode::ordinal);
        static final StreamCodec<ByteBuf,Sample> CODEC = StreamCodec.composite(
                MODE,Sample::mode,ByteBufCodecs.DOUBLE,Sample::duration,ByteBufCodecs.DOUBLE,Sample::elapsed,
                ByteBufCodecs.BOOL,Sample::usable,Sample::new);

        @Override public Type<Sample> type() { return TYPE; }

        float progress(int ticksSinceSample,int localAttackTicks,float partial) {
            if (!usable || !Double.isFinite(duration) || duration <= 0 || !Double.isFinite(elapsed)) return 0;
            double age = elapsed + ticksSinceSample + partial;
            if (mode == Mode.WEAPON) age = Math.min(age,localAttackTicks + ATTACK_TICK_OFFSET + partial);
            return (float)Math.clamp(age / duration,0,1);
        }

        float vanillaDelay() { return (float)(mode == Mode.WEAPON ? duration / READY_FRACTION : duration); }
    }

    record Received(Sample sample,int entity,int tick) {}

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("10").optional().playToClient(Sample.TYPE,Sample.CODEC,(sample,context) -> {
            var player = context.player();
            RECEIVED.put(context.connection(),new Received(sample,player.getId(),player.tickCount));
        });
    }

    static void publish(ServerPlayer player) {
        if (player.connection == null || !player.connection.hasChannel(Sample.TYPE)) return;
        long now = player.serverLevel().getServer().overworld().getGameTime();
        var state = state(player,now);
        var old = SENT.get(player);
        if (state.equals(old) || state.mode() == Mode.NONE && old == null) return;
        if (state.mode() == Mode.NONE) SENT.remove(player);
        else SENT.put(player,state);
        PacketDistributor.sendToPlayer(player,state.sample(now));
    }

    static State state(ServerPlayer player,long now) {
        var mode = HandheldCombat.offhandMode(player);
        boolean usable = GearStorage.canInteract(player) && !player.isUsingItem();
        return switch (mode) {
            case WEAPON -> {
                double duration = HandheldCombat.weaponReadyTicks(player,player.getOffhandItem());
                if (!Double.isFinite(duration)) yield new State(mode,1,READY,false);
                int ticks = HandheldCombat.attackTicks(player);
                yield new State(mode,duration,ticks + ATTACK_TICK_OFFSET >= duration ? READY : now - ticks,usable);
            }
            case PUNCH -> {
                int duration = HandheldCombat.punchCooldown(player.getItemBySlot(EquipmentSlot.CHEST));
                long readyAt = HandheldCombat.punchReadyAt(player);
                yield new State(mode,duration,readyAt <= now ? READY : readyAt - duration,usable);
            }
            case NONE -> State.NONE;
        };
    }

    @Nullable
    static Received received(Connection connection,Player player) {
        var value = RECEIVED.get(connection);
        return value != null && value.entity() == player.getId() && value.tick() <= player.tickCount
                && value.sample().mode() != Mode.NONE && value.sample().mode() == HandheldCombat.offhandMode(player) ? value : null;
    }
}
