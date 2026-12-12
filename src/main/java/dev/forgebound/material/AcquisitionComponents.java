package dev.forgebound.material;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds the groups of recipe outputs that can depend on each other. */
final class AcquisitionComponents {
    private AcquisitionComponents() {}

    static Map<AcquisitionResource, Integer> cyclic(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> recipes) {
        var dependencies = new HashMap<AcquisitionResource, Set<AcquisitionResource>>();
        var consumers = new HashMap<AcquisitionResource, Set<AcquisitionResource>>();
        recipes.forEach((output, routes) -> {
            var inputs = new HashSet<AcquisitionResource>();
            for (var route : routes) for (var input : route.inputs()) {
                for (var resource : input.resources()) {
                    if (recipes.containsKey(resource) && inputs.add(resource)) {
                        consumers.computeIfAbsent(resource, ignored -> new HashSet<>()).add(output);
                    }
                }
            }
            dependencies.put(output, inputs);
        });

        // Finish a traversal before reversing the edges, so each reverse walk finds one component.
        var order = finishingOrder(dependencies);
        var assigned = new HashSet<AcquisitionResource>();
        var cyclic = new HashMap<AcquisitionResource, Integer>();
        var pending = new ArrayDeque<AcquisitionResource>();
        int component = 0;
        for (var output : order.reversed()) {
            if (!assigned.add(output)) continue;
            var members = new ArrayList<AcquisitionResource>();
            pending.push(output);
            while (!pending.isEmpty()) {
                var current = pending.pop();
                members.add(current);
                for (var consumer : consumers.getOrDefault(current, Set.of())) {
                    if (assigned.add(consumer)) pending.push(consumer);
                }
            }
            if (members.size() == 1 && !dependencies.get(output).contains(output)) continue;
            for (var member : members) cyclic.put(member, component);
            component++;
        }
        return Map.copyOf(cyclic);
    }

    private record Visit(AcquisitionResource resource, Iterator<AcquisitionResource> dependencies) {}

    private static List<AcquisitionResource> finishingOrder(Map<AcquisitionResource, Set<AcquisitionResource>> dependencies) {
        var visited = new HashSet<AcquisitionResource>();
        var order = new ArrayList<AcquisitionResource>();
        var pending = new ArrayDeque<Visit>();
        for (var resource : dependencies.keySet()) {
            if (!visited.add(resource)) continue;
            pending.push(new Visit(resource, dependencies.get(resource).iterator()));
            while (!pending.isEmpty()) {
                var visit = pending.peek();
                if (visit.dependencies().hasNext()) {
                    var next = visit.dependencies().next();
                    if (visited.add(next)) pending.push(new Visit(next, dependencies.get(next).iterator()));
                } else {
                    order.add(pending.pop().resource());
                }
            }
        }
        return order;
    }
}
