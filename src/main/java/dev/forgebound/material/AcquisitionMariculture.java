package dev.forgebound.material;

import mariculture.domain.fish.LiveFish;
import mariculture.domain.fishery.FishRecipes;
import mariculture.domain.magic.Binding;
import mariculture.domain.magic.Jewelry;
import mariculture.domain.magic.JewelryMaterial;
import mariculture.domain.magic.JewelryType;
import mariculture.domain.pearl.Oyster;
import mariculture.domain.pearl.PearlColor;
import mariculture.platform.Stacks;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.conditions.ICondition;

import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;
import static dev.forgebound.material.AcquisitionSpecialSupply.add;

final class AcquisitionMariculture {
    static final AcquisitionResource EGGS = item(LiveFish.EGGS);
    static final AcquisitionResource WATER = new AcquisitionResource(AcquisitionResource.Kind.FLUID, ResourceLocation.withDefaultNamespace("water"));
    private static final AcquisitionResource WORKED = item("mariculture:worked_item");
    private static final AcquisitionResource OYSTER = item("mariculture:oyster");
    private static final AcquisitionResource SAND = item("minecraft:sand");
    private static final AcquisitionResource ANVIL = item("mariculture:anvil");
    private static final AcquisitionResource HAMMER = item("mariculture:hammer");
    private static final AcquisitionResource CAVIAR = item(FishRecipes.CAVIAR);

