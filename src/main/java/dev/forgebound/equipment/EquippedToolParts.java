package dev.forgebound.equipment;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

record EquippedToolParts(ResourceLocation head, ResourceLocation handle, List<ResourceLocation> extras) {
    private enum Layout { PICKAXE, DOUBLE_HEAD, TWO, THREE, FOUR }

    private static Layout layout(ToolKind kind) {
        return switch (kind) {
            case PICKAXE -> Layout.PICKAXE;
            case MATTOCK, SHEARS -> Layout.DOUBLE_HEAD;
            default -> switch (kind.roles().size()) {
                case 2 -> Layout.TWO;
                case 3 -> Layout.THREE;
                case 4 -> Layout.FOUR;
                default -> throw new IllegalArgumentException("Unsupported equipment part count for " + kind);
            };
        };
    }

    EquippedToolParts {
        extras = List.copyOf(extras);
    }

    @Nullable
    static EquippedToolParts get(ItemStack stack) {
        if (!(stack.getItem() instanceof ModularEquipment tool)) {
            return null;
        }
        return switch (layout(tool.kind())) {
            case PICKAXE -> {
                var parts = stack.get(EquipmentContent.PICKAXE_PARTS.get());
                yield parts == null ? null : new EquippedToolParts(parts.head(), parts.handle(), parts.binding().stream().toList());
            }
            case TWO -> {
                var parts = stack.get(EquipmentContent.TWO_PART_TOOL_PARTS.get());
                yield parts == null ? null : new EquippedToolParts(parts.head(), parts.handle(), List.of());
            }
            case FOUR -> {
                var parts = stack.get(EquipmentContent.FOUR_PART_TOOL_PARTS.get());
                yield parts == null ? null : new EquippedToolParts(parts.head(), parts.handle(), List.of(parts.accessory(), parts.extra()));
            }
            case THREE -> {
                var parts = stack.get(EquipmentContent.GUARDED_TOOL_PARTS.get());
                yield parts == null ? null : new EquippedToolParts(parts.blade(), parts.handle(), List.of(parts.guard()));
            }
            case DOUBLE_HEAD -> {
                var parts = stack.get(EquipmentContent.DOUBLE_HEAD_PARTS.get());
                if (parts == null) yield null;
                if (tool.kind() == ToolKind.SHEARS) {
                    yield parts.handle().isEmpty() ? new EquippedToolParts(parts.primary(), parts.secondary(), List.of()) : null;
                }
                yield parts.handle().map(handle -> new EquippedToolParts(parts.primary(), handle, List.of(parts.secondary())))
                        .orElse(null);
            }
        };
    }

    void write(ItemStack stack) {
        var kind = ((ModularEquipment) stack.getItem()).kind();
        switch (layout(kind)) {
            case PICKAXE -> stack.set(EquipmentContent.PICKAXE_PARTS.get(), PickaxeParts.fromSlots(head, handle, binding()));
            case TWO ->
                    stack.set(EquipmentContent.TWO_PART_TOOL_PARTS.get(), new TwoPartToolParts(head, handle));
            case FOUR -> stack.set(EquipmentContent.FOUR_PART_TOOL_PARTS.get(),
                    new FourPartToolParts(head, handle, extras.get(0), extras.get(1)));
            case THREE -> stack.set(EquipmentContent.GUARDED_TOOL_PARTS.get(),
                    new GuardedToolParts(head, handle, extras.getFirst()));
            case DOUBLE_HEAD -> stack.set(EquipmentContent.DOUBLE_HEAD_PARTS.get(), kind == ToolKind.SHEARS
                    ? new DoubleHeadParts(head, handle, Optional.empty())
                    : new DoubleHeadParts(head, extras.getFirst(), Optional.of(handle)));
        }
    }

    Optional<ResourceLocation> binding() {
        return extras.size() == 1 ? Optional.of(extras.getFirst()) : Optional.empty();
    }

    List<ResourceLocation> ids() {
        var result = new ArrayList<>(List.of(head, handle));
        result.addAll(extras);
        return result;
    }

    Optional<ResourceLocation> displacedBy(EquippedToolParts replacement) {
        var before = ids();
        var after = replacement.ids();
        for (int i = 0; i < Math.min(before.size(), after.size()); i++) {
            if (!before.get(i).equals(after.get(i))) {
                return Optional.of(before.get(i));
            }
        }
        return before.size() > after.size() ? Optional.of(before.get(after.size())) : Optional.empty();
    }
}
