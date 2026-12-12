package dev.forgebound.guide;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.compat.recipes.BrowserCatalog;
import dev.forgebound.compat.recipes.BrowserProcess;
import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.equipment.ClassicModifierCatalog;
import dev.forgebound.equipment.ClassicModifierRecipe;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.PartRecipe;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.equipment.ToolPartDefinition;
import dev.forgebound.equipment.WorkshopDefaults;
import dev.forgebound.equipment.WorkshopSources;
import dev.forgebound.equipment.EffectiveRecipeCatalog;
import dev.forgebound.equipment.EffectiveAssemblyCatalog;
import dev.forgebound.equipment.MaintenanceCatalog;
import dev.forgebound.equipment.PartInformation;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialData;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.processing.RecipeSource;
import dev.forgebound.material.PackData;
import dev.forgebound.material.MaterialSurvey;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.MaterialSync;
import dev.forgebound.metallurgy.AlloyRecipe;
import dev.forgebound.metallurgy.CastingRecipe;
import dev.forgebound.metallurgy.FoundrySupplies;
import dev.forgebound.metallurgy.MeltingRecipe;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.neoforged.neoforge.fluids.FluidStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static dev.forgebound.guide.GuideData.Section.*;

final class GuideCatalog {
    private static final String KEY = "guide.forgebound.";
    private static final ResourceLocation START = id("getting_started");
    private static final int INLINE_SLOT_CHOICES = 24;
    private static final int SLOT_CHOICES_PER_PAGE = 192;
    private final MaterialCatalog materials;
    private final ClassicModifierCatalog modifiers;
    private final MaterialTraits traits;
    private final FoundrySupplies foundry;
    private final Map<ResourceLocation, WorkshopDefaults.Plan> workshop;
    private final Map<ResourceLocation, List<ItemStack>> workshopInputs;
    private final Map<ResourceLocation, List<ItemStack>> variantInputs;
    private final Map<ResourceLocation, ResourceLocation> materialPreviews;
    private final Map<ResourceLocation, Map<ResourceLocation,Integer>> formableMaterialTraits;
    private final Map<ResourceLocation, ToolPartDefinition> parts = new TreeMap<>();
    private final Map<ResourceLocation, Acquisition> acquisition;
    private final Map<GuideData.Key, Component> titles = new LinkedHashMap<>();
    private final Map<GuideData.Key, Function<ServerPlayer, List<GuideData.Line>>> pages = new LinkedHashMap<>();
    private final RecipeSource source;
    private final Map<GuideData.Key, GuideData.RecipeCard> bookRecipes = new HashMap<>();
    private final Map<GuideData.Key, Supplier<GuideData.RecipeGrid>> craftingGrids = new HashMap<>();
    private final Map<GuideData.Key, Supplier<BrowserRecipe>> diagrams = new HashMap<>();
    private final Map<ResourceLocation, List<GuideData.Key>> itemRecipes = new TreeMap<>();
    private final Map<ResourceLocation, List<GuideData.Key>> partRecipes = new TreeMap<>();
    private final Map<ResourceLocation, List<GuideData.Key>> installedPartRecipes = new TreeMap<>();
    private final Map<ResourceLocation, List<GuideData.Key>> fluidRecipes = new TreeMap<>();
    private final Map<ResourceLocation, List<GuideData.Key>> itemAcquisition = new TreeMap<>();
    private final Map<ResourceLocation, List<GuideData.Key>> fluidAcquisition = new TreeMap<>();
    private final Map<ResourceLocation, List<GuideData.Key>> assemblies = new TreeMap<>();
    private final Map<String, List<GuideData.Key>> elementSurveys = new TreeMap<>();
    private final Map<ResourceLocation, List<GuideData.Key>> materialSurveys = new TreeMap<>();
    private final GuideData.Index index;
    private final List<GuideData.IndexChunk> chunks;
    private final GuideData.ProcessCards processCards;
    private final GuideData.ManualCards manualCards;

    GuideCatalog(ServerPlayer player) {
        this(player.server);
    }

