package dev.forgebound.material;

import dev.shadowsoffire.apothic_enchanting.Ench;
import dev.shadowsoffire.apothic_enchanting.table.infusion.InfusionRecipe;
import dev.shadowsoffire.apothic_enchanting.util.MiscUtil;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.conditions.ICondition;

import java.util.*;

import static dev.forgebound.material.AcquisitionProcessSources.*;
import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;
import static dev.forgebound.material.AcquisitionSpecialSupply.add;

/** The cost graph uses the same stack-sensitive matching, recipe precedence and assembly as the table. */
final class AcquisitionInfusion {
    private static final AcquisitionResource TABLE = item("apothic_enchanting:apothic_enchanting_table");
    private static final AcquisitionResource LEAD = item("apothic_enchanting:ender_lead");
    private static final AcquisitionResource WITCH_LEAD = LEAD.state("captured/minecraft/witch");
    private static final AcquisitionResource CHARM_ITEM = item("apotheosis:potion_charm");
    private record Sample(ItemStack stack, AcquisitionResource resource) {}
    private record Output(AcquisitionResource resource, int count) {}
    private AcquisitionInfusion() {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, Map<ResourceLocation, List<Job>> jobs,
                       Map<ResourceLocation, Recipe<?>> nativeCrafts, ResourceManager resources, HolderLookup.Provider registries,
                       ICondition.IContext context, RecipeManager manager, AcquisitionSalvaging salvage) {
        var charms = charms(routes, jobs.getOrDefault(CHARM, List.of()), nativeCrafts, registries);
        var enabled = new HashMap<ResourceLocation, Job>();
        for (var type : List.of(INFUSION, KEEP_INFUSION, CHARM_INFUSION)) for (var job : jobs.getOrDefault(type, List.of())) {
            if (job.tier() > 0) enabled.put(job.id(), job);
        }
        if (enabled.isEmpty()) return;
        var fuels = AcquisitionRecipes.preparedTags(BuiltInRegistries.ITEM, context).getOrDefault(Tags.Items.ENCHANTING_FUELS.location(), Set.of())
                .stream().sorted().map(AcquisitionResource::item).toList();
        if (fuels.isEmpty()) return;
        InfusionShelfSupply.append(routes, resources, registries);
        if (net.neoforged.fml.ModList.get().isLoaded("apotheosis")) {
            InfusionAdventureSupply.append(routes, resources, registries, salvage);
        }
        boundWitch(routes, resources, registries, context);
        AcquisitionExperience.append(routes, resources, registries);
        var shelves = new InfusionShelves(resources, context);
        var ordered = manager.getAllRecipesFor(Ench.RecipeTypes.INFUSION).stream()
                .sorted(Comparator.comparingDouble((RecipeHolder<InfusionRecipe> row) -> row.value().getRequirements().eterna()).reversed()).toList();
        for (var holder : ordered) {
            var job = enabled.get(holder.id());
            if (job == null) continue;
            var recipe = holder.value();
            boolean charm = BuiltInRegistries.RECIPE_SERIALIZER.getKey(recipe.getSerializer()).equals(CHARM_INFUSION);
            var samples = charm ? charms : samples(recipe);
            var groups = new LinkedHashMap<List<InfusionRecipe>, List<Sample>>();
            for (var sample : samples) {
                var competing = ordered.stream().map(RecipeHolder::value).filter(other -> other.getInput().test(sample.stack())).toList();
                if (competing.contains(recipe)) groups.computeIfAbsent(competing, unused -> new ArrayList<>()).add(sample);
            }
            int variant = 0;
            for (var group : groups.entrySet()) {
                var example = group.getValue().getFirst().stack();
                var layouts = shelves.layouts(recipe, group.getKey(), example);
                if (layouts.isEmpty()) continue;
                var setupId = job.id().withPrefix("infusion_setup/").withSuffix("/" + variant++);
                var bench = new AcquisitionResource(AcquisitionResource.Kind.ITEM_STATE, setupId);
                for (var layout : layouts) {
                    var installed = new ArrayList<>(layout.shelves());
                    installed.add(Input.keep(TABLE, 1));
                    add(routes, setupId, bench, installed, 1, 1, 0, job.tier(), 0,
                            "readable_shelves/eterna_" + layout.eterna() + "/quanta_" + layout.quanta() + "/arcana_" + layout.arcana());
                }
                var witness = layouts.getFirst();
                int rolledLevel = Math.round(Math.max(1.5f, witness.eterna()));
                if (rolledLevel < 3) rolledLevel++;
                int level = Math.min(rolledLevel, Math.max(3, (int)Math.ceil(recipe.getRequirements().eterna())));
                int xp = MiscUtil.getExpCostForSlot(level, 2);
                var results = new LinkedHashMap<Output, Set<AcquisitionResource>>();
                for (var sample : group.getValue()) {
                    var stack = recipe.assemble(sample.stack(), witness.eterna(), witness.quanta(), witness.arcana());
                    if (stack.isEmpty()) continue;
                    var output = charm ? charm(stack) : item(BuiltInRegistries.ITEM.getKey(stack.getItem()));
                    if (output != null) results.computeIfAbsent(new Output(output, stack.getCount()), unused -> new TreeSet<>()).add(sample.resource());
                }
                for (var entry : results.entrySet()) {
                    var output = entry.getKey();
                    var input = List.of(Input.keep(bench, 1), new Input(List.copyOf(entry.getValue()), 1, false),
                            new Input(fuels, 3, false), Input.consume(AcquisitionExperience.POINT, xp));
                    add(routes, job.id(), output.resource(), input, output.count(), output.count(), 1, job.tier(), job.process(),
                            "infusion/third_slot/level_" + Math.max(3, level) + "/xp_" + xp);
                }
            }
        }
    }

