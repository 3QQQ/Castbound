package dev.forgebound.equipment;

import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.PackData;
import dev.forgebound.material.TraitAction;
import dev.forgebound.processing.ProcessRecipeOrder;
import dev.forgebound.processing.RecipeSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.common.util.RecipeMatcher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Matches complete payments and publishes examples which resolve to the same recipe. */
public final class ClassicModifierCatalog {
    private static final int MAX_PARTIAL_CHOICES = 2;
    private static final Map<ResourceManager, Cached> ACTIVE = new WeakHashMap<>();
    private static final List<TraitUpgradeDefinition.Target> SCOPE_GROUPS = List.of(
            TraitUpgradeDefinition.Target.HANDHELD, TraitUpgradeDefinition.Target.RANGED, TraitUpgradeDefinition.Target.DEFENSE,
            TraitUpgradeDefinition.Target.HARVEST, TraitUpgradeDefinition.Target.MELEE, TraitUpgradeDefinition.Target.ARMOR,
            TraitUpgradeDefinition.Target.SHIELD, TraitUpgradeDefinition.Target.LAUNCHER, TraitUpgradeDefinition.Target.PROJECTILE,
            TraitUpgradeDefinition.Target.AREA_TOOL, TraitUpgradeDefinition.Target.BOW);
    private final List<RecipeHolder<ClassicModifierRecipe>> ordered;
    private final Map<ResourceLocation,Integer> priorities;
    private final Map<Integer,List<RecipeHolder<ClassicModifierRecipe>>> paymentOrders = new HashMap<>();
    private final List<RecipeHolder<ClassicModifierRecipe>> recipeRequirements;
    private final List<RecipeHolder<ClassicModifierRecipe>> removalRecipes;
    private final List<RecipeHolder<ClassicModifierRecipe>> separateRecipes;
    private final List<Ingredient> storedInputs;
    private final List<RecipeHolder<ClassicModifierRecipe>> scopedRecipes;
    private final Set<ResourceLocation> activeRecipeIds;
    private final MaterialTraits traits;
    private final Map<String, UpgradeScope> upgradeScopes;
    private final Set<ToolKind> registeredKinds;
    private final List<ItemStack> embossingDonors;
    private final Map<ResourceLocation,ItemStack> harvestDonors;
    private final Map<ResourceLocation,ToolPartDefinition> parts;
    private final List<ItemStack> armorDonors;
    private final List<EnchantingStockInfusions.Rule> stockInfusions;
    private Views views;

    private record Cached(RecipeSource source, ClassicModifierCatalog catalog) {}
    private record ScopedPayment(RecipeHolder<ClassicModifierRecipe> recipe, Route route) {}
    private record Views(Map<ResourceLocation, List<Route>> routes, List<ScopedPayment> scoped) {}
    private record UpgradeScope(List<ToolKind> kinds, Set<ResourceLocation> equipment, List<ResourceLocation> primaryMaterials,
                                boolean checksEquipmentStack) {
        static UpgradeScope of(List<Map.Entry<ResourceLocation,ToolDefinition>> supported, List<ResourceLocation> primaryMaterials,
                               boolean checksEquipmentStack) {
            return new UpgradeScope(supported.stream().map(tool -> tool.getValue().kind()).distinct().sorted().toList(),
                    supported.stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toUnmodifiableSet()),
                    primaryMaterials, checksEquipmentStack);
        }

        boolean overlaps(UpgradeScope other) {
            return !Collections.disjoint(equipment, other.equipment)
                    && (primaryMaterials.isEmpty() || other.primaryMaterials.isEmpty()
                    || !Collections.disjoint(primaryMaterials, other.primaryMaterials));
        }