    GuideCatalog(MinecraftServer server) {
        var workshopContent = Set.copyOf(dev.forgebound.api.v1.ForgeboundApi.workshopNamespaces());
        var resources = server.getResourceManager();
        var registries = server.registryAccess();
        materials = MaterialReload.get(resources);
        traits = MaterialReload.traitRules(resources);
        workshop = MaterialReload.workshop(resources);
        var level = server.overworld();
        source = RecipeSource.current(level);
        modifiers = ClassicModifierCatalog.current(level);
        var recipes = EffectiveRecipeCatalog.current(level);
        foundry = recipes.foundry();
        variantInputs = recipes.variantsByMaterial();
        var previews = new TreeMap<ResourceLocation, ResourceLocation>();
        recipes.itemsByMaterial().forEach((material, items) -> java.util.stream.Stream.concat(
                variantInputs.getOrDefault(material,List.of()).stream(),
                items.stream().map(item -> new ItemStack(BuiltInRegistries.ITEM.get(item))))
                .flatMap(stack -> MaterialReload.inputModel(resources, stack, material).stream()).findFirst()
                .ifPresent(model -> previews.put(material, model)));
        materialPreviews = Map.copyOf(previews);
        var inputs = new HashMap<ResourceLocation, List<ItemStack>>();
        var forming = new HashMap<ResourceLocation, WorkshopSources.Forming>();
        for (var route : recipes.forming()) {
            if (route.generated()) inputs.put(route.id(), route.inputs());
            else forming.put(route.id(), route);
        }
        workshopInputs = Map.copyOf(inputs);
        parts.putAll(EquipmentContent.nativeParts());
        parts.putAll(MaterialReload.toolParts(resources));
        var castEquipment = new ArrayList<ItemStack>();
        acquisition = loadAcquisition(resources, recipes.itemsByMaterial(), parts);
        add(ACQUISITION, START, label("intro.title"), ignored -> startPage());
        for (var material : materials.materialIds().stream().sorted().toList()) {
            add(MATERIALS, material, name("material", material), viewer -> materialPage(material));
            var acquisitionRoute = acquisition.get(material);
            if (acquisitionRoute != null) {
                var key = add(ACQUISITION, material, name("material", material), viewer -> acquisitionPage(material));
                sourceItems(acquisitionRoute).forEach(item -> relate(itemAcquisition, item, key));
                acquisitionRoute.fluids().forEach(fluid -> relate(fluidAcquisition, fluid, key));
            }
        }
        parts.forEach((part, definition) -> add(PARTS, part, partTitle(part), viewer -> partPage(viewer, part, definition)));
        for (var route : recipes.forming()) {
            var part = registeredPartId(route.result());
            if (part != null) diagrams.putIfAbsent(new GuideData.Key(PARTS, part), () -> BrowserCatalog.partRow(route));
        }
        var recipeOps = RegistryOps.create(JsonOps.INSTANCE, registries);
        var shieldReplates = new LinkedHashMap<ResourceLocation,List<GuideData.Key>>();
        var modifierRecipeCounts = modifiers.availableRecipes().stream().collect(java.util.stream.Collectors.groupingBy(
                holder -> holder.value().modifier(),java.util.stream.Collectors.counting()));
        recipes.workshopRecipes(level).stream().sorted(java.util.Comparator.comparing(entry -> entry.holder().id()))
                .forEach(entry -> {
                    var holder = entry.holder();
                    Recipe<?> recipe = holder.value();
                    if (recipe instanceof ClassicModifierRecipe && modifiers.routes(holder.id()).isEmpty()) return;
                    var preview = entry.casting();
                    ItemStack output = entry.output(registries);
                    ResourceLocation type = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
                    var external = fluidAcquisition.isEmpty() ? null : ExternalMelting.read(recipe, recipeOps)
                            .filter(process -> process.outputs().stream().anyMatch(liquid -> fluidAcquisition.containsKey(fluidId(liquid))))
                            .orElse(null);
                    if (!workshopContent.contains(holder.id().getNamespace())
                            && (type == null || !workshopContent.contains(type.getNamespace()))
                            && (output.isEmpty() || (!workshopContent.contains(itemId(output).getNamespace())
                                    && !itemAcquisition.containsKey(itemId(output)))) && external == null) return;
                    Component outputName = recipe instanceof AlloyRecipe alloy ? alloy.result().getHoverName()
                            : recipe instanceof MeltingRecipe melting ? melting.fluid().getHoverName()
                            : external != null ? external.outputs().getFirst().getHoverName()
                            : recipe instanceof dev.forgebound.equipment.ClassicModifierRecipe modifier
                                    ? dev.forgebound.equipment.ClassicModifierRecipe.modifierName(modifier.modifier())
                            : output.isEmpty() ? Component.literal(holder.id().getPath()) : display(output);
                    var subtitle = recipe instanceof ClassicModifierRecipe modifier
                            && modifierRecipeCounts.getOrDefault(modifier.modifier(),0L) > 1
                            ? modifierPaymentName(modifiers.routes(holder.id()).getFirst()) : recipeKind(recipe, external);
                    var key = add(RECIPES, holder.id(), label("recipe.title", outputName, subtitle),
                            viewer -> recipePage(level,entry,output,external,null));
                    if (recipe instanceof PartRecipe && forming.containsKey(holder.id())) {
                        var route = forming.get(holder.id());
                        diagrams.put(key, () -> BrowserCatalog.partRow(route));
                    } else if (recipe instanceof ClassicModifierRecipe modifier) {
                        addModifierPaymentDiagrams(level,key,entry,modifier);
                    } else if (recipe instanceof MeltingRecipe || recipe instanceof CastingRecipe || recipe instanceof AlloyRecipe
                            || recipe instanceof BrowserProcess) {
                        diagrams.put(key, () -> firstProcessRow(level, entry));
                    }
                    if (!recipe.isSpecial() && (recipe instanceof ShapedRecipe || recipe instanceof ShapelessRecipe)) {
                        craftingGrids.put(key, () -> recipeGrid(recipe, output));
                    }
                    if (ManualContents.hasRecipeCard(key)) {
                        var grid = recipeGrid(recipe, output);
                        if (grid != null) bookRecipes.put(key, grid.legacy());
                    }
                    if (external != null) external.outputs().forEach(liquid -> relate(fluidRecipes, fluidId(liquid), key));
                    if (recipe instanceof AlloyRecipe alloy) relate(fluidRecipes, fluidId(alloy.result()), key);
                    else if (recipe instanceof MeltingRecipe melting) {
                        relate(fluidRecipes, fluidId(melting.fluid()), key);
                        if (holder.id().getPath().startsWith("melting/workshop_part/")) {
                            var part = registeredPartId(melting.ingredient().getItems()[0]);
                            if (part != null) relate(partRecipes, part, key);
                        }
                    }
                    if (!output.isEmpty()) {
                        var part = registeredPartId(output);
                        if (part != null) relate(partRecipes, part, key);
                        else relate(itemRecipes, itemId(output), key);
                        if (recipe instanceof CastingRecipe) {
                            if (part != null) diagrams.putIfAbsent(new GuideData.Key(PARTS, part), () -> firstProcessRow(level, entry));
                            castOutputParts(output, preview).forEach(installed -> relate(installedPartRecipes, installed, key));
                            var definition = EquipmentContent.gearDefinition(output);
                            if (definition != null) castEquipment.add(output);
                            if (definition != null && preview != null && preview.molds().stream()
                                    .anyMatch(mold -> EquipmentContent.gearKind(mold)==ToolKind.PLATE_SHIELD)) {
                                relate(shieldReplates,definition,key);
                            }
                        }
                    }
                });
        var sharedOptions = new LinkedHashMap<List<ResourceLocation>, List<GuideData.Key>>();
        var maintenance = MaintenanceCatalog.recipes(level);
        maintenance.forEach((id,examples) -> {
            var sample = examples.getFirst();
            var kind = EquipmentContent.gearKind(sample.equipment());
            var title = EquipmentContent.gearPartIds(sample.equipment()).isEmpty()
                    ? display(sample.equipment()) : equipmentTitle(id,kind);
            var replates = shieldReplates.getOrDefault(id,List.of());
            var key = add(RECIPES,id.withPrefix("maintenance/"),label("maintenance.title",title),
                    viewer -> maintenancePage(viewer,id,kind,examples,replates));
            diagrams.put(key, () -> BrowserCatalog.maintenanceRow(id, sample));
            for (var example : examples) {
                var exampleKey = add(RECIPES,example.viewerId(id),maintenanceExampleTitle(title,kind,example),
                        ignored -> maintenanceExamplePage(key,kind,example));
                diagrams.put(exampleKey, () -> BrowserCatalog.maintenanceRow(id,example));
            }
        });
        for (var assembly : recipes.assemblies(level)) {
            var id = assembly.id();
            var tool = assembly.tool();
            var recipeId = id.withPath("assembly/" + id.getPath());
            var choices = assembly.choices();
            var title = equipmentTitle(id,tool.kind());
            var choicePages = new ArrayList<List<GuideData.Key>>();
            var key = add(RECIPES, recipeId, label("assembly.title", title),
                    viewer -> assemblyPage(assembly,choicePages));
            diagrams.put(key, () -> BrowserCatalog.assemblyRow(assembly));
            for (int slot = 0; slot < choices.size(); slot++) {
                var available = choices.get(slot);
                for (var part : available) relate(assemblies, part, key);
                if (available.size() <= INLINE_SLOT_CHOICES) {
                    choicePages.add(List.of());
                    continue;
                }
                int index = slot;
                choicePages.add(sharedOptions.computeIfAbsent(available,
                        options -> addAssemblyChoices(id,index,assemblyRole(tool.kind(),index),options)));
            }
        }
        for (var element : materials.elements()) {
            add(ELEMENTS, elementKey(element.symbol()), elementTitle(element), viewer -> elementPage(element));
        }
        for (var row : recipes.decorations(level)) {
            var result = row.outputs().getFirst().items().getFirst();
            var key = add(RECIPES, row.id(), label("recipe.title", display(result), row.station().category.title()),
                    viewer -> row.details().stream().map(GuideData.Line::text).toList());
            diagrams.put(key, () -> row);
        }
        var modifierRecipes = new HashMap<String, List<ResourceLocation>>();
        var activeModifiers = new HashMap<ResourceLocation, ClassicModifierRecipe>();
        for (var holder : modifiers.availableRecipes()) {
            if (!titles.containsKey(new GuideData.Key(RECIPES,holder.id()))) continue;
            String modifier = holder.value().modifier();
            activeModifiers.put(holder.id(),holder.value());
            modifierRecipes.computeIfAbsent(modifier, ignored -> new ArrayList<>()).add(holder.id());
            var id = ResourceLocation.tryParse(modifier);
            var upgrade = id == null ? null : traits.upgrades().get(id);
            if (upgrade != null) upgrade.variantGroup().map(ResourceLocation::toString).filter(group -> !group.equals(modifier))
                    .ifPresent(group -> modifierRecipes.computeIfAbsent(group, ignored -> new ArrayList<>()).add(holder.id()));
        }
        var boundMaterials = new HashMap<ResourceLocation, List<ResourceLocation>>();
        formableMaterialTraits = PartInformation.formableMaterialTraits(traits, parts, recipes.assemblies(level), castEquipment);
        formableMaterialTraits.forEach((material,levels) -> levels.keySet().forEach(trait ->
                boundMaterials.computeIfAbsent(trait, ignored -> new ArrayList<>()).add(material)));
        boundMaterials.values().forEach(list -> list.sort(Comparator.naturalOrder()));
        MaterialReload.surveys(resources).forEach((batchId,batch) -> addSurvey(batchId,batch,modifierRecipes,activeModifiers,boundMaterials));
        index = new GuideData.Index(source.revision(), materials.preset(),
                titles.entrySet().stream().map(entry -> new GuideData.Entry(entry.getKey(), entry.getValue())).toList());
        chunks = index.chunks();
        processCards = processCards(level, recipes, maintenance);
        manualCards = manualCards(modifiers.preferredRecipes());
    }

    GuideData.Index index() { return index; }
    RecipeSource source() { return source; }
    List<GuideData.IndexChunk> chunks() { return chunks; }
    GuideData.ProcessCards processCards() { return processCards; }
    GuideData.ManualCards handbookCards() { return manualCards; }

    GuideData.AssemblyDiagram assemblyDiagram(GuideData.Key key, int page) {
        if (key.section() != RECIPES || !key.id().getPath().startsWith("assembly/")) return null;
        var diagram = recipeDiagram(key, page);
        return diagram == null || diagram.recipe().assemblyKind() == null ? null
                : new GuideData.AssemblyDiagram(index.revision(), key, diagram.recipe());
    }

    GuideData.RecipeDiagram recipeDiagram(GuideData.Key key, int page) {
        var row = page == 0 ? diagrams.get(key) : null;
        var diagram = row == null ? null : row.get();
        return diagram == null ? null : new GuideData.RecipeDiagram(index.revision(), key, diagram);
    }

