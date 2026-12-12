package dev.forgebound.equipment;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.registries.datamaps.DataMapType;
import net.neoforged.neoforge.registries.datamaps.RegisterDataMapTypesEvent;

/** Retains the native fuel vessel on a fitted Flux cell while keeping its FE in the shared tool buffer. */
final class MountedFluxCell {
    private static final String SAVED_COMPONENT = "forgebound:flux_storage_component";
    private static final DataMapType<Item, ResourceLocation> FUEL_STORAGE = DataMapType.builder(
            EquipmentContent.id("mounted_flux_storage"), Registries.ITEM, ResourceLocation.CODEC).build();

    private MountedFluxCell() {}

    static void register(RegisterDataMapTypesEvent event) {
        event.register(FUEL_STORAGE);
    }

    static CompoundTag snapshot(ServerLevel level, ItemStack source, ResourceLocation storageComponent) {
        var data = (CompoundTag) source.save(level.registryAccess());
        if (storageComponent != null) data.putString(SAVED_COMPONENT, storageComponent.toString());
        return data;
    }

    static ItemStack load(ServerLevel level, CompoundTag snapshot) {
        var data = snapshot.copy();
        data.remove(SAVED_COMPONENT);
        return ItemStack.parse(level.registryAccess(), data).orElse(ItemStack.EMPTY);
    }

    static ResourceLocation configuredStorage(ItemStack source) {
        return source.getItemHolder().getData(FUEL_STORAGE);
    }

    private static ResourceLocation installedStorage(ItemStack source, CompoundTag snapshot) {
        var recorded = snapshot.contains(SAVED_COMPONENT) ? ResourceLocation.tryParse(snapshot.getString(SAVED_COMPONENT)) : null;
        return recorded == null ? configuredStorage(source) : recorded;
    }

    static int draw(ServerLevel level, ItemStack gear, int required, int limit, boolean simulate) {
        var saved = gear.get(EquipmentContent.FLUX_CELL.get());
        if (saved == null || required > limit) return 0;
        var source = load(level, saved);
        var component = configuredStorage(source);
        if (component == null) return 0;
        // The saved cell mirrors charge already counted by the tool. Clear that mirror before asking for new fuel.
        var emptyBuffer = withCharge(source, component, 0);
        if (emptyBuffer.isEmpty()) return 0;
        var storage = emptyBuffer.getCapability(Capabilities.EnergyStorage.ITEM);
        if (storage == null || !storage.canExtract()) return 0;
        int request = minimumRequest(storage, required, limit);
        if (request == 0) return 0;
        if (simulate) return storage.extractEnergy(request, true);
        int drawn = storage.extractEnergy(request, false);
        if (drawn < required || drawn > request) return 0;
        var next = snapshot(level, emptyBuffer, component);
        if (next.equals(snapshot(level, source, component))) return 0;
        gear.set(EquipmentContent.FLUX_CELL.get(), next);
        return drawn;
    }

    private static int minimumRequest(IEnergyStorage storage, int required, int limit) {
        if (storage.extractEnergy(required, true) == required) return required;
        if (storage.extractEnergy(limit, true) < required) return 0;
        int low = required + 1;
        int high = limit;
        while (low < high) {
            int middle = low + (high - low) / 2;
            if (storage.extractEnergy(middle, true) >= required) high = middle;
            else low = middle + 1;
        }
        return low;
    }

    static ItemStack restore(ItemStack source, CompoundTag snapshot, int charge) {
        return withCharge(source, installedStorage(source, snapshot), charge);
    }

    static FluxUpgrade.Detachment replacement(ServerLevel level, ItemStack gear) {
        var snapshot = gear.get(EquipmentContent.FLUX_CELL.get());
        if (snapshot == null) return new FluxUpgrade.Detachment(ItemStack.EMPTY, WorkshopOperation.Status.READY);
        var source = load(level, snapshot);
        var component = installedStorage(source, snapshot);
        if (component == null) return new FluxUpgrade.Detachment(ItemStack.EMPTY, WorkshopOperation.Status.READY);
        var returned = withCharge(source, component, 0);
        return returned.isEmpty() ? FluxUpgrade.Detachment.blocked(WorkshopOperation.Status.FLUX_SOURCE_UNKNOWN)
                : new FluxUpgrade.Detachment(returned, WorkshopOperation.Status.READY);
    }

    private static ItemStack withCharge(ItemStack source, ResourceLocation storageComponent, int charge) {
        if (source.isEmpty() || storageComponent == null) return ItemStack.EMPTY;
        var component = BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(storageComponent).orElse(null);
        var energy = source.getCapability(Capabilities.EnergyStorage.ITEM);
        if (component == null || energy == null || charge > energy.getMaxEnergyStored()) return ItemStack.EMPTY;
        if (energy.getEnergyStored() == charge) return source.copy();
        // Data-driven access is limited to a registered long component observed through the actual FE capability.
        var original = source.get(component);
        if (original != null && (!(original instanceof Long current) || current != energy.getEnergyStored())) {
            return ItemStack.EMPTY;
        }
        try {
            var updated = source.copy();
            setLong(updated, component, charge);
            var current = updated.getCapability(Capabilities.EnergyStorage.ITEM);
            return current != null && current.getEnergyStored() == charge ? updated : ItemStack.EMPTY;
        } catch (IllegalArgumentException | ClassCastException invalidComponent) {
            return ItemStack.EMPTY;
        }
    }

    @SuppressWarnings("unchecked")
    private static void setLong(ItemStack stack, DataComponentType<?> component, long value) {
        stack.set((DataComponentType<Long>) component, value);
    }
}