    private static List<Sample> samples(InfusionRecipe recipe) {
        var samples = new ArrayList<Sample>();
        for (var stack : recipe.getInput().getItems()) {
            if (stack.isEmpty() || !recipe.getInput().test(stack)) continue;
            var normal = item(BuiltInRegistries.ITEM.getKey(stack.getItem()));
            if (stack.getComponentsPatch().isEmpty()) samples.add(new Sample(stack, normal));
            else if (normal.equals(LEAD) && stack.get(Ench.Components.LEASHED_ENTITY_TYPE) == EntityType.WITCH) {
                // The actual lead also carries entity NBT and a display name. Strict one-component predicates do not match it.
                var captured = stack.copy();
                captured.set(Ench.Components.LEASHED_ENTITY_NAME, EntityType.WITCH.getDescription());
                var nbt = new net.minecraft.nbt.CompoundTag();
                nbt.putString("id", "minecraft:witch");
                captured.set(DataComponents.ENTITY_DATA, net.minecraft.world.item.component.CustomData.of(nbt));
                if (recipe.getInput().test(captured)) samples.add(new Sample(captured, WITCH_LEAD));
            }
        }
        return samples;
    }

    private static void boundWitch(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceManager resources,
                                   HolderLookup.Provider registries, ICondition.IContext context) {
        var witch = ResourceLocation.withDefaultNamespace("witch");
        var tags = AcquisitionRecipes.preparedTags(BuiltInRegistries.ENTITY_TYPE, context);
        if (tags.getOrDefault(Tags.EntityTypes.BOSSES.location(), Set.of()).contains(witch)
                || tags.getOrDefault(Tags.EntityTypes.CAPTURING_NOT_SUPPORTED.location(), Set.of()).contains(witch)
                || !SigilAcquisitionSites.canSpawn(registries, AcquisitionLaserDrill.availableBiomes(resources, registries), witch)) return;
        add(routes, WITCH_LEAD.id(), WITCH_LEAD, List.of(Input.consume(LEAD, 1)), 1, 1, 1, 3, 0, "capture_living_unmounted_witch");
    }

