package dev.forgebound.material;

import dev.forgebound.material.AcquisitionBalance.Cycle;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.forgebound.material.AcquisitionBalance.Search.MAX_DEPTH;

/**
 * Minimum possible work at each remaining search depth. The direct-input layer
 * contains only known suppliers. Each successive layer allows one more process.
 * Ignoring exclusions (or granting a separate installation for free) can only
 * lower a cost. A conversion loop without an independent input stays unreachable.
 */
final class AcquisitionWorkBounds {
    private static final double UNKNOWN = Double.POSITIVE_INFINITY;
    private final Map<AcquisitionResource,double[]> stock = new HashMap<>();
    private final Map<AcquisitionRecipes.Route,double[]> lanes = new IdentityHashMap<>();
    private final Map<AcquisitionResource,BitSet[]> reachable = new HashMap<>();
    private final Map<AcquisitionRecipes.Route,List<AcquisitionRecipes.Input>> order = new IdentityHashMap<>();
    private final Set<AcquisitionResource> installations = new HashSet<>();

    AcquisitionWorkBounds(Map<AcquisitionResource,List<AcquisitionRecipes.Route>> recipes,
                          Map<AcquisitionResource,AcquisitionBalance.Price> authoritative,
                          Map<AcquisitionResource,Integer> fallback,
                          Map<AcquisitionResource,Cycle> cycles) {
        authoritative.forEach((id,price) -> {
            var values = new double[MAX_DEPTH+2];
            Arrays.fill(values,price.costPerProduct());
            stock.put(id,values);
        });
        fallback.forEach((id,tier) -> stock.computeIfAbsent(id,unused -> initial(1)));
        recipes.forEach((item,routes) -> {
            stock.computeIfAbsent(item,unused -> initial(UNKNOWN));
            if (cycles.containsKey(item)) reachable.put(item,new BitSet[MAX_DEPTH]);
            for (var route : routes) {
                lanes.computeIfAbsent(route,unused -> new double[MAX_DEPTH+1]);
                if (route.inputs().size()>1 && route.inputs().stream().anyMatch(AcquisitionRecipes.Input::retained))
                    order.put(route,route.inputs().stream().sorted(Comparator.comparing(AcquisitionRecipes.Input::retained).reversed()).toList());
                if (item.kind()==AcquisitionResource.Kind.ITEM && route.machine()
                        && route.inputs().stream().anyMatch(AcquisitionRecipes.Input::retained)) installations.add(item);
            }
        });
        for (int depth=0;depth<=MAX_DEPTH;depth++) buildLayer(recipes,cycles,depth);
    }

    private static double[] initial(double cost) {
        var values = new double[MAX_DEPTH+2];
        Arrays.fill(values,cost);
        values[0] = UNKNOWN;
        return values;
    }

    private void buildLayer(Map<AcquisitionResource,List<AcquisitionRecipes.Route>> recipes,
                            Map<AcquisitionResource,Cycle> cycles,int depth) {
        for (var entry : recipes.entrySet()) {
            var resource = entry.getKey();
            var cycle = cycles.get(resource);
            var prices = stock.get(resource);
            BitSet nearby = null;
            if (cycle!=null && depth>0 && depth<MAX_DEPTH) {
                nearby = new BitSet();
                reachable.get(resource)[depth] = nearby;
            }
            for (var route : entry.getValue()) {
                double work = route.operationUnits();
                for (var input : route.inputs()) {
                    double minimum = UNKNOWN;
                    for (var choice : input.resources()) {
                        double cost = lower(choice,depth);
                        if ((input.retained() || installations.contains(choice))
                                && !sameComponent(cycle,cycles.get(choice))) cost=0;
                        minimum = Math.min(minimum,cost);
                    }
                    if (minimum==UNKNOWN) {
                        work = UNKNOWN;
                        break;
                    }
                    if (!input.retained() && !input.distinct()) work+=minimum*input.expectedCount();
                }
                double bound = work / route.expectedProducts();
                lanes.get(route)[depth] = bound;
                prices[depth+1] = Math.min(prices[depth+1],bound);
                if (nearby==null || bound==UNKNOWN) continue;
                for (var input : route.inputs()) for (var choice : input.resources()) {
                    var child = cycles.get(choice);
                    if (!sameComponent(cycle,child) || lower(choice,depth)==UNKNOWN) continue;
                    nearby.set(child.index());
                    if (depth>1) nearby.or(reachable.get(choice)[depth-1]);
                }
            }
        }
    }

    // Retained tools are gates. Checking them first avoids exploring a full set of
    // alternative inputs if the installation itself is blocked by an ancestor.
    List<AcquisitionRecipes.Input> inputs(AcquisitionRecipes.Route route) {
        return order.getOrDefault(route,route.inputs());
    }

    BitSet reachable(AcquisitionResource resource,int depth) { return reachable.get(resource)[depth]; }

    double minimum(AcquisitionRecipes.Route route,int depth) { return lanes.get(route)[depth]; }

    static boolean sameComponent(Cycle a,Cycle b) {
        return a!=null && b!=null && a.component()==b.component();
    }

    // Array zero is direct supply. At depth d the cost of a dependency comes
    // from array d and the new product is written to d + 1.
    double lower(AcquisitionResource resource,int inputDepth) {
        var costs = stock.get(resource);
        return costs==null ? UNKNOWN : costs[inputDepth];
    }
}
