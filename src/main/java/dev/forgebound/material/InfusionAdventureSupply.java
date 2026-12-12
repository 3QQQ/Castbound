package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.mojang.serialization.JsonOps;
import dev.shadowsoffire.apotheosis.AdventureConfig;
import dev.shadowsoffire.apotheosis.loot.*;
import dev.shadowsoffire.apotheosis.loot.modifiers.AffixLootModifier.AffixTableEntry;
import dev.shadowsoffire.apotheosis.loot.modifiers.GemLootModifier.GemTableEntry;
import dev.shadowsoffire.apotheosis.tiers.GenContext;
import dev.shadowsoffire.apotheosis.tiers.WorldTier;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;

import java.util.*;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;
import static dev.forgebound.material.AcquisitionSpecialSupply.add;

/** Player and world-tier dependent feedstock for the three Apotheosis infusion outputs. */
final class InfusionAdventureSupply {
    private static final ResourceLocation CHEST = ResourceLocation.withDefaultNamespace("chests/abandoned_mineshaft");
    private static final ResourceLocation MYTHIC = ResourceLocation.parse("apotheosis:mythic");
    private static final AcquisitionResource GEM = item("apotheosis:gem");
    private static final AcquisitionResource PEARL = item("apotheosis:godforged_pearl");
    private InfusionAdventureSupply() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources, HolderLookup.Provider registries,
                       AcquisitionSalvaging salvage) {
        if (resources.getResource(CHEST.withPath(path -> "loot_table/" + path + ".json")).isEmpty()) return;
        var structure = registries.lookup(Registries.STRUCTURE).flatMap(lookup -> lookup.get(ResourceKey.create(Registries.STRUCTURE,
                ResourceLocation.withDefaultNamespace("mineshaft"))));
        if (structure.isEmpty()) return;
        var biomes = AcquisitionLaserDrill.availableBiomes(resources, registries, Level.OVERWORLD.location()::equals);
        var biome = structure.get().value().biomes().stream().filter(holder -> holder.unwrapKey().map(key -> biomes.contains(key.location())).orElse(false))
                .sorted(Comparator.comparing(holder -> holder.unwrapKey().orElseThrow().location())).findFirst();
        if (biome.isEmpty()) return;
        var ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        for (var id : GlobalLootModifiers.enabled(resources)) {
            var data = GlobalLootModifiers.read(resources, id, "loot_modifiers");
            if (data == null || !(data.get("conditions") instanceof JsonArray conditions) || !conditions.isEmpty()
                    || !(data.get("entries") instanceof JsonArray)) continue;
            var type = AcquisitionRecipes.location(data.get("type"));
            if (ResourceLocation.parse("apotheosis:gems").equals(type)) {
                var entry = GemTableEntry.CODEC.listOf().parse(ops, data.get("entries")).result().stream().flatMap(List::stream)
                        .filter(option -> option.pattern().matches(CHEST)).findFirst();
                if (entry.isPresent()) {
                    for (var tier : WorldTier.values()) {
                        if (!accessible(tier, resources)) continue;
                        var ctx = new GenContext(RandomSource.create(1), tier, 0, Level.OVERWORLD, biome.get(), Set.of());
                        var row = entry.get();
                        boolean canRoll = !ApotheosisGemSupply.gems(row, ctx).isEmpty();
                        if (canRoll) add(routes, id, GEM, List.of(), 0, row.chance(), 1, Math.max(2,tier.ordinal()+1), 0, site(tier));
                    }
                }
            } else if (ResourceLocation.parse("apotheosis:affix_loot").equals(type)) {
                var entry = AffixTableEntry.CODEC.listOf().parse(ops, data.get("entries")).result().stream().flatMap(List::stream)
                        .filter(option -> option.pattern().matches(CHEST)).findFirst();
                var rarity = RarityRegistry.INSTANCE.getValue(MYTHIC);
                if (entry.isEmpty() || rarity == null) continue;
                for (var tier : WorldTier.values()) if (accessible(tier, resources)) {
                    var ctx = new GenContext(RandomSource.create(1), tier, 0, Level.OVERWORLD, biome.get(), Set.of());
                    salvage(routes, salvage, ctx, entry.get(), id, rarity);
                }
            }
        }
        if (routes.containsKey(GEM)) add(routes, ResourceLocation.parse("apotheosis:gem_smashing"), item("apotheosis:gem_dust"),
                List.of(Input.consume(GEM,1), Input.keep(item("minecraft:anvil"),1)), 1, 1, 1, 2, 0, "falling_anvil/one_block");
        var chain = item("apotheosis:spawner_chain");
        if (net.neoforged.fml.ModList.get().isLoaded("apothic_spawners")) {
            var table = GlobalLootModifiers.read(resources, ResourceLocation.parse("apothic_spawners:gameplay/unstable_spawner"), "loot_table");
            var yield = LootRolls.singleItemRolls(table, chain.id());
            if (yield != null) {
                var spawner = item("minecraft:spawner").state("mineshaft/cave_spider");
                add(routes, spawner.id(), spawner, List.of(), 1, 1, 1, 3, 0, "mineshaft/located_cave_spider_spawner");
                add(routes, ResourceLocation.parse("apothic_spawners:gameplay/unstable_spawner"), chain,
                        List.of(Input.consume(spawner,1), Input.consume(item("minecraft:tnt"),1)), yield.minimum(), yield.mean(),
                        1, 3, 0, "explosion/unstable_spawner/60_ticks");
            }
        }
    }

    private static void salvage(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionSalvaging salvage, GenContext ctx,
                                AffixTableEntry entry, ResourceLocation rule, LootRarity desired) {
        var tier = ctx.tier();
        var equipment = entry.entries().isEmpty() ? AffixLootRegistry.INSTANCE.getValues().stream().filter(row -> row.constraints().test(ctx)).toList()
                : entry.entries().stream().filter(DynamicHolder::isBound).map(DynamicHolder::get).toList();
        int total = equipment.stream().mapToInt(row -> Math.max(0,row.weights().getWeight(tier,0))).sum();
        if (total <= 0 || entry.chance() <= 0) return;
        var stock = new LinkedHashMap<AcquisitionSalvaging.Total, Double>();
        for (var row : equipment) {
            int weight = row.weights().getWeight(tier,0);
            if (weight <= 0) continue;
            var pool = entry.rarities().isEmpty() ? row.rarities() : entry.rarities().stream().filter(DynamicHolder::isBound).map(DynamicHolder::get).collect(java.util.stream.Collectors.toSet());
            Collection<LootRarity> choices = pool.isEmpty() ? RarityRegistry.INSTANCE.getValues() : pool;
            if (!choices.contains(desired)) continue;
            int denominator = choices.stream().mapToInt(rarity -> Math.max(0,rarity.weights().getWeight(tier,0))).sum();
            // TieredDynamicRegistry falls back to a uniform choice for a zero-weight rarity pool.
            double rarityChance = denominator == 0 ? 1d/choices.size() : (double)Math.max(0,desired.weights().getWeight(tier,0))/denominator;
            if (rarityChance == 0) continue;
            var base = row.stack();
            // The salvage ingredient also requires an affix. A rarity label alone cannot supply it.
            boolean guaranteedAffix = desired.getRules(row.getType()).stream()
                    .filter(LootRule.AffixLootRule.class::isInstance).map(LootRule.AffixLootRule.class::cast)
                    .anyMatch(roll -> net.minecraft.util.random.WeightedRandom.getTotalWeight(LootController.getWeightedAffixes(base, desired, roll.type(), ctx)) > 0);
            if (!guaranteedAffix) continue;
            var sample = LootController.createLootItem(base, desired, ctx);
            var yield = salvage.yields(sample, MYTHIC).get(PEARL);
            if (yield != null) stock.merge(yield, entry.chance() * weight / (double)total * rarityChance, Double::sum);
        }
        for (var batch : stock.entrySet()) {
            var yield = batch.getKey();
            var gear = PEARL.state("salvage_stock/" + tier.getSerializedName() + "/" + yield.minimum() + "_" + Double.toString(yield.expected()));
            int stage = Math.max(3,tier.ordinal()+1);
            add(routes, rule, gear, List.of(), 0, batch.getValue(), 1, stage, 0, site(tier) + "/mythic");
            add(routes, yield.recipe(), PEARL, List.of(Input.consume(gear,1), Input.keep(item("apotheosis:salvaging_table"),1)), yield.minimum(),
                    yield.expected(), 1, Math.max(yield.tier(),stage), yield.process(), "salvage_confirmed_mythic_gear");
        }
    }

    static boolean accessible(WorldTier tier, ResourceManager resources) {
        return tier == WorldTier.HAVEN || AdventureConfig.enableManualWorldTierChanges
                && resources.getResource(tier.getUnlockAdvancement().withPath(path -> "advancement/" + path + ".json")).isPresent();
    }

    private static String site(WorldTier tier) {
        return "player_opens/" + CHEST + "/luck_0/active_tier_" + tier.getSerializedName() + "/unlock_" + tier.getUnlockAdvancement();
    }
}
