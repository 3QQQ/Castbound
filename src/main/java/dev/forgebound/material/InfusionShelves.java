package dev.forgebound.material;

import com.mojang.serialization.Codec;
import dev.shadowsoffire.apothic_enchanting.Ench;
import dev.shadowsoffire.apothic_enchanting.table.EnchantingStatRegistry;
import dev.shadowsoffire.apothic_enchanting.table.EnchantmentTableStats;
import dev.shadowsoffire.apothic_enchanting.table.infusion.InfusionRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.neoforged.neoforge.common.conditions.ICondition;

import java.util.*;

/** Finds actual readable shelf arrangements and rechecks each witness with Apothic's stat builder. */
final class InfusionShelves {
    private static final int SLOTS = EnchantingTableBlock.BOOKSHELF_OFFSETS.size();
    private static final Codec<Map<ResourceLocation, Integer>> SETUP = Codec.unboundedMap(ResourceLocation.CODEC, Codec.intRange(1, SLOTS)).fieldOf("shelves").codec();
    private record Shelf(List<AcquisitionResource> items, EnchantingStatRegistry.Stats stats) {}
    record Layout(List<AcquisitionRecipes.Input> shelves, float eterna, float quanta, float arcana) {}
    private final List<Shelf> stock;
    private final List<Layout> authored;
    private final boolean configured;
    private final float playerCap = (float) Ench.Attributes.MAX_ETERNA.value().getDefaultValue();

    InfusionShelves(ResourceManager resources, ICondition.IContext context) {
        var blocks = new TreeMap<ResourceLocation, EnchantingStatRegistry.Stats>();
        var providers = AcquisitionRecipes.preparedTags(BuiltInRegistries.BLOCK, context).getOrDefault(BlockTags.ENCHANTMENT_POWER_PROVIDER.location(), Set.of());
        for (var block : providers) {
            // The vanilla shelf supplies two Eterna, capped at thirty by the default stat block.
            if (block.equals(ResourceLocation.withDefaultNamespace("bookshelf"))) blocks.put(block, new EnchantingStatRegistry.Stats(30, 2, 0, 0, 0));
        }
        for (var definition : EnchantingStatRegistry.INSTANCE.getValues()) for (var block : definition.blocks) {
            if (block.asItem() == Items.AIR || block.asItem() instanceof net.minecraft.world.item.BlockItem item && item.getBlock() != block) continue;
            var state = block.defaultBlockState();
            blocks.put(BuiltInRegistries.ITEM.getKey(block.asItem()), new EnchantingStatRegistry.Stats(
                    EnchantingStatRegistry.getMaxEterna(state, null, null), EnchantingStatRegistry.getEterna(state, null, null),
                    EnchantingStatRegistry.getQuanta(state, null, null), EnchantingStatRegistry.getArcana(state, null, null), 0));
        }
        var groups = new LinkedHashMap<EnchantingStatRegistry.Stats, List<AcquisitionResource>>();
        blocks.forEach((item, stats) -> {
            if (stats.eterna() != 0 || stats.quanta() != 0 || stats.arcana() != 0)
                groups.computeIfAbsent(stats, unused -> new ArrayList<>()).add(AcquisitionResource.item(item));
        });
        stock = groups.entrySet().stream().map(row -> new Shelf(List.copyOf(row.getValue()), row.getKey()))
                .sorted(Comparator.comparingDouble(s -> s.stats().maxEterna())).toList();
        var profiles = new PackData(resources).read("forgebound/acquisition_infusion_setups", SETUP);
        configured = !profiles.isEmpty();
        authored = new ArrayList<>();
        for (var profile : profiles.values()) {
            var request = profile.value();
            if (request.values().stream().mapToLong(Integer::longValue).sum() > SLOTS || !blocks.keySet().containsAll(request.keySet())) continue;
            var parts = new ArrayList<Shelf>();
            var counts = new ArrayList<Integer>();
            new TreeMap<>(request).forEach((id, count) -> {
                parts.add(new Shelf(List.of(AcquisitionResource.item(id)), blocks.get(id)));
                counts.add(count);
            });
            authored.add(build(parts, counts.stream().mapToInt(Integer::intValue).toArray()));
        }
    }

