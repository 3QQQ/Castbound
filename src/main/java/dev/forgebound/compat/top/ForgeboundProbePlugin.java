package dev.forgebound.compat.top;

import dev.forgebound.equipment.EquipmentInspection;
import mcjty.theoneprobe.api.IProbeHitData;
import mcjty.theoneprobe.api.IProbeInfo;
import mcjty.theoneprobe.api.IProbeInfoProvider;
import mcjty.theoneprobe.api.ITheOneProbe;
import mcjty.theoneprobe.api.ProbeMode;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.InterModComms;
import net.neoforged.fml.event.lifecycle.InterModEnqueueEvent;

import java.util.function.Function;

public final class ForgeboundProbePlugin {
    private ForgeboundProbePlugin() {}

    public static void enqueue(InterModEnqueueEvent event) {
        InterModComms.sendTo("theoneprobe","getTheOneProbe",() -> (Function<ITheOneProbe,Void>) api -> {
            api.registerProvider(Probe.INSTANCE);
            return null;
        });
    }

    private enum Probe implements IProbeInfoProvider {
        INSTANCE;

        @Override public ResourceLocation getID() {
            return ResourceLocation.fromNamespaceAndPath("forgebound","surveying");
        }

        @Override
        public void addProbeInfo(ProbeMode mode,IProbeInfo info,Player actor,Level level,BlockState block,IProbeHitData hit) {
            if (!(actor instanceof ServerPlayer player) || level != player.serverLevel()) return;
            EquipmentInspection.inspect(player,hit.getPos())
                    .ifPresent(sample -> sample.tooltip(level.tickRateManager().tickrate()).forEach(info::text));
        }
    }
}
