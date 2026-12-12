package dev.forgebound.metallurgy;

import dev.forgebound.material.MaterialSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;

public final class ClientFoundryInformation {
    private ClientFoundryInformation() {}

    static MetallurgyInformation.CastUnits units(FluidStack fluid) {
        var client=Minecraft.getInstance();
        var listener=client == null ? null : client.getConnection();
        return listener == null || fluid.isEmpty() ? MetallurgyInformation.CastUnits.EMPTY
                : MaterialSync.clientCastUnits(listener.getConnection(),BuiltInRegistries.FLUID.getKey(fluid.getFluid()));
    }

    public static List<Component> recipeAmount(FluidStack fluid) {
        return MetallurgyInformation.amount(fluid,units(fluid),Minecraft.getInstance()==null || Screen.hasShiftDown());
    }
}
