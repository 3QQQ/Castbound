package dev.forgebound.equipment;

import dev.forgebound.equipment.WorkshopOperation.Status;
import dev.forgebound.equipment.ToolPartDefinition.Role;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialSync;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Resolves installed parts and builds the equipment state used by the station and creative samples. */
final class ToolAssembly {
    static final int BASE_SLOT = 0;
    static final int PART_SLOT = 1;
    static final int BINDING_SLOT = 2;
    static final int EXTRA_SLOT = 3;
    private ToolAssembly() {}

    record Selection(StationLayout layout, ToolKind kind, boolean forge, boolean warhammer, boolean throwingKnife, int swapSlot) {
        Selection(StationLayout layout,ToolKind kind,boolean forge,boolean warhammer,boolean throwingKnife) {
            this(layout,kind,forge,warhammer,throwingKnife,-1);
        }
    }

    static StationLayout layoutFor(ItemStack base) {
        if (base.getItem() instanceof TravelerArmorItem) return StationLayout.REPAIR;
        return base.getItem() instanceof ModularEquipment ? StationLayout.SWAP : StationLayout.ASSEMBLE;
    }

    static List<ItemStack> fullInput(List<ItemStack> parts) {
        var input = new ArrayList<>(parts);
        while (input.size() <= EXTRA_SLOT) input.add(ItemStack.EMPTY);
        return input;
    }

    private static boolean hasRole(ItemStack stack, Role role) {
        return ToolPart.roleOf(stack) == role;
    }

    static WorkshopOperation plan(ServerPlayer user, List<ItemStack> input, Selection selection) {
        ItemStack base = input.get(BASE_SLOT);
        ItemStack addition = input.get(PART_SLOT);
        ItemStack side = input.get(BINDING_SLOT);
        ItemStack extra = input.get(EXTRA_SLOT);
        if (selection.layout() == StationLayout.REPAIR) {
            return ToolMaintenance.service(user, base, input.subList(PART_SLOT, input.size()));
        }
        if (base.getItem() instanceof ModularEquipment) {
            base = base.copy();
            ClassicWearTraits.refresh(user.serverLevel(), base);
        }
        if (base.isEmpty()) {
            return WorkshopOperation.blocked(Status.INPUT);
        }
        if (selection.layout() != layoutFor(base)) {
            return WorkshopOperation.blocked(Status.MODE);
        }
        var resources = user.server.getResourceManager();
        var head = ToolPart.fromInput(resources, base);
        if (head != null && head.role() == Role.HEAD) {
            ResourceLocation id = definition(resources, input, head, selection);
            if (id == null) {
                return WorkshopOperation.blocked(Status.MISMATCH);
            }
            ToolKind kind = MaterialReload.tool(resources, id).kind();
            if (kind.requiresForge() && !selection.forge()) {
                return WorkshopOperation.blocked(Status.FORGE_REQUIRED);
            }
            if (addition.isEmpty()) {
                return WorkshopOperation.blocked(Status.INPUT);
            }
            List<ToolPart> parts = new ArrayList<>();
            for (int slot = 0; slot < input.size(); slot++) {
                ItemStack stack = input.get(slot);
                if (slot >= kind.roles().size()) {
                    if (!stack.isEmpty()) {
                        return WorkshopOperation.blocked(kind == ToolKind.HATCHET ? Status.MISMATCH : Status.CLEAR_BINDING);
                    }
                    continue;
                }
                if (stack.isEmpty()) {
                    return WorkshopOperation.blocked(kind.requiresForge() ? Status.FOUR_PARTS_REQUIRED : Status.BINDING_REQUIRED);
                }
                ToolPart part = ToolPart.fromInput(resources, stack, kind, slot);
                if (part == null || part.role() != kind.roles().get(slot)) {
                    return WorkshopOperation.blocked(Status.MISMATCH);
                }
                parts.add(part);
            }
            return configure(user, EquipmentContent.createTool(id, kind), parts, ItemStack.EMPTY);
        }
        if (!(base.getItem() instanceof ModularEquipment tool)) {
            return WorkshopOperation.blocked(Status.MISMATCH);
        }
        if (!side.isEmpty()) {
            return WorkshopOperation.blocked(Status.CLEAR_BINDING);
        }
        if (tool.kind().requiresForge() && !selection.forge()) {
            return WorkshopOperation.blocked(Status.FORGE_REQUIRED);
        }
        if (!addition.isEmpty() && !extra.isEmpty()) {
            return WorkshopOperation.blocked(Status.SINGLE_REPLACEMENT);
        }
        ItemStack replacement = extra.isEmpty() ? addition : extra;
        if (replacement.isEmpty()) {
            return WorkshopOperation.blocked(Status.INPUT);
        }
        int specified = selection.swapSlot();
        ToolPart added = ToolPart.fromInput(resources,replacement,tool.kind(),specified < 0 ? PART_SLOT : specified);
        return added == null ? WorkshopOperation.blocked(Status.MISMATCH)
                : swap(user.serverLevel(),id -> MaterialSync.hasAdvancement(user,id),base,tool.kind(),added,!extra.isEmpty(),specified);
    }
    static ResourceLocation definition(ResourceManager resources, List<ItemStack> input, ToolPart head, Selection selection) {
        var automatic = automaticDefinition(resources, input, head, selection);
        if (selection.kind() == null) return automatic;
        if (automatic != null) {
            var definition = MaterialReload.tool(resources, automatic);
            if (definition.kind() == selection.kind() && fitsOccupiedSlots(resources, input, definition)) return automatic;
        }
        return MaterialReload.tools(resources).entrySet().stream()
                .filter(entry -> entry.getValue().kind() == selection.kind() && entry.getValue().assemblyHeads().contains(head.id()))
                .filter(entry -> fitsOccupiedSlots(resources, input, entry.getValue()))
                .map(Map.Entry::getKey).min(ResourceLocation::compareTo).orElse(null);
    }