        boolean covers(UpgradeScope other) {
            return !checksEquipmentStack && equipment.containsAll(other.equipment)
                    && (primaryMaterials.isEmpty() || !other.primaryMaterials.isEmpty()
                    && primaryMaterials.containsAll(other.primaryMaterials));
        }
    }

    private record PaymentMatcher(ClassicModifierRecipe recipe, List<Predicate<ItemStack>> requirements,
                                  boolean matchingWood, boolean blocksEveryRecipient) {
        boolean matchesChoices(List<List<ItemStack>> choices, boolean everyChoice) {
            if (matchingWood) {
                if (choices.stream().allMatch(slot -> slot.size() == 1))
                    return recipe.matches(new ClassicModifierRecipe.Input(choices.stream().map(List::getFirst).toList()));
                if (everyChoice) return false;
            }
            var predicates = requirements.stream().<Predicate<List<ItemStack>>>map(requirement ->
                    alternatives -> everyChoice ? alternatives.stream().allMatch(requirement)
                            : alternatives.stream().anyMatch(requirement)).toList();
            if (choices.size() < requirements.size()) {
                var capacities = choices.stream().mapToInt(slot -> everyChoice ? slot.stream().mapToInt(ItemStack::getCount).min().orElse(0)
                        : slot.stream().mapToInt(ItemStack::getCount).max().orElse(0)).toArray();
                var matches = predicates.stream().<Predicate<Integer>>map(predicate -> slot -> predicate.test(choices.get(slot))).toList();
                return recipe.hasSeparateInput() ? ClassicModifierRecipe.stackedSeparatePayment(capacities,matches) != null
                        : ClassicModifierRecipe.stackedPayment(capacities,matches) != null;
            }
            return RecipeMatcher.findMatches(choices, predicates) != null;
        }
    }

    record ProgressPayment(ClassicModifierRecipe recipe,int units) {}

    public record Route(ResourceLocation id, List<List<ItemStack>> inputs, int units, boolean checkRecipient, boolean splitPayment) {
        public Route(ResourceLocation id, List<List<ItemStack>> inputs, int units) {
            this(id, inputs, units, false);
        }

        public Route(ResourceLocation id, List<List<ItemStack>> inputs, int units, boolean checkRecipient) {
            this(id, inputs, units, checkRecipient, false);
        }
    }

    private ClassicModifierCatalog(List<RecipeHolder<ClassicModifierRecipe>> ordered, Map<ResourceLocation,Integer> priorities, MaterialTraits traits,
                                   Map<String, UpgradeScope> upgradeScopes, Set<ToolKind> registeredKinds,
                                   List<ItemStack> embossingDonors, Map<ResourceLocation,ItemStack> harvestDonors,
                                   List<ItemStack> armorDonors, Map<ResourceLocation,ToolPartDefinition> parts,
                                   List<EnchantingStockInfusions.Rule> stockInfusions) {
        this.ordered = ordered;
        this.priorities = priorities;
        this.recipeRequirements = ordered.stream().filter(holder -> holder.value().maxLevel().isPresent()
                || holder.value().requiredUpgrade().isPresent() || holder.value().storeIngredient()).toList();
        this.removalRecipes = ordered.stream().filter(holder -> ModifierRemoval.handles(holder.value().modifier())).toList();
        this.separateRecipes = ordered.stream().filter(holder -> holder.value().hasSeparateInput()).toList();
        this.storedInputs = separateRecipes.stream().map(RecipeHolder::value)
                .flatMap(recipe -> recipe.storedIngredient().stream().map(input -> recipe.ingredients().get(input.index()))).distinct().toList();
        this.activeRecipeIds = ordered.stream().map(RecipeHolder::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
        this.traits = traits;
        this.upgradeScopes = upgradeScopes;
        this.registeredKinds = registeredKinds;
        this.embossingDonors = embossingDonors;
        this.harvestDonors = harvestDonors;
        this.armorDonors = armorDonors;
        this.parts = parts;
        this.stockInfusions = stockInfusions;
        this.scopedRecipes = ordered.stream().filter(this::hasScopedCompetition).toList();
    }

    public static ClassicModifierCatalog current(ServerLevel level) {
        var resources = level.getServer().getResourceManager();
        var source = RecipeSource.current(level);
        var cached = ACTIVE.get(resources);
        if (cached == null || cached.source() != source) {
            var traits = MaterialReload.traitRules(resources);
            var upgrades = traits.upgrades();
            var tools = java.util.stream.Stream.concat(MaterialReload.tools(resources).entrySet().stream(),
                    TravelerArmorItem.configured(level).map(item -> {
                        var stack = item.getDefaultInstance();
                        return Map.entry(EquipmentContent.definitionOf(stack), item.workshopDefinition(item.profile(level, stack)));
                    })).toList();
            var registeredKinds = EnumSet.noneOf(ToolKind.class);
            tools.forEach(tool -> registeredKinds.add(tool.getValue().kind()));
            var upgradeScopes = new HashMap<String, UpgradeScope>();
            var sorted = ProcessRecipeOrder.ordered(level, PartStationContent.MODIFIER_RECIPE.get()).stream().filter(holder -> {
                var modifier = holder.value().modifier();
                var id = TraitUpgrades.id(modifier);
                if (id == null) return !upgradeScopes.computeIfAbsent(modifier, key -> {
                    var supported = tools.stream().filter(tool -> ToolMaintenance.supportsClassicModifier(tool.getValue(), key)).toList();
                    return UpgradeScope.of(supported, List.of(), false);
                }).kinds().isEmpty();
                if (ModifierRemoval.handles(modifier)) {
                    upgradeScopes.computeIfAbsent(modifier,key -> UpgradeScope.of(tools,List.of(),true));
                    return true;
                }
                var finish = EquipmentFinish.byModifier(modifier);
                var decoration = EquipmentDecorations.Workshop.byModifier(modifier);
                if (finish != null || decoration != null) {
                    return !upgradeScopes.computeIfAbsent(modifier, key -> {
                        var supported = tools.stream().filter(tool -> finish != null
                                ? finish.supports(tool.getValue()) : decoration.supports(tool.getValue())).toList();
                        return UpgradeScope.of(supported, List.of(), decoration != null && decoration.dependsOnItemTags());
                    }).kinds().isEmpty();
                }
                var upgrade = upgrades.get(id);
                if (upgrade == null || !upgrade.enabled() || upgrade.usesDonorPart() != holder.value().donorPart()
                        || holder.value().storeIngredient() && !upgrade.installs()) return false;
                if (holder.value().requiredUpgrade().filter(required ->
                        !upgrades.containsKey(required) || !upgrades.get(required).enabled()).isPresent()) return false;
                return !upgradeScopes.computeIfAbsent(modifier, key -> {
                    var supported = tools.stream()
                            .filter(tool -> TraitUpgrades.supports(traits, tool.getValue(), tool.getKey(), id, upgrade)).toList();
                    return UpgradeScope.of(supported, upgrade.requirements().primaryMaterials(), false);
                }).kinds().isEmpty();
            }).toList();
            var packs = new PackData(resources);
            var priorities = new HashMap<ResourceLocation,Integer>();
            sorted.forEach(holder -> priorities.put(holder.id(),packs.recipePriority(holder.id())));
            if (sorted.stream().anyMatch(holder -> holder.value().requiredUpgrade().isPresent())) {
                sorted = sorted.stream().sorted(Comparator.<RecipeHolder<ClassicModifierRecipe>>comparingInt(
                                holder -> priorities.get(holder.id())).reversed()
                        .thenComparing(holder -> holder.value().requiredUpgrade().isEmpty())).toList();
            }
            var donors = sorted.stream().filter(holder -> holder.value().donorPart()).map(holder -> upgrades.get(TraitUpgrades.id(holder.value().modifier())))
                    .filter(java.util.Objects::nonNull).toList();
            var embossing = donors.stream()
                    .anyMatch(TraitUpgradeDefinition::embossPart) ? MaterialEmbossing.samples(level,traits) : List.<ItemStack>of();
            var harvest = donors.stream()
                    .anyMatch(TraitUpgradeDefinition::fortifyPart) ? HarvestFortification.samples(level) : Map.<ResourceLocation,ItemStack>of();
            var armor = sorted.stream().anyMatch(holder -> EquipmentFinish.byModifier(holder.value().modifier()) == EquipmentFinish.ARMOR)
                    ? EquipmentFinish.armorSamples(level) : List.<ItemStack>of();
            cached = new Cached(source,new ClassicModifierCatalog(sorted,Map.copyOf(priorities),traits,Map.copyOf(upgradeScopes),Set.copyOf(registeredKinds),
                    embossing,harvest,armor,MaterialReload.toolParts(resources),EnchantingStockInfusions.active(resources)));
            ACTIVE.put(resources, cached);
        }
        return cached.catalog();
    }

    Optional<RecipeHolder<ClassicModifierRecipe>> match(List<ItemStack> items) {
        return matchStock(items, recipe -> recipe.requiredUpgrade().isEmpty());
    }

    // Keep authored pack priority, then keep existing separated layouts first within the same pack.
    private List<RecipeHolder<ClassicModifierRecipe>> paymentOrder(int slots) {
        return paymentOrders.computeIfAbsent(slots,count -> ordered.stream().sorted(
                Comparator.<RecipeHolder<ClassicModifierRecipe>>comparingInt(holder -> priorities.get(holder.id())).reversed()
                        .thenComparing(holder -> holder.value().requiresStackedPayment(count))).toList());
    }

    Optional<RecipeHolder<ClassicModifierRecipe>> match(List<ItemStack> items, ItemStack equipment, ToolDefinition tool) {
        var definition = EquipmentContent.definitionOf(equipment);
        var input = new ClassicModifierRecipe.Input(items);
        RecipeHolder<ClassicModifierRecipe> fallback = null;
        RecipeHolder<ClassicModifierRecipe> missingPrerequisite = null;
        for (var holder : paymentOrder(items.size())) {
            var recipe = holder.value();
            if (!recipe.matches(input)) continue;
            var upgradeId = TraitUpgrades.id(recipe.modifier());
            var upgrade = upgradeId == null ? null : traits.upgrades().get(upgradeId);
            if (upgrade != null && !upgrade.acceptsEquipment(definition)) continue;
            var finish = EquipmentFinish.byModifier(recipe.modifier());
            var decoration = EquipmentDecorations.Workshop.byModifier(recipe.modifier());
            if (finish != null && !finish.fits(equipment) || decoration != null && !decoration.fits(equipment)) continue;
            boolean applicable = supportsModifier(recipe, equipment, tool, definition, upgradeId, upgrade)
                    && (finish == null || finish.supports(tool)) && (decoration == null || decoration.supports(tool))
                    && (upgrade == null || !upgrade.fortifyPart() || hasDonorPayment(recipe,items));
            if (!recipe.hasRequiredUpgrade(equipment) || applicable && upgrade != null
                    && !TraitUpgrades.acceptsGuardTarget(traits, equipment, upgrade)) {
                if (applicable && missingPrerequisite == null) missingPrerequisite = holder;
                continue;
            }
            if (applicable) return Optional.of(holder);
            if (fallback == null) fallback = holder;
        }
        return Optional.ofNullable(missingPrerequisite != null ? missingPrerequisite : fallback);
    }

    @org.jetbrains.annotations.Nullable
    ClassicModifierRecipe removalRecipe(List<ItemStack> materials,ItemStack gear,ToolDefinition tool) {
        var input = new ClassicModifierRecipe.Input(materials);
        if (removalRecipes.stream().noneMatch(holder -> holder.value().matches(input))) return null;
        return match(materials,gear,tool).map(RecipeHolder::value)
                .filter(recipe -> ModifierRemoval.handles(recipe.modifier())).orElse(null);
    }

    private boolean supportsModifier(ClassicModifierRecipe recipe,ItemStack gear,ToolDefinition tool,ResourceLocation definition,
                                     ResourceLocation upgradeId,TraitUpgradeDefinition upgrade) {
        if (ModifierRemoval.handles(recipe.modifier())) return !ModifierRemoval.candidates(gear).isEmpty();
        if (upgradeId == null) return ToolMaintenance.supportsClassicModifier(tool,recipe.modifier());
        return upgrade == null || TraitUpgrades.supports(traits,tool,definition,upgradeId,upgrade)
                && TraitUpgrades.acceptsPrimary(upgrade,gear);
    }

    @org.jetbrains.annotations.Nullable
    WorkshopOperation partialPayment(ServerLevel level,List<ItemStack> staged,ItemStack gear,ToolDefinition tool) {
        var definition = EquipmentContent.definitionOf(gear);
        var choices = new LinkedHashSet<Component>();
        WorkshopOperation blocked = null;
        boolean differentBlockers = false;
        boolean recognized = false;
        for (var holder : ordered) {
            var recipe = holder.value();
            if (!recipe.supportsPartialPayment() || staged.stream().noneMatch(recipe::acceptsServicePayment)) continue;
            var upgradeId = TraitUpgrades.id(recipe.modifier());
            var upgrade = upgradeId == null ? null : traits.upgrades().get(upgradeId);
            if (upgrade != null && !upgrade.acceptsEquipment(definition)
                    || !supportsModifier(recipe,gear,tool,definition,upgradeId,upgrade)) continue;
            var routes = routes(holder.id());
            if (routes.isEmpty()) continue;
            recognized = true;
            if (!staged.stream().allMatch(recipe::acceptsServicePayment)) continue;
            var eligible = recipientDonorEligibility(level,recipe,gear,tool,donorEligibility(recipe));
            for (var route : routes) {
                var missing = recipe.missingPayment(route.inputs(),staged,eligible);
                boolean refusedDonor = missing == null && recipe.donorPart();
                if (refusedDonor) missing = recipe.missingPayment(route.inputs(),staged,stock -> true);
                if (missing == null) continue;
                if (route.checkRecipient() && match(route.inputs().stream().map(List::getFirst).toList(),gear,tool)
                        .filter(selected -> selected.id().equals(holder.id())).isEmpty()) continue;
                var hint = incompleteOperation(recipe,route,missing,gear,tool,upgradeId,refusedDonor);
                if (hint.status() == WorkshopOperation.Status.MODIFIER_INPUTS_MISSING) {
                    choices.add(hint.servicePreview().orElseThrow());
                    if (choices.size() > MAX_PARTIAL_CHOICES) return partialChoices(choices);
                } else if (blocked == null) {
                    blocked = hint;
                } else if (blocked.status() != hint.status()) {
                    differentBlockers = true;
                }
            }
        }
        if (!choices.isEmpty()) return partialChoices(choices);
        if (differentBlockers) return WorkshopOperation.blocked(WorkshopOperation.Status.MODIFIER_UNAVAILABLE,
                Component.translatable("container.forgebound.preview.modifier_choices_unavailable"));
        if (blocked != null) return blocked;
        return recognized ? WorkshopOperation.blocked(WorkshopOperation.Status.MIXED_MODIFIER_INPUTS) : null;
    }

    private static WorkshopOperation partialChoices(Set<Component> choices) {
        var status = WorkshopOperation.Status.MODIFIER_INPUTS_MISSING;
        if (choices.size() == 1) return WorkshopOperation.blocked(status,choices.iterator().next());
        var preview = Component.translatable("container.forgebound.preview.modifier_choices");
        choices.stream().limit(MAX_PARTIAL_CHOICES).forEachOrdered(choice -> preview.append("\n").append(choice));
        if (choices.size() > MAX_PARTIAL_CHOICES)
            preview.append("\n").append(Component.translatable("container.forgebound.preview.modifier_more_choices"));
        return WorkshopOperation.blocked(status,preview);
    }

    private WorkshopOperation incompleteOperation(ClassicModifierRecipe recipe,Route route,int[] missing,ItemStack gear,
                                                   ToolDefinition tool,ResourceLocation upgradeId,boolean refusedDonor) {
        if (!recipe.hasRequiredUpgrade(gear)) return WorkshopOperation.blocked(WorkshopOperation.Status.MODIFIER_PREREQUISITE);
        if (recipe.reachedLevelLimit(gear)) return WorkshopOperation.blocked(WorkshopOperation.Status.MODIFIER_COMPLETE);
        if (upgradeId != null && traits.upgrades().containsKey(upgradeId)) {
            var status = TraitUpgrades.status(traits,gear,tool,upgradeId);
            if (status != WorkshopOperation.Status.READY) return WorkshopOperation.blocked(status);
        }
        if (refusedDonor) return WorkshopOperation.blocked(WorkshopOperation.Status.MODIFIER_DONOR);
        var needs = new ArrayList<Component>();
        for (int group = 0; group < missing.length; group++) {
            if (missing[group] == 0) continue;
            if (group == 0 && recipe.donorPart()) {
                needs.add(Component.translatable("container.forgebound.preview.modifier_missing_donor"));
                continue;
            }
            var choices = route.inputs().get(group);
            var names = choices.stream().limit(2).map(ItemStack::getHoverName).toList();
            var name = ComponentUtils.formatList(names,Component.literal(" / ")).copy();
            if (choices.size() > names.size()) name.append(" …");
            needs.add(Component.translatable("guide.forgebound.modifier_payment_amount",name,missing[group]));
        }
        var required = ComponentUtils.formatList(needs,Component.literal(", "));
        return WorkshopOperation.blocked(WorkshopOperation.Status.MODIFIER_INPUTS_MISSING,
                Component.translatable("container.forgebound.preview.modifier_missing",ClassicModifierRecipe.modifierName(recipe.modifier()),required));
    }

    @org.jetbrains.annotations.Nullable
    ProgressPayment progressPayment(@org.jetbrains.annotations.Nullable RecipeHolder<ClassicModifierRecipe> selected,
                                    List<ItemStack> stock,ItemStack equipment,ToolDefinition tool) {
        if (selected != null && stock.size() == 1)
            return new ProgressPayment(selected.value(),selected.value().units(stock.getFirst()));
        var payment = selected;
        int priority = selected == null ? Integer.MAX_VALUE : ordered.indexOf(selected);
        int units = 0;
        for (var item : stock) {
            var single = match(List.of(item),equipment,tool).orElse(null);
            if (payment == null) {
                if (single == null || single.value().materials().isEmpty()) return null;
                payment = single;
            }
            var recipe = payment.value();
            if (single != null && compatibleProgress(recipe,single.value())) {
                units += single.value().units(item);
            } else {
                if (selected == null || single != null && ordered.indexOf(single) < priority) return null;
                units += recipe.units(item);
            }
        }
        return payment == null ? null : new ProgressPayment(payment.value(),units);
    }

    private static boolean compatibleProgress(ClassicModifierRecipe payment,ClassicModifierRecipe single) {
        // An explicit fixed payment or different byproduct still owns its individual stock.
        return !single.materials().isEmpty() && payment.modifier().equals(single.modifier())
                && ItemStack.matches(payment.byproduct(),single.byproduct());
    }

    private Optional<RecipeHolder<ClassicModifierRecipe>> matchStock(List<ItemStack> items,
                                                                     Predicate<ClassicModifierRecipe> eligible) {
        var input = new ClassicModifierRecipe.Input(items);
        return paymentOrder(items.size()).stream().filter(holder -> {
            var recipe = holder.value();
            return recipe.matches(input) && eligible.test(recipe)
                    && (!recipe.donorPart() || hasDonorPayment(recipe,items));
        }).findFirst();
    }

    boolean hasPartialMatch(List<ItemStack> items) {
        return ordered.stream().map(RecipeHolder::value)
                .anyMatch(recipe -> recipe.reportsMixedInputs() && items.stream().anyMatch(recipe::accepts));
    }

    public List<Route> routes(ResourceLocation id) {
        return views().routes().getOrDefault(id, List.of());
    }

    Stream<ItemStack> singlePaymentStock() {
        return views().routes().values().stream().flatMap(List::stream)
                .filter(route -> route.inputs().size() == 1).flatMap(route -> route.inputs().getFirst().stream());
    }

    private Views views() {
        if (views == null) {
            var resolved = new HashMap<ResourceLocation, List<Route>>();
            var scoped = new ArrayList<ScopedPayment>();
            for (int i = 0; i < ordered.size(); i++) {
                var holder = ordered.get(i);
                var rows = holder.value().materials().isEmpty() ? fixedRoutes(holder, i) : progressRoutes(holder);
                resolved.put(holder.id(), rows);
                rows.stream().filter(Route::checkRecipient).forEach(route -> scoped.add(new ScopedPayment(holder, route)));
            }
            views = new Views(Map.copyOf(resolved), List.copyOf(scoped));
        }
        return views;
    }

    public List<ResourceLocation> alternatives(String modifier, ResourceLocation current) {
        return ordered.stream().filter(holder -> !holder.id().equals(current) && holder.value().modifier().equals(modifier))
                .filter(holder -> !routes(holder.id()).isEmpty()).map(RecipeHolder::id).toList();
    }

    public List<RecipeHolder<ClassicModifierRecipe>> availableRecipes() {
        return ordered.stream().filter(holder -> !routes(holder.id()).isEmpty()).toList();
    }

    /** The first recipe in data pack order with an executable payment for each modifier. */
    public List<RecipeHolder<ClassicModifierRecipe>> preferredRecipes() {
        var winners = new LinkedHashMap<String, RecipeHolder<ClassicModifierRecipe>>();
        for (var holder : availableRecipes()) winners.putIfAbsent(holder.value().modifier(),holder);
        return List.copyOf(winners.values());
    }

    public List<BrowserRecipe> browserRecipes(ResourceLocation id, ClassicModifierRecipe recipe) {
        var details = details(recipe);
        return routes(id).stream().map(route -> browserRecipe(recipe,route,details)).toList();
    }

    public BrowserRecipe browserRecipe(ClassicModifierRecipe recipe,Route route) {
        return browserRecipe(recipe,route,details(recipe));
    }

    private static BrowserRecipe browserRecipe(ClassicModifierRecipe recipe,Route route,List<Component> details) {
        var row = recipe.browserRecipe(route.id(), route.inputs().stream()
                .map(items -> BrowserRecipe.Ingredient.items(items, false)).toList(), route.units(), details);
        if (recipe.hasSeparateInput()) row = row.withSeparatePayment();
        return route.splitPayment() ? row.withSplitPayment() : row;
    }

    public boolean hasRecipe(ResourceLocation id) { return activeRecipeIds.contains(id); }

    void addRecipeRequirements(ItemStack gear, Map<ResourceLocation,Integer> offers) {
        for (var holder : recipeRequirements) {
            var recipe = holder.value();
            var upgrade = TraitUpgrades.id(recipe.modifier());
            if (offers.getOrDefault(upgrade, 0) < 1) continue;
            WorkshopOperation.Status status;
            if (!recipe.hasRequiredUpgrade(gear)) status = WorkshopOperation.Status.MODIFIER_PREREQUISITE;
            else if (recipe.reachedLevelLimit(gear) || recipe.storeIngredient()
                    && (TraitUpgrades.level(gear,upgrade) > 0 || AttachedUpgradeItems.contains(gear,upgrade)))
                status = WorkshopOperation.Status.MODIFIER_COMPLETE;
            else continue;
            int blocked = ModifierAvailability.blocked(status);
            for (var route : routes(holder.id())) offers.put(ModifierAvailability.recipeOffer(route.id()), blocked);
        }
    }

    void addScopedOffers(ItemStack gear, ToolDefinition tool, int[] classicOffers, Map<ResourceLocation,Integer> offers) {
        for (var payment : views().scoped()) {
            var route = payment.route();
            int available = baseOffer(payment.recipe().value().modifier(), classicOffers, offers);
            if (available < Math.max(1, route.units())) continue;
            var offer = ModifierAvailability.recipeOffer(route.id());
            if (offers.containsKey(offer)) continue;
            var sample = route.inputs().stream().map(List::getFirst).toList();
            if (match(sample, gear, tool).filter(selected -> selected.id().equals(payment.recipe().id())).isEmpty())
                offers.put(offer, ModifierAvailability.blocked(WorkshopOperation.Status.MODIFIER_RECIPE_PRIORITY));
        }
    }

    ModifierRepairInputs addRepairOffers(int[] classicOffers,Map<ResourceLocation,Integer> offers,
                                         java.util.function.Function<ItemStack,ModifierRepairInputs.Use> repairType,
                                         ModifierSeparateInputs separateInputs) {
        var repairInputs = new ModifierRepairInputs.Builder();
        for (var holder : ordered) {
            var modifier = holder.value().modifier();
            if (ModifierRemoval.handles(modifier)) continue;
            int available = baseOffer(modifier, classicOffers, offers);
            if (available < 1) continue;
            for (var route : routes(holder.id())) {
                var key = ModifierAvailability.recipeOffer(route.id());
                int refusal = offers.getOrDefault(key,0);
                boolean supplemental = refusal == ModifierAvailability.blocked(WorkshopOperation.Status.MODIFIER_DONOR)
                        && separateInputs.hasSupplemental(route.id());
                if (available < Math.max(1,route.units()) || refusal != 0 && !supplemental) continue;
                var choices = separateInputs.withPublishedStock(route.id(),route.inputs());
                if (!ModifierRepairInputs.canRepair(choices,repairType)) continue;
                offers.putIfAbsent(key,ModifierAvailability.blocked(WorkshopOperation.Status.REPAIR_FIRST));
                repairInputs.add(route.id(),choices,repairType);
            }
        }
        return repairInputs.build();
    }

    private static int baseOffer(String modifier, int[] classicOffers, Map<ResourceLocation,Integer> offers) {
        var upgrade = TraitUpgrades.id(modifier);
        return upgrade == null ? classicOffers[ClassicModifiers.Configuration.IDS.indexOf(modifier)] : offers.getOrDefault(upgrade, 0);
    }

    boolean acceptsStoredStock(ItemStack stack) {
        return storedInputs.stream().anyMatch(input -> input.test(stack));
    }

    ModifierSeparateInputs addSeparateOffers(ServerLevel level,ItemStack gear,ToolDefinition tool,int[] classicOffers,
                                             Map<ResourceLocation,Integer> offers,List<ItemStack> stock) {
        var inputs = new HashMap<ResourceLocation,List<ItemStack>>();
        var supplemental = new HashMap<ResourceLocation,List<ModifierSeparateInputs.PaymentChoices>>();
        for (var holder : separateRecipes) {
            var recipe = holder.value();
            if (baseOffer(recipe.modifier(),classicOffers,offers) < 1) continue;
            var eligible = recipe.storeIngredient()
                    ? recipe.ingredients().get(recipe.storedIngredient().orElseThrow().index())
                    : recipientDonorEligibility(level,recipe,gear,tool,donorEligibility(recipe));
            var available = stock.stream().filter(eligible).toList();
            if (recipe.storeIngredient() && available.isEmpty()) continue;
            for (var route : routes(holder.id())) {
                var key = ModifierAvailability.recipeOffer(route.id());
                if (offers.containsKey(key)) continue;
                var examples = route.inputs().getFirst();
                var compatible = new ArrayList<>(examples.stream().filter(eligible).toList());
                var additional = available.stream().filter(item -> examples.stream().noneMatch(example ->
                        ItemStack.isSameItemSameComponents(example,item))).toList();
                if (!additional.isEmpty()) {
                    var admitted = additionalInputs(holder,route,gear,tool,additional);
                    compatible.addAll(admitted.unrestricted());
                    if (!admitted.restricted().isEmpty()) supplemental.put(route.id(),admitted.restricted());
                }
                if (compatible.isEmpty()) {
                    offers.put(key,ModifierAvailability.blocked(WorkshopOperation.Status.MODIFIER_DONOR));
                    if (supplemental.containsKey(route.id())) inputs.put(route.id(),List.of());
                } else if (supplemental.containsKey(route.id()) || !ItemStack.listMatches(examples,compatible)) {
                    inputs.put(route.id(),List.copyOf(compatible));
                }
            }
        }
        return inputs.isEmpty() && supplemental.isEmpty() ? ModifierSeparateInputs.EMPTY : new ModifierSeparateInputs(inputs,supplemental);
    }

    private record AdditionalInputs(List<ItemStack> unrestricted,List<ModifierSeparateInputs.PaymentChoices> restricted) {}

    private AdditionalInputs additionalInputs(RecipeHolder<ClassicModifierRecipe> holder,Route route,ItemStack gear,
                                              ToolDefinition tool,List<ItemStack> available) {
        var grouped = route.inputs();
        var groupedEarlier = paymentMatchers(holder,grouped.size(),false).stream()
                .filter(candidate -> candidate.recipe().hasRequiredUpgrade(gear)).toList();
        var split = new ArrayList<List<ItemStack>>();
        if (route.splitPayment()) {
            for (var slot : grouped) {
                var unit = slot.stream().map(item -> item.copyWithCount(1)).toList();
                for (int i = 0; i < slot.getFirst().getCount(); i++) split.add(unit);
            }
        }
        var splitEarlier = split.isEmpty() ? List.<PaymentMatcher>of() : paymentMatchers(holder,split.size(),false).stream()
                .filter(candidate -> candidate.recipe().hasRequiredUpgrade(gear)).toList();
        var unrestricted = new ArrayList<ItemStack>();
        var restricted = new ArrayList<ModifierSeparateInputs.PaymentChoices>();
        for (var item : available) {
            var stock = item.copyWithCount(1);
            var counted = new ArrayList<>(grouped);
            counted.set(0,List.of(stock));
            var divided = new ArrayList<>(split);
            if (!divided.isEmpty()) divided.set(0,List.of(stock));
            boolean countedReady = keepsSeparatePayment(holder,counted,groupedEarlier,gear,tool);
            boolean splitReady = divided.isEmpty() || keepsSeparatePayment(holder,divided,splitEarlier,gear,tool);
            if (countedReady && splitReady) unrestricted.add(stock);
            else {
                addRestrictedInputs(restricted,holder,route.id(),counted,groupedEarlier,gear,tool,countedReady);
                if (!divided.isEmpty()) addRestrictedInputs(restricted,holder,route.id(),divided,splitEarlier,gear,tool,splitReady);
            }
        }
        return new AdditionalInputs(List.copyOf(unrestricted),List.copyOf(restricted));
    }

    private boolean keepsSeparatePayment(RecipeHolder<ClassicModifierRecipe> holder,List<List<ItemStack>> choices,
                                         List<PaymentMatcher> earlier,ItemStack gear,ToolDefinition tool) {
        for (var candidate : earlier) {
            // New stock must preserve the recipe across the row's reagent combinations.
            if (candidate.matchesChoices(choices,false) && !candidate.matchesChoices(choices,true)) return false;
        }
        return selectsPayment(holder,choices,gear,tool);
    }

    private void addRestrictedInputs(List<ModifierSeparateInputs.PaymentChoices> result,RecipeHolder<ClassicModifierRecipe> holder,
                                     ResourceLocation route,List<List<ItemStack>> choices,List<PaymentMatcher> earlier,
                                     ItemStack gear,ToolDefinition tool,boolean wholePaymentReady) {
        if (wholePaymentReady) {
            result.add(new ModifierSeparateInputs.PaymentChoices(List.copyOf(choices)));
            return;
        }
        for (var payment : paymentRoutes(route,choices,earlier,0)) {
            if (selectsPayment(holder,payment.inputs(),gear,tool))
                result.add(new ModifierSeparateInputs.PaymentChoices(payment.inputs()));
        }
    }

    private boolean selectsPayment(RecipeHolder<ClassicModifierRecipe> holder,List<List<ItemStack>> choices,ItemStack gear,ToolDefinition tool) {
        var payment = choices.stream().map(List::getFirst).toList();
        return match(payment,gear,tool).filter(selected -> selected.id().equals(holder.id())).isPresent();
    }

    public List<Component> details(ClassicModifierRecipe recipe) {
        var id = TraitUpgrades.id(recipe.modifier());
        if (id == null || ModifierRemoval.handles(recipe.modifier()) || EquipmentFinish.byModifier(recipe.modifier()) != null
                || EquipmentDecorations.Workshop.byModifier(recipe.modifier()) != null)
            return recipe.processDetails();
        var definition = traits.upgrades().get(id);
        if (definition == null || !definition.enabled()) return List.of();
        var upgradeScope = scope(recipe);
        var kinds = upgradeScope == null ? List.<ToolKind>of() : upgradeScope.kinds();
        if (kinds.isEmpty()) return List.of();
        var details = new ArrayList<Component>();
        if (!definition.requirements().equipment().isEmpty()) {
            var labels = Component.empty();
            for (var equipment : definition.requirements().equipment()) {
                if (!labels.getSiblings().isEmpty()) labels.append(" / ");
                labels.append(net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(equipment)
                        .<Component>map(item -> item.getDefaultInstance().getHoverName())
                        .orElseGet(() -> Component.literal(equipment.toString())));
            }
            details.add(Component.translatable("recipe.forgebound.trait_upgrade_scope",labels));
        } else if (kinds.size() < registeredKinds.size()) {
            details.add(Component.translatable("recipe.forgebound.trait_upgrade_scope",scope(kinds)));
        }
        var primaryMaterials = definition.requirements().primaryMaterials();
        if (!primaryMaterials.isEmpty())
            details.add(Component.translatable("recipe.forgebound.trait_upgrade_primary_materials",
                    ComponentUtils.formatList(primaryMaterials, ToolPart::materialName)));
        var donorMaterials = definition.requirements().donorMaterials();
        if (!donorMaterials.isEmpty())
            details.add(Component.translatable("recipe.forgebound.trait_upgrade_donor_materials",
                    ComponentUtils.formatList(donorMaterials, ToolPart::materialName)));
        if (definition.installs()) {
            boolean requiredFocus = definition.slotPayment().requiresFocusedSlot();
            int focusedCost = requiredFocus ? 1 : 0;
            int commonCost = definition.slotCost() - focusedCost;
            if (definition.rebalanceSlots()) details.add(Component.translatable("recipe.forgebound.modifier_rebalance",definition.slotCost()));
            else if (definition.variantGroup().isPresent()) details.add(Component.translatable("recipe.forgebound.modifier_variant_group",definition.slotCost()));
            else if (commonCost == 1) details.add(Component.translatable("recipe.forgebound.modifier_one_slot"));
            else if (commonCost > 1)
                details.add(Component.translatable("recipe.forgebound.modifier_slot_cost",commonCost));
            definition.slotPayment().repeat().filter(cost -> cost != definition.slotCost())
                    .ifPresent(cost -> details.add(Component.translatable("recipe.forgebound.modifier_repeat_slot_cost",cost - focusedCost)));
            if (definition.slotsGranted() > 0)
                details.add(Component.translatable("recipe.forgebound.modifier_slots_granted",definition.slotsGranted()));
            definition.grantsFocusedSlot().ifPresent(kind -> details.add(
                    Component.translatable("recipe.forgebound.modifier_focused_grant",kind.displayName())));
            definition.usesFocusedSlot().ifPresent(kind -> details.add(
                    Component.translatable(requiredFocus ? "recipe.forgebound.modifier_focused_require"
                            : "recipe.forgebound.modifier_focused_use",kind.displayName())));
            if (definition.boostPrimaryTrait()) details.add(Component.translatable("recipe.forgebound.modifier_boost_primary_trait"));
            if (definition.embossPart()) details.add(Component.translatable("recipe.forgebound.modifier_emboss_part"));
            if (definition.fortifyPart()) details.add(Component.translatable("recipe.forgebound.modifier_fortify_part"));
            if (recipe.storeIngredient()) details.add(Component.translatable("recipe.forgebound.modifier_store_ingredient"));
            int maxLevel = Math.min(definition.maxLevel(),recipe.maxLevel().orElse(definition.maxLevel()));
            details.add(Component.translatable("recipe.forgebound.trait_upgrade_limit",maxLevel));
        }
        definition.requires().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(requirement ->
                details.add(Component.translatable("recipe.forgebound.trait_upgrade_requires",
                        ClassicModifierRecipe.modifierName(requirement.getKey()),requirement.getValue())));
        recipe.requiredUpgrade().filter(required -> !definition.requires().containsKey(required.toString()))
                .ifPresent(required -> details.add(Component.translatable("recipe.forgebound.trait_upgrade_requires",
                        ClassicModifierRecipe.modifierName(required.toString()),1)));
        if (!definition.requirements().any().isEmpty()) {
            var alternatives = Component.empty();
            for (var group : definition.requirements().any()) {
                if (!alternatives.getSiblings().isEmpty()) alternatives.append(" / ");
                boolean first = true;
                for (var entry : new java.util.TreeMap<>(group).entrySet()) {
                    if (!first) alternatives.append(" + ");
                    alternatives.append(ClassicModifierRecipe.modifierName(entry.getKey())).append(" " + entry.getValue());
                    first = false;
                }
            }
            details.add(Component.translatable("recipe.forgebound.trait_upgrade_requires_any",alternatives));
        }
        TraitUpgrades.conflictingUpgrades(traits,id).forEach(conflict -> details.add(Component.translatable(
                "recipe.forgebound.trait_upgrade_conflicts",ClassicModifierRecipe.modifierName(TraitUpgrades.conflictName(conflict)))));
        definition.traits().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(grant -> {
            var affected = kinds.stream().filter(kind -> EquipmentActions.supports(kind,grant.getKey(),traits)).toList();
            var action = traits.action(grant.getKey()).orElse(null);
            if (action != null && (action.kind() == TraitAction.Kind.SAVE_WEAR || action.kind() == TraitAction.Kind.REDUCE_WEAR)) {
                var ammunition = affected.stream().filter(ToolKind::hasReserve).toList();
                if (!ammunition.isEmpty()) {
                    var impact = PartInformation.trait(traits, grant.getKey(), grant.getValue(), ammunition.getFirst(), null);
                    details.add(ammunition.size() == kinds.size() ? impact
                            : Component.translatable("recipe.forgebound.trait_effect_scope", scope(ammunition), impact));
                    affected = affected.stream().filter(kind -> !kind.hasReserve()).toList();
                }
            }
            if (affected.isEmpty()) return;
            var effect = PartInformation.trait(traits,grant.getKey(),grant.getValue());
            details.add(affected.size() == kinds.size() ? effect
                    : Component.translatable("recipe.forgebound.trait_effect_scope",scope(affected),effect));
        });
        definition.refill().ifPresent(refill -> details.add(Component.translatable("recipe.forgebound.coating_refill",
                Component.translatable("tooltip.forgebound.coating." + refill.coating().getSerializedName()),refill.amount())));
        for (var infusion : stockInfusions) {
            if (recipe.accepts(infusion.output().getDefaultInstance())) details.add(infusion.detail());
        }
        return List.copyOf(details);
    }

    private Component scope(List<ToolKind> kinds) {
        var remaining = EnumSet.copyOf(kinds);
        var labels = new ArrayList<Component>();
        for (var group : SCOPE_GROUPS) {
            var members = registeredKinds.stream().filter(group::supports).toList();
            if (members.size() < 2 || !remaining.containsAll(members)) continue;
            labels.add(Component.translatable("recipe.forgebound.trait_scope." + group.getSerializedName()));
            remaining.removeAll(members);
        }
        remaining.forEach(kind -> labels.add(kind.displayName()));
        return ComponentUtils.formatList(labels,label -> label);
    }

    private List<Route> fixedRoutes(RecipeHolder<ClassicModifierRecipe> holder, int before) {
        var ingredients = holder.value().ingredients();
        var finish = EquipmentFinish.byModifier(holder.value().modifier());
        if (finish == EquipmentFinish.SHIELD) {
            var patterns = samples(ingredients.get(1));
            var options = new ArrayList<Route>();
            for (var wood : samples(ingredients.getFirst())) {
                if (!ingredients.getLast().test(wood)) continue;
                var matching = patterns.stream().filter(pattern -> resolvesTo(holder,List.of(wood,pattern,wood))).toList();
                if (matching.isEmpty()) continue;
                var key = BuiltInRegistries.ITEM.getKey(wood.getItem());
                var id = options.isEmpty() ? holder.id() : variant(holder.id(),key.getNamespace() + "/" + key.getPath());
                options.add(new Route(id,List.of(List.of(wood),matching,List.of(wood)),0,scopedRecipes.contains(holder)));
            }
            return List.copyOf(options);
        }
        var fixed = new ArrayList<>(ingredients.stream().map(ClassicModifierCatalog::samples).toList());
        if (fixed.stream().anyMatch(List::isEmpty)) return List.of();
        var separate = holder.value().donorPart() ? donorSamples(holder.value(),finish)
                : holder.value().storedIngredient().map(input -> fixed.remove(input.index())).orElse(List.of());
        if (holder.value().hasSeparateInput() && separate.isEmpty()) return List.of();
        var fixedInputs = withSeparateInput(separate,fixed);
        if (holder.value().takesStackedPayment()) {
            var ordinary = new ArrayList<>(ingredients);
            holder.value().storedIngredient().ifPresent(input -> ordinary.remove(input.index()));
            var packed = packIdenticalStock(fixed, ordinary);
            var grouped = withSeparateInput(separate,packed);
            if (grouped.size() < fixedInputs.size() && uncontestedPayment(holder,grouped)) {
                boolean split = uncontestedPayment(holder,fixedInputs);
                boolean groupedAlternatives = packed.stream().anyMatch(choices -> choices.size() > 1 && choices.getFirst().getCount() > 1);
                if (split || !groupedAlternatives) return List.of(new Route(holder.id(),grouped,0,false,split));
            }
        }
        if (holder.value().hasSeparateInput() || ingredients.size() > 2 || scopedRecipes.contains(holder)) {
            return multiSlotRoutes(holder,fixedInputs);
        }
        var left = fixed.getFirst();
        if (ingredients.size() == 1) {
            var available = left.stream().filter(stack -> resolvesTo(holder, List.of(stack))).toList();
            return available.isEmpty() ? List.of() : List.of(new Route(holder.id(), List.of(available), 0));
        }

        var right = groups(fixed.getLast(), before);
        var viable = new LinkedHashMap<List<List<ItemStack>>, List<ItemStack>>();
        for (var stock : groups(left, before)) {
            var partners = right.stream().filter(other -> resolvesTo(holder, List.of(stock.getFirst(), other.getFirst()))).toList();
            if (!partners.isEmpty()) viable.computeIfAbsent(partners, ignored -> new ArrayList<>()).addAll(stock);
        }
        var result = new ArrayList<Route>();
        viable.forEach((partners, stocks) -> {
            var id = result.isEmpty() ? holder.id() : variant(holder.id(), "pair_" + result.size());
            var alternatives = partners.stream().flatMap(List::stream).toList();
            result.add(new Route(id, List.of(List.copyOf(stocks), alternatives), 0));
        });
        return List.copyOf(result);
    }

    private List<ItemStack> donorSamples(ClassicModifierRecipe recipe,EquipmentFinish finish) {
        if (finish == EquipmentFinish.ARMOR) return armorDonors;
        var definition = traits.upgrades().get(TraitUpgrades.id(recipe.modifier()));
        if (definition == null || !definition.fortifyPart()) return embossingDonors;
        var materials = definition.requirements().donorMaterials();
        return harvestDonors.entrySet().stream().filter(entry -> materials.isEmpty() || materials.contains(entry.getKey()))
                .map(Map.Entry::getValue).toList();
    }

    private static List<List<ItemStack>> withSeparateInput(List<ItemStack> separate,List<List<ItemStack>> inputs) {
        if (separate.isEmpty()) return inputs;
        var payment = new ArrayList<>(inputs);
        payment.addFirst(separate);
        return List.copyOf(payment);
    }

    private static List<List<ItemStack>> packIdenticalStock(List<List<ItemStack>> stocks,List<Ingredient> conditions) {
        var packed = new ArrayList<List<ItemStack>>();
        var stackable = new BitSet();
        for (int group = 0; group < stocks.size(); group++) {
            var choices = stocks.get(group);
            boolean canStack = conditions.get(group).isSimple();
            int together = canStack ? stackable.stream().filter(index -> {
                var other = packed.get(index);
                int total = choices.getFirst().getCount() + other.getFirst().getCount();
                return sameStockChoices(choices,other) && choices.stream().allMatch(stack->stack.getMaxStackSize() >= total);
            }).findFirst().orElse(-1) : -1;
            if (together < 0) {
                if (canStack) stackable.set(packed.size());
                packed.add(choices);
            } else {
                var other = packed.get(together);
                int count = choices.getFirst().getCount() + other.getFirst().getCount();
                packed.set(together,other.stream().map(stack->stack.copyWithCount(count)).toList());
            }
        }
        return List.copyOf(packed);
    }

    private static boolean sameStockChoices(List<ItemStack> first,List<ItemStack> second) {
        return first.size() == second.size() && containsStockChoices(first,second) && containsStockChoices(second,first);
    }

    private static boolean containsStockChoices(List<ItemStack> choices,List<ItemStack> wanted) {
        return wanted.stream().allMatch(item -> choices.stream().anyMatch(other -> ItemStack.isSameItemSameComponents(item,other)));
    }

    private boolean uncontestedPayment(RecipeHolder<ClassicModifierRecipe> holder,List<List<ItemStack>> inputs) {
        return paymentMatchers(holder,inputs.size()).stream().noneMatch(earlier -> earlier.matchesChoices(inputs,false));
    }

    private List<Route> multiSlotRoutes(RecipeHolder<ClassicModifierRecipe> holder,List<List<ItemStack>> inputs) {
        if (inputs.stream().anyMatch(List::isEmpty)) return List.of();
        return paymentRoutes(holder.id(), inputs, paymentMatchers(holder,inputs.size()), 0);
    }

    private List<PaymentMatcher> paymentMatchers(RecipeHolder<ClassicModifierRecipe> holder,int count) {
        return paymentMatchers(holder,count,true);
    }

    private List<PaymentMatcher> paymentMatchers(RecipeHolder<ClassicModifierRecipe> holder,int count,boolean global) {
        var order = paymentOrder(count);
        var current = holder.value();
        return order.subList(0,order.indexOf(holder)).stream().map(RecipeHolder::value)
                .filter(recipe -> !global || canCompete(recipe,current))
                .map(recipe -> new PaymentMatcher(recipe, recipe.paymentRequirements(count, donorEligibility(recipe)),
                        EquipmentFinish.byModifier(recipe.modifier()) == EquipmentFinish.SHIELD,
                        blocksEveryRecipient(recipe, current)))
                .filter(matcher -> !matcher.requirements().isEmpty()).toList();
    }

    private static List<Route> paymentRoutes(ResourceLocation id, List<List<ItemStack>> inputs, List<PaymentMatcher> earlier, int units) {
        var result = new ArrayList<Route>();
        addPaymentRoutes(id, inputs, earlier, units, result, false);
        return List.copyOf(result);
    }

    private static void addPaymentRoutes(ResourceLocation id, List<List<ItemStack>> inputs,
                                         List<PaymentMatcher> earlier, int units, List<Route> result, boolean checkRecipient) {
        var contenders = new ArrayList<PaymentMatcher>();
        for (var matcher : earlier) {
            if (!matcher.matchesChoices(inputs, false)) continue;
            if (matcher.matchesChoices(inputs, true)) {
                if (matcher.blocksEveryRecipient()) return;
                checkRecipient = true;
            } else contenders.add(matcher);
        }
        if (!contenders.isEmpty()) {
            var requirements = contenders.stream().flatMap(matcher -> matcher.requirements().stream()).toList();
            boolean matchingWood = contenders.stream().anyMatch(PaymentMatcher::matchingWood);
            // Every combination within one viewer row must pay for the same upgrade.
            for (int slot = 0; slot < inputs.size(); slot++) {
                var groups = paymentGroups(inputs.get(slot), requirements, matchingWood);
                if (groups.size() == 1) continue;
                var split = new ArrayList<>(inputs);
                for (var alternatives : groups) {
                    split.set(slot, alternatives);
                    addPaymentRoutes(id, split, contenders, units, result, checkRecipient);
                }
                return;
            }
            var sample = inputs.stream().map(slot -> List.of(slot.getFirst())).toList();
            for (var matcher : contenders) {
                if (!matcher.matchesChoices(sample, true)) continue;
                if (matcher.blocksEveryRecipient()) return;
                checkRecipient = true;
            }
        }
        var routeId = result.isEmpty() ? id : variant(id, "payment_" + result.size());
        result.add(new Route(routeId, List.copyOf(inputs), units, checkRecipient));
    }

    private boolean hasDonorPayment(ClassicModifierRecipe recipe,List<ItemStack> payment) {
        return recipe.matchDonor(payment,donorEligibility(recipe)) != null;
    }

    @org.jetbrains.annotations.Nullable
    ClassicModifierRecipe.SeparatePayment donorPayment(ServerLevel level,ClassicModifierRecipe recipe,List<ItemStack> payment,
                                                   ItemStack gear,ToolDefinition tool) {
        var allowed = donorEligibility(recipe);
        var first = recipe.matchDonor(payment,allowed);
        if (first == null || tool == null) return first;
        var compatible = recipientDonorEligibility(level,recipe,gear,tool,allowed);
        if (compatible.test(payment.get(first.slot()))) return first;
        var fitted = recipe.matchDonor(payment,compatible);
        return fitted != null ? fitted : first;
    }

    private Predicate<ItemStack> recipientDonorEligibility(ServerLevel level,ClassicModifierRecipe recipe,ItemStack gear,
                                                          ToolDefinition tool,Predicate<ItemStack> allowed) {
        if (!recipe.donorPart()) return allowed;
        if (EquipmentFinish.byModifier(recipe.modifier()) == EquipmentFinish.ARMOR)
            return allowed.and(EquipmentFinish.ARMOR.differentArmorDonor(level,gear));
        var id = TraitUpgrades.id(recipe.modifier());
        var upgrade = id == null ? null : traits.upgrades().get(id);
        if (upgrade == null || tool == null) return allowed;
        if (upgrade.fortifyPart()) {
            var improves = HarvestFortification.usableDonor(level,gear,tool);
            return allowed.and(stock -> {
                var donor = HarvestFortification.donor(level,id,stock);
                return donor != null && improves.test(donor);
            });
        }
        if (upgrade.embossPart()) return allowed.and(stock -> MaterialEmbossing.prepare(level,traits,tool,id,stock) != null);
        return allowed;
    }

    private Predicate<ItemStack> donorEligibility(ClassicModifierRecipe recipe) {
        var id = TraitUpgrades.id(recipe.modifier());
        var upgrade = id == null ? null : traits.upgrades().get(id);
        if (upgrade == null || !upgrade.fortifyPart()) return stack -> true;
        return stack -> {
            if (ToolPart.roleOf(stack) != ToolPartDefinition.Role.HEAD) return false;
            if (upgrade.requirements().donorMaterials().isEmpty()) return true;
            var part = ToolPart.fromInput(stack, parts::get);
            return part != null && HarvestFortification.acceptsMaterial(upgrade, part.material());
        };
    }

    private boolean blocksEveryRecipient(ClassicModifierRecipe earlier, ClassicModifierRecipe current) {
        if (!prerequisiteCovers(earlier, current)) return false;
        if (earlier.modifier().equals(current.modifier())) return true;
        var earlierScope = scope(earlier);
        var currentScope = scope(current);
        return earlierScope == null || currentScope == null || earlierScope.covers(currentScope);
    }

    private boolean hasScopedCompetition(RecipeHolder<ClassicModifierRecipe> holder) {
        var current = holder.value();
        if (scope(current) == null || !current.materials().isEmpty()) return false;
        int inputs = current.ingredients().size() + (current.donorPart() ? 1 : 0);
        return paymentMatchers(holder,inputs).stream().anyMatch(earlier -> !earlier.blocksEveryRecipient());
    }

    private UpgradeScope scope(ClassicModifierRecipe recipe) {
        return upgradeScopes.get(recipe.modifier());
    }

    private static List<List<ItemStack>> paymentGroups(List<ItemStack> choices,
                                                       List<Predicate<ItemStack>> requirements, boolean matchingWood) {
        if (choices.size() == 1) return List.of(choices);
        var groups = new LinkedHashMap<BitSet, List<ItemStack>>();
        for (int index = 0; index < choices.size(); index++) {
            var stack = choices.get(index);
            var signature = new BitSet(requirements.size());
            for (int test = 0; test < requirements.size(); test++)
                signature.set(test, requirements.get(test).test(stack));
            // A shield finish also compares the wood in two slots.
            if (matchingWood && stack.getItem() instanceof BlockItem) signature.set(requirements.size() + index);
            groups.computeIfAbsent(signature, ignored -> new ArrayList<>()).add(stack);
        }
        return groups.values().stream().map(List::copyOf).toList();
    }

    private List<Route> progressRoutes(RecipeHolder<ClassicModifierRecipe> holder) {
        var recipe = holder.value();
        var result = new ArrayList<Route>();
        var singles = paymentMatchers(holder,1);
        for (var choice : recipe.materialChoices()) {
            var id = choice.index() == 0 ? holder.id() : variant(holder.id(), "input_" + choice.index());
            result.addAll(paymentRoutes(id, List.of(choice.items()), singles, choice.units()));
        }
        return List.copyOf(result);
    }

    private boolean resolvesTo(RecipeHolder<ClassicModifierRecipe> holder, List<ItemStack> items) {
        return matchStock(items, recipe -> canShadow(recipe, holder.value()))
                .map(RecipeHolder::id).filter(holder.id()::equals).isPresent();
    }

    private boolean canShadow(ClassicModifierRecipe earlier, ClassicModifierRecipe current) {
        return blocksEveryRecipient(earlier, current) && canCompete(earlier, current);
    }

    private boolean canCompete(ClassicModifierRecipe earlier, ClassicModifierRecipe current) {
        var earlierScope = scope(earlier);
        var currentScope = scope(current);
        if (earlierScope == null || currentScope == null) return prerequisiteCovers(earlier, current);
        return earlierScope.overlaps(currentScope);
    }

    private static boolean prerequisiteCovers(ClassicModifierRecipe earlier, ClassicModifierRecipe current) {
        return earlier.requiredUpgrade().isEmpty() || earlier.requiredUpgrade().equals(current.requiredUpgrade());
    }

    private List<List<ItemStack>> groups(List<ItemStack> items, int before) {
        var groups = new LinkedHashMap<BitSet, List<ItemStack>>();
        // Items equivalent to all earlier two-slot matchers can share one test and one viewer slot.
        for (var item : items) {
            var mask = new BitSet(before * 2);
            for (int i = 0; i < before; i++) {
                var rule = ordered.get(i).value();
                if (rule.ingredients().size() == 2) {
                    mask.set(i * 2, rule.ingredients().getFirst().test(item));
                    mask.set(i * 2 + 1, rule.ingredients().getLast().test(item));
                } else if (!rule.materials().isEmpty()) {
                    mask.set(i * 2, rule.accepts(item));
                }
            }
            groups.computeIfAbsent(mask, ignored -> new ArrayList<>()).add(item);
        }
        return groups.values().stream().map(List::copyOf).toList();
    }

    private static List<ItemStack> samples(Ingredient ingredient) {
        return Arrays.stream(ingredient.getItems()).filter(ingredient::test).toList();
    }

    private static ResourceLocation variant(ResourceLocation recipe, String suffix) {
        return BrowserRecipe.syntheticId(recipe.withSuffix("/" + suffix));
    }
}
