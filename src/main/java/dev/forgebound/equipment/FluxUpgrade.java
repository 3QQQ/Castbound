package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;

import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** The Classic Flux upgrade, using NeoForge item energy storage in place of CoFH's RF interface. */
record FluxUpgrade(int capacity, int charge, int batteryCapacity, long overflow) {
    private static final int MAX_RESTORE_TRANSFERS = 256;

    record Detachment(ItemStack cell,WorkshopOperation.Status status) {
        static Detachment blocked(WorkshopOperation.Status status) { return new Detachment(ItemStack.EMPTY,status); }
    }

    private FluxUpgrade(int capacity,int charge) { this(capacity,charge,capacity,0); }
    static final Codec<FluxUpgrade> CODEC = RecordCodecBuilder.<FluxUpgrade>create(instance -> instance.group(
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("capacity").forGetter(FluxUpgrade::capacity),
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("charge").forGetter(FluxUpgrade::charge),
            Codec.intRange(0,Integer.MAX_VALUE).optionalFieldOf("battery_capacity").forGetter(value ->
                    value.batteryCapacity == value.capacity ? Optional.empty() : Optional.of(value.batteryCapacity)),
            Codec.LONG.optionalFieldOf("overflow",0L).forGetter(FluxUpgrade::overflow)
    ).apply(instance,(capacity,charge,base,overflow)->new FluxUpgrade(capacity,charge,base.orElse(capacity),overflow)))
            .validate(value -> value.charge <= value.capacity && value.batteryCapacity <= value.capacity
                    && value.overflow >= 0 && value.overflow <= Long.MAX_VALUE - value.charge
                    && (value.overflow == 0 ? value.capacity > 0 : value.charge == value.capacity)
                    ? DataResult.success(value) : DataResult.error(() -> "Invalid flux capacity or retained energy"));
    static final StreamCodec<ByteBuf, FluxUpgrade> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, FluxUpgrade::capacity, ByteBufCodecs.VAR_INT, FluxUpgrade::charge,
            ByteBufCodecs.VAR_INT, FluxUpgrade::batteryCapacity, ByteBufCodecs.VAR_LONG, FluxUpgrade::overflow, FluxUpgrade::new);

    static boolean hasBattery(ItemStack stack) {
        var flux = stack.get(EquipmentContent.FLUX_UPGRADE.get());
        return flux != null && flux.batteryCapacity > 0;
    }

    static FluxUpgrade fromBattery(ItemStack stack) {
        if (stack.getItem() instanceof ModularEquipment) return null;
        var storage = stack.copyWithCount(1).getCapability(Capabilities.EnergyStorage.ITEM);
        if (storage == null || storage.getMaxEnergyStored() <= 0) {
            return null;
        }
        int capacity = storage.getMaxEnergyStored();
        return new FluxUpgrade(capacity, Math.clamp(storage.getEnergyStored(), 0, capacity));
    }

    void installBattery(ItemStack stack, MaterialTraits rules) {
        var old = stack.get(EquipmentContent.FLUX_UPGRADE.get());
        long available = old == null ? charge : old.totalCharge() + charge;
        resize(stack,rules,EquipmentContent.traitParts(stack),batteryCapacity,available);
    }

    static void recordBattery(ServerLevel level,ItemStack gear,ItemStack battery) {
        var source = battery.copyWithCount(1);
        gear.set(EquipmentContent.FLUX_CELL.get(),MountedFluxCell.snapshot(level,source,MountedFluxCell.configuredStorage(source)));
    }

    static Detachment detachBattery(ServerLevel level,MaterialTraits rules,ItemStack gear) {
        var flux = gear.get(EquipmentContent.FLUX_UPGRADE.get());
        var source = gear.get(EquipmentContent.FLUX_CELL.get());
        if (flux == null || flux.batteryCapacity == 0 || source == null)
            return Detachment.blocked(WorkshopOperation.Status.FLUX_SOURCE_UNKNOWN);
        var cell = MountedFluxCell.load(level, source);
        if (cell.getCount()!=1) return Detachment.blocked(WorkshopOperation.Status.FLUX_SOURCE_UNKNOWN);
        var storage = cell.getCapability(Capabilities.EnergyStorage.ITEM);
        if (storage == null || storage.getMaxEnergyStored()<=0)
            return Detachment.blocked(WorkshopOperation.Status.FLUX_SOURCE_UNKNOWN);

        var parts = EquipmentContent.traitParts(gear);
        long stored = flux.totalCharge();
        int transfer = (int) Math.min(stored,storage.getMaxEnergyStored());
        long remaining = stored-transfer;
        if (remaining > effectiveCapacity(gear,rules,parts,0))
            return Detachment.blocked(WorkshopOperation.Status.FLUX_CHARGE_RETURN);
        if (!restoreCharge(storage,transfer)) cell = MountedFluxCell.restore(MountedFluxCell.load(level,source),source,transfer);
        var copiedStorage = cell.copy().getCapability(Capabilities.EnergyStorage.ITEM);
        if (copiedStorage == null || copiedStorage.getEnergyStored()!=transfer)
            return Detachment.blocked(WorkshopOperation.Status.FLUX_CHARGE_RETURN);

        resize(gear,rules,parts,0,remaining);
        gear.remove(EquipmentContent.FLUX_CELL.get());
        return new Detachment(cell,WorkshopOperation.Status.READY);
    }

    private static boolean restoreCharge(IEnergyStorage storage,int target) {
        int charge = storage.getEnergyStored();
        if (charge < 0) return false;
        // Some item capabilities limit each transfer. Keep workbench previews bounded.
        for (int step=0;charge!=target && step<MAX_RESTORE_TRANSFERS;step++) {
            if (charge > target) storage.extractEnergy(charge-target,false);
            else storage.receiveEnergy(target-charge,false);
            int actual = storage.getEnergyStored();
            if (charge > target ? actual < target || actual >= charge : actual > target || actual <= charge) return false;
            charge = actual;
        }
        return charge == target;
    }

    static boolean refresh(ItemStack stack, MaterialTraits rules, List<ForgeboundApi.Part> parts) {
        var old = stack.get(EquipmentContent.FLUX_UPGRADE.get());
        return resize(stack,rules,parts,old == null ? 0 : old.batteryCapacity,old == null ? 0 : old.totalCharge());
    }

    private static boolean resize(ItemStack stack, MaterialTraits rules, List<ForgeboundApi.Part> parts, int battery, long charge) {
        var type = EquipmentContent.FLUX_UPGRADE.get();
        int max = effectiveCapacity(stack,rules,parts,battery);
        if (max == 0 && charge == 0) return stack.remove(type) != null;
        var next = fromStored(max,battery,charge);
        if (next.equals(stack.get(type))) return false;
        stack.set(type,next);
        return true;
    }

    private static int effectiveCapacity(ItemStack stack,MaterialTraits rules,List<ForgeboundApi.Part> parts,int battery) {
        var kind = EquipmentContent.gearKind(stack);
        long reserve = 0;
        double rate = 0;
        if (kind != null && !kind.isPlateArmor() && !kind.hasReserve()) {
            for (var entry : TraitUpgrades.combine(rules, stack, rules.resolve(parts), false).entrySet()) {
                var action = rules.action(entry.getKey()).orElse(null);
                if (action == null) continue;
                int rank = Math.min(entry.getValue(),action.levelCap());
                if (action.kind() == TraitAction.Kind.ENERGY_CAPACITY) rate += action.energyCapacityBoost(rank,
                        EquipmentActions.actionStat(rules,stack,parts,entry.getKey(),action.scope().amountStat()));
                if (action.kind() == TraitAction.Kind.ENERGY_RESERVE) reserve += action.energyReserve(rank,
                        EquipmentActions.actionStat(rules,stack,parts,entry.getKey(),action.reserve().capacityStat()));
            }
        }
        return Math.clamp(Math.round((battery+reserve)*(1+Math.min(rate,8))),0,Integer.MAX_VALUE);
    }

    long totalCharge() { return charge + overflow; }

    private static FluxUpgrade fromStored(int capacity,int battery,long stored) {
        int usable = (int) Math.min(stored,capacity);
        return new FluxUpgrade(capacity,usable,battery,stored-usable);
    }

    private FluxUpgrade withCharge(int charge) { return fromStored(capacity,batteryCapacity,charge+overflow); }

    static boolean spendForEffect(ItemStack stack,int cost,BooleanSupplier effect) {
        var type = EquipmentContent.FLUX_UPGRADE.get();
        var flux = stack.get(type);
        if (cost <= 0 || flux == null || flux.charge < cost) return false;
        stack.set(type,flux.withCharge(flux.charge-cost));
        boolean applied = false;
        try {
            applied = effect.getAsBoolean();
            return applied;
        } finally {
            if (!applied && !stack.isEmpty()) {
                var current = stack.get(type);
                var refund = current == null ? fromStored(0,0,cost)
                        : fromStored(current.capacity,current.batteryCapacity,Math.addExact(current.totalCharge(),cost));
                stack.set(type,refund);
            }
        }
    }

    static boolean payWear(ServerLevel level, ItemStack stack, LivingEntity holder, ToolKind kind, int damage) {
        return payWear(level, stack, holder, kind, damage, false);
    }

    static boolean canPowerHit(ItemStack stack, ServerPlayer holder) {
        return EquipmentContent.isWorkingGear(stack)
                && payWear(holder.serverLevel(), stack, holder, EquipmentContent.gearKind(stack), 1, true);
    }

    private static boolean payWear(ServerLevel level, ItemStack stack, LivingEntity holder, ToolKind kind, int damage, boolean simulate) {
        var flux = stack.get(EquipmentContent.FLUX_UPGRADE.get());
        if (flux == null) {
            return false;
        }
        var tool = stack.get(DataComponents.TOOL);
        if (tool == null) {
            return false;
        }
        float speed = tool.rules().stream().flatMap(rule -> rule.speed().stream())
                .findFirst().orElse(tool.defaultMiningSpeed());
        int cost = wearCost(speed, kind.miningSpeedFactor(), damage, efficiency(level, stack));
        if (cost > flux.capacity) return false;
        int available = flux.charge;
        if (available < cost && flux.batteryCapacity > 0) {
            int room = (int)Math.min(Integer.MAX_VALUE - available, (long)flux.capacity - available + cost);
            available += MountedFluxCell.draw(level, stack, cost - available, room, simulate);
        }
        if (holder instanceof ServerPlayer player && available < flux.capacity) {
            for (int slot = 0; slot < 9 && available < flux.capacity; slot++) {
                var source = player.getInventory().getItem(slot);
                if (source.getItem() instanceof ModularToolItem) {
                    continue;
                }
                var storage = source.getCapability(Capabilities.EnergyStorage.ITEM);
                if (storage != null && storage.canExtract()) {
                    int requested = flux.capacity - available;
                    available += Math.clamp(storage.extractEnergy(requested, simulate), 0, requested);
                }
            }
        }
        boolean paid = available >= cost;
        int left = paid ? available - cost : available;
        if (!simulate && left != flux.charge) {
            stack.set(EquipmentContent.FLUX_UPGRADE.get(), flux.withCharge(left));
        }
        return paid;
    }

    static double efficiency(ServerLevel level, ItemStack stack) {
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        return efficiency(rules,EquipmentContent.traitParts(stack));
    }

    static double efficiency(MaterialTraits rules,List<ForgeboundApi.Part> parts) {
        return parts.isEmpty() ? 1 : rules.modelStat(parts.getFirst(),StockTraits.ACTION_MODEL,"energy_efficiency").orElse(1);
    }

    static int pulseCost(TraitAction rule,int rank,double efficiency) {
        return scaledCost((double)rule.combat().energy()*rank,efficiency);
    }

    static int wearCost(float speed, double toolFactor, int damage, double efficiency) {
        int base = Math.max(1, (int) (speed / toolFactor * 6.0F * 2.8F));
        return scaledCost((double) base * damage, efficiency);
    }

    static int scaledCost(double base, double efficiency) {
        return (int) Math.clamp(Math.ceil(base / Math.clamp(efficiency, 0.25, 4)), 1, Integer.MAX_VALUE);
    }


    static IEnergyStorage storage(ItemStack stack) {
        var flux = stack.get(EquipmentContent.FLUX_UPGRADE.get());
        return flux != null && flux.capacity > 0 ? new Storage(stack) : null;
    }

    private record Storage(ItemStack stack) implements IEnergyStorage {
        @Override
        public int receiveEnergy(int limit, boolean simulate) {
            var flux = stack.get(EquipmentContent.FLUX_UPGRADE.get());
            if (flux == null || limit <= 0) {
                return 0;
            }
            int amount = Math.min(limit, flux.capacity - flux.charge);
            if (!simulate && amount > 0) {
                stack.set(EquipmentContent.FLUX_UPGRADE.get(), flux.withCharge(flux.charge + amount));
            }
            return amount;
        }

        @Override
        public int extractEnergy(int limit, boolean simulate) {
            var flux = stack.get(EquipmentContent.FLUX_UPGRADE.get());
            if (flux == null || limit <= 0) {
                return 0;
            }
            int amount = Math.min(limit, flux.charge);
            if (!simulate && amount > 0) {
                stack.set(EquipmentContent.FLUX_UPGRADE.get(), flux.withCharge(flux.charge - amount));
            }
            return amount;
        }

        @Override
        public int getEnergyStored() {
            var flux = stack.get(EquipmentContent.FLUX_UPGRADE.get());
            return flux == null ? 0 : flux.charge;
        }

        @Override
        public int getMaxEnergyStored() {
            var flux = stack.get(EquipmentContent.FLUX_UPGRADE.get());
            return flux == null ? 0 : flux.capacity;
        }

        @Override
        public boolean canExtract() {
            return getMaxEnergyStored() > 0;
        }

        @Override
        public boolean canReceive() {
            return getMaxEnergyStored() > 0;
        }
    }
}
