package dev.forgebound.integration;

import com.mojang.serialization.MapCodec;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.compat.BuiltInCompatibilityPacks;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class ImmersiveEquipment {
    private static final ResourceLocation MULTIVISION = ResourceLocation.fromNamespaceAndPath(Integration.ID,"immersive_multivision");
    private static final ResourceLocation VOLTMETER = ResourceLocation.fromNamespaceAndPath("immersiveengineering","voltmeter");
    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS,Integration.ID);

    private ImmersiveEquipment() {}

    static void register(IEventBus bus) {
        ForgeboundApi.registerTrait(MULTIVISION,new ForgeboundApi.Trait() {});
        CONDITIONS.register("immersive_voltmeter",() -> Available.CODEC);
        CONDITIONS.register(bus);
    }

    /** The native held meter already draws this overlay when either hand has one. */
    public static boolean needsVoltmeterOverlay(Player player) {
        var head = player.getItemBySlot(EquipmentSlot.HEAD);
        if (EquipmentContent.gearKind(head) != ToolKind.PLATE_HELMET || !EquipmentContent.isWorkingGear(head)) return false;
        var meter = BuiltInRegistries.ITEM.getOptional(VOLTMETER).orElse(null);
        if (meter == null || player.getMainHandItem().is(meter) || player.getOffhandItem().is(meter)) return false;
        return player instanceof ServerPlayer server ? ForgeboundApi.traitLevels(server.serverLevel(),head).containsKey(MULTIVISION)
                : EquipmentContent.hasSynchronizedTrait(head,MULTIVISION);
    }

    private record Available() implements ICondition {
        private static final MapCodec<Available> CODEC = MapCodec.unit(new Available());
        @Override public boolean test(IContext context) {
            return BuiltInCompatibilityPacks.isVersion("immersiveengineering",BuiltInCompatibilityPacks.IE_VOLTMETER_VERSION)
                    && BuiltInRegistries.ITEM.containsKey(VOLTMETER);
        }
        @Override public MapCodec<Available> codec() { return CODEC; }
    }
}
