package dev.forgebound.equipment;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;

/** Each focused slot remembers its grant level and the exact upgrade level using it. */
final class FocusedUpgradeSlots {
    record Address(ResourceLocation upgrade,int rank) {}

    record Usage(int total,int occupied) {
        static final Usage EMPTY = new Usage(0,0);
    }

    private record Claim(ResourceLocation upgrade,int rank) {
        static final Codec<Claim> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("upgrade").forGetter(Claim::upgrade),
                Codec.intRange(1,64).fieldOf("rank").forGetter(Claim::rank)
        ).apply(fields,Claim::new));
    }

    private record Slot(TraitUpgradeDefinition.SlotKind kind,Optional<Claim> claim) {
        static final Codec<Slot> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                StringRepresentable.fromEnum(TraitUpgradeDefinition.SlotKind::values).fieldOf("kind").forGetter(Slot::kind),
                Claim.CODEC.optionalFieldOf("claim").forGetter(Slot::claim)
        ).apply(fields,Slot::new));
    }

    record Grant(int rank,Slot slot) {
        static final Codec<Grant> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(1,64).fieldOf("rank").forGetter(Grant::rank),
                Slot.CODEC.fieldOf("slot").forGetter(Grant::slot)
        ).apply(fields,Grant::new));
    }

    // A single level-one slot keeps the format already stored on existing equipment.
    private static final Codec<List<Grant>> GRANTS_CODEC =
            Codec.either(Slot.CODEC,Grant.CODEC.listOf(1,64)).xmap(
                    stored -> stored.map(slot -> List.of(new Grant(1,slot)),List::copyOf),
                    grants -> grants.size() == 1 && grants.getFirst().rank() == 1
                            ? Either.left(grants.getFirst().slot()) : Either.right(grants))
                    .validate(grants -> grants.stream().map(Grant::rank).distinct().count() == grants.size()
                            ? DataResult.success(grants) : DataResult.error(() -> "Duplicate focused slot grant level"));

    static final Codec<Map<ResourceLocation,List<Grant>>> CODEC =
            Codec.unboundedMap(ResourceLocation.CODEC,GRANTS_CODEC).xmap(Map::copyOf,Map::copyOf);

    private FocusedUpgradeSlots() {}

    private static Map<ResourceLocation,List<Grant>> get(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.FOCUSED_UPGRADE_SLOTS.get(),Map.of());
    }

    static boolean occupied(ItemStack stack,ResourceLocation id) {
        return get(stack).getOrDefault(id,List.of()).stream().anyMatch(grant -> grant.slot().claim().isPresent());
    }

    static boolean occupied(ItemStack stack,ResourceLocation id,int rank) {
        return get(stack).getOrDefault(id,List.of()).stream()
                .anyMatch(grant -> grant.rank() == rank && grant.slot().claim().isPresent());
    }

    static boolean grants(ItemStack stack,ResourceLocation id,int rank) {
        return get(stack).getOrDefault(id,List.of()).stream().anyMatch(grant -> grant.rank() == rank);
    }

    static int lastFreeRank(ItemStack stack,ResourceLocation id) {
        return get(stack).getOrDefault(id,List.of()).stream().filter(grant -> grant.slot().claim().isEmpty())
                .mapToInt(Grant::rank).max().orElse(0);
    }

    static void swapRanks(ItemStack stack,ResourceLocation id,int first,int last) {
        var slots = new TreeMap<>(get(stack));
        slots.computeIfPresent(id,(source,granted) -> granted.stream().map(entry -> {
            int rank = entry.rank();
            if (rank == first) rank = last;
            else if (rank == last) rank = first;
            return new Grant(rank,entry.slot());
        }).sorted(Comparator.comparingInt(Grant::rank)).toList());
        write(stack,slots);
    }

    @Nullable
    static Address available(ItemStack stack,TraitUpgradeDefinition upgrade,Collection<ResourceLocation> retiring) {
        if (upgrade.usesFocusedSlot().isEmpty() || upgrade.slotCost() == 0) return null;
        var kind = upgrade.usesFocusedSlot().orElseThrow();
        for (var source : new TreeMap<>(get(stack)).entrySet()) {
            if (retiring.contains(source.getKey())) continue;
            var available = source.getValue().stream()
                    .filter(grant -> grant.slot().kind() == kind && grant.slot().claim()
                            .filter(claim -> claim.rank() != 1 || !retiring.contains(claim.upgrade())).isEmpty())
                    .min(Comparator.comparingInt(Grant::rank));
            if (available.isPresent()) return new Address(source.getKey(),available.get().rank());
        }
        return null;
    }

    static void install(ItemStack stack,ResourceLocation id,int rank,TraitUpgradeDefinition.SlotKind kind) {
        var slots = new TreeMap<>(get(stack));
        var granted = new ArrayList<>(slots.getOrDefault(id,List.of()));
        granted.add(new Grant(rank,new Slot(kind,Optional.empty())));
        slots.put(id,List.copyOf(granted));
        write(stack,slots);
    }

    static void claim(ItemStack stack,Address grant,ResourceLocation consumer,int rank) {
        var slots = new TreeMap<>(get(stack));
        slots.computeIfPresent(grant.upgrade(),(source,granted) -> granted.stream().map(entry -> entry.rank() == grant.rank()
                ? new Grant(entry.rank(),new Slot(entry.slot().kind(),Optional.of(new Claim(consumer,rank)))) : entry).toList());
        write(stack,slots);
    }

    static void replaceClaim(ItemStack stack,Collection<ResourceLocation> retired,ResourceLocation replacement) {
        if (get(stack).isEmpty()) return;
        var slots = new TreeMap<>(get(stack));
        changeClaims(slots,claim -> Optional.of(retired.contains(claim.upgrade()) ? new Claim(replacement,claim.rank()) : claim));
        write(stack,slots);
    }

    static void removeLevel(ItemStack stack,ResourceLocation id,int rank) {
        if (get(stack).isEmpty()) return;
        var slots = new TreeMap<>(get(stack));
        slots.computeIfPresent(id,(source,granted) -> {
            var kept = granted.stream().filter(entry -> entry.rank() != rank).toList();
            return kept.isEmpty() ? null : kept;
        });
        var removed = new Claim(id,rank);
        changeClaims(slots,claim -> removed.equals(claim) ? Optional.empty() : Optional.of(claim));
        write(stack,slots);
    }

    private static void changeClaims(Map<ResourceLocation,List<Grant>> slots,Function<Claim,Optional<Claim>> change) {
        slots.replaceAll((source,granted) -> granted.stream().map(entry -> {
            var slot = entry.slot();
            return new Grant(entry.rank(),new Slot(slot.kind(),slot.claim().flatMap(change)));
        }).toList());
    }

    static void append(ItemStack stack,List<Component> lines) {
        var counts = usage(stack);
        for (var kind : TraitUpgradeDefinition.SlotKind.values()) {
            var group = counts.get(kind);
            if (group != null) lines.add(Component.translatable("tooltip.forgebound.focused_slots",kind.displayName(),
                    group.total()-group.occupied(),group.total()));
        }
    }

    static Map<TraitUpgradeDefinition.SlotKind,Usage> usage(ItemStack stack) {
        var counts = new EnumMap<TraitUpgradeDefinition.SlotKind,Usage>(TraitUpgradeDefinition.SlotKind.class);
        for (var grants : get(stack).values()) {
            for (var grant : grants) {
                var slot = grant.slot();
                var current = counts.getOrDefault(slot.kind(),Usage.EMPTY);
                counts.put(slot.kind(),new Usage(current.total()+1,current.occupied()+(slot.claim().isPresent() ? 1 : 0)));
            }
        }
        return counts;
    }

    private static void write(ItemStack stack,Map<ResourceLocation,List<Grant>> values) {
        var type = EquipmentContent.FOCUSED_UPGRADE_SLOTS.get();
        if (values.isEmpty()) stack.remove(type);
        else stack.set(type,Map.copyOf(values));
    }
}