    private AcquisitionMariculture() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> caviar,
                       List<AcquisitionProcessSources.Job> jewelry, ResourceManager resources, HolderLookup.Provider registries,
                       ICondition.IContext context) {
        if (jewelry.stream().anyMatch(job -> job.tier() > 0)) {
            pearls(routes, resources, registries);
            AcquisitionExperience.append(routes, resources, registries);
            for (var job : jewelry) if (job.tier() > 0) jewelry(routes, job);
        }
        if (caviar.stream().noneMatch(job -> job.tier() > 0)) return;
        var counts = MarineFishSupply.append(routes, resources, registries, context);
        boolean plainEggs = routes.containsKey(EGGS);
        // Include clutch sizes carried by independently authored stack-producing recipes.
        for (var key : List.copyOf(routes.keySet())) if (isClutch(key)) counts.add(Integer.parseInt(key.id().getPath().substring("fish_eggs/eggs_left/".length())));
        if (!counts.isEmpty()) {
            var choices = counts.stream().map(AcquisitionMariculture::clutch).sorted().toList();
            add(routes, id("fish_feeder/eggs"), EGGS, List.of(new Input(choices, 1, false)), 1, 1, 0, 1, 0, "viable_clutch");
        }
        for (var job : caviar) if (job.tier() > 0) {
            for (int count : counts) {
                int result = caviarYield(count);
                add(routes, job.id(), CAVIAR, List.of(Input.consume(clutch(count), 1)), result, result, 0,
                        job.tier(), job.process(), "eggs_left/" + count);
            }
            // The native recipe also accepts a plain egg item, yielding exactly one.
            if (plainEggs) add(routes, job.id(), CAVIAR, List.of(Input.consume(EGGS, 1)), 1, 1, 0, job.tier(), job.process(), "plain_fish_eggs");
        }
    }

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("mariculture", path); }
    static AcquisitionResource clutch(int eggs) { return EGGS.state("eggs_left/" + eggs); }

    private static boolean isClutch(AcquisitionResource key) {
        return key.kind() == AcquisitionResource.Kind.ITEM_STATE && key.id().getNamespace().equals("mariculture")
                && key.id().getPath().startsWith("fish_eggs/eggs_left/");
    }

    static int caviarYield(int count) {
        return (int) Math.clamp(Math.ceilDiv((long)count, 650L), 1L, 64L);
    }

    static AcquisitionResource stackState(ItemStack stack) {
        var value = Stacks.toDomain(stack);
        if (value.is(LiveFish.EGGS)) {
            var egg = LiveFish.egg(value);
            return egg == null ? EGGS : clutch(egg.fertility());
        }
        var type = JewelryType.byItem(value.item());
        var binding = Jewelry.binding(value);
        var material = Jewelry.material(value);
        if (type != null && binding != null && material != null) return piece(type, binding, material);
        return null;
    }

    private static void pearls(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources, HolderLookup.Provider registries) {
        if (!AcquisitionLaserDrill.availableDimensions(resources, registries).contains(ResourceLocation.withDefaultNamespace("overworld"))) return;
        var settings = Oyster.Settings.LEGACY;
        var pool = Oyster.table(settings);
        int total = pool.stream().mapToInt(Oyster.Weighted::weight).sum();
        int sand = pool.stream().filter(entry -> entry.item().equals(Oyster.SAND)).mapToInt(Oyster.Weighted::weight).sum();
        double grow = 1d / settings.growthOneIn();
        // Sand rolled back into the oyster stays there for its next random tick.
        double spent = grow * (total - sand) / total;
        var inputs = List.of(Input.keep(OYSTER, 1), Input.keep(WATER, 1000), new Input(List.of(SAND), 1, false, spent));
        for (var entry : pool) {
            if (JewelryMaterial.byItem(entry.item()) == null) continue;
            double rate = grow * entry.weight() / total;
            var pearl = item(entry.item());
            add(routes, id("oyster/mixed/" + pearl.id().getPath()), pearl, inputs, 0, rate, 1, 2, 0,
                    "water_above/ordinary_base/random_tick/one_in_" + settings.growthOneIn() + "/weight_" + entry.weight() + "_of_" + total);
        }
        for (var color : PearlColor.values()) {
            var pearl = item(Oyster.pearl(color));
            var base = item(id(color.id() + "_pearl_block"));
            if (!BuiltInRegistries.ITEM.containsKey(base.id())) continue;
            add(routes, id("oyster/seeded/" + color.id()), pearl, List.of(Input.keep(OYSTER, 1), Input.keep(WATER, 1000),
                    Input.keep(base, 1), new Input(List.of(SAND), 1, false, grow)), 0, grow, 1, 2, 0, "water_above/matching_pearl_block/random_tick");
        }
    }

    static List<AcquisitionResource> jewelryChoices(ResourceLocation carrier, net.minecraft.world.item.crafting.Ingredient predicate) {
        var type = JewelryType.byItem(carrier.toString());
        if (type == null) return List.of();
        var matches = new TreeSet<AcquisitionResource>();
        for (var binding : Binding.values()) for (var material : JewelryMaterial.values()) {
            if (predicate.test(Stacks.toLoader(Jewelry.create(type, binding, material)))) matches.add(piece(type, binding, material));
        }
        return List.copyOf(matches);
    }

    private static AcquisitionResource piece(JewelryType type, Binding binding, JewelryMaterial material) {
        return item(type.item()).state("finished/" + binding.id() + "/" + material.id());
    }

    private static void jewelry(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionProcessSources.Job job) {
        int durability = BuiltInRegistries.ITEM.get(HAMMER.id()).getDefaultInstance().getMaxDamage();
        for (var type : JewelryType.values()) {
            String pattern = String.join("", Jewelry.pattern(type));
            int binders = (int) pattern.chars().filter(ch -> ch == 'A').count();
            int gems = (int) pattern.chars().filter(ch -> ch == 'B').count();
            var finished = new TreeSet<AcquisitionResource>();
            for (var binding : Binding.values()) {
                var bindingItem = item(binding.item(type));
                var bindingStock = item(type.item()).state("binding_stock/" + binding.id());
                for (var material : JewelryMaterial.values()) {
                    var pearl = item(material.item());
                    var result = piece(type, binding, material);
                    if (!BuiltInRegistries.ITEM.containsKey(pearl.id()) || !BuiltInRegistries.ITEM.containsKey(bindingItem.id())) continue;
                    finished.add(result);
                    var suffix = type.id() + "/" + binding.id() + "/" + material.id();
                    int hits = Math.max(1, Jewelry.hits(type, binding, material));
                    var shaped = item(type.item()).state("first_forging/" + binding.id() + "/" + material.id());
                    boolean supplied = routes.containsKey(result);
                    finish(routes, job, WORKED.state(suffix), shaped, List.of(Input.consume(pearl, gems), Input.consume(bindingItem, binders)), hits, durability);
                    add(routes, shaped.id(), result, List.of(Input.consume(shaped, 1)), 1, 1, 0, 1, 0, "finished_jewelry");
                    // Reworking changes the pearl only and must start with an independently produced binding.
                    var originals = supplied ? List.of(shaped, result).stream().sorted().toList() : List.of(shaped);
                    add(routes, shaped.id(), bindingStock, List.of(new Input(originals, 1, false)), 1, 1, 0, 1, 0, "existing_finished_binding");
                    finish(routes, job, WORKED.state("rework/" + suffix), result,
                            List.of(Input.consume(bindingStock, 1), Input.consume(pearl, 1)), Math.max(1, hits / 3), durability);
                }
            }
            if (!finished.isEmpty()) add(routes, id("anvil/finished/" + type.id()), item(type.item()),
                    List.of(new Input(List.copyOf(finished), 1, false)), 1, 1, 0, 1, 0, "finished_jewelry");
        }
    }

    private static void finish(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionProcessSources.Job job,
                               AcquisitionResource blank, AcquisitionResource result, List<Input> ingredients, int hits, int durability) {
        add(routes, job.id(), blank, ingredients, 1, 1, 0, job.tier(), job.process(), "worked_item/" + hits + "_hits");
        var hammer = durability > 0 ? new Input(List.of(HAMMER), 1, false, 1d / durability) : Input.keep(HAMMER, 1);
        // Manual work checks for experience. The platform damages the hammer only on the finishing strike.
        add(routes, id("anvil/" + blank.id().getPath()), result, List.of(Input.consume(blank, 1), Input.keep(ANVIL, 1),
                hammer, Input.keep(AcquisitionExperience.POINT, 1)), 1, 1, hits, job.tier(), 0, "manual_anvil/experience_available");
    }
}
