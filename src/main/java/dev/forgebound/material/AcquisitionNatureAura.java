package dev.forgebound.material;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Map;

/** Supplies the actual bottled Aura component variants used by the native offering recipes. */
final class AcquisitionNatureAura {
    private static final ResourceLocation BOTTLE = ResourceLocation.parse("naturesaura:aura_bottle");

    private AcquisitionNatureAura() {}

    static void bottles(MinecraftServer server, AcquisitionStock stock, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var filled = BuiltInRegistries.ITEM.getOptional(BOTTLE).orElse(null);
        if (filled == null) return;
        try {
            var items = Class.forName("de.ellpeck.naturesaura.items.ModItems");
            var empty = (Item) items.getField("BOTTLE_TWO_THE_REBOTTLING").get(null);
            var emptyId = BuiltInRegistries.ITEM.getKey(empty);
            var bottleClass = Class.forName("de.ellpeck.naturesaura.items.ItemAuraBottle");
            var type = Class.forName("de.ellpeck.naturesaura.api.aura.type.IAuraType");
            var set = bottleClass.getMethod("setType", ItemStack.class, type);
            var read = bottleClass.getMethod("getType", ItemStack.class);
            var forWorld = type.getMethod("forLevel", Level.class);
            var name = type.getMethod("getName");
            for (var world : server.getAllLevels()) {
                int tier;
                if (world.dimension().equals(Level.OVERWORLD)) tier = 1;
                else if (world.dimension().equals(Level.NETHER)) tier = 3;
                else if (world.dimension().equals(Level.END)) tier = 4;
                else continue;
                var aura = forWorld.invoke(null, world);
                if (aura == null) continue;
                var auraId = (ResourceLocation) name.invoke(aura);
                var stack = (ItemStack) set.invoke(null, filled.getDefaultInstance(), aura);
                if (stack.isEmpty() || read.invoke(null, stack) != aura) continue;
                var key = AcquisitionResource.item(BOTTLE).state("local_aura/" + auraId.getNamespace() + "/" + auraId.getPath());
                var sample = stock.record(stack, key);
                var site = ResourceLocation.fromNamespaceAndPath(BOTTLE.getNamespace(), "sources/aura_bottle/" + world.dimension().location().getPath());
                AcquisitionSpecialSupply.add(routes, site, sample.resource(), List.of(AcquisitionRecipes.Input.consume(AcquisitionResource.item(emptyId), 1)),
                        1, 1, 1, tier, 0, "ambient_aura/" + auraId + "/20000_aura/air");
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException unavailable) {
            dev.forgebound.Forgebound.LOGGER.debug("Could not inspect the installed Aura bottling defaults", unavailable);
        }
    }
}
