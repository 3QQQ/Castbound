package dev.forgebound.metallurgy;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Read-only state sent with the furnace input slots. */
public record FoundrySlotStatus(State state,int progress) {
    public static final FoundrySlotStatus EMPTY = new FoundrySlotStatus(State.EMPTY,0);
    private static final int PROGRESS_BITS = 7;
    private static final int PROGRESS_MASK = (1 << PROGRESS_BITS)-1;
    private static final State[] STATES = State.values();

    public enum State { EMPTY, HEATING, UNFORMED, OUTSIDE_CHAMBER, NO_RECIPE, NO_FUEL, TOO_COLD, NO_ROOM }

    int pack() { return (state.ordinal() << PROGRESS_BITS) | Math.clamp(progress,0,100); }

    static FoundrySlotStatus unpack(int encoded) {
        int index = encoded >>> PROGRESS_BITS;
        return index<=0 || index>=STATES.length ? EMPTY : new FoundrySlotStatus(STATES[index],Math.min(encoded & PROGRESS_MASK,100));
    }

    public List<Component> tooltip() {
        if (state==State.EMPTY) return List.of();
        var advancing=Component.translatable("tooltip.forgebound.melting_progress",progress);
        if (state==State.HEATING) return List.of(advancing);
        var problem=switch (state) {
            case UNFORMED -> Component.translatable("container.forgebound.smeltery_unformed");
            case OUTSIDE_CHAMBER -> Component.translatable("tooltip.forgebound.melting_outside_chamber");
            case NO_RECIPE -> Component.translatable("tooltip.forgebound.melting_unavailable");
            case NO_FUEL -> Component.translatable("tooltip.forgebound.melting_no_fuel");
            case TOO_COLD -> Component.translatable("recipe.forgebound.foundry_heat_limit",MetallurgyContent.foundryHeatLimit());
            case NO_ROOM -> Component.translatable("tooltip.forgebound.melting_no_room");
            default -> throw new IllegalStateException("Expected a blocked furnace input");
        };
        problem.withStyle(ChatFormatting.RED);
        return progress>0 ? List.of(problem,advancing) : List.of(problem);
    }
}
