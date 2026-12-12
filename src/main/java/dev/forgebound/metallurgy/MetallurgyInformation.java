package dev.forgebound.metallurgy;

import dev.forgebound.equipment.EffectiveRecipeCatalog;
import dev.forgebound.material.MaterialReload;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MetallurgyInformation {
    private MetallurgyInformation() {}

    private enum Unit { BLOCK, INGOT, NUGGET, GEM }
    private record LabeledAmount(int size,String label) {}

    public record CastUnits(int blocks,int ingots,int nuggets,int gems) {
        public static final CastUnits EMPTY = new CastUnits(0,0,0,0);
        public static final StreamCodec<ByteBuf,CastUnits> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,CastUnits::blocks,ByteBufCodecs.VAR_INT,CastUnits::ingots,
                ByteBufCodecs.VAR_INT,CastUnits::nuggets,ByteBufCodecs.VAR_INT,CastUnits::gems,CastUnits::new);
    }

    public static Map<ResourceLocation, Integer> ingotUnits(ServerLevel level) {
        var ingots = new HashMap<ResourceLocation,Integer>();
        castUnits(level).forEach((fluid,units) -> { if (units.ingots()>0) ingots.put(fluid,units.ingots()); });
        return Map.copyOf(ingots);
    }

    public static Map<ResourceLocation,CastUnits> castUnits(ServerLevel level) {
        var configured = MaterialReload.castIngotUnits(level.getServer().getResourceManager());
        var confirmed = new HashMap<ResourceLocation,Map<Unit,Integer>>();
        var gem = BuiltInRegistries.ITEM.get(MetallurgyContent.id("gem_cast"));
        for (var entry : EffectiveRecipeCatalog.current(level).recipes()) {
            if (!(entry.holder().value() instanceof CastingRecipe recipe) || entry.casting()==null || !recipe.fluid().getComponentsPatch().isEmpty()) continue;
            var casting = entry.casting();
            int count = casting.output().getCount();
            int volume = recipe.fluid().getAmount();
            if (count<=0 || volume%count!=0) continue;
            int amount = volume/count;
            var id = BuiltInRegistries.FLUID.getKey(recipe.fluid().getFluid());
            var found = confirmed.computeIfAbsent(id,ignored -> new EnumMap<>(Unit.class));
            if (recipe.basin() && casting.molds().isEmpty() && casting.output().getItem() instanceof BlockItem) record(found,Unit.BLOCK,amount);
            if (recipe.basin() || recipe.consumeMold()) continue;
            for (var mold : casting.molds()) {
                if (mold.is(MetallurgyContent.INGOT_CAST.get())) record(found,Unit.INGOT,amount);
                else if (mold.is(MetallurgyContent.NUGGET_CAST.get())) record(found,Unit.NUGGET,amount);
                else if (mold.is(gem)) record(found,Unit.GEM,amount);
            }
        }
        var units = new HashMap<ResourceLocation,CastUnits>();
        configured.forEach((id,ingot) -> units.put(id,new CastUnits(0,ingot,0,0)));
        confirmed.forEach((id,known) -> units.put(id,new CastUnits(known.getOrDefault(Unit.BLOCK,0),
                known.getOrDefault(Unit.INGOT,configured.getOrDefault(id,0)),known.getOrDefault(Unit.NUGGET,0),known.getOrDefault(Unit.GEM,0))));
        return Map.copyOf(units);
    }

    private static void record(Map<Unit,Integer> target,Unit unit,int amount) {
        target.merge(unit,amount,(first,second) -> first.equals(second) ? first : 0);
    }

    static List<Component> liquid(FluidStack fluid,int stored,int capacity,CastUnits units,boolean selected,boolean exact) {
        var lines = new ArrayList<Component>();
        lines.add(fluid.isEmpty() ? Component.translatable("container.forgebound.empty") : fluid.getHoverName());
        lines.addAll(amount(fluid,units,exact));
        if (selected && !fluid.isEmpty()) lines.add(Component.translatable("container.forgebound.foundry_selected"));
        lines.add(Component.translatable("container.forgebound.foundry_stored", stored, capacity));
        return lines;
    }

    public static List<Component> amount(FluidStack fluid,CastUnits units,boolean exact) {
        var lines = new ArrayList<Component>();
        if (!fluid.isEmpty()) {
            int amount = fluid.getAmount();
            if (!exact && fluid.getComponentsPatch().isEmpty()) {
                var conversions = List.of(new LabeledAmount(units.blocks(),"blocks"),new LabeledAmount(units.ingots(),"ingots"),
                        new LabeledAmount(units.nuggets(),"nuggets"),new LabeledAmount(units.gems(),"gems"));
                var sorted = conversions.stream().filter(entry -> entry.size()>0)
                        .sorted(Comparator.comparingInt(LabeledAmount::size).reversed()).toList();
                for (var unit : sorted) {
                    int count = amount/unit.size();
                    if (count>0) lines.add(Component.translatable("container.forgebound.foundry_"+unit.label(),count));
                    amount %= unit.size();
                }
            }
            if (amount>0) lines.add(Component.translatable(amount==fluid.getAmount() ? "container.forgebound.foundry_volume"
                    : "container.forgebound.foundry_remainder",amount));
            if (!exact && amount!=fluid.getAmount()) lines.add(Component.translatable("container.forgebound.foundry_shift_amount")
                    .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        }
        return lines;
    }

    static List<Component> fuel(int lava) {
        var lines = new ArrayList<Component>();
        lines.add(Component.translatable("container.forgebound.foundry_fuel"));
        lines.add(Component.translatable("container.forgebound.foundry_lava", lava));
        if (lava > 0) lines.add(Component.translatable("container.forgebound.foundry_fuel_heat", MeltingCycle.LAVA_TEMPERATURE));
        return lines;
    }
}
