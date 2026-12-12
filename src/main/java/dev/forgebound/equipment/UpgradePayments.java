package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.TreeMap;

/** Records the slots actually paid for each installed level. Older levels have no receipt. */
final class UpgradePayments {
    static final Codec<Map<ResourceLocation,List<Integer>>> CODEC =
            Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(-32,32).listOf(1,64)).xmap(Map::copyOf,Map::copyOf);
    static final Codec<Map<String,Integer>> CLASSIC_CODEC =
            Codec.unboundedMap(Codec.STRING,Codec.intRange(1,Integer.MAX_VALUE)).xmap(Map::copyOf,Map::copyOf);

    private UpgradePayments() {}

    private static Map<ResourceLocation,List<Integer>> get(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.UPGRADE_PAYMENTS.get(),Map.of());
    }

    static OptionalInt last(ItemStack stack,ResourceLocation id) {
        var costs = get(stack).getOrDefault(id,List.of());
        return costs.isEmpty() ? OptionalInt.empty() : OptionalInt.of(costs.getLast());
    }

    static void record(ItemStack stack,ResourceLocation id,int cost) {
        var payments = new TreeMap<>(get(stack));
        var costs = new ArrayList<>(payments.getOrDefault(id,List.of()));
        costs.add(cost);
        payments.put(id,List.copyOf(costs));
        write(stack,payments);
    }

    static void replace(ItemStack stack,ResourceLocation id,Collection<ResourceLocation> previous) {
        var payments = new TreeMap<>(get(stack));
        OptionalInt receipt = OptionalInt.empty();
        for (var retired : previous) {
            var costs = payments.remove(retired);
            if (receipt.isEmpty() && costs != null && !costs.isEmpty()) receipt = OptionalInt.of(costs.getLast());
        }
        if (receipt.isPresent()) payments.put(id,List.of(receipt.getAsInt()));
        write(stack,payments);
    }

    static void removeLevel(ItemStack stack,ResourceLocation id) {
        var payments = new TreeMap<>(get(stack));
        var costs = payments.getOrDefault(id,List.of());
        if (costs.size() <= 1) payments.remove(id);
        else payments.put(id,List.copyOf(costs.subList(0,costs.size()-1)));
        write(stack,payments);
    }

    static boolean swapRanks(ItemStack stack,ResourceLocation id,int first,int last) {
        var payments = new TreeMap<>(get(stack));
        var current = payments.getOrDefault(id,List.of());
        if (first < 1 || last > current.size()) return false;
        var reordered = new ArrayList<>(current);
        java.util.Collections.swap(reordered,first-1,last-1);
        payments.put(id,List.copyOf(reordered));
        write(stack,payments);
        return true;
    }

    static boolean hasClassicLevel(ItemStack stack,String id) {
        return stack.getOrDefault(EquipmentContent.CLASSIC_UPGRADE_PAYMENTS.get(),Map.of()).containsKey(id);
    }

    static void changeClassicLevels(ItemStack stack,String id,int change) {
        var type = EquipmentContent.CLASSIC_UPGRADE_PAYMENTS.get();
        var levels = new TreeMap<>(stack.getOrDefault(type,Map.of()));
        int count = levels.getOrDefault(id,0)+change;
        if (count <= 0) levels.remove(id);
        else levels.put(id,count);
        if (levels.isEmpty()) stack.remove(type);
        else stack.set(type,Map.copyOf(levels));
    }

    private static void write(ItemStack stack,Map<ResourceLocation,List<Integer>> payments) {
        var component = EquipmentContent.UPGRADE_PAYMENTS.get();
        if (payments.isEmpty()) stack.remove(component);
        else stack.set(component,Map.copyOf(payments));
    }
}
