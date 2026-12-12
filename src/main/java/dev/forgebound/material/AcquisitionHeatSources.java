package dev.forgebound.material;

import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;

/** Reads the hardware and fuel options that apply to a machine recipe. */
final class AcquisitionHeatSources {
    private final AcquisitionDataMaps maps;
    private final Map<ResourceLocation, Set<ResourceLocation>> fluidTags;
    private final Supplier<Map<ResourceLocation, Set<ResourceLocation>>> blockTags;
    private final Map<AcquisitionMachine.HeatSupply, List<Source>> supplies = new HashMap<>();
    private final Map<ResourceLocation, Map<Integer, List<AcquisitionResource>>> burnTimes = new HashMap<>();

    AcquisitionHeatSources(AcquisitionDataMaps maps, Map<ResourceLocation, Set<ResourceLocation>> fluidTags,
                           Supplier<Map<ResourceLocation, Set<ResourceLocation>>> blockTags) {
        this.maps = maps;
        this.fluidTags = fluidTags;
        this.blockTags = blockTags;
    }

    List<List<AcquisitionRecipes.Input>> timedInputs(ResourceLocation fuelMap, int ticks,
                                                    Map<ResourceLocation, Set<ResourceLocation>> itemTags) {
        var fuels = burnTimes.computeIfAbsent(fuelMap, id -> {
            var result = new TreeMap<Integer, List<AcquisitionResource>>();
            maps.encoded(BuiltInRegistries.ITEM, id, itemTags).forEach((item, data) -> {
                if (data instanceof JsonObject properties
                        && properties.get("burn_time") instanceof com.google.gson.JsonPrimitive time
                        && time.isNumber() && time.getAsInt() > 0) {
                    result.computeIfAbsent(time.getAsInt(), unused -> new ArrayList<>()).add(AcquisitionResource.item(item));
                }
            });
            return result;
        });
        var choices = new ArrayList<List<AcquisitionRecipes.Input>>(fuels.size());
        fuels.forEach((burnTime, alternatives) -> {
            double consumed = (double) ticks / burnTime;
            choices.add(List.of(new AcquisitionRecipes.Input(alternatives.stream().sorted().toList(),
                    (int) Math.ceil(consumed), false, consumed)));
        });
        return choices;
    }

    List<List<AcquisitionRecipes.Input>> inputs(AcquisitionMachine.HeatSupply profile, int minimum, int volume) {
        var alternatives = new ArrayList<List<AcquisitionRecipes.Input>>();
        for (var source : supplies.computeIfAbsent(profile, this::load)) {
            if (source.temperature() < minimum) continue;
            // The native speed-upgrade multiplier is 1 on an unupgraded foundry.
            int amount = (int) (volume * source.consumption());
            if (source.fuel() == null) {
                alternatives.add(List.of(required(source.heater())));
            } else {
                var fuel = new AcquisitionRecipes.Input(List.of(source.fuel()), Math.max(1, amount), amount == 0);
                alternatives.add(List.of(required(source.heater()), fuel));
            }
        }
        return alternatives;
    }

    private List<Source> load(AcquisitionMachine.HeatSupply profile) {
        var sources = new ArrayList<Source>();
        if (BuiltInRegistries.ITEM.containsKey(profile.liquidHeater())) {
            var heater = AcquisitionResource.item(profile.liquidHeater());
            new TreeMap<>(maps.encoded(BuiltInRegistries.FLUID, profile.fuelMap(), fluidTags)).forEach((id, data) -> {
                if (data instanceof JsonObject properties) {
                    add(sources, properties, heater, new AcquisitionResource(AcquisitionResource.Kind.FLUID, id));
                }
            });
        }
        new TreeMap<>(maps.encoded(BuiltInRegistries.BLOCK, profile.powerMap(), blockTags.get())).forEach((id, data) -> {
            var item = BuiltInRegistries.BLOCK.get(id).asItem();
            if (item != Items.AIR && data instanceof JsonObject properties) {
                add(sources, properties, AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(item)), null);
            }
        });
        return List.copyOf(sources);
    }

    private static void add(List<Source> sources, JsonObject data, AcquisitionResource heater, AcquisitionResource fuel) {
        var speed = data.get("speed");
        var consumption = data.get("consumption");
        var temperature = data.get("temperature");
        if (speed == null || consumption == null || temperature == null) return;
        float rate = consumption.getAsFloat();
        float progress = speed.getAsFloat();
        if (Float.isFinite(rate) && rate >= 0 && Float.isFinite(progress) && progress > 0) {
            sources.add(new Source(heater, fuel, temperature.getAsInt(), rate));
        }
    }

    private static AcquisitionRecipes.Input required(AcquisitionResource heater) {
        return new AcquisitionRecipes.Input(List.of(heater), 1, true);
    }

    private record Source(AcquisitionResource heater, AcquisitionResource fuel, int temperature, float consumption) {}
}