    private static boolean fitsOccupiedSlots(ResourceManager resources, List<ItemStack> input, ToolDefinition definition) {
        for (int slot = BASE_SLOT; slot <= EXTRA_SLOT; slot++) {
            var stack = input.get(slot);
            if (stack.isEmpty()) continue;
            var part = ToolPart.fromInput(resources, stack, definition.kind(), slot);
            if (slot >= definition.kind().roles().size() || part == null
                    || part.role() != definition.kind().roles().get(slot) || !definition.accepts(part, slot)) return false;
        }
        return true;
    }

    private static ResourceLocation automaticDefinition(ResourceManager resources, List<ItemStack> input, ToolPart head, Selection selection) {
        var secondary = ToolPart.fromInput(resources, input.get(BINDING_SLOT));
        if (secondary != null) {
            var match = MaterialReload.toolForPair(resources, head.id(), secondary.id());
            if (match != null) return match;
        }
        var secondPart = ToolPart.fromInput(resources, input.get(PART_SLOT));
        if (secondPart != null && secondPart.role() == Role.HANDLE) {
            var match = MaterialReload.toolForPair(resources, head.id(), secondPart.id());
            if (match != null) return match;
        }
        if (selection.warhammer() && selection.forge()) {
            var alternate = MaterialReload.warhammerForHead(resources, head.id());
            if (alternate != null) return alternate;
        }
        if (selection.throwingKnife() && secondary == null) {
            var alternate = MaterialReload.throwingKnifeForBlade(resources, head.id());
            if (alternate != null) return alternate;
        }
        if (selection.forge() && hasRole(input.get(EXTRA_SLOT), Role.PLATE)) {
            var alternate = MaterialReload.longbowForLimb(resources, head.id());
            if (alternate != null) return matchPairedHeads(resources, alternate, head, secondary);
        }
        if (hasRole(input.get(PART_SLOT), Role.TOUGH_HANDLE)) {
            var alternate = MaterialReload.javelinForHead(resources, head.id());
            if (alternate != null) return alternate;
        }
        var primary = MaterialReload.toolForHead(resources, head.id(), head.model());
        if (primary != null && MaterialReload.tool(resources, primary).kind() == ToolKind.SHEARS) {
            return matchPairedHeads(resources, primary, head, secondPart);
        }
        return matchPairedHeads(resources, primary, head, secondary);
    }


