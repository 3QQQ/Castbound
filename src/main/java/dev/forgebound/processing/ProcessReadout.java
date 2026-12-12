package dev.forgebound.processing;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.inventory.SimpleContainerData;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/** The current batch and any condition preventing it from advancing. */
public record ProcessReadout(Phase phase,int completed,int total,int heat,int minimum,int maximum,int coolingTarget,int fuelHeat) {
    public interface Source {
        @Nullable ProcessReadout processReadout();
    }

    public static final Codec<ProcessReadout> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            StringRepresentable.fromEnum(Phase::values).fieldOf("phase").forGetter(ProcessReadout::phase),
            Codec.INT.fieldOf("completed").forGetter(ProcessReadout::completed),
            Codec.INT.fieldOf("total").forGetter(ProcessReadout::total),
            Codec.INT.fieldOf("heat").forGetter(ProcessReadout::heat),
            Codec.INT.fieldOf("minimum").forGetter(ProcessReadout::minimum),
            Codec.INT.fieldOf("maximum").forGetter(ProcessReadout::maximum),
            Codec.INT.fieldOf("cooling_target").forGetter(ProcessReadout::coolingTarget),
            Codec.INT.fieldOf("fuel_heat").forGetter(ProcessReadout::fuelHeat)
    ).apply(fields,ProcessReadout::new));

    public enum Phase implements StringRepresentable {
        WAITING_INPUT, WAITING_FLUID, POURING, CAST_COOLING, READY, NO_RECIPE, NEEDS_DIE, WRONG_DIE, NEEDS_STOCK,
        NO_SIGNAL, BLOCKED_OUTPUT, PROCESSING, NEEDS_FUEL, COLD_FUEL, WARMING, OVERHEATED, OVEN_COOLING;

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public static ProcessReadout phase(Phase phase) { return progress(phase,0,0); }

    public static ProcessReadout progress(Phase phase,int completed,int total) {
        return new ProcessReadout(phase,completed,total,0,0,0,0,0);
    }

    public Component name() {
        return Component.translatable("container.forgebound.process."+phase.getSerializedName());
    }

    public boolean blocked() {
        return switch (phase) {
            case NO_RECIPE, NEEDS_DIE, WRONG_DIE, NEEDS_STOCK, NO_SIGNAL, BLOCKED_OUTPUT, NEEDS_FUEL, COLD_FUEL, OVERHEATED -> true;
            default -> false;
        };
    }

    public int fill(int width) {
        return total<=0 ? 0 : (int)Math.clamp((long)width*completed/total,0,width);
    }

    public List<Component> tooltip() {
        var lines=new ArrayList<Component>();
        lines.add(blocked() ? name().copy().withStyle(ChatFormatting.RED) : name());
        if (total>0) switch (phase) {
            case POURING -> lines.add(Component.translatable("container.forgebound.process.volume",completed,total));
            case CAST_COOLING -> lines.add(Component.translatable("container.forgebound.process.cooling_left",Math.max(0,total-completed)));
            case NEEDS_STOCK -> lines.add(Component.translatable("container.forgebound.process.items",completed,total));
            default -> lines.add(Component.translatable("container.forgebound.process.ticks",completed,total));
        }
        if (heat>0) lines.add(Component.translatable("container.forgebound.process.heat",heat));
        if (minimum>0) lines.add(Component.translatable("container.forgebound.process.range",minimum,maximum));
        if (coolingTarget>0) lines.add(Component.translatable("container.forgebound.process.cool_to",coolingTarget));
        if (fuelHeat>0 && phase==Phase.COLD_FUEL) lines.add(Component.translatable("container.forgebound.process.fuel_heat",fuelHeat));
        return lines;
    }

    /** Menu data uses shorts on the wire. Split the batch quantities to retain full mB counts. */
    public static final class Data extends SimpleContainerData {
        private static final Phase[] PHASES=Phase.values();
        private final Supplier<ProcessReadout> server;

        public Data(Supplier<ProcessReadout> server) {
            super(10);
            this.server=server;
            refresh();
        }

        public void refresh() {
            if (server==null) return;
            var batch=server.get();
            set(0,batch.phase().ordinal());
            setAmount(1,batch.completed());
            setAmount(3,batch.total());
            set(5,batch.heat());
            set(6,batch.minimum());
            set(7,batch.maximum());
            set(8,batch.coolingTarget());
            set(9,batch.fuelHeat());
        }

        public ProcessReadout read() {
            int phase=get(0);
            if (phase<0 || phase>=PHASES.length) return ProcessReadout.phase(Phase.WAITING_INPUT);
            return new ProcessReadout(PHASES[phase],amount(1),amount(3),get(5),get(6),get(7),get(8),get(9));
        }

        private void setAmount(int index,int amount) {
            set(index,amount & 0xffff);
            set(index+1,amount >>> 16);
        }

        private int amount(int index) { return (get(index) & 0xffff) | ((get(index+1) & 0xffff) << 16); }
    }
}
