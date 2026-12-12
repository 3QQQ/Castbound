package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

public record CropRules(Map<Block, CropRules.Crop> crops) {
    public Crop crop(BlockState state) { return crops.get(state.getBlock()); }

    static CropRules load(PackData packs) {
        Map<Block, Crop> crops = new HashMap<>();
        var rules = PackData.byTarget(packs.read("forgebound_agriculture/crops", Rule.CODEC).values(), Rule::block);
        for (var entry : rules.values()) {
            var definition = entry.value();
            if (!BuiltInRegistries.BLOCK.containsKey(definition.block()) || !BuiltInRegistries.ITEM.containsKey(definition.seed())) {
                if (definition.optional()) continue;
                throw new IllegalArgumentException("Unknown crop block or planting item for " + entry);
            }
            var block = BuiltInRegistries.BLOCK.get(definition.block());
            if (!(block.getStateDefinition().getProperty(definition.ageProperty()) instanceof IntegerProperty age)) {
                throw new IllegalArgumentException("Crop " + entry + " has no integer property " + definition.ageProperty());
            }
            int mature = definition.mature().orElseGet(() -> age.getPossibleValues().stream().mapToInt(Integer::intValue).max().orElseThrow());
            int replanted = definition.replanted();
            if (!age.getPossibleValues().contains(mature) || !age.getPossibleValues().contains(replanted) || replanted >= mature) {
                throw new IllegalArgumentException("Crop maturity and replant ages must match the block for " + entry);
            }
            crops.put(block, new Crop(BuiltInRegistries.ITEM.get(definition.seed()), age, mature, replanted));
        }
        return new CropRules(Map.copyOf(crops));
    }

    public record Crop(Item seed, IntegerProperty age, int matureAge, int replantedAge) {}

    private record Rule(ResourceLocation block, ResourceLocation seed, String ageProperty, Optional<Integer> mature,
                        int replanted, boolean optional) {
        static final Codec<Rule> CODEC = RecordCodecBuilder.create(builder -> builder.group(
                ResourceLocation.CODEC.fieldOf("block").forGetter(Rule::block),
                ResourceLocation.CODEC.fieldOf("seed").forGetter(Rule::seed),
                Codec.STRING.optionalFieldOf("age_property", "age").forGetter(Rule::ageProperty),
                Codec.INT.optionalFieldOf("mature_age").forGetter(Rule::mature),
                Codec.INT.optionalFieldOf("replanted_age", 0).forGetter(Rule::replanted),
                Codec.BOOL.optionalFieldOf("optional", false).forGetter(Rule::optional)
        ).apply(builder, Rule::new));
    }
}