    static ResourceLocation matchPairedHeads(ResourceManager resources,
                                                     ResourceLocation preferred, ToolPart primary, ToolPart secondary) {
        if (preferred == null || secondary == null || secondary.role() != Role.HEAD) return preferred;
        var definition = MaterialReload.tool(resources, preferred);
        var kind = definition.kind();
        int slot = switch (kind) {
            case SHORTBOW, LONGBOW -> 2;
            case SHEARS -> 1;
            default -> -1;
        };
        if (slot < 0 || definition.accepts(primary, 0) && definition.accepts(secondary, slot)) return preferred;
        var candidate = kind == ToolKind.LONGBOW ? MaterialReload.longbowForLimb(resources, secondary.id())
                : MaterialReload.toolForHead(resources, secondary.id(), secondary.model());
        if (candidate == null || candidate.equals(preferred)) return preferred;
        var alternative = MaterialReload.tool(resources, candidate);
        return alternative.kind() == kind && alternative.accepts(primary, 0) && alternative.accepts(secondary, slot)
                ? candidate : preferred;
    }

    static List<ToolPart> installedParts(ItemStack tool) {
        var fitted = InstalledParts.read(tool);
        var parts = new ArrayList<ToolPart>();
        if (fitted != null) {
            for (var slot : fitted.slots()) {
                if (slot.part() == null) return List.of();
                parts.add(slot.part());
            }
        }
        return parts;
    }

    static WorkshopOperation swap(ServerPlayer user, ItemStack base, ToolKind kind, ToolPart added, boolean lastSlot) {
        return swap(user.serverLevel(),id -> MaterialSync.hasAdvancement(user,id),base,kind,added,lastSlot,-1);
    }

    static WorkshopOperation swap(ServerPlayer user, ItemStack base, ToolKind kind, ToolPart added, int slot) {
        return swap(user.serverLevel(),id -> MaterialSync.hasAdvancement(user,id),base,kind,added,false,slot);
    }

    static WorkshopOperation displaySwap(ServerLevel level, ItemStack base, ToolKind kind, ToolPart added, int slot) {
        return swap(level,ignored -> true,base,kind,added,false,slot);
    }

