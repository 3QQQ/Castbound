package dev.forgebound.equipment;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Uses the actual assembly slot rules to find contexts in which a loose part may contribute traits. */
final class PartUseIndex {
    private record Slot(ToolDefinition tool,int index) {}
    private final Map<ResourceLocation,List<Slot>> named = new HashMap<>();
    private final Map<ToolPartDefinition.Role,List<Slot>> byRole = new EnumMap<>(ToolPartDefinition.Role.class);

    PartUseIndex(Collection<ToolDefinition> tools) {
        for (var tool : tools) {
            var roles = tool.kind().roles();
            for (int index=0; index<roles.size(); index++) {
                var role = roles.get(index);
                var slot = new Slot(tool,index);
                var restricted = tool.namedParts(index,role);
                if (restricted.isPresent()) {
                    restricted.orElseThrow().forEach(id->named.computeIfAbsent(id,ignored->new ArrayList<>()).add(slot));
                } else byRole.computeIfAbsent(role,ignored->new ArrayList<>()).add(slot);
            }
        }
    }

    Map<ToolKind,Set<Integer>> slots(ResourceLocation id,ToolPartDefinition part) {
        var result = new EnumMap<ToolKind,Set<Integer>>(ToolKind.class);
        add(result,named.getOrDefault(id,List.of()),id,part);
        add(result,byRole.getOrDefault(part.role(),List.of()),id,part);
        return result;
    }

    private static void add(Map<ToolKind,Set<Integer>> result,List<Slot> candidates,ResourceLocation id,ToolPartDefinition part) {
        for (var slot : candidates) {
            if (!slot.tool().acceptsPart(id,part,slot.index())) continue;
            result.computeIfAbsent(slot.tool().kind(),ignored->new HashSet<>()).add(slot.index());
        }
    }
}
