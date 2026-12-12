package dev.forgebound.equipment;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.guide.GuideProcess;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.RecipeMatcher;

import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;
import java.util.function.Predicate;

public record ClassicModifierRecipe(String modifier,List<Ingredient> ingredients,List<ClassicModifierRecipe.Material> materials,
                                    boolean donorPart,ItemStack byproduct,Optional<ResourceLocation> requiredUpgrade,Optional<Integer> maxLevel,
                                    Optional<ClassicModifierRecipe.StoredIngredient> storedIngredient)
        implements Recipe<ClassicModifierRecipe.Input>, GuideProcess {
    public record StoredIngredient(int index,boolean legacy) {}

    private static final Optional<StoredIngredient> LEGACY_ATTACHMENT = Optional.of(new StoredIngredient(0,true));
    private static final Codec<Optional<StoredIngredient>> STORED_INGREDIENT = Codec.either(Codec.BOOL,Codec.intRange(0,7).fieldOf("index").codec()).xmap(
            encoded -> encoded.map(legacy->legacy ? LEGACY_ATTACHMENT : Optional.empty(),index->Optional.of(new StoredIngredient(index,false))),
            stored -> stored.<Either<Boolean,Integer>>map(input->input.legacy() ? Either.left(true) : Either.right(input.index()))
                    .orElseGet(()->Either.left(false)));
    static final MapCodec<ClassicModifierRecipe> CODEC = RecordCodecBuilder.<ClassicModifierRecipe>mapCodec(instance -> instance.group(
            ClassicModifiers.Configuration.ID.fieldOf("modifier").forGetter(ClassicModifierRecipe::modifier),
            Ingredient.CODEC_NONEMPTY.listOf(1, 8).optionalFieldOf("ingredients", List.of()).forGetter(ClassicModifierRecipe::ingredients),
            Material.CODEC.listOf(1, 64).optionalFieldOf("materials", List.of()).forGetter(ClassicModifierRecipe::materials),
            Codec.BOOL.optionalFieldOf("donor_part",false).forGetter(ClassicModifierRecipe::donorPart),
            ItemStack.OPTIONAL_CODEC.optionalFieldOf("byproduct",ItemStack.EMPTY).forGetter(ClassicModifierRecipe::byproduct),
            ResourceLocation.CODEC.optionalFieldOf("required_upgrade").forGetter(ClassicModifierRecipe::requiredUpgrade),
            Codec.intRange(1,64).optionalFieldOf("max_level").forGetter(ClassicModifierRecipe::maxLevel),
            STORED_INGREDIENT.optionalFieldOf("store_ingredient",Optional.empty()).forGetter(ClassicModifierRecipe::storedIngredient)
    ).apply(instance, ClassicModifierRecipe::new)).validate(ClassicModifierRecipe::validate);

    public ClassicModifierRecipe(String modifier,List<Ingredient> ingredients,List<Material> materials) {
        this(modifier,ingredients,materials,false);
    }

    public ClassicModifierRecipe(String modifier,List<Ingredient> ingredients,List<Material> materials,boolean donorPart) {
        this(modifier,ingredients,materials,donorPart,ItemStack.EMPTY);
    }

    public ClassicModifierRecipe(String modifier,List<Ingredient> ingredients,List<Material> materials,boolean donorPart,
                                 ItemStack byproduct) {
        this(modifier,ingredients,materials,donorPart,byproduct,Optional.empty());
    }

    public ClassicModifierRecipe(String modifier,List<Ingredient> ingredients,List<Material> materials,boolean donorPart,
                                 ItemStack byproduct,Optional<ResourceLocation> requiredUpgrade) {
        this(modifier,ingredients,materials,donorPart,byproduct,requiredUpgrade,Optional.empty());
    }

    public ClassicModifierRecipe(String modifier,List<Ingredient> ingredients,List<Material> materials,boolean donorPart,
                                 ItemStack byproduct,Optional<ResourceLocation> requiredUpgrade,Optional<Integer> maxLevel) {
        this(modifier,ingredients,materials,donorPart,byproduct,requiredUpgrade,maxLevel,Optional.empty());
    }

    public ClassicModifierRecipe(String modifier,List<Ingredient> ingredients,List<Material> materials,boolean donorPart,
                                 ItemStack byproduct,Optional<ResourceLocation> requiredUpgrade,Optional<Integer> maxLevel,boolean storeIngredient) {
        this(modifier,ingredients,materials,donorPart,byproduct,requiredUpgrade,maxLevel,storeIngredient ? LEGACY_ATTACHMENT : Optional.empty());
    }

    public boolean storeIngredient() { return storedIngredient.isPresent(); }
    boolean hasSeparateInput() { return donorPart || storeIngredient(); }

    public record Material(Ingredient ingredient, int units) {
        static final Codec<Material> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Ingredient.CODEC_NONEMPTY.fieldOf("ingredient").forGetter(Material::ingredient),
                Codec.intRange(1, 450).optionalFieldOf("units", 1).forGetter(Material::units)
        ).apply(instance, Material::new));
    }

    record Input(List<ItemStack> items) implements RecipeInput {
        @Override public ItemStack getItem(int slot) { return items.get(slot); }
        @Override public int size() { return items.size(); }
    }

    public record Payment(String modifier, int units) {
        public boolean removesUpgrade() { return ModifierRemoval.handles(modifier); }
    }
    record SeparatePayment(int slot,int[] counts) {}

    private DataResult<ClassicModifierRecipe> validate() {
        if (CreativeSlotItem.grants(ResourceLocation.tryParse(modifier))) {
            return DataResult.error(() -> "Creative slots use the creative inventory interaction");
        }
        if ((requiredUpgrade.isPresent() || maxLevel.isPresent()) && TraitUpgrades.id(modifier) == null)
            return DataResult.error(() -> "An equipment prerequisite or recipe level limit requires a trait upgrade");
        var finish = EquipmentFinish.byModifier(modifier);
        if (finish != null && !finish.validRecipe(this))
            return DataResult.error(() -> "Invalid stock for " + modifier);
        var decoration = EquipmentDecorations.Workshop.byModifier(modifier);
        if (decoration != null && !decoration.validRecipe(this))
            return DataResult.error(() -> "Invalid decoration ingredients for " + modifier);
        if (storedIngredient.filter(input -> TraitUpgrades.id(modifier) == null || donorPart || input.index() < 0
                || input.index() >= ingredients.size() || input.legacy() && ingredients.size() != 1 || !materials.isEmpty()
                || finish != null || decoration != null || ModifierRemoval.handles(modifier)).isPresent())
            return DataResult.error(() -> "A stored item needs a fixed ingredient index on a trait upgrade; true applies to one ingredient");
        if (ModifierRemoval.handles(modifier) && (donorPart || ingredients.isEmpty() || !materials.isEmpty()))
            return DataResult.error(() -> "Modifier removal requires fixed ingredients");
        var legacy = ClassicModifiers.Kind.byId(modifier);
        var combat = ClassicCombatModifiers.Kind.byId(modifier);
        if (legacy != null && legacy.perSlot == 1 && materials.isEmpty() && !ingredients.isEmpty() && !donorPart)
            return DataResult.success(this);
        if (legacy != null || combat != null && combat.perSlot > 1) {
            return !donorPart && !materials.isEmpty() && ingredients.isEmpty() ? DataResult.success(this)
                    : DataResult.error(() -> modifier + " requires a materials list with progress units");
        }
        if (donorPart && ingredients.size() > 7)
            return DataResult.error(() -> modifier + " allows up to seven ingredients with a donor part");
        if (!materials.isEmpty() || ingredients.isEmpty()
                || TraitUpgrades.id(modifier) == null && ingredients.size() > 2
                || modifier.equals("flux") && (ingredients.size() != 1 || donorPart)
                || donorPart && TraitUpgrades.id(modifier) == null) {
            return DataResult.error(() -> modifier + " requires " + (modifier.equals("flux") ? "one battery" : "one or two ingredients"));
        }
        return DataResult.success(this);
    }

    public static Component modifierName(String id) {
        var upgrade = TraitUpgrades.id(id);
        return upgrade == null ? Component.translatable("recipe.forgebound.modifier." + id)
                : Component.translatableWithFallback("recipe.forgebound.modifier." + id, upgrade.getPath().replace('_', ' '));
    }

    private Component slotCost() {
        var combat = ClassicCombatModifiers.Kind.byId(modifier);
        var legacy = ClassicModifiers.Kind.byId(modifier);
        if (legacy == ClassicModifiers.Kind.QUARTZ) return Component.translatable("recipe.forgebound.modifier_quartz_slots",
                legacy.perSlot(ToolKind.PICKAXE), legacy.perSlot(ToolKind.ARROW));
        int perSlot = combat != null ? combat.perSlot : legacy != null ? legacy.perSlot : 1;
        return modifier.startsWith("extra_") ? Component.translatable("recipe.forgebound.modifier_bonus_slot")
                : perSlot == 1 ? Component.translatable("recipe.forgebound.modifier_one_slot")
                : Component.translatable("recipe.forgebound.modifier_per_slot", perSlot);
    }

    private Component effect() { return Component.translatable("recipe.forgebound.modifier_effect." + modifier); }

    @Override public Component stationName() { return Component.translatable("recipe.forgebound.category.modifiers"); }
    @Override public List<Component> processDetails() {
        if (ModifierRemoval.handles(modifier)) return ModifierRemoval.details();
        var finish = EquipmentFinish.byModifier(modifier);
        if (finish != null) return finish.details();
        var decoration = EquipmentDecorations.Workshop.byModifier(modifier);
        if (decoration != null) return decoration.details();
        return List.of(slotCost(),effect());
    }

    @Override public NonNullList<Ingredient> getIngredients() {
        var list = NonNullList.<Ingredient>create();
        if (donorPart) list.add(Ingredient.of(BuiltInRegistries.ITEM.stream()
                .filter(item -> item instanceof DataToolPartItem || item instanceof PickaxePartItem)
                .map(item -> item.getDefaultInstance())));
        list.addAll(materials.isEmpty() ? ingredients : materials.stream().map(Material::ingredient).toList());
        return list;
    }

    BrowserRecipe browserRecipe(ResourceLocation id, List<BrowserRecipe.Ingredient> inputs, int units, List<Component> details) {
        var notes = new ArrayList<>(List.of(modifierName(modifier)));
        if (!details.isEmpty()) notes.add(details.getFirst());
        if (units > 0 && inputs.size() == 2) notes.add(Component.translatable("recipe.forgebound.modifier_batch_units", units));
        else if (units > 0 && (units != 1 || materials.size() > 1)) notes.add(Component.translatable("recipe.forgebound.modifier_units", units));
        if (details.size() > 1) notes.addAll(details.subList(1, details.size()));
        var outputs = byproduct.isEmpty() ? List.<BrowserRecipe.Ingredient>of() : List.of(BrowserRecipe.Ingredient.items(List.of(byproduct.copy()),false));
        return new BrowserRecipe(id, BrowserRecipe.Station.ASSEMBLY, inputs, outputs, 0, 0, false, notes.stream().limit(BrowserRecipe.MAX_DETAIL_LINES).toList(), -1,
                java.util.Optional.of(new Payment(modifier, Math.max(1, units))), materials.isEmpty());
    }

    boolean accepts(ItemStack stack) {
        return materials.isEmpty() ? ingredients.stream().anyMatch(ingredient -> ingredient.test(stack)) : units(stack) > 0;
    }

    boolean acceptsServicePayment(ItemStack stack) {
        return donorPart && hasDonorRole(stack) || accepts(stack);
    }

    boolean reportsMixedInputs() { return !materials.isEmpty() || modifier.equals("diamond") || modifier.equals("flux"); }

    public record MaterialChoice(int index, List<ItemStack> items, int units) {}

    boolean reachedLevelLimit(ItemStack equipment) {
        return maxLevel.filter(limit -> TraitUpgrades.level(equipment,TraitUpgrades.id(modifier)) >= limit).isPresent();
    }

    boolean hasRequiredUpgrade(ItemStack equipment) {
        return requiredUpgrade.filter(id -> TraitUpgrades.level(equipment, id) == 0).isEmpty();
    }

    public List<MaterialChoice> materialChoices() {
        var choices = new ArrayList<MaterialChoice>();
        for (int index = 0; index < materials.size(); index++) {
            var material = materials.get(index);
            int position = index;
            var items = Arrays.stream(material.ingredient().getItems())
                    .filter(stack -> materialIndex(stack) == position).toList();
            if (!items.isEmpty()) choices.add(new MaterialChoice(index, items, material.units()));
        }
        return List.copyOf(choices);
    }

    public int units(ItemStack stack) {
        int index = materialIndex(stack);
        return index == -1 ? 0 : materials.get(index).units();
    }

    private int materialIndex(ItemStack stack) {
        for (int index = 0; index < materials.size(); index++) {
            if (materials.get(index).ingredient().test(stack)) return index;
        }
        return -1;
    }

    @Override public boolean matches(Input input, Level level) { return matches(input); }

    boolean matches(Input input) {
        var finish = EquipmentFinish.byModifier(modifier);
        if (finish == EquipmentFinish.SHIELD) return EquipmentFinish.matchingWood(this,input.items()) != null;
        var decoration = EquipmentDecorations.Workshop.byModifier(modifier);
        if (decoration != null && decoration.repeatsIngredient(this))
            return !input.items().isEmpty() && input.items().stream().allMatch(ingredients.getFirst()::test);
        if (!materials.isEmpty()) return !input.items().isEmpty() && input.items().stream().allMatch(this::accepts);
        if (hasSeparateInput()) return matchSeparateInput(input.items(),stack -> true) != null;
        if (requiresStackedPayment(input.size())) return stackedPayment(input.items()) != null;
        if (input.size() != paymentSlots()) return false;
        if (ingredients.size() > 2)
            return RecipeMatcher.findMatches(input.items(), shapelessRequirements()) != null;
        var first = ingredients.getFirst();
        if (input.size() == 1) return first.test(input.getItem(0));
        var second = ingredients.getLast();
        return first.test(input.getItem(0)) && second.test(input.getItem(1))
                || first.test(input.getItem(1)) && second.test(input.getItem(0));
    }

    List<Predicate<ItemStack>> paymentRequirements(int size, Predicate<ItemStack> donorEligible) {
        var decoration = EquipmentDecorations.Workshop.byModifier(modifier);
        if (!materials.isEmpty() || decoration != null && decoration.repeatsIngredient(this))
            return Collections.nCopies(size, this::accepts);
        int required = paymentSlots();
        if (size != required && (size > required || !takesStackedPayment())) return List.of();
        var requirements = shapelessRequirements();
        if (donorPart) requirements.set(0, requirements.getFirst().and(donorEligible));
        return requirements;
    }

    boolean takesStackedPayment() {
        return ingredients.size() > 1 && supportsPartialPayment();
    }

    boolean supportsPartialPayment() {
        return paymentSlots() > 1 && materials.isEmpty() && !ModifierRemoval.handles(modifier)
                && EquipmentFinish.byModifier(modifier) == null && EquipmentDecorations.Workshop.byModifier(modifier) == null;
    }

    boolean requiresStackedPayment(int slots) { return slots < paymentSlots() && takesStackedPayment(); }

    private int paymentSlots() { return ingredients.size() + (donorPart ? 1 : 0); }

    @org.jetbrains.annotations.Nullable
    int[] stackedPayment(List<ItemStack> payment) {
        var capacities = payment.stream().mapToInt(ItemStack::getCount).toArray();
        var requirements = ingredients.stream().<Predicate<Integer>>map(ingredient -> slot -> ingredient.test(payment.get(slot))).toList();
        return stackedPayment(capacities,requirements);
    }

    /** Reuse the shapeless matcher after assigning each occupied slot a positive number of units. */
    @org.jetbrains.annotations.Nullable
    static int[] stackedPayment(int[] capacities,List<Predicate<Integer>> requirements) {
        int required = requirements.size();
        if (capacities.length == 0 || Arrays.stream(capacities).sum() < required) return null;
        for (var ingredient : requirements) {
            if (java.util.stream.IntStream.range(0,capacities.length).noneMatch(ingredient::test)) return null;
        }
        var counts = new int[capacities.length];
        var units = new Integer[required];
        return assignPayment(0,0,capacities,counts,units,requirements) ? counts : null;
    }

    @org.jetbrains.annotations.Nullable
    static SeparatePayment stackedSeparatePayment(int[] capacities,List<Predicate<Integer>> requirements) {
        var first = requirements.getFirst();
        for (int slot = 0; slot < capacities.length; slot++) {
            if (capacities[slot] < 1 || !first.test(slot)) continue;
            int selected = slot;
            var available = capacities.clone();
            available[slot] = 1;
            var payment = new ArrayList<>(requirements);
            payment.set(0, index -> index == selected);
            var counts = stackedPayment(available,payment);
            if (counts != null) return new SeparatePayment(slot,counts);
        }
        return null;
    }

    private static boolean assignPayment(int slot,int offset,int[] capacities,int[] counts,Integer[] units,
                                         List<Predicate<Integer>> requirements) {
        if (slot == capacities.length) {
            return offset == units.length && RecipeMatcher.findMatches(Arrays.asList(units),requirements) != null;
        }
        int remainingSlots = capacities.length - slot - 1;
        int available = Math.min(capacities[slot],units.length-offset-remainingSlots);
        for (int amount=available; amount>0; amount--) {
            Arrays.fill(units,offset,offset+amount,slot);
            if (assignPayment(slot+1,offset+amount,capacities,counts,units,requirements)) {
                counts[slot] = amount;
                return true;
            }
        }
        return false;
    }

    /** Match staged units to an effective payment without consuming or replacing any occupied slot. */
    @org.jetbrains.annotations.Nullable
    int[] missingPayment(List<List<ItemStack>> groups,List<ItemStack> staged,Predicate<ItemStack> eligibleDonor) {
        var requirements = displayedPaymentRequirements(groups);
        if (requirements.isEmpty()) return null;
        var best = missingPayment(groups,requirements,staged,-1);
        if (!hasSeparateInput()) return best;
        int remaining = best == null ? Integer.MAX_VALUE : Arrays.stream(best).sum();
        for (int slot = 0; slot < staged.size(); slot++) {
            var stock = staged.get(slot);
            if (donorPart ? !hasDonorRole(stock) || !eligibleDonor.test(stock)
                    : !ingredients.get(storedIngredient.orElseThrow().index()).test(stock)) continue;
            var choice = missingPayment(groups,requirements,staged,slot);
            if (choice == null) continue;
            int shortage = Arrays.stream(choice).sum();
            if (shortage < remaining) {
                best = choice;
                remaining = shortage;
            }
        }
        return best;
    }

    @org.jetbrains.annotations.Nullable
    private int[] missingPayment(List<List<ItemStack>> groups,List<Predicate<ItemStack>> fixedRequirements,
                                 List<ItemStack> staged,int separateSlot) {
        var requirements = new ArrayList<Integer>();
        for (int group = 0; group < groups.size(); group++) {
            int count = groups.get(group).getFirst().getCount();
            for (int unit = 0; unit < count; unit++) requirements.add(group);
        }
        if (staged.size() >= requirements.size()) return null;
        var accepts = new boolean[staged.size()][requirements.size()];
        for (int slot = 0; slot < staged.size(); slot++) {
            var stock = staged.get(slot);
            for (int unit = 0; unit < requirements.size(); unit++) {
                int group = requirements.get(unit);
                accepts[slot][unit] = hasSeparateInput() && group == 0 ? slot == separateSlot
                        : slot != separateSlot && fixedRequirements.get(group).test(stock)
                        && groups.get(group).stream().anyMatch(option->stock.is(option.getItem()));
            }
        }
        var assigned = new int[requirements.size()];
        Arrays.fill(assigned,-1);
        for (int slot = 0; slot < staged.size(); slot++) {
            if (!placePartialUnit(slot,accepts,assigned,new boolean[assigned.length])) return null;
        }
        for (int slot = 0; slot < staged.size(); slot++) {
            if (slot == separateSlot || !takesStackedPayment()) continue;
            int limit = Math.min(staged.get(slot).getCount(),assigned.length);
            for (int unit = 1; unit < limit; unit++) {
                if (!placePartialUnit(slot,accepts,assigned,new boolean[assigned.length])) break;
            }
        }
        var missing = new int[groups.size()];
        for (int unit = 0; unit < assigned.length; unit++) {
            if (assigned[unit] < 0) missing[requirements.get(unit)]++;
        }
        return Arrays.stream(missing).anyMatch(count->count>0) ? missing : null;
    }

    private static boolean placePartialUnit(int slot,boolean[][] accepts,int[] assigned,boolean[] visited) {
        for (int unit = 0; unit < assigned.length; unit++) {
            if (!accepts[slot][unit] || visited[unit]) continue;
            visited[unit] = true;
            int previous = assigned[unit];
            if (previous < 0 || previous != slot && placePartialUnit(previous,accepts,assigned,visited)) {
                assigned[unit] = slot;
                return true;
            }
        }
        return false;
    }

    /** Recover the native ingredient conditions for counted and split rows of the same shapeless payment. */
    public List<Predicate<ItemStack>> displayedPaymentRequirements(List<List<ItemStack>> groups) {
        var declared = shapelessRequirements();
        var units = new ArrayList<Integer>(declared.size());
        for (int group = 0; group < groups.size(); group++) {
            if (groups.get(group).isEmpty()) return List.of();
            int count = groups.get(group).getFirst().getCount();
            if (count < 1 || count > declared.size() - units.size()) return List.of();
            for (int unit = 0; unit < count; unit++) units.add(group);
        }
        if (units.size() != declared.size()) return List.of();
        boolean separate = hasSeparateInput();
        var rules = new ArrayList<Predicate<Integer>>(declared.size());
        for (int index = 0; index < declared.size(); index++) {
            var requirement = declared.get(index);
            boolean reserved = index == 0;
            rules.add(group -> (!separate || reserved == (group == 0)) && groups.get(group).stream().allMatch(requirement));
        }
        var matched = RecipeMatcher.findMatches(units, rules);
        if (matched == null) return List.of();
        var requirements = new ArrayList<List<Predicate<ItemStack>>>(groups.size());
        for (int group = 0; group < groups.size(); group++) requirements.add(new ArrayList<>());
        for (int unit = 0; unit < matched.length; unit++) {
            requirements.get(units.get(unit)).add(declared.get(matched[unit]));
        }
        return requirements.stream().<Predicate<ItemStack>>map(group -> stack -> group.stream().allMatch(rule -> rule.test(stack))).toList();
    }

    ItemStack donorStack(List<ItemStack> payment, Predicate<ItemStack> donorEligible) {
        var selection = matchDonor(payment,donorEligible);
        return selection == null ? ItemStack.EMPTY : payment.get(selection.slot());
    }

    @org.jetbrains.annotations.Nullable
    SeparatePayment matchDonor(List<ItemStack> payment,Predicate<ItemStack> donorEligible) {
        return donorPart ? matchSeparateInput(payment,donorEligible) : null;
    }

    @org.jetbrains.annotations.Nullable
    SeparatePayment matchStoredIngredient(List<ItemStack> payment) {
        return storeIngredient() ? matchSeparateInput(payment,stack -> true) : null;
    }

    @org.jetbrains.annotations.Nullable
    private SeparatePayment matchSeparateInput(List<ItemStack> payment,Predicate<ItemStack> donorEligible) {
        var requirements = paymentRequirements(payment.size(),donorEligible);
        if (requirements.isEmpty()) return null;
        if (requiresStackedPayment(payment.size())) {
            var capacities = payment.stream().mapToInt(ItemStack::getCount).toArray();
            var matches = requirements.stream().<Predicate<Integer>>map(requirement -> slot -> requirement.test(payment.get(slot))).toList();
            return stackedSeparatePayment(capacities,matches);
        }
        var assignment = RecipeMatcher.findMatches(payment,requirements);
        if (assignment == null) return null;
        // The donor or stored ingredient is the first requirement and spends one item.
        for (int index = 0; index < assignment.length; index++) {
            if (assignment[index] != 0) continue;
            var counts = new int[assignment.length];
            Arrays.fill(counts,1);
            return new SeparatePayment(index,counts);
        }
        return null;
    }

    private List<Predicate<ItemStack>> shapelessRequirements() {
        var requirements = new ArrayList<Predicate<ItemStack>>(ingredients);
        if (donorPart) requirements.addFirst(this::hasDonorRole);
        storedIngredient.ifPresent(input -> requirements.addFirst(requirements.remove(input.index())));
        return requirements;
    }

    private boolean hasDonorRole(ItemStack stack) {
        var role = ToolPart.roleOf(stack);
        return EquipmentFinish.byModifier(modifier) == EquipmentFinish.ARMOR
                ? role == ToolPartDefinition.Role.HEAD : role != null;
    }

    @Override public ItemStack assemble(Input input, HolderLookup.Provider registries) { return ItemStack.EMPTY; }
    @Override public ItemStack getResultItem(HolderLookup.Provider registries) { return ItemStack.EMPTY; }
    @Override public boolean canCraftInDimensions(int width, int height) {
        return width * height > Math.max(1, paymentSlots());
    }
    @Override public RecipeSerializer<?> getSerializer() { return PartStationContent.MODIFIER_SERIALIZER.get(); }
    @Override public RecipeType<?> getType() { return PartStationContent.MODIFIER_RECIPE.get(); }
    @Override public boolean isSpecial() { return true; }
}