    List<Layout> layouts(InfusionRecipe target, List<InfusionRecipe> candidates, ItemStack sample) {
        if (configured) return authored.stream().filter(layout -> winner(candidates, sample, layout) == target).toList();
        var found = new ArrayList<Layout>();
        var bare = build(List.of(), new int[0]);
        if (winner(candidates, sample, bare) == target) return List.of(bare);
        var singles = new HashSet<Shelf>();
        var caps = new TreeSet<Float>();
        for (var shelf : stock) {
            var one = search(List.of(shelf), target, candidates, sample);
            if (one != null) { found.add(one); singles.add(shelf); }
            if (shelf.stats().maxEterna() >= target.getRequirements().eterna()) caps.add(shelf.stats().maxEterna());
        }
        for (int i = 0; i < stock.size(); i++) for (int j = i + 1; j < stock.size(); j++) {
            var left = stock.get(i);
            var right = stock.get(j);
            if (singles.contains(left) || singles.contains(right)) continue;
            var layout = search(List.of(left, right), target, candidates, sample);
            if (layout != null) found.add(layout);
        }
        // A narrow window may need a third shelf. Try lower-cap shelves first so progression
        // never depends solely on an advanced shelf made from the target itself.
        for (float cap : caps) {
            boolean available = found.stream().anyMatch(layout -> layout.shelves().stream().allMatch(input -> stock.stream()
                    .anyMatch(shelf -> shelf.items().equals(input.resources()) && shelf.stats().maxEterna() <= cap)));
            if (available) break;
            int witnesses = 0;
            for (int k = 2; k < stock.size() && witnesses < 8; k++) {
                var upper = stock.get(k);
                if (upper.stats().maxEterna() != cap) continue;
                for (int i = 0; i < k && witnesses < 8; i++) for (int j = i + 1; j < k && witnesses < 8; j++) {
                    var layout = search(List.of(stock.get(i), stock.get(j), upper), target, candidates, sample);
                    if (layout != null) { found.add(layout); witnesses++; }
                }
            }
            if (witnesses > 0) break;
        }
        return List.copyOf(found);
    }

    private Layout search(List<Shelf> shelves, InfusionRecipe target, List<InfusionRecipe> candidates, ItemStack sample) {
        int n = shelves.size();
        var last = shelves.getLast().stats();
        if (last.maxEterna() > 0 && Math.min(playerCap, last.maxEterna()) < target.getRequirements().eterna()) return null;
        var counts = new int[n];
        for (int used = n; used <= SLOTS; used++) {
            for (int a = n == 1 ? used : 1; a <= used - n + 1; a++) {
                counts[0] = a;
                if (n == 1) {
                    var hit = test(shelves, counts, target, candidates, sample);
                    if (hit != null) return hit;
                } else for (int b = n == 2 ? used - a : 1; b <= used - a - n + 2; b++) {
                    counts[1] = b;
                    if (n == 3) counts[2] = used - a - b;
                    var hit = test(shelves, counts, target, candidates, sample);
                    if (hit != null) return hit;
                }
            }
        }
        return null;
    }

    private Layout test(List<Shelf> shelves, int[] counts, InfusionRecipe target, List<InfusionRecipe> candidates, ItemStack sample) {
        float q = 15, a = 0, e = 0, group = 0;
        for (int i = 0; i < counts.length; i++) {
            var stats = shelves.get(i).stats();
            q += counts[i] * stats.quanta();
            a += counts[i] * stats.arcana();
            group += counts[i] * stats.eterna();
            if (i + 1 == counts.length || stats.maxEterna() != shelves.get(i + 1).stats().maxEterna()) {
                e += group;
                if (stats.maxEterna() > 0) e = Math.min(stats.maxEterna(), e);
                group = 0;
            }
        }
        var min = target.getRequirements();
        var max = target.getMaxRequirements();
        if (!near(Math.clamp(e, 0, playerCap), min.eterna(), max.eterna()) || !near(Math.clamp(q, 0, 100), min.quanta(), max.quanta())
                || !near(Math.clamp(a, 0, 100), min.arcana(), max.arcana())) return null;
        // Reject shadowed candidates before allocating an actual layout. Exact limits are checked below.
        for (var earlier : candidates) {
            if (earlier == target) break;
            if (earlier.matches(sample, Math.clamp(e, 0, playerCap), Math.clamp(q, 0, 100), Math.clamp(a, 0, 100))) return null;
        }
        var layout = build(shelves, counts);
        return winner(candidates, sample, layout) == target ? layout : null;
    }

    private static boolean near(float value, float min, float max) {
        return value + 0.001f >= min && (max < 0 || value - 0.001f <= max);
    }

    private Layout build(List<Shelf> shelves, int[] counts) {
        var builder = new EnchantmentTableStats.Builder();
        var inputs = new ArrayList<AcquisitionRecipes.Input>();
        for (int i = 0; i < counts.length; i++) {
            var shelf = shelves.get(i);
            var s = shelf.stats();
            for (int j = 0; j < counts[i]; j++) {
                builder.addEterna(s.eterna(), s.maxEterna());
                builder.addQuanta(s.quanta());
                builder.addArcana(s.arcana());
            }
            inputs.add(new AcquisitionRecipes.Input(shelf.items(), counts[i], true));
        }
        var stats = builder.build();
        return new Layout(List.copyOf(inputs), Math.min(playerCap, stats.tableEterna()), stats.quanta(), stats.arcana());
    }

    private static InfusionRecipe winner(List<InfusionRecipe> candidates, ItemStack sample, Layout layout) {
        for (var recipe : candidates) if (recipe.matches(sample, layout.eterna(), layout.quanta(), layout.arcana())) return recipe;
        return null;
    }
}
