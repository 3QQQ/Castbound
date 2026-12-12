package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Uses authored filled vials and the machine's own matching and crafting rules. */
final class AcquisitionSoulBinding {
    static final ResourceLocation SERIALIZER = ResourceLocation.parse("enderio:soul_binding");
    private static final ResourceLocation VIAL = ResourceLocation.parse("enderio:soul_vial");
    private static final int TANK_CAPACITY = 10_000;

    record Profile(AcquisitionSalvaging.Profile vial, Optional<AcquisitionSalvaging.Profile> ingredient) {
        static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                AcquisitionSalvaging.Profile.CODEC.fieldOf("soul_vial").forGetter(Profile::vial),
                AcquisitionSalvaging.Profile.CODEC.optionalFieldOf("ingredient").forGetter(Profile::ingredient)
        ).apply(fields, Profile::new));
    }

    private record Native(Constructor<?> input, Method ingredient, Method levels, Method fluidFromLevel,
                          Method matches, Method craft, Method item) {
        static Native find(Class<?> recipe) throws ReflectiveOperationException {
            var input = Class.forName(recipe.getName() + "$Input");
            var experienceUtil = Class.forName("com.enderio.enderio.foundation.util.ExperienceUtil");
            var output = Class.forName("com.enderio.core.common.recipes.OutputStack");
            return new Native(input.getConstructor(ItemStack.class, ItemStack.class, FluidStack.class), recipe.getMethod("input"),
                    recipe.getMethod("experience"), experienceUtil.getMethod("getFluidFromLevel", int.class),
                    recipe.getMethod("matches", input, Level.class), recipe.getMethod("craft", input, RegistryAccess.class), output.getMethod("getItem"));
        }
    }

    private AcquisitionSoulBinding() {}

    static void nativeCaptures(net.minecraft.server.MinecraftServer server,
                               Map<AcquisitionResource,List<AcquisitionRecipes.Route>> routes, Set<ResourceLocation> biomes,
                               AcquisitionRecipes.NativeRules machines) {
        var jobs = machines.jobs(SERIALIZER);
        if (jobs.isEmpty()) return;
        var experienceTag = net.neoforged.neoforge.common.Tags.Fluids.EXPERIENCE;
        var fluids = BuiltInRegistries.FLUID.getTag(experienceTag).stream().flatMap(values -> values.stream())
                .filter(h -> h.value().defaultFluidState().isSource()).map(h -> new AcquisitionResource(AcquisitionResource.Kind.FLUID,
                        BuiltInRegistries.FLUID.getKey(h.value()))).sorted().toList();
        var ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        try {
            var soul = Class.forName("com.enderio.enderio.api.soul.Soul");
            var typeOf = soul.getMethod("entityTypeId");
            var of = soul.getMethod("of", net.minecraft.world.entity.EntityType.class);
            var vialFor = Class.forName("com.enderio.enderio.content.tools.vials.SoulVialItem").getMethod("forSoul", soul);
            var bound = Class.forName("com.enderio.enderio.api.soul.SoulBoundUtils").getMethod("getBoundSoul", ItemStack.class);
            var status = Class.forName("com.enderio.enderio.foundation.util.EntityCaptureUtils").getMethod("getCapturableStatus", net.minecraft.world.entity.EntityType.class);
            var authored = new java.util.HashMap<ResourceLocation,List<Optional<ItemStack>>>();
            for (var entry : new PackData(server.getResourceManager()).read("forgebound/acquisition_soul_binding_profiles", Profile.CODEC).values()) {
                var profile = entry.value();
                var vial = decode(profile.vial(), ops);
                var stock = profile.ingredient().flatMap(p -> decode(p, ops));
                if (vial.isEmpty() || profile.ingredient().isPresent() && stock.isEmpty()) continue;
                var stored = bound.invoke(null, vial.get());
                if (stored != null) {
                    var mob = (ResourceLocation)typeOf.invoke(stored);
                    if (mob != null) authored.computeIfAbsent(mob, unused -> new ArrayList<>()).add(stock);
                }
            }
            var recipeManager = server.getRecipeManager();
            var api = Native.find(recipeManager.byKey(jobs.getFirst().id()).orElseThrow().value().getClass());
            var sites = new java.util.HashMap<ResourceLocation,Optional<String>>();
            for (var job : jobs) {
                var mob = AcquisitionRecipes.location(job.recipe().get("entity_type"));
                if (job.tier() <= 0 || mob == null) continue;
                var entity = BuiltInRegistries.ENTITY_TYPE.getOptional(mob).orElse(null);
                if (entity == null || !((Enum<?>)status.invoke(null, entity)).name().equals("CAPTURABLE")) continue;
                var site = sites.computeIfAbsent(mob, ignored -> Optional.ofNullable(SoulCaptureSites.source(server, biomes, entity, mob)));
                if (site.isEmpty()) continue;
                var recipe = recipeManager.byKey(job.id()).orElseThrow().value();
                long amount = (long)api.fluidFromLevel().invoke(null, (int)api.levels().invoke(recipe));
                if (amount < 0 || amount > TANK_CAPACITY || amount > 0 && fluids.isEmpty()) continue;
                var tank = amount == 0 ? FluidStack.EMPTY : new FluidStack(BuiltInRegistries.FLUID.get(fluids.getFirst().id()),(int)amount);
                var vial = (ItemStack)vialFor.invoke(null, of.invoke(null,entity));
                var ingredient = (Ingredient)api.ingredient().invoke(recipe);
                for (var stack : plainSamples(ingredient)) {
                    if (authored.getOrDefault(mob,List.of()).stream().anyMatch(s -> s.isEmpty() || ItemStack.isSameItemSameComponents(s.get(),stack))) continue;
                    var input = (net.minecraft.world.item.crafting.RecipeInput)api.input().newInstance(vial,stack,tank);
                    if (!winner(server, recipe, input, job.id())) continue;
                    var outputs = (List<?>)api.craft().invoke(recipe, input, server.registryAccess());
                    var output = plainResult(outputs, api, stack);
                    if (output.isEmpty()) continue;
                    var spent = new ArrayList<AcquisitionRecipes.Input>();
                    spent.add(AcquisitionRecipes.Input.consume(AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(stack.getItem())),1));
                    spent.add(AcquisitionRecipes.Input.keep(AcquisitionResource.item(VIAL),1));
                    spent.add(AcquisitionRecipes.Input.keep(AcquisitionResource.item("enderio:soul_binder"),1));
                    if (amount > 0) spent.add(new AcquisitionRecipes.Input(fluids,(int)amount,false));
                    AcquisitionProcessSources.emit(routes, job, spent, Map.of(AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(output.getItem())),
                            new AcquisitionProcessSources.Amount(output.getCount(),output.getCount())), job.tier(), 1,
                            "capture/" + mob + "/" + site.get() + "/empty_vial_returned/xp_mb_" + amount);
                }
            }
            var juice = new AcquisitionResource(AcquisitionResource.Kind.FLUID, ResourceLocation.parse("enderio:fluid_xp_juice_still"));
            if (fluids.contains(juice)) {
                var perPoint = Class.forName("com.enderio.enderio.foundation.util.ExperienceUtil").getField("EXP_TO_FLUID").getInt(null);
                if (perPoint <= 0) return;
                AcquisitionExperience.append(routes,server.getResourceManager(),server.registryAccess());
                var point = AcquisitionRecipes.Input.consume(AcquisitionExperience.POINT,1);
                AcquisitionSpecialSupply.add(routes, ResourceLocation.parse("enderio:sources/xp_obelisk_deposit"), juice,
                        List.of(point, AcquisitionRecipes.Input.keep(AcquisitionResource.item("enderio:xp_obelisk"),1)), perPoint, perPoint, 1, 2, 0, "player_xp_deposit");
                AcquisitionSpecialSupply.add(routes, ResourceLocation.parse("enderio:sources/experience_rod_deposit"), juice,
                        List.of(point, AcquisitionRecipes.Input.keep(AcquisitionResource.item("enderio:experience_rod"),1),
                                AcquisitionRecipes.Input.keep(AcquisitionResource.item("enderio:soul_binder"),1)), perPoint, perPoint, 1, 2, 0, "player_xp_into_binder");
            }
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            dev.forgebound.Forgebound.LOGGER.warn("Could not read Ender IO capture rules for material pricing", incompatible);
        }
    }

    @SuppressWarnings({"rawtypes","unchecked"})
    private static boolean winner(net.minecraft.server.MinecraftServer server, Recipe<?> recipe,
                                  net.minecraft.world.item.crafting.RecipeInput input, ResourceLocation expected) {
        net.minecraft.world.item.crafting.RecipeType<Recipe<net.minecraft.world.item.crafting.RecipeInput>> type =
                (net.minecraft.world.item.crafting.RecipeType) recipe.getType();
        return server.getRecipeManager().getRecipeFor(type,input,server.overworld()).map(holder -> holder.id().equals(expected)).orElse(false);
    }

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs,
                       Map<ResourceLocation, Recipe<?>> recipes, ResourceManager resources, HolderLookup.Provider registries,
                       Set<ResourceLocation> experienceFluids) {
        if (jobs.isEmpty() || !BuiltInRegistries.ITEM.containsKey(VIAL)) return;
        var profiles = new PackData(resources).read("forgebound/acquisition_soul_binding_profiles", Profile.CODEC);
        if (profiles.isEmpty()) return;
        var fluids = experienceFluids.stream().filter(id -> BuiltInRegistries.FLUID.containsKey(id)
                && BuiltInRegistries.FLUID.get(id).defaultFluidState().isSource())
                .map(id -> new AcquisitionResource(AcquisitionResource.Kind.FLUID, id)).sorted().toList();
        var ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        try {
            var api = Native.find(recipes.get(jobs.getFirst().id()).getClass());
            for (var entry : profiles.values()) {
                var profile = entry.value();
                var vial = decode(profile.vial(), ops).orElse(ItemStack.EMPTY);
                if (vial.isEmpty() || !BuiltInRegistries.ITEM.getKey(vial.getItem()).equals(VIAL)) continue;
                var ingredient = profile.ingredient().flatMap(stack -> decode(stack, ops));
                if (profile.ingredient().isPresent() && ingredient.isEmpty()) continue;
                var selected = new HashSet<ResourceLocation>();
                for (var job : jobs) {
                    var recipe = recipes.get(job.id());
                    long experience = (long) api.fluidFromLevel().invoke(null, (int) api.levels().invoke(recipe));
                    if (experience < 0 || experience > TANK_CAPACITY || experience > 0 && fluids.isEmpty()) continue;
                    var nativeIngredient = (Ingredient) api.ingredient().invoke(recipe);
                    var candidates = ingredient.map(List::of).orElseGet(() -> plainSamples(nativeIngredient));
                    for (var stack : candidates) {
                        if (!nativeIngredient.test(stack)) continue;
                        var item = BuiltInRegistries.ITEM.getKey(stack.getItem());
                        if (selected.contains(item)) continue;
                        var fluid = experience == 0 ? FluidStack.EMPTY : new FluidStack(BuiltInRegistries.FLUID.get(fluids.getFirst().id()), (int) experience);
                        var input = api.input().newInstance(vial, stack, fluid);
                        // This recipe checks the input stacks and soul data only.
                        if (!(boolean) api.matches().invoke(recipe, input, null)) continue;
                        selected.add(item);
                        if (job.tier() == 0) continue;
                        var outputs = (List<?>) api.craft().invoke(recipe, input, registries instanceof RegistryAccess access ? access : null);
                        emit(routes, job, profile, entry.id(), stack, item, experience, fluids, outputs, api);
                    }
                }
            }
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Optional versions without this machine API continue to run their own recipes.
        }
    }

    private static Optional<ItemStack> decode(AcquisitionSalvaging.Profile input, RegistryOps<JsonElement> ops) {
        return ItemStack.STRICT_CODEC.parse(ops, input.stack().convert(JsonOps.INSTANCE).getValue()).result()
                .filter(stack -> !stack.isEmpty() && stack.getCount() == 1);
    }

    private static List<ItemStack> plainSamples(Ingredient ingredient) {
        var samples = new ArrayList<ItemStack>();
        for (var stack : ingredient.getItems()) {
            if (!stack.isEmpty() && stack.getComponentsPatch().isEmpty()) samples.add(stack.getItem().getDefaultInstance());
        }
        return samples;
    }

    private static void emit(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionProcessSources.Job job,
                             Profile profile, ResourceLocation profileId, ItemStack stack, ResourceLocation ingredient, long experience,
                             List<AcquisitionResource> fluids, List<?> outputs, Native api) throws ReflectiveOperationException {
        var result = plainResult(outputs, api, stack);
        if (result.isEmpty()) return;
        var inputs = new ArrayList<AcquisitionRecipes.Input>();
        var stateful = !stack.getComponentsPatch().isEmpty();
        if (!stateful) inputs.add(new AcquisitionRecipes.Input(List.of(AcquisitionResource.item(ingredient)), 1, false));
        inputs.add(new AcquisitionRecipes.Input(List.of(AcquisitionResource.item(VIAL)), 1, true));
        if (experience > 0) inputs.add(new AcquisitionRecipes.Input(fluids, (int) experience, false));
        int tier = Math.max(profile.vial().tier(), profile.ingredient().map(AcquisitionSalvaging.Profile::tier).orElse(1));
        var output = AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(result.getItem()));
        AcquisitionProcessSources.emit(routes, job, inputs, Map.of(output, new AcquisitionProcessSources.Amount(result.getCount(), result.getCount())),
                Math.max(job.tier(), tier), stateful ? 2 : 1, "soul_binding_profile/" + profileId);
    }

    private static ItemStack plainResult(List<?> outputs, Native api, ItemStack stack) throws ReflectiveOperationException {
        if (outputs.size() != 2) return ItemStack.EMPTY;
        var result = (ItemStack)api.item().invoke(outputs.getFirst());
        var remainder = (ItemStack)api.item().invoke(outputs.getLast());
        return !result.isEmpty() && result.getComponentsPatch().isEmpty() && !result.is(stack.getItem()) && remainder.getCount() == 1
                && ItemStack.isSameItemSameComponents(remainder, BuiltInRegistries.ITEM.get(VIAL).getDefaultInstance()) ? result : ItemStack.EMPTY;
    }
}
