package dev.forgebound;

import com.mojang.logging.LogUtils;
import dev.forgebound.agriculture.Agriculture;
import dev.forgebound.arcana.Arcana;
import dev.forgebound.arsenal.Arsenal;
import dev.forgebound.engineering.Engineering;
import dev.forgebound.expedition.Expedition;
import dev.forgebound.integration.Integration;
import dev.forgebound.api.v1.CoreApi;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.compat.BuiltInCompatibilityPacks;
import dev.forgebound.compat.recipes.BrowserSync;
import dev.forgebound.compat.top.ForgeboundProbePlugin;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.WorkshopCreativeTab;
import dev.forgebound.guide.Encyclopedia;
import dev.forgebound.material.MaterialCommand;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialSync;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(Forgebound.MOD_ID)
public final class Forgebound {
    public static final String MOD_ID = "forgebound";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    public Forgebound(IEventBus modBus) {
        ForgeboundApi.registerWorkshopContent(MOD_ID, 0);
        modBus.addListener(BuiltInCompatibilityPacks::register);
        EquipmentContent.register(modBus);
        WorkshopCreativeTab.register(modBus);
        MetallurgyContent.register(modBus);
        Encyclopedia.register(modBus);
        modBus.addListener(BrowserSync::register);
        if (ModList.get().isLoaded("theoneprobe")) modBus.addListener(ForgeboundProbePlugin::enqueue);
        CoreApi.initialize();
        // Keep the historical resource namespaces while sharing a single mod container.
        Arsenal.register(modBus);
        Integration.register(modBus);
        Engineering.register(modBus);
        Arcana.register(modBus);
        Expedition.register(modBus);
        Agriculture.register(modBus);
        modBus.addListener(MaterialSync::register);
        // Acquisition reads optional mods' effective shelf stats, fish species and biome rules.
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, MaterialReload::register);
        NeoForge.EVENT_BUS.addListener(MaterialReload::prepareServerCatalog);
        NeoForge.EVENT_BUS.addListener(dev.forgebound.equipment.VillageWorkshop::install);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStartedEvent event) ->
                MaterialReload.finishMachineCosts(event.getServer()));
        NeoForge.EVENT_BUS.addListener(MaterialCommand::register);
        NeoForge.EVENT_BUS.addListener(MaterialSync::sendManifest);
        LOGGER.info("Castbound registered");
    }
}
