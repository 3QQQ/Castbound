package dev.forgebound.integration;

import com.mojang.serialization.MapCodec;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.AttachedUpgradeItems;
import dev.forgebound.equipment.MendingMoss;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.lang.reflect.Method;
import java.util.Map;

/** Pays for an existing moss repair with the native Spectrum experience carried by its attached gem. */
final class SpectrumKnowledgeSocket {
    private static final ResourceLocation SOCKET = ResourceLocation.fromNamespaceAndPath(Integration.ID, "knowledge_socket");
    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, Integration.ID);

    private SpectrumKnowledgeSocket() {}

    static void register(IEventBus bus) {
        CONDITIONS.register("spectrum_knowledge_socket_available", () -> Available.CODEC);
        CONDITIONS.register(bus);
        ForgeboundApi.registerTrait(SOCKET, new ForgeboundApi.Trait() {});
        ForgeboundApi.registerEquipmentListener(SOCKET, new ForgeboundApi.EquipmentListener() {
            @Override public boolean tryPayForRepair(ForgeboundApi.RepairPayment payment) { return pay(payment); }
        });
        NeoForge.EVENT_BUS.addListener((ItemTooltipEvent event) -> {
            var api = Native.API;
            if (api != null) AttachedUpgradeItems.appendNativeTooltip(event,SOCKET,item -> api.itemType().isInstance(item.getItem()));
        });
    }

    private static boolean pay(ForgeboundApi.RepairPayment payment) {
        var api = Native.API;
        if (api == null || !payment.cost().equals(Map.of(MendingMoss.EXPERIENCE,1))) return false;
        var player = payment.player();
        var gear = payment.gear();
        var gem = AttachedUpgradeItems.getActive(player.serverLevel(),gear,SOCKET);
        if (!api.itemType().isInstance(gem.getItem()) || !ForgeboundApi.traitLevels(player.serverLevel(),gear).containsKey(SOCKET)) return false;
        var registries = player.registryAccess();
        var spent = gem.copy();
        try {
            int stored = (int) api.stored().invoke(null,gem);
            return stored>0 && (boolean) api.remove().invoke(null,spent,1)
                    && (int) api.stored().invoke(null,spent)==stored-1
                    && AttachedUpgradeItems.replace(registries,gear,SOCKET,gem,spent);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not use native Spectrum experience", failure);
        }
    }

    private record Available() implements ICondition {
        private static final MapCodec<Available> CODEC = MapCodec.unit(new Available());
        @Override public boolean test(IContext context) { return Native.API != null; }
        @Override public MapCodec<Available> codec() { return CODEC; }
    }

    private record Native(Class<?> itemType, Method stored, Method remove) {
        private static final Native API = link();

        private static Native link() {
            if (!ModList.get().isLoaded("spectrum")) return null;
            try {
                var type = Class.forName("de.dafuqs.spectrum.api.item.ExperienceStorageItem");
                return new Native(type,type.getMethod("getStoredExperience",ItemStack.class),
                        type.getMethod("removeStoredExperience",ItemStack.class,int.class));
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }
    }
}