    private static WorkshopOperation swap(ServerLevel level,Predicate<ResourceLocation> unlocked,ItemStack base,ToolKind kind,
                                          ToolPart added,boolean lastSlot,int specified) {
        if (base.getCount() != 1 || EquipmentContent.definitionOf(base) == null) {
            return WorkshopOperation.blocked(Status.INVALID_TOOL);
        }
        if (PickaxeCondition.get(base).broken()) {
            return WorkshopOperation.blocked(Status.REPAIR_FIRST);
        }
        var parts = installedParts(base);
        if (parts.isEmpty()) {
            return WorkshopOperation.blocked(Status.INVALID_TOOL);
        }
        var roles = kind.roles();
        int index = specified >= 0 ? specified : lastSlot && kind.requiresForge() ? roles.size() - 1 : roles.indexOf(added.role());
        var resources = level.getServer().getResourceManager();
        if (specified < 0 && (kind == ToolKind.MATTOCK || kind == ToolKind.BATTLEAXE) && added.role() == Role.HEAD
                && MaterialReload.toolForPair(resources, parts.getFirst().id(), added.id()) != null) {
            index = kind.secondaryHeadSlot();
        }
        if (index < 0 || index >= roles.size() || index > parts.size() || roles.get(index) != added.role()) {
            return WorkshopOperation.blocked(Status.MISMATCH);
        }
        if (parts.size() < roles.size() && added.role() != Role.BINDING) {
            return WorkshopOperation.blocked(Status.LEGACY_BINDING);
        }
        ItemStack returned = ItemStack.EMPTY;
        if (index == parts.size()) {
            parts.add(added);
        } else {
            var old = parts.get(index);
            if (old.equals(added)) {
                return WorkshopOperation.blocked(Status.MISMATCH);
            }
            returned = old.asItem();
            parts.set(index, added);
        }
        var output = base.copy();
        output.remove(EquipmentContent.MATERIAL_STRIKES.get());
        var currentDefinition = MaterialReload.tools(resources).get(EquipmentContent.definitionOf(base));
        if (index == 0 && added.role() == Role.HEAD && currentDefinition != null
                && currentDefinition.assemblyHeads().isEmpty() && !kind.hasDedicatedHead()) {
            var owner = MaterialReload.toolForHead(resources, added.id(), added.model());
            if (owner != null && MaterialReload.tool(resources, owner).kind() != kind) {
                return WorkshopOperation.blocked(Status.MISMATCH);
            }
        }
        if (added.role() == Role.HEAD && (kind.hasDedicatedHead()
                || currentDefinition != null && !currentDefinition.accepts(added, index))) {
            var primary = parts.getFirst();
            var id = switch (kind) {
                case MATTOCK, BATTLEAXE, BROADSWORD, LONGSWORD, RAPIER, DAGGER, CUTLASS ->
                        MaterialReload.toolForPair(resources, primary.id(), parts.get(2).id());
                case WARHAMMER -> MaterialReload.warhammerForHead(resources, primary.id());
                case SHORTBOW, SHEARS -> matchPairedHeads(resources, MaterialReload.toolForHead(resources, primary.id(), primary.model()),
                        primary, parts.get(kind == ToolKind.SHEARS ? 1 : 2));
                case LONGBOW -> matchPairedHeads(resources, MaterialReload.longbowForLimb(resources, primary.id()), primary, parts.get(2));
                case JAVELIN -> MaterialReload.javelinForHead(resources, primary.id());
                case THROWING_KNIFE -> MaterialReload.throwingKnifeForBlade(resources, primary.id());
                case PLATE_SHIELD, TRAVELERS_SHIELD ->
                        MaterialReload.toolForPair(resources, primary.id(), parts.get(1).id());
                default -> MaterialReload.toolForHead(resources, primary.id(), primary.model());
            };
            if (id == null || MaterialReload.tool(resources, id).kind() != kind) return WorkshopOperation.blocked(Status.MISMATCH);
            output.set(EquipmentContent.TOOL_DEFINITION.get(), id);
        }
        return added.role() == Role.BINDING && kind != ToolKind.CUTLASS
                ? replaceBinding(level,unlocked,output,parts,added,returned)
                : configure(level,unlocked,output,parts,returned);
    }

    private static WorkshopOperation replaceBinding(ServerLevel level,Predicate<ResourceLocation> unlocked,ItemStack output,List<ToolPart> parts,
                                            ToolPart binding, ItemStack returned) {
        try {
            var resources = level.getServer().getResourceManager();
            ToolDefinition definition = MaterialReload.tool(resources, EquipmentContent.definitionOf(output));
            if (!definition.kind().requiresBinding() || !definition.accepts(binding)) {
                return WorkshopOperation.blocked(Status.MISMATCH);
            }
            MaterialCatalog catalog = MaterialReload.get(resources);
            if (catalog.blocker(binding.material(),binding.model(),unlocked).isPresent()) {
                return WorkshopOperation.blocked(Status.LOCKED);
            }
            if (!catalog.calculate(binding.material(), binding.model()).isEmpty()) {
                return WorkshopOperation.blocked(Status.MODEL);
            }
            if (!output.has(DataComponents.TOOL) || output.getMaxDamage() <= 0
                    || output.getDamageValue() >= output.getMaxDamage()) {
                return WorkshopOperation.blocked(Status.INVALID_TOOL);
            }
            if (!MaterialSlots.update(MaterialReload.traitRules(resources),output,definition.kind(),parts)) {
                return WorkshopOperation.blocked(Status.WRITABLE_IN_USE);
            }
            setParts(output, parts);
            EquipmentTraitStats.refresh(level,output);
            ClassicWearTraits.refresh(level, output);
            return new WorkshopOperation(output, returned, Status.READY);
        } catch (IllegalArgumentException exception) {
            return WorkshopOperation.blocked(Status.MODEL);
        }
    }

    static ItemStack assembleExample(ServerPlayer user, ResourceLocation id, ToolKind kind, List<ToolPart> parts) {
        return configure(user, EquipmentContent.createTool(id, kind), parts, ItemStack.EMPTY).output();
    }

    static WorkshopOperation configure(ServerPlayer user, ItemStack output, List<ToolPart> parts, ItemStack returned) {
        return configure(user.serverLevel(), id -> MaterialSync.hasAdvancement(user, id), output, parts, returned);
    }

