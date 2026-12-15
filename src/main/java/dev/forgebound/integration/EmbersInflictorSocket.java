package dev.forgebound.integration;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.AttachedUpgradeItems;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/** Exposes an attached Inflictor Gem to Embers' own armor resistance and tooltip. */
public final class EmbersInflictorSocket {
    private static final ResourceLocation SOCKET = ResourceLocation.fromNamespaceAndPath(Integration.ID, "inflictor_socket");
    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, Integration.ID);
    private static final MapCodec<Available> AVAILABLE = MapCodec.unit(new Available());
    private static final AtomicBoolean LOGGED_FAILURE = new AtomicBoolean();

    static {
        CONDITIONS.register("embers_inflictor_socket_available", () -> AVAILABLE);
    }

    private EmbersInflictorSocket() {}

    static void register(IEventBus bus) {
        CONDITIONS.register(bus);
        ForgeboundApi.registerTrait(SOCKET, new ForgeboundApi.Trait() {});
        NeoForge.EVENT_BUS.addListener(EmbersInflictorSocket::tooltip);
    }

    public static float resistance(LivingIncomingDamageEvent event, ItemStack armor) {
        var api = Native.API;
        if (api == null || !(event.getEntity().level() instanceof ServerLevel level)) return 0;
        var gem = AttachedUpgradeItems.getActive(level,armor,SOCKET);
        if (!api.gemType().isInstance(gem.getItem()) || !ForgeboundApi.traitLevels(level,armor).containsKey(SOCKET)) return 0;
        try {
            if (!(boolean) api.matches().invoke(gem.getItem(), gem, event.getSource())) return 0;
            float resistance = (float) api.resistance().invoke(gem.getItem(), gem, 0F);
            return Float.isFinite(resistance) && resistance > 0 ? resistance : 0;
        } catch (ReflectiveOperationException failure) {
            if (LOGGED_FAILURE.compareAndSet(false, true)) LogUtils.getLogger().error("Could not read an attached Embers Inflictor Gem", failure);
            return 0;
        }
    }

    private static void tooltip(ItemTooltipEvent event) {
        var api = Native.API;
        if (api != null) AttachedUpgradeItems.appendNativeTooltip(event,SOCKET,item -> api.gemType().isInstance(item.getItem()));
    }

    private record Available() implements ICondition {
        @Override public boolean test(IContext context) { return Native.API != null; }
        @Override public MapCodec<? extends ICondition> codec() { return AVAILABLE; }
    }

    private record Native(Class<?> gemType, Method matches, Method resistance) {
        static final Native API = link();

        private static Native link() {
            if (!ModList.get().isLoaded("embers")) return null;
            try {
                var loader = EmbersInflictorSocket.class.getClassLoader();
                var events = Class.forName("com.rekindled.embers.EmbersEvents", false, loader);
                if (events.getMethod("getInflictorGemResistance", LivingIncomingDamageEvent.class, ItemStack.class)
                        .getReturnType() != float.class) return null;
                var gem = Class.forName("com.rekindled.embers.api.item.IInflictorGem", false, loader);
                return new Native(gem, gem.getMethod("matchesSource", ItemStack.class, DamageSource.class),
                        gem.getMethod("getDamageResistance", ItemStack.class, float.class));
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                LogUtils.getLogger().debug("The native Embers Inflictor Gem API is unavailable", unavailable);
                return null;
            }
        }
    }
}
