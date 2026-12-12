package dev.forgebound.equipment;

import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.compat.recipes.BrowserProcess;
import dev.forgebound.metallurgy.CastingRecipe;
import dev.forgebound.metallurgy.FoundrySupplies;
import dev.forgebound.metallurgy.MeltingRecipe;
import dev.forgebound.metallurgy.MetallurgyContent;
import dev.forgebound.metallurgy.AlloyRecipe;
import dev.forgebound.processing.RecipeSource;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.fluids.FluidStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Function;

/** Resolved material sources and recipes for the active server data. */
public record EffectiveRecipeCatalog(List<Entry> recipes, List<WorkshopSources.Forming> forming,
                                     Map<ResourceLocation, List<ResourceLocation>> itemsByMaterial,
                                     Map<ResourceLocation,List<ItemStack>> variantsByMaterial, FoundrySupplies foundry) {
    private static final Map<ResourceManager, Cached> ACTIVE = new WeakHashMap<>();

    private static final class Cached {
        private final RecipeSource source;
        private final EffectiveRecipeCatalog catalogue;
        private List<Entry> workshopRecipes;
        private List<BrowserRecipe> decorations;
        private final Map<ResourceLocation,List<BrowserRecipe>> machineRows = new HashMap<>();

        private Cached(RecipeSource source, EffectiveRecipeCatalog catalogue) {
            this.source = source;
            this.catalogue = catalogue;
        }
    }
    private record MeltInput(Item item,DataComponentPatch components) {}

    public EffectiveRecipeCatalog(List<Entry> recipes,List<WorkshopSources.Forming> forming,
                                  Map<ResourceLocation,List<ResourceLocation>> itemsByMaterial) {
        this(recipes,forming,itemsByMaterial,Map.of(),FoundrySupplies.compile(recipes));
    }

    public EffectiveRecipeCatalog(List<Entry> recipes,List<WorkshopSources.Forming> forming,
                                  Map<ResourceLocation,List<ResourceLocation>> itemsByMaterial,FoundrySupplies foundry) {
        this(recipes,forming,itemsByMaterial,Map.of(),foundry);
    }

    public record Entry(RecipeHolder<?> holder, boolean generated, List<ItemStack> inputs,
                        @Nullable MetallurgyContent.CastingPreview casting) {
        public ItemStack output(HolderLookup.Provider registries) {
            return casting == null ? holder.value().getResultItem(registries) : casting.output();
        }

        public boolean recyclingLimit() {
            return generated && holder.value() instanceof MeltingRecipe && inputs.stream().anyMatch(stack -> EquipmentContent.castCharge(stack)!=null);
        }
    }

    public static EffectiveRecipeCatalog current(ServerLevel level) {
        var resources = level.getServer().getResourceManager();
        var source = RecipeSource.current(level);
        var cached = ACTIVE.get(resources);
        if (cached == null || cached.source != source) {
            cached = new Cached(source, collect(level));
            ACTIVE.put(resources, cached);
        }
        return cached.catalogue;
    }

    public List<Entry> workshopRecipes(ServerLevel level) {
        var cached = ACTIVE.get(level.getServer().getResourceManager());
        if (cached == null || cached.catalogue != this) return withTreatments(level);
        if (cached.workshopRecipes == null) cached.workshopRecipes = withTreatments(level);
        return cached.workshopRecipes;
    }

    private List<Entry> withTreatments(ServerLevel level) {
        // Assembly samples use the ordinary part supply catalogue and can then be processed as workpieces.
        var workpieces = assemblies(level).stream().filter(recipe -> recipe.tool().kind().usesPotionCoating())
                .map(EffectiveAssemblyCatalog.Recipe::output).toList();
        var treatments = MetallurgyContent.treatmentPreviews(level, workpieces);
        if (treatments.isEmpty()) return recipes;
        var entries = new ArrayList<>(recipes);
        treatments.forEach((holder, previews) -> {
            for (int index = 0; index < previews.size(); index++) {
                var preview = previews.get(index);
                var recipe = index == 0 ? holder : new RecipeHolder<>(holder.id().withSuffix("/" + index), holder.value());
                entries.add(new Entry(recipe, index != 0, preview.molds(), preview));
            }
        });
        return List.copyOf(entries);
    }

    public List<EffectiveAssemblyCatalog.Recipe> assemblies(ServerLevel level) {
        return EffectiveAssemblyCatalog.current(level,this);
    }

    /** Use the same effective groups for the manual, both recipe browsers and the SDK. */
    public List<BrowserRecipe> machineRows(ServerLevel level,ResourceLocation id,BrowserProcess process) {
        var cached = ACTIVE.get(level.getServer().getResourceManager());
        if (cached == null || cached.catalogue != this) return process.browserRecipes(level,id);
        return cached.machineRows.computeIfAbsent(id,key -> List.copyOf(process.browserRecipes(level,key)));
    }

    public List<BrowserRecipe> decorations(ServerLevel level) {
        var cached = ACTIVE.get(level.getServer().getResourceManager());
        if (cached == null || cached.catalogue != this) return decorationExamples(level);
        if (cached.decorations == null) cached.decorations = decorationExamples(level);
        return cached.decorations;
    }

    private List<BrowserRecipe> decorationExamples(ServerLevel level) {
        var castShield = recipes.stream().filter(entry -> entry.casting() != null)
                .filter(entry -> EquipmentContent.gearKind(entry.casting().output()) == ToolKind.PLATE_SHIELD
                        && EquipmentDecorations.acceptsBanner(entry.casting().output()))
                .min(Comparator.comparing(entry -> entry.generated() ? BrowserRecipe.syntheticId(entry.holder().id()) : entry.holder().id()))
                .map(entry -> entry.casting().output());
        return EquipmentDecorations.examples(level,assemblies(level),castShield);
    }

    private static EffectiveRecipeCatalog collect(ServerLevel level) {
        var workshop = new WorkshopSources(level);
        var forming = workshop.forming();
        var authoredInputs = new HashMap<ResourceLocation, List<ItemStack>>();
        forming.stream().filter(route -> !route.generated()).forEach(route -> authoredInputs.put(route.id(), route.inputs()));
        var entries = new ArrayList<Entry>();
        var recipes = level.getRecipeManager().getRecipes().stream().sorted(Comparator.comparing(RecipeHolder::id)).toList();
        var generatedCasts = MetallurgyContent.defaultEquipmentRecipes(level).toList();
        var casting = MetallurgyContent.castingPreviews(level,generatedCasts);
        var resolvedMelts = new HashMap<MeltInput,Optional<RecipeHolder<MeltingRecipe>>>();
        Function<ItemStack,Optional<RecipeHolder<MeltingRecipe>>> melt = stack -> resolvedMelts.computeIfAbsent(
                new MeltInput(stack.getItem(),stack.getComponentsPatch()),ignored -> MetallurgyContent.activeMelting(level,stack));
        var activeAlloys = MetallurgyContent.activeAlloys(level).stream().map(RecipeHolder::id).collect(java.util.stream.Collectors.toSet());
        recipes.stream().filter(holder -> !(holder.value() instanceof AlloyRecipe) || activeAlloys.contains(holder.id()))
                .forEach(holder -> add(entries,holder,false,authoredInputs,casting,melt));
        generatedCasts.stream().sorted(Comparator.comparing(RecipeHolder::id))
                .forEach(holder -> add(entries,holder,true,authoredInputs,casting,melt));
        MetallurgyContent.defaultPartRecyclingRecipes(level).sorted(Comparator.comparing(RecipeHolder::id))
                .forEach(holder -> add(entries,holder,true,authoredInputs,casting,melt));
        return new EffectiveRecipeCatalog(List.copyOf(entries),forming,workshop.registeredItemsByMaterial(),
                workshop.variantsByMaterial(),FoundrySupplies.compile(entries));
    }

    private static void add(List<Entry> entries,RecipeHolder<?> holder,boolean generated,Map<ResourceLocation,List<ItemStack>> authoredInputs,
                            Map<ResourceLocation,List<MetallurgyContent.CastingPreview>> casting,
                            Function<ItemStack,Optional<RecipeHolder<MeltingRecipe>>> melt) {
        switch (holder.value()) {
            case PartRecipe ignored -> {
                var inputs = authoredInputs.get(holder.id());
                if (inputs != null) entries.add(new Entry(holder, false, inputs, null));
            }
            case CastingRecipe recipe -> {
                var variants = casting.getOrDefault(holder.id(),List.of());
                for (int index=0;index<variants.size();index++) {
                    var preview = variants.get(index);
                    var source = index == 0 ? holder : new RecipeHolder<>(holder.id().withPrefix("/casting_variant/").withSuffix("/"+index),recipe);
                    entries.add(new Entry(source,generated || index!=0,preview.molds(),preview));
                }
            }
            case MeltingRecipe melting -> {
                var inputs = Arrays.stream(melting.ingredient().getItems()).filter(stack -> melt.apply(stack)
                        .filter(match -> match.id().equals(holder.id()) && match.value().temperature()==melting.temperature()
                                && FluidStack.matches(match.value().fluid(),melting.fluid())).isPresent()).toList();
                if (!inputs.isEmpty()) entries.add(new Entry(holder,generated,inputs,null));
            }
            default -> entries.add(new Entry(holder, generated, List.of(), null));
        }
    }
}