    static ItemStack display(ServerLevel level, ResourceLocation id, ToolKind kind, List<ToolPart> parts) {
        return configure(level, ignored -> true, EquipmentContent.createTool(id, kind), parts, ItemStack.EMPTY).output();
    }

    private static WorkshopOperation configure(ServerLevel level, Predicate<ResourceLocation> unlocked,
                                                ItemStack output,List<ToolPart> parts,ItemStack returned) {
        try {
            var resources = level.getServer().getResourceManager();
            ToolDefinition definition = MaterialReload.tool(resources, EquipmentContent.definitionOf(output));
            var kind = ((ModularEquipment) output.getItem()).kind();
            if (definition.kind() != kind || parts.size() != kind.roles().size()) {
                return WorkshopOperation.blocked(Status.MISMATCH);
            }
            MaterialCatalog catalog = MaterialReload.get(resources);
            List<Map<String, MaterialCatalog.Calculation>> stats = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                ToolPart part = parts.get(i);
                if (part.role() != kind.roles().get(i) || !definition.accepts(part, i)) {
                    return WorkshopOperation.blocked(Status.MISMATCH);
                }
                if (catalog.blocker(part.material(), part.model(), unlocked).isPresent()) {
                    return WorkshopOperation.blocked(Status.LOCKED);
                }
                stats.add(catalog.calculate(part.material(), part.model()));
            }
            if (kind == ToolKind.BOLT && parts.getFirst().definition().core().isPresent()) {
                var core = parts.getFirst().definition().core().orElseThrow();
                if (catalog.blocker(core.material(), core.model(), unlocked).isPresent()) {
                    return WorkshopOperation.blocked(Status.LOCKED);
                }
                stats.add(catalog.calculate(core.material(), core.model()));
            }
            var result = ToolAssemblyStats.calculate(kind, stats, slot -> {
                var part = parts.get(slot);
                return ToolAssemblyStats.materialGrip(catalog, part.material(), part.model());
            });
            if (result == null) {
                return WorkshopOperation.blocked(Status.MODEL);
            }
            int wear = output.getDamageValue();
            var traits = MaterialReload.traitRules(resources);
            if (!MaterialSlots.update(traits,output,kind,parts)) return WorkshopOperation.blocked(Status.WRITABLE_IN_USE);
            setParts(output, parts);
            EquipmentTraitStats.install(traits,output);
            HarvestFortification.rebuild(catalog, traits, output);
            if (kind.hasReserve()) {
                long points = ToolAssemblyStats.ammunitionPoints(kind,stats);
                output.set(EquipmentContent.AMMO_BASE_DURABILITY.get(), points);
            }
            long durability = ClassicExtras.maximumDurability(output, result.durability());
            if (durability > Integer.MAX_VALUE) {
                return WorkshopOperation.blocked(Status.MODEL);
            }
            if (!kind.hasReserve() && wear >= durability) {
                return WorkshopOperation.blocked(Status.TOO_WORN);
            }
            output.set(EquipmentContent.BASE_DURABILITY.get(), result.durability());
            ClassicExtras.setMaximum(output, (int) durability, wear);
            definition.applyStats(output, result, level.registryAccess().registryOrThrow(Registries.BLOCK));
            if (kind.isRanged()) RangedStats.apply(output, kind, parts, stats, catalog);
            if (kind.isPlateArmor()) DefenseContent.applyArmor(output, kind, stats.getFirst(), stats.get(1));
            ClassicWearTraits.refresh(level, output);
            return new WorkshopOperation(output, returned, Status.READY);
        } catch (IllegalArgumentException exception) {
            return WorkshopOperation.blocked(Status.MODEL);
        }
    }

    private static void setParts(ItemStack output, List<ToolPart> parts) {
        output.remove(EquipmentContent.STOCK_CHARGE.get());
        new EquippedToolParts(parts.get(0).id(), parts.get(1).id(),
                parts.subList(2, parts.size()).stream().map(ToolPart::id).toList()).write(output);
        ToolPart.remember(output, parts.toArray(ToolPart[]::new));
    }

}
