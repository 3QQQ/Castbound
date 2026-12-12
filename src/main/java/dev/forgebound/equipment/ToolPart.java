package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialReload;
import net.minecraft.Util;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

record ToolPart(ResourceLocation id, ToolPartDefinition definition, boolean dataDefined, @Nullable CastCharge charge) {
    ToolPart(ResourceLocation id, ToolPartDefinition definition, boolean dataDefined) { this(id, definition, dataDefined, null); }

    ToolPartDefinition.Role role() {
        return definition.role();
    }

    ResourceLocation material() {
        return definition.material();
    }

    ResourceLocation model() {
        return definition.model();
    }

    @Nullable
    static ToolPartDefinition.Role roleOf(ItemStack stack) {
        if (stack.getItem() instanceof PickaxePartItem part) {
            return part.role();
        }
        return stack.getItem() instanceof DataToolPartItem part && stack.has(EquipmentContent.PART_DEFINITION.get())
                ? part.role() : null;
    }

    @Nullable
    static ToolPart fromInput(ResourceManager resources, ItemStack stack) {
        return fromInput(stack, id -> MaterialReload.part(resources, id));
    }

    private record Shaft(net.minecraft.tags.TagKey<net.minecraft.world.item.Item> stock, ResourceLocation part) {
        Shaft(String name, ResourceLocation part) {
            this(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, Forgebound.id("arrow_shafts/" + name)), part);
        }
    }
    private static final java.util.List<Shaft> SHAFTS = java.util.List.of(
            new Shaft("wood", Forgebound.id("oak_arrow_shaft")),
            new Shaft("bone", WorkshopDefaults.partId("rod",Forgebound.id("bone"))),
            new Shaft("reed", WorkshopDefaults.partId("rod",Forgebound.id("stock/reed_shaft"))),
            new Shaft("blaze", WorkshopDefaults.partId("rod",Forgebound.id("stock/blaze_shaft"))));

    private static ResourceLocation shaft(ItemStack stack) {
        ResourceLocation selected = null;
        for (var shaft : SHAFTS) if (stack.is(shaft.stock())) {
            if (selected != null) return null;
            selected = shaft.part();
        }
        return selected;
    }

    static java.util.List<ItemStack> arrowShaftInputs() {
        return SHAFTS.stream().flatMap(shaft -> BuiltInRegistries.ITEM.getTag(shaft.stock()).stream())
                .flatMap(net.minecraft.core.HolderSet::stream).map(holder -> holder.value().getDefaultInstance())
                .filter(stack -> shaft(stack) != null).toList();
    }

    static ToolPartDefinition.Role roleOf(ItemStack stack, ToolKind kind) {
        return kind == ToolKind.ARROW && shaft(stack) != null ? ToolPartDefinition.Role.HANDLE : roleOf(stack);
    }

    static ToolPart fromInput(ResourceManager resources, ItemStack stack, ToolKind kind, int slot) {
        if (kind == ToolKind.ARROW && slot == 1) {
            var id = shaft(stack);
            if (id != null) {
                var definition = MaterialReload.part(resources,id);
                var matches = MaterialReload.inputMatches(resources,stack);
                if (matches.stream().anyMatch(dev.forgebound.material.MaterialInput::custom)) {
                    var materials = MaterialReload.selectedInputs(matches,stack).stream().map(dev.forgebound.material.MaterialInput::material)
                            .distinct().toList();
                    if (materials.size() != 1) return null;
                    if (definition == null || !definition.material().equals(materials.getFirst())) {
                        id = WorkshopDefaults.partId("rod",materials.getFirst());
                        definition = MaterialReload.part(resources,id);
                    }
                }
                return definition != null && definition.role() == ToolPartDefinition.Role.HANDLE
                        ? new ToolPart(id,definition,true,EquipmentContent.castCharge(stack)) : null;
            }
        }
        return fromInput(resources,stack);
    }

    @Nullable
    static ToolPart fromInput(ItemStack stack, java.util.function.Function<ResourceLocation, ToolPartDefinition> definitions) {
        if (stack.getItem() instanceof PickaxePartItem part) {
            return new ToolPart(BuiltInRegistries.ITEM.getKey(part), part.definition(), false, EquipmentContent.castCharge(stack));
        }
        if (stack.getItem() instanceof DataToolPartItem part) {
            var id = stack.get(EquipmentContent.PART_DEFINITION.get());
            var definition = id == null ? null : definitions.apply(id);
            if (definition != null && definition.role() == part.role()) {
                return new ToolPart(id, definition, true, EquipmentContent.castCharge(stack));
            }
        }
        return null;
    }

    @Nullable
    static ToolPart installed(ItemStack tool, ResourceLocation id, ToolPartDefinition.Role role) {
        var definition = savedParts(tool).get(id);
        if (definition != null) {
            return definition.role() == role ? new ToolPart(id, definition, true) : null;
        }
        var item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        return item instanceof PickaxePartItem part && part.role() == role
                ? new ToolPart(id, part.definition(), false) : null;
    }

    static void remember(ItemStack tool, ToolPart... parts) {
        Map<ResourceLocation, ToolPartDefinition> saved = new HashMap<>();
        Map<String, CastCharge> charges = new HashMap<>();
        for (int slot = 0; slot < parts.length; slot++) {
            var part = parts[slot];
            if (part.dataDefined()) {
                saved.put(part.id(), part.definition());
            }
            if (part.charge() != null) charges.put(Integer.toString(slot), part.charge());
        }
        if (saved.isEmpty()) {
            tool.remove(EquipmentContent.INSTALLED_PARTS.get());
        } else {
            tool.set(EquipmentContent.INSTALLED_PARTS.get(), Map.copyOf(saved));
        }
        if (charges.isEmpty()) tool.remove(EquipmentContent.FITTED_CAST_CHARGES.get());
        else tool.set(EquipmentContent.FITTED_CAST_CHARGES.get(), Map.copyOf(charges));
    }

    static boolean backfill(ResourceManager resources, ItemStack tool, EquippedToolParts equipped, ToolKind kind) {
        var ids = equipped.ids();
        var roles = kind.roles();
        if (ids.size() > roles.size()) return false;
        var saved = savedParts(tool);
        Map<ResourceLocation, ToolPartDefinition> recovered = null;
        for (int slot = 0; slot < ids.size(); slot++) {
            var id = ids.get(slot);
            var role = roles.get(slot);
            if (saved.containsKey(id) || installed(tool, id, role) != null) continue;
            var definition = MaterialReload.part(resources, id);
            if (definition == null || definition.role() != role) continue;
            if (recovered == null) recovered = new HashMap<>(saved);
            recovered.putIfAbsent(id, definition);
        }
        if (recovered == null || recovered.size() > 4) return false;
        tool.set(EquipmentContent.INSTALLED_PARTS.get(), Map.copyOf(recovered));
        return true;
    }

    static ToolPart installedForService(ItemStack tool, ResourceLocation id, ToolPartDefinition.Role role, int slot) {
        var part = installed(tool, id, role);
        var charge = EquipmentContent.fittedCastCharge(tool, slot);
        return part == null || charge == null ? part : new ToolPart(id, part.definition(), part.dataDefined(), charge);
    }

    ItemStack asItem() {
        var stack = dataDefined ? new ItemStack(EquipmentContent.partCarrier(role()))
                : new ItemStack(BuiltInRegistries.ITEM.get(id));
        if (dataDefined) stack.set(EquipmentContent.PART_DEFINITION.get(), id);
        if (charge != null) stack.set(EquipmentContent.CAST_CHARGE.get(), charge);
        return stack;
    }

    static Component name(ItemStack tool, ResourceLocation id) {
        if (savedParts(tool).containsKey(id)) {
            return dataName(id);
        }
        return BuiltInRegistries.ITEM.getOptional(id).map(item -> item.getDescription()).orElseGet(() ->
                Component.translatable("tooltip.forgebound.unknown_part", id.toString()));
    }

    static Component dataName(ResourceLocation id) {
        var bolt = BoltCastingDefaults.name(id);
        if (bolt != null) return bolt;
        var material = WorkshopDefaults.materialOf(id);
        if (material != null) {
            var pattern = WorkshopDefaults.patternOf(id);
            return Component.translatable("part.forgebound.workshop", materialName(material),
                    Component.translatableWithFallback("part.forgebound.shape." + pattern, pattern));
        }
        return Component.translatableWithFallback(Util.makeDescriptionId("part", id), id.toString());
    }

    static Component materialName(ResourceLocation id) {
        return Component.translatableWithFallback(Util.makeDescriptionId("material", id), id.toString());
    }

    static Map<ResourceLocation, ToolPartDefinition> savedParts(ItemStack tool) {
        return tool.getOrDefault(EquipmentContent.INSTALLED_PARTS.get(), Map.of());
    }
}
