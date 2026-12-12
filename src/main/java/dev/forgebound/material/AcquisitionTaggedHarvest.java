package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static dev.forgebound.material.AcquisitionResource.item;

/** Acquisition for deposits whose mining callbacks supply drops in addition to ordinary loot tables. */
final class AcquisitionTaggedHarvest {
    private AcquisitionTaggedHarvest() {}

    record Yield(int minimum, double expected) {
        static final Codec<Yield> CODEC = RecordCodecBuilder.<Yield>create(fields -> fields.group(
                Codec.intRange(0, 64).fieldOf("minimum").forGetter(Yield::minimum),
                Codec.doubleRange(Double.MIN_VALUE, 64).fieldOf("expected").forGetter(Yield::expected)
        ).apply(fields, Yield::new)).validate(value -> value.minimum() <= value.expected()
                ? DataResult.success(value) : DataResult.error(() -> "Minimum yield exceeds the expected yield"));
    }

    record Mode(String name, String tools, Map<ResourceLocation, Yield> drops, Optional<ResourceLocation> silkTouchDrop) {
        static final Codec<Mode> CODEC = RecordCodecBuilder.<Mode>create(fields -> fields.group(
                Codec.STRING.fieldOf("name").forGetter(Mode::name),
                Codec.STRING.fieldOf("tools").forGetter(Mode::tools),
                Codec.unboundedMap(ResourceLocation.CODEC, Yield.CODEC).fieldOf("drops").forGetter(Mode::drops),
                ResourceLocation.CODEC.optionalFieldOf("silk_touch_drop").forGetter(Mode::silkTouchDrop)
        ).apply(fields, Mode::new)).validate(mode -> ResourceLocation.tryBuild("forgebound", mode.name()) != null && !mode.drops().isEmpty()
                ? DataResult.success(mode) : DataResult.error(() -> "Invalid mining mode or empty drops"));
    }

    record Deposit(Optional<ResourceLocation> workingBlock, int tier, List<Mode> modes, boolean enabled) {
        static final Codec<Deposit> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.optionalFieldOf("working_block").forGetter(Deposit::workingBlock),
                Codec.intRange(1, 5).fieldOf("tier").forGetter(Deposit::tier),
                Mode.CODEC.listOf(0, 8).optionalFieldOf("modes", List.of()).forGetter(Deposit::modes),
                Codec.BOOL.optionalFieldOf("enabled", true).forGetter(Deposit::enabled)
        ).apply(fields, Deposit::new));
    }

    record Profile(Map<String, List<ResourceLocation>> toolTags, Map<ResourceLocation, Deposit> deposits) {
        static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.unboundedMap(Codec.STRING, ResourceLocation.CODEC.listOf(1, 32))
                        .fieldOf("tool_tags").forGetter(Profile::toolTags),
                Codec.unboundedMap(ResourceLocation.CODEC, Deposit.CODEC).fieldOf("deposits").forGetter(Profile::deposits)
        ).apply(fields, Profile::new));
    }

    record Active(Deposit deposit, Map<String, List<AcquisitionResource>> tools, int priority) {
        void append(ResourceLocation block, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
            if (!deposit.enabled() || deposit.workingBlock().filter(enriched -> !BuiltInRegistries.BLOCK.containsKey(enriched)).isPresent()) return;
            var claimed = new HashSet<AcquisitionResource>();
            for (var mode : deposit.modes()) {
                var eligible = tools.getOrDefault(mode.tools(), List.of()).stream().filter(claimed::add).toList();
                if (eligible.isEmpty()) continue;
                var id = block.withPrefix("sources/tagged_mining/").withSuffix("/" + mode.name());
                var condition = deposit.workingBlock().map(value -> "expose/" + value + "/").orElse("");
                var inputs = List.of(new AcquisitionRecipes.Input(eligible, 1, true));
                mode.drops().forEach((output, yield) -> {
                    if (BuiltInRegistries.ITEM.containsKey(output)) {
                        AcquisitionSpecialSupply.add(routes, id, item(output), inputs, yield.minimum(), yield.expected(),
                                1, deposit.tier(), 0, condition + "survival_mining/no_fortune/" + mode.name());
                    }
                });
                mode.silkTouchDrop().filter(BuiltInRegistries.ITEM::containsKey).ifPresent(output -> {
                    var silkTools = eligible.stream().map(tool -> tool.state("enchantment/minecraft/silk_touch/1")).toList();
                    AcquisitionSpecialSupply.add(routes, id.withSuffix("/silk_touch"), item(output),
                            List.of(new AcquisitionRecipes.Input(silkTools, 1, true)), 1, 1, 1,
                            Math.max(3, deposit.tier()), 0, condition + "survival_mining/silk_touch/" + mode.name());
                });
            }
        }
    }

    static Map<ResourceLocation, Active> read(ResourceManager resources) {
        var result = new HashMap<ResourceLocation, Active>();
        var packs = new PackData(resources).read("forgebound/acquisition_tagged_harvest", Profile.CODEC);
        packs.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            var profile = entry.getValue().value();
            int priority = entry.getValue().priority();
            var tools = new HashMap<String, List<AcquisitionResource>>();
            profile.toolTags().forEach((name, tags) -> tools.put(name, tags.stream()
                    .flatMap(tag -> BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, tag)).stream())
                    .flatMap(tag -> tag.stream()).filter(holder -> holder.value() != Items.AIR)
                    .map(holder -> BuiltInRegistries.ITEM.getKey(holder.value())).distinct().sorted()
                    .map(AcquisitionResource::item).toList()));
            profile.deposits().forEach((id, deposit) -> result.merge(id, new Active(deposit, tools, priority),
                    (current, next) -> next.priority() >= current.priority() ? next : current));
        });
        return result;
    }
}
