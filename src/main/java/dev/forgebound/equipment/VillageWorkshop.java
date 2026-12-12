package dev.forgebound.equipment;

import com.mojang.datafixers.util.Pair;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

import java.util.ArrayList;
import java.util.HashSet;

public final class VillageWorkshop {
    private static final ResourceKey<StructureTemplatePool> WORKSHOP = ResourceKey.create(Registries.TEMPLATE_POOL, EquipmentContent.id("village/workshop"));
    private static final TagKey<StructureTemplatePool> HOUSES = TagKey.create(Registries.TEMPLATE_POOL, EquipmentContent.id("village_workshop_houses"));
    private static final ResourceLocation PATTERNS = EquipmentContent.id("chests/village_workshop_patterns");
    private static final ResourceLocation PARTS = EquipmentContent.id("chests/village_workshop_parts");

    private VillageWorkshop() {}

    static boolean classicLoot(ResourceLocation id) { return id.equals(PATTERNS) || id.equals(PARTS); }

    public static void install(ServerAboutToStartEvent event) {
        var pools = event.getServer().registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        var source = pools.get(WORKSHOP);
        if (source != null) pools.getTag(HOUSES).ifPresent(targets -> targets.forEach(holder -> append(holder.value(), source)));
    }

    private static void append(StructureTemplatePool target, StructureTemplatePool source) {
        if (target == source || target.size() == 0 || source.size() == 0) return;
        var existing = new HashSet<ResourceLocation>();
        for (var entry : target.rawTemplates) {
            if (entry.getFirst() instanceof SinglePoolElement single) single.template.left().ifPresent(existing::add);
        }
        var combined = new ArrayList<Pair<StructurePoolElement,Integer>>(target.rawTemplates);
        for (var entry : source.rawTemplates) {
            var element = entry.getFirst();
            if (!(element instanceof SinglePoolElement single) || single.template.left().isEmpty()
                    || !existing.add(single.template.left().orElseThrow())) continue;
            combined.add(entry);
            for (int i = 0; i < entry.getSecond(); i++) target.templates.add(element);
        }
        if (combined.size() != target.rawTemplates.size()) {
            target.rawTemplates = combined;
            target.maxSize = Integer.MIN_VALUE;
        }
    }
}