    private BrowserRecipe firstProcessRow(ServerLevel level, EffectiveRecipeCatalog.Entry entry) {
        var rows = BrowserCatalog.processRows(level, entry, modifiers);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void addModifierPaymentDiagrams(ServerLevel level,GuideData.Key key,EffectiveRecipeCatalog.Entry entry,
                                             ClassicModifierRecipe recipe) {
        var routes = modifiers.routes(key.id());
        diagrams.put(key,() -> modifiers.browserRecipe(recipe,routes.getFirst()));
        for (int index = 1; index < routes.size(); index++) {
            var payment = routes.get(index);
            var title = label("recipe.title",ClassicModifierRecipe.modifierName(recipe.modifier()),modifierPaymentName(payment));
            var detail = add(RECIPES,modifierPaymentId(key.id(),index),title,
                    viewer -> recipePage(level,entry,ItemStack.EMPTY,null,payment));
            diagrams.put(detail,() -> modifiers.browserRecipe(recipe,payment));
        }
    }

    private static ResourceLocation modifierPaymentId(ResourceLocation recipe,int index) {
        return BrowserRecipe.syntheticId(recipe.withPrefix("guide_modifier_payment/").withSuffix("/" + index));
    }

    static boolean isModifierPaymentPage(ResourceLocation id) {
        return BrowserRecipe.isSyntheticInGroup(id,"guide_modifier_payment");
    }

    private GuideData.ManualCards manualCards(List<RecipeHolder<ClassicModifierRecipe>> preferredModifiers) {
        var cards = new ArrayList<>(processCards.cards().stream().map(GuideData.ManualCard::fromProcess).toList());
        for (var holder : preferredModifiers) {
            var recipe = holder.value();
            var key = new GuideData.Key(RECIPES, holder.id());
            if (!ManualContents.classicModifierListed(recipe.modifier()) || !titles.containsKey(key)) continue;
            var rows = modifiers.browserRecipes(holder.id(), recipe);
            if (!rows.isEmpty()) cards.add(new GuideData.ManualCard(GuideData.modifierCard(recipe.modifier()), key, rows.getFirst()));
        }
        return new GuideData.ManualCards(index.revision(), cards);
    }

    GuideData.FoundryCards foundryCards() {
        return new GuideData.FoundryCards(index.revision(), processCards.cards().stream().filter(card -> card.topic().legacyFoundry()).toList());
    }

    private GuideData.ProcessCards processCards(ServerLevel level, EffectiveRecipeCatalog catalog,
                                                Map<ResourceLocation, List<MaintenanceCatalog.Example>> maintenance) {
        var cards = new ArrayList<GuideData.ProcessCard>();
        var entries = catalog.recipes();
        var melting = MetallurgyContent.activeMelting(level, new ItemStack(Items.RAW_COPPER));
        melting.ifPresent(holder -> addFoundryCard(cards, GuideData.ProcessTopic.MELT_COPPER,
                entries.stream().filter(entry -> entry.holder().id().equals(holder.id()))));

        var mold = new ItemStack(BuiltInRegistries.ITEM.get(id("ingot_cast")));
        addFoundryCard(cards, GuideData.ProcessTopic.CAST_COPPER, entries.stream().filter(entry ->
                entry.holder().value() instanceof CastingRecipe cast && !cast.basin() && entry.casting() != null
                        && fluidId(cast.fluid()).equals(id("molten_copper")) && cast.fluid().isComponentsPatchEmpty()
                        && entry.casting().molds().stream().anyMatch(candidate -> ItemStack.matches(candidate, mold))));

        MetallurgyContent.activeAlloys(level).stream().filter(holder -> fluidId(holder.value().result()).equals(id("molten_bronze"))
                && holder.value().result().isComponentsPatchEmpty()).findFirst().ifPresent(holder ->
                addFoundryCard(cards, GuideData.ProcessTopic.ALLOY_BRONZE, entries.stream().filter(entry -> entry.holder().id().equals(holder.id()))));

        var head = id("oak_pickaxe_head");
        catalog.forming().stream().filter(route -> head.equals(registeredPartId(route.result())))
                .min(Comparator.comparing((WorkshopSources.Forming route) -> route.inputs().stream().noneMatch(stack -> stack.is(Items.OAK_PLANKS)))
                        .thenComparing(WorkshopSources.Forming::generated).thenComparing(WorkshopSources.Forming::id))
                .ifPresent(route -> {
                    var authored = new GuideData.Key(RECIPES, route.id());
                    addProcessCard(cards, GuideData.ProcessTopic.FORM_PICKAXE_HEAD,
                            titles.containsKey(authored) ? authored : new GuideData.Key(PARTS, head), BrowserCatalog.partRow(route));
                });

        var starter = EffectiveAssemblyCatalog.starterPickaxe(catalog.assemblies(level));
        starter.ifPresent(row -> addProcessCard(cards, GuideData.ProcessTopic.ASSEMBLE_PICKAXE,
                        new GuideData.Key(RECIPES, row.id().withPrefix("assembly/")), BrowserCatalog.assemblyRow(row)));
        var pickaxe = starter.map(EffectiveAssemblyCatalog.Recipe::id).orElse(id("modular_pickaxe"));
        var examples = maintenance.getOrDefault(pickaxe, List.of());
        examples.stream().filter(MaintenanceCatalog.Example::repair).findFirst().ifPresent(example ->
                addProcessCard(cards, GuideData.ProcessTopic.REPAIR_PICKAXE, maintenanceKey(pickaxe,example), BrowserCatalog.maintenanceRow(pickaxe,example)));
        examples.stream().filter(example -> example.replacementSlot() == 0).findFirst().ifPresent(example ->
                addProcessCard(cards, GuideData.ProcessTopic.REPLACE_PICKAXE_HEAD, maintenanceKey(pickaxe,example), BrowserCatalog.maintenanceRow(pickaxe,example)));
        return new GuideData.ProcessCards(index.revision(), cards);
    }

    private void addProcessCard(List<GuideData.ProcessCard> cards, GuideData.ProcessTopic topic, GuideData.Key key, BrowserRecipe row) {
        if (titles.containsKey(key)) cards.add(new GuideData.ProcessCard(topic, key, row));
    }

    private void addFoundryCard(List<GuideData.ProcessCard> cards, GuideData.ProcessTopic topic, Stream<EffectiveRecipeCatalog.Entry> entries) {
        entries.flatMap(entry -> {
            var key = new GuideData.Key(RECIPES, entry.holder().id());
            return titles.containsKey(key) ? BrowserCatalog.foundryRow(entry).stream().map(row -> new GuideData.ProcessCard(topic, key, row))
                    : Stream.<GuideData.ProcessCard>empty();
        }).findFirst().ifPresent(cards::add);
    }

    GuideData.Page page(ServerPlayer viewer, GuideData.Key key, int number) {
        var page = pages.get(key);
        if (page == null || number < 0) return null;
        var lines = page.apply(viewer);
        int total = Math.max(1, Math.ceilDiv(lines.size(), GuideData.PAGE_LINE_LIMIT));
        number = GuideNavigation.page(number, total);
        int start = number * GuideData.PAGE_LINE_LIMIT;
        int end = start + Math.min(GuideData.PAGE_LINE_LIMIT, lines.size() - start);
        return new GuideData.Page(index.revision(), key, number, total, lines.subList(start, end),
                number == 0 ? java.util.Optional.ofNullable(bookRecipes.get(key)) : java.util.Optional.empty());
    }

    GuideData.CraftingDiagram craftingDiagram(GuideData.Key key, int page) {
        var supplier = page == 0 ? craftingGrids.get(key) : null;
        var grid = supplier == null ? null : supplier.get();
        return grid == null ? null : new GuideData.CraftingDiagram(index.revision(), key, grid);
    }

    private static GuideData.RecipeGrid recipeGrid(Recipe<?> recipe, ItemStack output) {
        if (recipe.isSpecial() || output.isEmpty() || recipe.getIngredients().isEmpty()) return null;
        int width;
        int height;
        boolean shapeless = false;
        if (recipe instanceof ShapedRecipe shaped) {
            width = shaped.getWidth();
            height = shaped.getHeight();
        } else if (recipe instanceof ShapelessRecipe) {
            shapeless = true;
            width = Math.min(3, recipe.getIngredients().size());
            height = Math.ceilDiv(recipe.getIngredients().size(), width);
        } else if (recipe instanceof net.minecraft.world.item.crafting.AbstractCookingRecipe) {
            width = height = 1;
        } else return null;
        if (width < 1 || width > 3 || height < 1 || height > 3 || recipe.getIngredients().size() > width * height) {
            return null;
        }
        var cells = new ArrayList<GuideData.GridCell>();
        for (var ingredient : recipe.getIngredients()) {
            var choices = Arrays.stream(ingredient.getItems()).filter(stack -> !stack.isEmpty() && ingredient.test(stack))
                    .limit(GuideData.RECIPE_CHOICES).map(ItemStack::copy).toList();
            if (choices.isEmpty() && !ingredient.isEmpty()) return null;
            cells.add(new GuideData.GridCell(choices));
        }
        while (cells.size() < width * height) cells.add(new GuideData.GridCell(List.of()));
        return new GuideData.RecipeGrid(width, height, cells, output.copy(), shapeless);
    }

    private GuideData.Key add(GuideData.Section section, ResourceLocation id, Component title,
                              Function<ServerPlayer, List<GuideData.Line>> page) {
        var key = new GuideData.Key(section, id);
        titles.put(key, title);
        pages.put(key, page);
        return key;
    }

    private static void relate(Map<ResourceLocation, List<GuideData.Key>> links, ResourceLocation id, GuideData.Key key) {
        var entries = links.computeIfAbsent(id, ignored -> new ArrayList<>());
        if (!entries.contains(key)) entries.add(key);
    }

    private List<GuideData.Line> startPage() {
        var lines = new ArrayList<GuideData.Line>();
        line(lines, "intro.book");
        line(lines, "intro.parts");
        for (String recipe : List.of("blank_pattern", "crafting_station", "stencil_table", "part_builder", "pattern_chest", "assembly_bench", "tool_forge",
                "grout", "seared_melter", "casting_table", "smeltery_controller", "seared_faucet")) {
            link(lines, RECIPES, id(recipe));
        }
        line(lines, "intro.preset", preset());
        for (var preset : List.of("classic", "hybrid", "scientific", "expert", "custom")) {
            line(lines, "preset." + preset);
        }
        return lines;
    }

    private List<GuideData.Line> materialPage(ResourceLocation material) {
        var body = materials.materialDefinition(material).data();
        var lines = new ArrayList<GuideData.Line>();
        line(lines, "preset_active", preset());
        line(lines, "material_meta", body.category(), body.state());
        if (!body.nominalMassFractions().isEmpty()) {
            line(lines, "composition", new TreeMap<>(body.nominalMassFractions()).entrySet().stream()
                    .map(entry -> entry.getKey() + " " + number(entry.getValue() * 100) + "%")
                    .collect(java.util.stream.Collectors.joining(" · ")));
            materials.composition(material).ifPresentOrElse(composition -> {
                line(lines, "molar_mass", range(composition.meanMolarMass(), 1));
                composition.atomicFractions().forEach((symbol, fraction) -> line(lines, "atomic_fraction", symbol, range(fraction, 100)));
            }, () -> line(lines, "composition_missing_weight"));
            new TreeMap<>(body.nominalMassFractions()).forEach((symbol, unused) -> link(lines, ELEMENTS, elementKey(symbol)));
        }
        if (acquisition.containsKey(material)) link(lines, ACQUISITION, material);
        else line(lines, "reference_only");
        var observations = new TreeMap<>(materials.observations(material));
        var preview = materialPreviews.get(material);
        if (preview == null && observations.containsKey(id("tensile_strength")) && observations.containsKey(id("density"))) {
            preview = id("pickaxe_head");
        }
        if (preview != null) {
            try {
                var stats = PartInformation.lines(materials.calculate(material, preview));
                if (!stats.isEmpty()) {
                    line(lines, "material_gameplay_stats");
                    stats.forEach(stat -> lines.add(GuideData.Line.text(stat)));
                }
            } catch (IllegalArgumentException unavailable) {
                // A model can require measurements which are unavailable for a reference-only material.
            }
        }
        var potential = formableMaterialTraits.getOrDefault(material,Map.of());
        if (!potential.isEmpty()) {
            line(lines,"material_trait_roles");
            potential.forEach((trait,level) -> lines.add(GuideData.Line.text(PartInformation.materialTrait(traits,trait,level,material))));
        }
        if (observations.values().stream().noneMatch(observed -> observed.measurement().provenance()
                .map(p -> p.evidence() != dev.forgebound.material.MaterialData.Evidence.GAME).orElse(true))) {
            line(lines, "no_measurements");
        }
        observations.forEach((property, observed) -> {
            var v = observed.measurement();
            line(lines, "value", name("property", property), number(v.value()), v.unit());
            v.provenance().ifPresentOrElse(source -> {
                var label = label("evidence." + source.evidence().getSerializedName());
                line(lines, "measurement_source", label, v.source(), source.locator().orElse(""));
                source.temperatureK().ifPresent(value -> line(lines, "temperature_k", number(value)));
                source.pressurePa().ifPresent(value -> line(lines, "pressure", number(value)));
                source.standardUncertainty().ifPresent(value -> line(lines, "uncertainty", number(value), v.unit()));
                source.sourceUrl().ifPresent(url -> sourceLink(lines, url));
            }, () -> line(lines, "measurement_source", label("evidence.legacy"), v.source(), ""));
            lines.add(GuideData.Line.text(Component.literal(v.conditions()).withStyle(ChatFormatting.GRAY)));
        });
        parts.forEach((id, part) -> {
            if (part.material().equals(material) || part.core().filter(core -> core.material().equals(material)).isPresent())
                link(lines, PARTS, id);
        });
        links(lines, materialSurveys.getOrDefault(material, List.of()));
        return lines;
    }

    private List<GuideData.Line> elementPage(MaterialData.Element element) {
        var lines = new ArrayList<GuideData.Line>();
        line(lines, "element_identity", element.atomicNumber(), element.symbol());
        element.standardAtomicWeight().ifPresentOrElse(weight -> line(lines, "atomic_weight", weight), () -> line(lines, "atomic_weight_missing"));
        element.representativeIsotopeMassNumber().ifPresent(number -> line(lines, "representative_isotope", number));
        sourceLink(lines, "https://physics.nist.gov/cgi-bin/Compositions/stand_alone.pl?ele=" + element.symbol() + "&ascii=html&isotype=all");
        materials.materialIds().stream().sorted().filter(material -> materials.materialDefinition(material).data()
                .nominalMassFractions().containsKey(element.symbol())).forEach(material -> link(lines, MATERIALS, material));
        links(lines, elementSurveys.getOrDefault(element.symbol(), List.of()));
        return lines;
    }

    private void addSurvey(ResourceLocation batchId, MaterialSurvey.Batch batch, Map<String, List<ResourceLocation>> modifierRecipes,
                           Map<ResourceLocation, ClassicModifierRecipe> activeModifiers,
                           Map<ResourceLocation, List<ResourceLocation>> boundMaterials) {
        var configured = traits.configuredIds();
        var registered = ForgeboundApi.traitIds();
        for (var term : batch.terms()) {
            var matched = term.runtimeTrait().orElseGet(() -> id(term.id()));
            var active = boundMaterials.getOrDefault(matched, List.of());
            var references = term.referenceMaterials().stream().filter(material -> !active.contains(material)).distinct().toList();
            var recipes = term.workshopModifier().stream().flatMap(modifier -> modifierRecipes.getOrDefault(modifier, List.of()).stream())
                    .distinct().filter(recipe -> titles.containsKey(new GuideData.Key(RECIPES, recipe))).toList();
            boolean bound = configured.contains(matched);
            boolean available = bound || registered.contains(matched) || traits.action(matched).isPresent() || traits.statBonus(matched, 1).isPresent();
            var key = add(SURVEY, MaterialSurvey.termKey(batchId, term.id()), label("survey_term_title", term.label(), term.id()), viewer -> {
                var lines = new ArrayList<GuideData.Line>();
                if (bound) line(lines, "survey_term_engine", traitName(matched));
                else if (available && recipes.isEmpty()) line(lines, "survey_term_bindable");
                else if (!available && recipes.isEmpty() && term.usageKey().isEmpty()) line(lines, "survey_term_only");
                if (available) lines.add(GuideData.Line.text(PartInformation.trait(traits, matched, 1)));
                term.usageKey().ifPresent(usage -> lines.add(GuideData.Line.text(Component.translatable(usage))));
                if (!active.isEmpty()) line(lines, "survey_term_bound_materials");
                active.forEach(material -> link(lines, MATERIALS, material));
                if (!references.isEmpty()) line(lines, "survey_reference_scope");
                references.forEach(material -> link(lines, MATERIALS, material));
                recipes.forEach(recipe -> link(lines, RECIPES, recipe));
                lines.add(GuideData.Line.text(label("survey_source", batch.source(), "词条库", term.row())));
                return lines;
            });
            active.forEach(material -> relate(materialSurveys, material, key));
            references.forEach(material -> relate(materialSurveys, material, key));
        }
        for (var candidate : batch.materials()) {
            var key = add(SURVEY, MaterialSurvey.candidateKey(batchId, candidate.id()),
                    label("survey_material_title", candidate.label(), candidate.id()), viewer -> surveyPage(batchId, batch, candidate));
            candidate.element().ifPresent(symbol -> elementSurveys.computeIfAbsent(symbol, ignored -> new ArrayList<>()).add(key));
            for (var material : candidate.references()) relate(materialSurveys, material, key);
        }
        batch.modifiers().ifPresent(table -> table.entries().forEach(modifier -> {
            var edition = Component.translatableWithFallback(KEY + "survey_modifier_edition." + modifier.edition(), modifier.edition());
            var category = Component.translatableWithFallback(KEY + "survey_modifier_category." + modifier.category(), modifier.category());
            add(SURVEY, MaterialSurvey.modifierKey(batchId, modifier), label("survey_modifier_title", modifier.label(), edition), viewer -> {
                var lines = new ArrayList<GuideData.Line>();
                line(lines, "survey_modifier_kind", category, modifier.id());
                var recipes = modifier.recipe().map(List::of).orElseGet(() -> modifierRecipes.getOrDefault(
                        modifier.workshopModifier().orElseGet(() -> id(modifier.id()).toString()), List.of())).stream()
                        .distinct().filter(recipe -> titles.containsKey(new GuideData.Key(RECIPES, recipe))).toList();
                if (recipes.isEmpty()) {
                    line(lines, "survey_modifier_reference_effect", modifier.effect());
                    modifier.acquisition().ifPresent(input -> line(lines, "survey_modifier_acquisition", input));
                    modifier.missingRecipeKey().ifPresent(usage -> lines.add(GuideData.Line.text(Component.translatable(usage))));
                } else addSurveyModifierRecipes(lines,recipes,activeModifiers,modifier.effect());
                modifier.usageKey().ifPresent(usage -> lines.add(GuideData.Line.text(Component.translatable(usage))));
                modifier.referenceMaterials().forEach(material -> link(lines, MATERIALS, material));
                line(lines, "survey_source", batch.source(), table.sheet(), modifier.row());
                return lines;
            });
        }));
    }

    private void addSurveyModifierRecipes(List<GuideData.Line> lines, List<ResourceLocation> recipes,
                                          Map<ResourceLocation, ClassicModifierRecipe> activeModifiers, String referenceEffect) {
        var groups = new LinkedHashMap<List<Component>, List<ResourceLocation>>();
        for (var recipe : recipes) {
            var definition = activeModifiers.get(recipe);
            List<Component> details;
            if (definition != null) details = modifiers.details(definition);
            else {
                var diagram = diagrams.get(new GuideData.Key(RECIPES,recipe));
                var row = diagram == null ? null : diagram.get();
                details = row == null ? List.of() : row.details().stream().skip(1).toList();
            }
            groups.computeIfAbsent(details, ignored -> new ArrayList<>()).add(recipe);
        }
        var common = new LinkedHashSet<>(groups.sequencedKeySet().getFirst());
        groups.keySet().forEach(common::retainAll);
        if (groups.size() == 1 && common.isEmpty()) line(lines,"survey_modifier_reference_effect",referenceEffect);
        common.forEach(detail -> lines.add(GuideData.Line.text(detail)));
        groups.forEach((details, ids) -> {
            ids.forEach(recipe -> link(lines,RECIPES,recipe));
            details.stream().filter(detail -> !common.contains(detail)).forEach(detail -> lines.add(GuideData.Line.text(detail)));
        });
    }

    private List<GuideData.Line> surveyPage(ResourceLocation batchId, MaterialSurvey.Batch batch, MaterialSurvey.Candidate candidate) {
        var lines = new ArrayList<GuideData.Line>();
        line(lines, "survey_source", batch.source(), "材料总表", candidate.row());
        line(lines, "survey_category", candidate.category());
        line(lines, "survey_instances", candidate.instances());
        if (candidate.languageOnly()) line(lines, "survey_language");
        if (!candidate.mods().isEmpty()) line(lines, "survey_mods", String.join(", ", candidate.mods()));
        candidate.element().ifPresent(symbol -> link(lines, ELEMENTS, elementKey(symbol)));
        if (!candidate.references().isEmpty()) line(lines, "survey_reference_scope");
        for (var material : candidate.references()) link(lines, MATERIALS, material);
        if (!candidate.terms().isEmpty()) line(lines, "survey_term_only");
        for (var term : candidate.terms()) link(lines, SURVEY, MaterialSurvey.termKey(batchId, term));
        return lines;
    }

    private static ResourceLocation elementKey(String symbol) { return id("element/" + symbol.toLowerCase(Locale.ROOT)); }

    private static Component elementTitle(MaterialData.Element element) {
        var name = Component.translatableWithFallback("element.forgebound." + element.symbol().toLowerCase(Locale.ROOT), element.name());
        return label("element_title", element.atomicNumber(), element.symbol(), name);
    }

    private static String range(MaterialCatalog.Range range, double scale) {
        String lower = number(range.lower() * scale);
        String upper = number(range.upper() * scale);
        return lower.equals(upper) ? lower : lower + " – " + upper;
    }

    private List<GuideData.Line> partPage(ServerPlayer player, ResourceLocation id, ToolPartDefinition definition) {
        var lines = new ArrayList<GuideData.Line>();
        line(lines, "part_role", definition.role().getSerializedName(), definition.model().toString());
        link(lines, MATERIALS, definition.material());
        link(lines, ACQUISITION, definition.material());
        line(lines, "preset_active", preset());
        var report = PartInformation.describe(player, id, definition);
        report.blocker().ifPresent(reason -> line(lines, "locked", reason.detail()));
        var stats = PartInformation.lines(report.evaluation().stats());
        if (stats.isEmpty() && report.evaluation().unavailable().isEmpty()) line(lines, "traits_only");
        stats.forEach(stat -> lines.add(GuideData.Line.text(stat)));
        report.evaluation().unavailable().ifPresent(error -> line(lines, "unavailable", error));
        report.core().ifPresent(core -> {
            line(lines, "bolt_insert", name("material", core.material()));
            link(lines, MATERIALS, core.material());
            PartInformation.lines(core.evaluation().stats()).forEach(stat -> lines.add(GuideData.Line.text(stat)));
            core.evaluation().unavailable().ifPresent(error -> line(lines, "unavailable", error));
        });
        new TreeMap<>(report.traits()).forEach((trait, level) -> lines.add(GuideData.Line.text(PartInformation.materialTrait(traits,trait,level,definition.material()))));
        var standalone = partRecipes.getOrDefault(id, List.of());
        var installed = installedPartRecipes.getOrDefault(id, List.of());
        var plan = workshop.get(id);
        var options = workshopInputs.get(id);
        if (plan != null && !standalone.isEmpty() && options == null
                && MaterialReload.requiresPartCasting(player.server.getResourceManager(), plan.pattern(), definition.material())) {
            lines.add(GuideData.Line.text(Component.translatable("container.forgebound.part_requires_casting")));
        }
        if (plan != null && options != null) {
            line(lines, "workshop_part", PartRecipe.patternStack(plan.pattern()).getHoverName(), plan.count());
            line(lines, "workshop_inputs", ingredient(Ingredient.of(options.toArray(ItemStack[]::new))));
        } else if (standalone.isEmpty() && installed.isEmpty()) line(lines, "no_part_recipe");
        links(lines, standalone);
        if (!installed.isEmpty()) {
            line(lines, "part_on_cast_equipment");
            links(lines, installed);
        }
        links(lines, assemblies.getOrDefault(id, List.of()));
        return lines;
    }

    private List<GuideData.Line> acquisitionPage(ResourceLocation material) {
        var route = acquisition.get(material);
        var lines = new ArrayList<GuideData.Line>();
        lines.add(GuideData.Line.text(Component.translatableWithFallback(route.description(), route.description())));
        link(lines, MATERIALS, material);
        var recipes = new LinkedHashSet<GuideData.Key>();
        var variants = variantInputs.getOrDefault(material,List.of());
        for (var id : sourceItems(route)) {
            var specimen = variants.stream().filter(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(id)).findFirst();
            if (specimen.isPresent()) line(lines,"acquisition_item",specimen.get().getHoverName(),id.toString());
            else BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> line(lines, "acquisition_item", item.getDescription(), id.toString()));
            recipes.addAll(itemRecipes.getOrDefault(id, List.of()));
        }
        if (!variants.isEmpty()) materials.acquisitionTier(material).ifPresent(tier -> line(lines,"acquisition_price_tier",tier));
        for (var id : route.itemTags()) {
            var values = BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, id));
            line(lines, values.filter(v -> v.size() > 0).isPresent() ? "tag_present" : "tag_missing", "#" + id);
        }
        for (var fluid : route.fluids()) {
            BuiltInRegistries.FLUID.getOptional(fluid).ifPresent(value ->
                    line(lines, "acquisition_fluid", new FluidStack(value, 1).getHoverName(), fluid.toString()));
            recipes.addAll(fluidRecipes.getOrDefault(fluid, List.of()));
        }
        links(lines, List.copyOf(recipes));
        for (var related : route.related()) link(lines, MATERIALS, related);
        parts.forEach((id, p) -> { if (p.material().equals(material)) link(lines, PARTS, id); });
        return lines;
    }

    private List<GuideData.Key> addAssemblyChoices(ResourceLocation tool, int slot, Component role, List<ResourceLocation> options) {
        var keys = new ArrayList<GuideData.Key>();
        for (int start = 0; start < options.size(); start += SLOT_CHOICES_PER_PAGE) {
            int end = Math.min(options.size(), start + SLOT_CHOICES_PER_PAGE);
            var optionId = tool.withPath("assembly_options/" + tool.getPath() + "/" + slot + "/" + keys.size());
            var title = label("assembly_choices", role, start + 1, end);
            var parts = options.subList(start, end);
            var key = add(RECIPES, optionId, title, viewer -> {
                var lines = new ArrayList<GuideData.Line>();
                lines.add(GuideData.Line.text(title));
                for (var part : parts) link(lines, PARTS, part);
                return lines;
            });
            keys.add(key);
        }
        return List.copyOf(keys);
    }

    private static Component equipmentTitle(ResourceLocation id,ToolKind kind) {
        return id.getNamespace().equals(Forgebound.MOD_ID) && id.getPath().startsWith("workshop/")
                ? kind.displayName() : name("tool",id);
    }

    private List<GuideData.Line> assemblyPage(EffectiveAssemblyCatalog.Recipe assembly,List<List<GuideData.Key>> choicePages) {
        var id = assembly.id();
        var tool = assembly.tool();
        var choices = assembly.choices();
        var lines = new ArrayList<GuideData.Line>();
        line(lines, tool.kind().requiresForge() ? "station.forge" : "station.assembly");
        line(lines,"assembly_select",tool.kind().displayName());
        line(lines,"assembly_example",assembly.output().getHoverName());
        reference(lines, id);
        link(lines,RECIPES,id.withPrefix("maintenance/"));
        for (int slot = 0; slot < choices.size(); slot++) {
            line(lines,"assembly_slot",slot+1,assemblyRole(tool.kind(),slot));
            var example = assembly.inputs().get(slot);
            line(lines,"assembly_example_input",example.getHoverName());
            var optionPages = choicePages.get(slot);
            if (!optionPages.isEmpty()) links(lines, optionPages);
            else for (var part : choices.get(slot).stream().limit(INLINE_SLOT_CHOICES).toList()) link(lines, PARTS, part);
        }
        line(lines, "recipe_id", id.toString());
        return lines;
    }

    private List<GuideData.Line> maintenancePage(ServerPlayer viewer,ResourceLocation id,ToolKind kind,
                                                  List<MaintenanceCatalog.Example> examples,List<GuideData.Key> replates) {
        var lines = new ArrayList<GuideData.Line>();
        var repair = examples.stream().filter(MaintenanceCatalog.Example::repair).findFirst().orElse(null);
        if (repair != null) {
            line(lines,"maintenance.repair_station");
            lines.add(GuideData.Line.link(repairExample(kind,repair),maintenanceKey(id,repair)));
            line(lines,"maintenance.repair_stock");
            for (var stock : MaintenanceCatalog.repairStock(viewer.serverLevel(),repair.equipment())) {
                lines.add(GuideData.Line.text(stock.item().getHoverName()));
            }
        }
        var swaps = examples.stream().filter(example -> !example.repair()).toList();
        if (!swaps.isEmpty()) {
            line(lines,"maintenance.swap_station",label(kind.requiresForge() ? "station.forge" : "station.assembly"));
            for (var swap : swaps) {
                lines.add(GuideData.Line.link(swapExample(kind,swap),maintenanceKey(id,swap)));
            }
        }
        if (!replates.isEmpty()) {
            line(lines,"shield_replate");
            links(lines,replates);
        }
        link(lines,RECIPES,id.withPrefix("assembly/"));
        return lines;
    }

    private List<GuideData.Line> maintenanceExamplePage(GuideData.Key overview,ToolKind kind,MaintenanceCatalog.Example example) {
        var lines = new ArrayList<GuideData.Line>();
        if (example.repair()) {
            line(lines,"maintenance.repair_station");
            lines.add(GuideData.Line.text(repairExample(kind,example)));
        } else {
            line(lines,"maintenance.swap_station",label(kind.requiresForge() ? "station.forge" : "station.assembly"));
            lines.add(GuideData.Line.text(swapExample(kind,example)));
            if (!example.returned().isEmpty()) line(lines,"maintenance.swap_returned",display(example.returned()));
        }
        link(lines,overview.section(),overview.id());
        return lines;
    }

    private static GuideData.Key maintenanceKey(ResourceLocation id,MaintenanceCatalog.Example example) {
        return new GuideData.Key(RECIPES,example.viewerId(id));
    }

    private static Component maintenanceExampleTitle(Component equipment,ToolKind kind,MaintenanceCatalog.Example example) {
        if (example.repair()) return label(kind.hasReserve() ? "maintenance.restock_title" : "maintenance.repair_title",equipment);
        int slot = example.replacementSlot();
        return label("maintenance.swap_title",equipment,slot+1,assemblyRole(kind,slot));
    }

    private static Component repairExample(ToolKind kind,MaintenanceCatalog.Example example) {
        return label(kind.hasReserve() ? "maintenance.restock_example" : "maintenance.repair_example",
                example.equipment().getHoverName(),display(example.material()),
                example.equipment().getDamageValue()-example.result().getDamageValue());
    }

    private static Component swapExample(ToolKind kind,MaintenanceCatalog.Example example) {
        int slot = example.replacementSlot();
        return label("maintenance.swap_slot",slot+1,assemblyRole(kind,slot),display(example.material()));
    }

    private static Component assemblyRole(ToolKind kind,int slot) {
        var role = kind.roles().get(slot);
        String name = switch (kind) {
            case SHORTBOW, LONGBOW -> role == ToolPartDefinition.Role.HEAD ? "limb" : role.getSerializedName();
            case CROSSBOW -> slot == 0 ? "crossbow_limb" : slot == 1 ? "crossbow_body" : role.getSerializedName();
            case ARROW -> slot == 0 ? "arrowhead" : slot == 1 ? "arrow_shaft" : role.getSerializedName();
            case BOLT -> slot == 0 ? "bolt_core" : role.getSerializedName();
            case SHEARS -> "shear_blade";
            case MATTOCK -> slot == 0 ? "axe_head" : slot == 2 ? "shovel_head" : role.getSerializedName();
            case PLATE_HELMET, PLATE_CHESTPLATE, PLATE_LEGGINGS, PLATE_BOOTS -> slot == 0 ? "armor_plating" : "armor_maille";
            case TRAVELERS_SHIELD, PLATE_SHIELD -> slot == 0 ? "shield_core" : "shield_face";
            default -> role.getSerializedName();
        };
        return Component.translatable(KEY+"assembly_role."+name);
    }

    private static List<ResourceLocation> castOutputParts(ItemStack output, MetallurgyContent.CastingPreview preview) {
        var parts = EquipmentContent.gearPartIds(output);
        return preview != null && preview.replating() && !parts.isEmpty() ? parts.subList(1, parts.size()) : parts;
    }

    private List<GuideData.Line> recipePage(ServerLevel level,EffectiveRecipeCatalog.Entry entry,ItemStack output,
                                            ExternalMelting external,ClassicModifierCatalog.Route payment) {
        var id = entry.holder().id();
        var recipe = entry.holder().value();
        var available = entry.inputs();
        var preview = entry.casting();
        var lines = new ArrayList<GuideData.Line>();
        var itemInputs = new ArrayList<Ingredient>();
        var fluids = new LinkedHashSet<ResourceLocation>();
        lines.add(GuideData.Line.text(recipeKind(recipe, external)));
        var nativeRoutes = recipe instanceof BrowserProcess process
                ? EffectiveRecipeCatalog.current(level).machineRows(level,id,process) : null;
        if (recipe instanceof ClassicModifierRecipe modifier) {
            modifiers.details(modifier).forEach(detail -> lines.add(GuideData.Line.text(detail)));
        } else if (nativeRoutes == null && recipe instanceof GuideProcess process) {
            process.processDetails().forEach(detail -> lines.add(GuideData.Line.text(detail)));
        }
        if (nativeRoutes != null) {
            if (nativeRoutes.isEmpty()) line(lines, "process_unavailable_payment");
            for (var route : nativeRoutes) {
                for (var detail : route.details()) lines.add(GuideData.Line.text(detail));
                for (var choice : route.inputs()) {
                    if (choice.items().isEmpty()) continue;
                    var input = Ingredient.of(choice.items().toArray(ItemStack[]::new));
                    itemInputs.add(input);
                    if (choice.catalyst()) line(lines, "mold", ingredient(input));
                    else line(lines, "requires", ingredient(input), choice.items().getFirst().getCount());
                }
            }
        } else if (external != null) {
            for (var input : external.inputs()) {
                line(lines, "requires", ingredient(input), 1);
                itemInputs.add(input);
            }
            for (var outputFluid : external.outputs()) {
                line(lines, "fluid_out", fluid(outputFluid));
                fluids.add(fluidId(outputFluid));
            }
            if (external.minTemperature() > 0) line(lines, "external_min_temperature", external.minTemperature());
            if (external.maxTemperature() > 0) line(lines, "external_max_temperature", external.maxTemperature());
            if (!external.heatRequirement().isEmpty()) {
                line(lines, "external_heat_requirement", Component.translatableWithFallback(KEY + "external_heat." + external.heatRequirement(),
                        external.heatRequirement()));
            }
            if (external.heatLevel() > 0) line(lines, "external_heat_level", external.heatLevel());
            if (external.ticks() > 0) line(lines, "processing_ticks", external.ticks());
        } else switch (recipe) {
            case ClassicModifierRecipe modifier -> {
                var routes = payment == null ? modifiers.routes(id) : List.of(payment);
                for (int index = 0; index < routes.size(); index++) {
                    var route = routes.get(index);
                    var inputs = route.inputs().stream().map(items -> Ingredient.of(items.toArray(ItemStack[]::new))).toList();
                    itemInputs.addAll(inputs);
                    var description = modifierPaymentText(route,inputs);
                    lines.add(index == 0 ? GuideData.Line.text(description)
                            : GuideData.Line.link(description,new GuideData.Key(RECIPES,modifierPaymentId(id,index))));
                }
                if (payment != null) {
                    lines.add(GuideData.Line.link(label("modifier_all_payments"),new GuideData.Key(RECIPES,id)));
                } else {
                    for (var alternative : modifiers.alternatives(modifier.modifier(),id)) link(lines,RECIPES,alternative);
                }
                if (!modifier.byproduct().isEmpty()) line(lines,"byproduct",display(modifier.byproduct()),modifier.byproduct().getCount());
            }
            case PartRecipe part -> {
                var inputs = Ingredient.of(available.toArray(ItemStack[]::new));
                line(lines, "pattern", PartRecipe.patternStack(part.patternId()).getHoverName());
                line(lines, "requires", ingredient(inputs), part.count());
                itemInputs.add(inputs);
                part.byproduct().ifPresent(item -> line(lines, "byproduct", display(item), item.getCount()));
            }
            case CastingRecipe casting -> {
                if (preview != null && !preview.molds().isEmpty()) {
                    var mold = Ingredient.of(preview.molds().toArray(ItemStack[]::new));
                    line(lines, casting.treatsWorkpiece() ? "workpiece" : casting.consumeMold() ? "mold_consumed" : "mold", ingredient(mold));
                    itemInputs.add(mold);
                }
                if (preview != null && preview.replating()) line(lines, "shield_replate");
                var liquid = preview == null ? casting.fluid() : preview.liquid(casting);
                fluids.add(fluidId(liquid));
                line(lines, "fluid_in", fluid(liquid));
                line(lines, "cooling", casting.coolingTicks());
            }
            case MeltingRecipe melting -> {
                var stock = Ingredient.of(available.stream());
                line(lines,"requires",ingredient(stock),1);
                itemInputs.add(stock);
                if (entry.recyclingLimit()) line(lines,"cast_recycling",fluid(melting.fluid()));
                else line(lines, "fluid_out", fluid(melting.fluid()));
                fluids.add(fluidId(melting.fluid()));
                line(lines, "temperature_c", melting.temperature());
                if (!MetallurgyContent.canHeatInFoundry(melting.temperature())) line(lines,"foundry_heat_limit",MetallurgyContent.foundryHeatLimit());
            }
            case AlloyRecipe alloy -> {
                for (var input : alloy.inputs()) {
                    line(lines, "fluid_in", fluid(input));
                    fluids.add(fluidId(input));
                }
                line(lines, "fluid_out", fluid(alloy.result()));
                fluids.add(fluidId(alloy.result()));
                line(lines,"alloy_fluid_feed");
                foundryCharge(lines,itemInputs,id,alloy);
            }
            case ShapedRecipe shaped -> {
                shaped(lines, shaped);
                itemInputs.addAll(shaped.getIngredients());
            }
            case net.minecraft.world.item.crafting.AbstractCookingRecipe cooking -> {
                for (var input : cooking.getIngredients()) if (!input.isEmpty()) {
                    line(lines, "requires", ingredient(input), 1);
                    itemInputs.add(input);
                }
                line(lines, "processing_ticks", cooking.getCookingTime());
            }
            default -> {
                for (var input : recipe.getIngredients()) if (!input.isEmpty()) {
                    line(lines, "requires", ingredient(input), 1);
                    itemInputs.add(input);
                }
            }
        }
        if (!output.isEmpty() && (nativeRoutes == null || !nativeRoutes.isEmpty())) {
            line(lines, "output", display(output), output.getCount());
            var part = registeredPartId(output);
            if (part != null) link(lines, PARTS, part);
            castOutputParts(output, preview).forEach(installed -> link(lines, PARTS, installed));
        }
        var items = new LinkedHashSet<ResourceLocation>();
        if (!output.isEmpty()) {
            items.add(itemId(output));
            var definition = EquipmentContent.gearDefinition(output);
            reference(lines, definition == null ? itemId(output) : definition);
            if (definition != null) link(lines,RECIPES,definition.withPrefix("maintenance/"));
        }
        var matchedParts = new LinkedHashSet<ResourceLocation>();
        for (var ingredient : itemInputs) for (var input : ingredient.getItems()) {
            items.add(itemId(input));
            var part = registeredPartId(input);
            if (part != null) matchedParts.add(part);
        }
        for (var part : matchedParts) link(lines, PARTS, part);
        var routes = new LinkedHashSet<GuideData.Key>();
        items.forEach(item -> routes.addAll(itemAcquisition.getOrDefault(item, List.of())));
        fluids.forEach(liquid -> routes.addAll(fluidAcquisition.getOrDefault(liquid, List.of())));
        links(lines, List.copyOf(routes));
        line(lines, "recipe_id", id.toString());
        return lines;
    }

    private void foundryCharge(List<GuideData.Line> lines,List<Ingredient> itemInputs,ResourceLocation id,AlloyRecipe recipe) {
        var charge = foundry.charges().get(id);
        if (charge != null) {
            var result = recipe.result().copyWithAmount(recipe.result().getAmount()*charge.batches());
            line(lines,"alloy_solid_charge",charge.items().size(),charge.batches(),fluid(result));
            var counted = new LinkedHashMap<List<ItemStack>,Integer>();
            charge.items().forEach(slot -> counted.merge(slot,1,Integer::sum));
            counted.forEach((stacks,count) -> {
                var stock = Ingredient.of(stacks.stream());
                line(lines,"requires",ingredient(stock),count);
                itemInputs.add(stock);
            });
        }
        for (var input : recipe.inputs()) foundry.feed(input).ifPresent(feed -> {
            if (feed.returned().isEmpty()) line(lines,"alloy_container_feed",display(feed.source()),fluid(feed.liquid()));
            else line(lines,"alloy_container_return",display(feed.source()),fluid(feed.liquid()),display(feed.returned()));
            itemInputs.add(Ingredient.of(feed.source()));
        });
    }

    private static void reference(List<GuideData.Line> lines, ResourceLocation id) {
        dev.forgebound.api.v1.ForgeboundApi.equipmentReference(id).forEach(text -> lines.add(GuideData.Line.text(text)));
    }

    private static void shaped(List<GuideData.Line> lines, ShapedRecipe recipe) {
        var legend = new ArrayList<Ingredient>();
        var inputs = recipe.getIngredients();
        for (int y = 0; y < recipe.getHeight(); y++) {
            var row = new ArrayList<String>();
            for (int x = 0; x < recipe.getWidth(); x++) {
                var ingredient = inputs.get(y * recipe.getWidth() + x);
                if (ingredient.isEmpty()) row.add("·");
                else {
                    int key = legend.indexOf(ingredient);
                    if (key < 0) { key = legend.size(); legend.add(ingredient); }
                    row.add(Integer.toString(key + 1));
                }
            }
            lines.add(GuideData.Line.text(Component.literal(String.join("   ", row)).withStyle(ChatFormatting.GOLD)));
        }
        for (int key = 0; key < legend.size(); key++) line(lines, "grid_ingredient", key + 1, ingredient(legend.get(key)));
    }

    private static Component ingredient(Ingredient ingredient) {
        var options = Arrays.stream(ingredient.getItems()).limit(24).map(GuideCatalog::display).toList();
        if (options.isEmpty()) return label("empty_ingredient");
        var text = Component.empty();
        for (int index = 0; index < options.size(); index++) {
            if (index > 0) text.append(" / ");
            text.append(options.get(index));
        }
        return text;
    }

    private static Component combinedModifierPayment(List<List<ItemStack>> inputs) {
        var remaining = new ArrayList<>(inputs);
        var amounts = new ArrayList<Component>();
        while (!remaining.isEmpty()) {
            var choices = remaining.removeFirst();
            int before = remaining.size();
            remaining.removeIf(other -> ItemStack.listMatches(choices,other));
            var name = ingredient(Ingredient.of(choices.toArray(ItemStack[]::new)));
            if (choices.size() > 1) name = Component.literal("(").append(name).append(")");
            int count = choices.getFirst().getCount() * (1 + before - remaining.size());
            amounts.add(label("modifier_payment_amount",name,count));
        }
        return ComponentUtils.formatList(amounts,Component.literal(" + "));
    }

    private static Component modifierPaymentName(ClassicModifierCatalog.Route route) {
        return combinedModifierPayment(route.inputs().stream().map(group -> List.of(group.getFirst())).toList());
    }

    private static Component modifierPaymentText(ClassicModifierCatalog.Route route,List<Ingredient> inputs) {
        if (inputs.size() > 2 || route.inputs().stream().anyMatch(choices -> choices.getFirst().getCount() > 1)) {
            return label("modifier_input_set",combinedModifierPayment(route.inputs()));
        }
        var first = ingredient(inputs.getFirst());
        if (inputs.size() == 2) {
            var second = ingredient(inputs.getLast());
            return route.units() > 0 ? label("modifier_input_batch",first,second,route.units())
                    : label("modifier_input_pair",first,second);
        }
        return route.units() > 0 ? label("modifier_input",first,route.units()) : label("requires",first,1);
    }

    private static Component recipeKind(Recipe<?> recipe, ExternalMelting external) {
        if (external != null) return label(external.station());
        if (recipe instanceof BrowserProcess process) return process.browserCategory().title();
        if (recipe instanceof GuideProcess process) return process.stationName();
        String kind = switch (recipe) {
            case PartRecipe ignored -> "part_builder";
            case CastingRecipe casting -> casting.basin() ? "basin" : "casting";
            case MeltingRecipe ignored -> "melter";
            case AlloyRecipe ignored -> "smeltery";
            case net.minecraft.world.item.crafting.BlastingRecipe ignored -> "blast_furnace";
            case net.minecraft.world.item.crafting.SmokingRecipe ignored -> "smoker";
            case net.minecraft.world.item.crafting.CampfireCookingRecipe ignored -> "campfire";
            case net.minecraft.world.item.crafting.AbstractCookingRecipe ignored -> "furnace";
            default -> "crafting";
        };
        return label("station." + kind);
    }

    private static Component fluid(FluidStack stack) { return label("fluid_amount", stack.getAmount(), stack.getHoverName()); }
    private static ResourceLocation fluidId(FluidStack stack) { return BuiltInRegistries.FLUID.getKey(stack.getFluid()); }
    private static ResourceLocation itemId(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()); }

    private ResourceLocation registeredPartId(ItemStack stack) {
        var part = EquipmentContent.partId(stack);
        if (part != null) return part;
        var item = itemId(stack);
        return parts.containsKey(item) ? item : null;
    }

    private static Component display(ItemStack stack) {
        var part = EquipmentContent.partId(stack);
        return part == null ? stack.getHoverName() : name("part", part);
    }

    private Component preset() {
        return Component.translatableWithFallback(KEY + "preset_name." + materials.preset().getPath(), materials.preset().toString());
    }

    private Component partTitle(ResourceLocation id) {
        return BuiltInRegistries.ITEM.getOptional(id).map(item -> (Component) item.getDescription())
                .orElseGet(() -> EquipmentContent.partDisplayName(id));
    }

    private static String number(double value) {
        var decimal = java.math.BigDecimal.valueOf(value).stripTrailingZeros();
        if (value != 0 && Math.abs(value) < 0.0001) return decimal.toString();
        return decimal.round(new java.math.MathContext(7)).toPlainString();
    }

    private static void sourceLink(List<GuideData.Line> lines, String url) {
        lines.add(GuideData.Line.text(label("open_source").withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url)))));
    }

    private void links(List<GuideData.Line> lines, List<GuideData.Key> keys) {
        for (var key : keys) link(lines, key.section(), key.id());
    }

    private void link(List<GuideData.Line> lines, GuideData.Section section, ResourceLocation id) {
        var key = new GuideData.Key(section, id);
        var title = titles.get(key);
        if (title != null) lines.add(GuideData.Line.link(label("linked", label(section.label().substring(KEY.length())), title), key));
    }

    private static void line(List<GuideData.Line> lines, String key, Object... args) { lines.add(GuideData.Line.text(label(key, args))); }
    static net.minecraft.network.chat.MutableComponent label(String key, Object... args) { return Component.translatable(KEY + key, args); }
    private static Component name(String name, ResourceLocation id) {
        return Component.translatableWithFallback(Util.makeDescriptionId(name, id), id.toString());
    }

    private static Component traitName(ResourceLocation id) { return name("trait", id); }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, path); }

    private static Set<ResourceLocation> sourceItems(Acquisition route) {
        var items = new LinkedHashSet<ResourceLocation>();
        route.items().stream().filter(BuiltInRegistries.ITEM::containsKey).forEach(items::add);
        for (var tag : route.itemTags()) {
            BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, tag)).ifPresent(values ->
                    values.stream().map(holder -> BuiltInRegistries.ITEM.getKey(holder.value())).sorted().forEach(items::add));
        }
        return items;
    }

    private static Map<ResourceLocation, Acquisition> loadAcquisition(ResourceManager resources, Map<ResourceLocation, List<ResourceLocation>> items,
                                                                       Map<ResourceLocation, ToolPartDefinition> parts) {
        var result = new TreeMap<>(Encyclopedia.ACQUISITION.get(resources));
        var fluids = new TreeMap<ResourceLocation, Set<ResourceLocation>>();
        MaterialReload.chargedPartMelts(resources).keySet().forEach(input -> {
            var part = parts.get(input.part());
            if (part != null) fluids.computeIfAbsent(part.material(), ignored -> new TreeSet<>()).add(input.fluid());
        });
        var detected = new TreeSet<>(items.keySet());
        detected.addAll(fluids.keySet());
        for (var material : detected) {
            result.putIfAbsent(material, new Acquisition(items.getOrDefault(material, List.of()), List.of(),
                    List.copyOf(fluids.getOrDefault(material, Set.of())), KEY + "acquire_detected", List.of()));
        }
        return Collections.unmodifiableMap(result);
    }

    static Map<ResourceLocation, Acquisition> prepareAcquisition(PackData packs) {
        var result = new TreeMap<ResourceLocation, Acquisition>();
        packs.read("forgebound/guide_acquisition", Acquisition.CODEC).forEach((id, entry) -> result.put(id, entry.value()));
        return Map.copyOf(result);
    }

    record Acquisition(List<ResourceLocation> items, List<ResourceLocation> itemTags, List<ResourceLocation> fluids,
                               String description, List<ResourceLocation> related) {
        static final Codec<Acquisition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.listOf().optionalFieldOf("items", List.of()).forGetter(Acquisition::items),
                ResourceLocation.CODEC.listOf().optionalFieldOf("item_tags", List.of()).forGetter(Acquisition::itemTags),
                ResourceLocation.CODEC.listOf().optionalFieldOf("fluids", List.of()).forGetter(Acquisition::fluids),
                Codec.STRING.fieldOf("description").forGetter(Acquisition::description),
                ResourceLocation.CODEC.listOf().optionalFieldOf("related", List.of()).forGetter(Acquisition::related)
        ).apply(instance, Acquisition::new));
    }
}
