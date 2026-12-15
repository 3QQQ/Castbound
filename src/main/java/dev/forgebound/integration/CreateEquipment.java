package dev.forgebound.integration;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Predicate;

/** Lets Create recognize its own goggles through the active helmet trait. */
final class CreateEquipment {
    private static final ResourceLocation GOGGLES = ResourceLocation.fromNamespaceAndPath(Integration.ID,"create_goggles");
    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS,Integration.ID);
    private static boolean gogglesAvailable;

    private CreateEquipment() {}

    static void register(IEventBus bus) {
        ForgeboundApi.registerTrait(GOGGLES,new ForgeboundApi.Trait() {});
        CONDITIONS.register("create_goggles",() -> Available.CODEC);
        CONDITIONS.register(bus);
        if (!ModList.get().isLoaded("create")) return;
        try {
            var nativeGoggles = Class.forName("com.simibubi.create.content.equipment.goggles.GogglesItem");
            var register = nativeGoggles.getMethod("addIsWearingPredicate",Predicate.class);
            register.invoke(null,(Predicate<Player>)CreateEquipment::wearsGoggles);
            gogglesAvailable = true;
        } catch (ReflectiveOperationException | LinkageError error) {
            LogUtils.getLogger().warn("Forgebound could not register with the Create goggles API",error);
        }
    }

    private static boolean wearsGoggles(Player player) {
        var helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        if (EquipmentContent.gearKind(helmet) != ToolKind.PLATE_HELMET || !EquipmentContent.isWorkingGear(helmet)) return false;
        return player instanceof ServerPlayer server
                ? ForgeboundApi.traitLevels(server.serverLevel(),helmet).containsKey(GOGGLES)
                : EquipmentContent.hasSynchronizedTrait(helmet,GOGGLES);
    }

    private record Available() implements ICondition {
        private static final MapCodec<Available> CODEC = MapCodec.unit(new Available());
        @Override public boolean test(IContext context) { return gogglesAvailable; }
        @Override public MapCodec<Available> codec() { return CODEC; }
    }
}
