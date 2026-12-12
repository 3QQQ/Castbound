package dev.forgebound.metallurgy;

import dev.forgebound.equipment.EffectiveRecipeCatalog;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The shared solid charges and drain supplies for the current foundry recipes. */
public record FoundrySupplies(Map<ResourceLocation,AlloyChargePlans.Charge> charges,Map<ResourceLocation,ContainerFeed> containers) {
    public record ContainerFeed(ItemStack source,FluidStack liquid,ItemStack returned) {}

    public static FoundrySupplies compile(List<EffectiveRecipeCatalog.Entry> entries) {
        var planner = new AlloyChargePlans(entries);
        var charges = new LinkedHashMap<ResourceLocation,AlloyChargePlans.Charge>();
        var containers = new LinkedHashMap<ResourceLocation,ContainerFeed>();
        for (var entry : entries) {
            if (!(entry.holder().value() instanceof AlloyRecipe alloy)) continue;
            planner.charge(alloy,SmelteryMenu.MAX_VISIBLE_INPUTS).ifPresent(charge -> charges.put(entry.holder().id(),charge));
            for (var liquid : alloy.inputs()) {
                var id = BuiltInRegistries.FLUID.getKey(liquid.getFluid());
                if (!containers.containsKey(id)) fromContainer(liquid).ifPresent(feed -> containers.put(id,feed));
            }
        }
        return new FoundrySupplies(Map.copyOf(charges),Map.copyOf(containers));
    }

    public Optional<ContainerFeed> feed(FluidStack liquid) {
        var feed = containers.get(BuiltInRegistries.FLUID.getKey(liquid.getFluid()));
        return feed != null && FluidStack.isSameFluidSameComponents(feed.liquid(),liquid) ? Optional.of(feed) : Optional.empty();
    }

    private static Optional<ContainerFeed> fromContainer(FluidStack wanted) {
        var source = wanted.getFluid().getBucket().getDefaultInstance();
        if (source.isEmpty()) return Optional.empty();
        return FluidUtil.getFluidHandler(source.copy()).flatMap(container -> {
            var liquid = container.drain(wanted.copyWithAmount(Integer.MAX_VALUE),IFluidHandler.FluidAction.EXECUTE);
            return !liquid.isEmpty() && FluidStack.isSameFluidSameComponents(liquid,wanted)
                    ? Optional.of(new ContainerFeed(source,liquid,container.getContainer().copy())) : Optional.empty();
        });
    }
}