    static AcquisitionResource charm(ItemStack stack) {
        if (!BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(CHARM_ITEM.id())) return null;
        var contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null || contents.potion().isEmpty()) return null;
        var potion = contents.potion().orElseThrow().unwrapKey().orElseThrow().location();
        return AcquisitionPotions.typed(CHARM_ITEM.id(), potion, stack.has(DataComponents.UNBREAKABLE) ? "/unbreakable" : "");
    }

    static List<AcquisitionResource> charmChoices(Ingredient predicate) {
        var choices = new TreeSet<AcquisitionResource>();
        for (var potion : BuiltInRegistries.POTION.holders().toList()) {
            var stack = BuiltInRegistries.ITEM.get(CHARM_ITEM.id()).getDefaultInstance();
            stack.set(DataComponents.POTION_CONTENTS, new PotionContents(potion));
            if (predicate.test(stack)) choices.add(charm(stack));
            stack.set(DataComponents.UNBREAKABLE, new net.minecraft.world.item.component.Unbreakable(true));
            if (predicate.test(stack)) choices.add(charm(stack));
        }
        return List.copyOf(choices);
    }

    private static List<Sample> charms(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<Job> jobs,
                                       Map<ResourceLocation, Recipe<?>> recipes, HolderLookup.Provider registries) {
        if (!BuiltInRegistries.ITEM.containsKey(CHARM_ITEM.id())) return List.of();
        var available = new LinkedHashMap<AcquisitionResource, Sample>();
        for (var potion : BuiltInRegistries.POTION.holders().toList()) {
            var bottle = PotionContents.createItemStack(Items.POTION, potion);
            var named = AcquisitionPotions.typed(ResourceLocation.withDefaultNamespace("potion"), potion.key().location(), "");
            var example = BuiltInRegistries.ITEM.get(CHARM_ITEM.id()).getDefaultInstance();
            example.set(DataComponents.POTION_CONTENTS, new PotionContents(potion));
            var key = charm(example);
            if (routes.containsKey(key)) available.put(key, new Sample(example, key));
            for (var job : jobs) {
                if (job.tier() <= 0 || !(recipes.get(job.id()) instanceof ShapedRecipe shape)) continue;
                var stacks = new ArrayList<ItemStack>();
                var inputs = new ArrayList<Input>();
                for (var ingredient : shape.getIngredients()) {
                    if (ingredient.isEmpty()) { stacks.add(ItemStack.EMPTY); continue; }
                    if (ingredient.test(bottle)) {
                        stacks.add(bottle.copy());
                        inputs.add(Input.consume(named, 1));
                    } else {
                        var choices = Arrays.stream(ingredient.getItems()).filter(stack -> !stack.isEmpty() && stack.getComponentsPatch().isEmpty()
                                && !stack.has(DataComponents.POTION_CONTENTS)).toList();
                        if (choices.isEmpty()) break;
                        stacks.add(choices.getFirst().copy());
                        inputs.add(new Input(choices.stream().map(stack -> item(BuiltInRegistries.ITEM.getKey(stack.getItem()))).distinct().sorted().toList(), 1, false));
                    }
                }
                if (stacks.size() != shape.getIngredients().size()) continue;
                var grid = CraftingInput.of(shape.getWidth(), shape.getHeight(), stacks);
                if (!shape.matches(grid, null)) continue;
                var output = shape.assemble(grid, registries);
                var resource = charm(output);
                if (resource == null) continue;
                available.put(resource, new Sample(output, resource));
                add(routes, job.id(), resource, AcquisitionRecipes.combineInputs(inputs), output.getCount(), output.getCount(), 0,
                        job.tier(), job.process(), "matching_potion_bottles/" + potion.key().location());
            }
        }
        if (!available.isEmpty()) add(routes, CHARM_ITEM.id().withPrefix("crafting/"), CHARM_ITEM,
                List.of(new Input(available.keySet().stream().sorted().toList(), 1, false)), 1, 1, 0, 1, 0, "named_potion_charm");
        return List.copyOf(available.values());
    }
}
