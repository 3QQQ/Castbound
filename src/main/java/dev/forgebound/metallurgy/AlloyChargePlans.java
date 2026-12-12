package dev.forgebound.metallurgy;

import dev.forgebound.equipment.EffectiveRecipeCatalog;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Resolves whole items whose live melt yields can supply one exact alloy batch. */
public final class AlloyChargePlans {
    private record Liquid(Fluid fluid,DataComponentPatch components) {
        static Liquid of(FluidStack stack) { return new Liquid(stack.getFluid(),stack.getComponentsPatch()); }
    }
    private record Stock(Item item,DataComponentPatch components) {}
    private record Yield(int volume,List<ItemStack> items) {}
    private record Search(int volume,int slots,int first) {}
    public record Charge(int batches,List<List<ItemStack>> items) {}

    private final Map<Liquid,List<Yield>> yields = new HashMap<>();

    AlloyChargePlans(List<EffectiveRecipeCatalog.Entry> entries) {
        var liquids = new HashSet<Liquid>();
        for (var entry : entries) {
            if (entry.holder().value() instanceof AlloyRecipe alloy) alloy.inputs().forEach(stack -> liquids.add(Liquid.of(stack)));
        }
        var found = new HashMap<Liquid,Map<Integer,List<ItemStack>>>();
        var examined = new HashSet<Stock>();
        for (var entry : entries) {
            if (!(entry.holder().value() instanceof MeltingRecipe candidate) || !MetallurgyContent.canHeatInFoundry(candidate.temperature())) continue;
            var key=Liquid.of(candidate.fluid());
            if (!liquids.contains(key)) continue;
            for (var item : entry.inputs()) {
                if (EquipmentContent.partId(item)!=null || EquipmentContent.gearKind(item)!=null) continue;
                if (!examined.add(new Stock(item.getItem(),item.getComponentsPatch()))) continue;
                found.computeIfAbsent(key,ignored -> new HashMap<>())
                        .computeIfAbsent(candidate.fluid().getAmount(),ignored -> new ArrayList<>()).add(item.copyWithCount(1));
            }
        }
        found.forEach((liquid,volumes) -> yields.put(liquid,volumes.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.reverseOrder()))
                .map(entry -> new Yield(entry.getKey(),List.copyOf(entry.getValue()))).toList()));
    }

    /** Smaller fluid recipes can require several batches before the whole-item input amounts line up. */
    public Optional<Charge> charge(AlloyRecipe alloy,int availableSlots) {
        long step = 1;
        long maximum = Integer.MAX_VALUE/alloy.result().getAmount();
        for (var liquid : alloy.inputs()) {
            var available = yields.get(Liquid.of(liquid));
            if (available == null) return Optional.empty();
            int perBatch = liquid.getAmount();
            maximum = Math.min(maximum,Math.min(Integer.MAX_VALUE,(long)availableSlots*available.getFirst().volume())/perBatch);
            long unit = 0;
            for (var yield : available) unit = gcd(unit,yield.volume());
            long multiple = unit/gcd(unit,perBatch);
            step = step/gcd(step,multiple)*multiple;
            if (step>maximum) return Optional.empty();
        }
        for (long batches=step;batches<=maximum;batches+=step) {
            var items = chargeItems(alloy,availableSlots,(int)batches);
            if (!items.isEmpty()) return Optional.of(new Charge((int)batches,items));
        }
        return Optional.empty();
    }

    private List<List<ItemStack>> chargeItems(AlloyRecipe alloy,int availableSlots,int batches) {
        var exact = new ArrayList<List<ItemStack>>();
        for (var liquid : alloy.inputs()) {
            var available = yields.get(Liquid.of(liquid));
            var result = exact(liquid.getAmount()*batches,availableSlots-exact.size(),available);
            if (result.isEmpty()) return List.of();
            exact.addAll(result);
        }
        return List.copyOf(exact);
    }

    private static long gcd(long first,long second) {
        while (second != 0) {
            long remainder = first%second;
            first = second;
            second = remainder;
        }
        return first;
    }

    private static List<List<ItemStack>> exact(int volume,int slots,List<Yield> available) {
        var result = new ArrayList<List<ItemStack>>();
        var searched = new HashSet<Search>();
        int minimum = Math.ceilDiv(volume,available.getFirst().volume());
        for (int count=minimum;count<=slots;count++) {
            if (find(volume,count,0,available,searched,result)) return result;
        }
        return List.of();
    }

    private static boolean find(int volume,int slots,int first,List<Yield> available,Set<Search> searched,List<List<ItemStack>> result) {
        if (slots==0 || volume<=0) return slots==0 && volume==0;
        if ((long)slots*available.getLast().volume()>volume || !searched.add(new Search(volume,slots,first))) return false;
        for (int index=first;index<available.size();index++) {
            var next = available.get(index);
            if (next.volume()>volume) continue;
            if ((long)slots*next.volume()<volume) break;
            result.add(next.items());
            if (find(volume-next.volume(),slots-1,index,available,searched,result)) return true;
            result.removeLast();
        }
        return false;
    }
}
