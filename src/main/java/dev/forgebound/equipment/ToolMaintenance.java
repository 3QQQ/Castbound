package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.WorkshopOperation.Status;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Plans repair and upgrade operations without consuming or changing the input stack. */
final class ToolMaintenance {
    record RepairSource(@Nullable ToolPart part,int limit,Optional<ResourceLocation> item,@Nullable Ingredient ingredient) {
        RepairSource(ToolPart part,int limit,Optional<ResourceLocation> item) { this(part,limit,item,null); }

        int units(ServerLevel level,ItemStack stock) {
            if (ingredient != null) return ingredient.test(stock) ? 2 : 0;
            return item.isPresent() ? (item.get().equals(BuiltInRegistries.ITEM.getKey(stock.getItem())) ? 1 : 0)
                    : PickaxeRepair.materialValue(level,part,stock);
        }

        boolean workshopStock() { return part != null && WorkshopDefaults.generated(part.id()); }
    }
    private record RepairInput(RepairSource source, int units) {}
    private record LimitedInput(int units,int limit,boolean fixed) {}
    private ToolMaintenance() {}

    static boolean primaryRepairSlot(ToolKind kind,int slot,int count) {
        if (slot < 0 || slot >= count) return false;
        return switch (kind) {
            case SHURIKEN -> true;
            case PLATE_SHIELD -> count == 2 && slot == 1;
            case TRAVELERS_SHIELD -> count == 2;
            default -> slot == 0;
        };
    }

    static List<RepairSource> repairSources(ServerLevel level,ItemStack base) {
        if (base.getItem() instanceof TravelerArmorItem travel) {
            var profile = travel.profile(level, base);
            return profile == null ? List.of() : List.of(new RepairSource(null,0,Optional.empty(),profile.repair()));
        }
        var parts = ToolAssembly.installedParts(base);
        if (parts.isEmpty()) return List.of();
        var kind = ((ModularEquipment) base.getItem()).kind();
        var primary = new ArrayList<ToolPart>();
        for (int slot=0;slot<parts.size();slot++) {
            if (primaryRepairSlot(kind,slot,parts.size())) primary.add(parts.get(slot));
        }
        var result = new ArrayList<>(primary.stream().map(part -> new RepairSource(part,0,Optional.empty())).toList());
        if (primary.isEmpty() || kind.hasReserve()) return List.copyOf(result);
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        for (int slot = 0; slot < parts.size(); slot++) {
            var part = parts.get(slot);
            for (var source : additionalRepairStock(rules,part,slot)) {
                if (source.item().isPresent() || !primary.contains(part)) result.add(source);
            }
        }
        return List.copyOf(result);
    }

    static List<RepairSource> additionalRepairStock(MaterialTraits rules,ToolPart part,int slot) {
        var defined = new ForgeboundApi.Part(part.id(),part.role().getSerializedName(),part.material(),part.model());
        var limits = new LinkedHashMap<Optional<ResourceLocation>,Integer>();
        rules.partTraits(defined,slot).keySet().stream().flatMap(id -> rules.action(id).stream())
                .filter(action -> action.kind() == TraitAction.Kind.REPAIR_MATERIAL)
                .forEach(action -> limits.merge(action.equipped().repairItem(),(int)action.amount(),Math::max));
        return limits.entrySet().stream().map(entry -> new RepairSource(part,entry.getValue(),entry.getKey())).toList();
    }

    static WorkshopOperation service(ServerPlayer user, ItemStack base, List<ItemStack> inputs) {
        return service(user.serverLevel(),base,inputs);
    }

    static WorkshopOperation service(ServerLevel level, ItemStack base, List<ItemStack> inputs) {
        if (base.isEmpty()) {
            return WorkshopOperation.blocked(Status.INPUT);
        }
        if (!canService(base)) {
            return WorkshopOperation.blocked(Status.INVALID_TOOL);
        }
        base = base.copy();
        var kind = EquipmentContent.gearKind(base);
        EquipmentTraitStats.refresh(level,base);
        if (inputs.stream().allMatch(ItemStack::isEmpty)) return MaterialSouls.repair(level,base);
        refreshForService(level, base, kind);
        var sources = repairSources(level,base);
        if (sources.isEmpty()) {
            return WorkshopOperation.blocked(Status.INVALID_TOOL);
        }
        var condition = PickaxeCondition.get(base);
        int wear = base.getDamageValue();
        int count = 0;
        int units = 0;
        var limited = new ArrayList<LimitedInput>();
        boolean invalidInput = false;
        boolean workshopStock = false;
        for (ItemStack input : inputs) {
            if (input.isEmpty()) continue;
            var stock = repairInput(level, sources, input);
            if (stock == null) invalidInput = true;
            else {
                var source = stock.source();
                workshopStock |= source.workshopStock();
                if (source.limit() > 0) limited.add(new LimitedInput(stock.units(),source.limit(),source.item().isPresent()));
                else units += stock.units();
            }
            count++;
        }
        boolean reserve = kind.hasReserve();
        int rounds = reserve ? Math.max(0,base.getMaxDamage()-wear) : 0;
        int restockLimit = reserve ? EquipmentStatMigration.ammunitionRestockLimit(level,base,kind) : 0;
        int restockRoom = Math.max(0,restockLimit-rounds);
        boolean overCapacity = reserve && rounds > restockLimit;
        boolean worn = needsRepair(base,condition) && (!reserve || restockRoom > 0);
        if (!workshopStock || invalidInput || !worn) {
            var upgrade = modifierOperation(level,base,inputs,invalidInput || !worn && !overCapacity);
            if (upgrade != null) return upgrade.withSlotSummary(level,base).withPaymentSummary(count);
        }
        if (invalidInput) return WorkshopOperation.blocked(Status.REPAIR_MATERIAL);
        if (overCapacity) {
            return WorkshopOperation.blocked(Status.AMMO_RESTOCK_FULL,
                    Component.translatable("container.forgebound.preview.ammo_restock_full",rounds,restockLimit));
        }
        if (!worn) return WorkshopOperation.blocked(Status.UNDAMAGED);
        int baseDurability = ClassicExtras.baseDurability(base);
        if (baseDurability <= 0) return WorkshopOperation.blocked(Status.INVALID_TOOL);
        var definition = serviceDefinition(level,base);
        int slots = ClassicModifiers.remainingSlots(base, definition == null ? 3 : definition.initialModifierSlots());
        double repairCost = base.getItem() instanceof TravelerArmorItem ? 1 : kind.repairCost();
        int restoration;
        if (reserve) {
            double capacity = baseReserve(level,base,kind,baseDurability);
            restoration = PickaxeRepair.restock(capacity, units, count, condition.repairCount(), kind.repairCost(), slots);
        } else {
            restoration = PickaxeRepair.restoration(baseDurability, units, count-limited.size(), condition.repairCount(), repairCost, slots);
        }
        double repairBonus = EquipmentTraitStats.get(base).repair();
        if (repairBonus!=0) restoration=(int)Math.min(Integer.MAX_VALUE,Math.floor(restoration*(1+repairBonus)));
        for (var stock : limited) {
            int points = PickaxeRepair.restoration(baseDurability,stock.units(),1,condition.repairCount(),kind.repairCost(),slots);
            long addition = stock.fixed() ? stock.limit() : Math.min(stock.limit(),(long)Math.floor(points*(1+repairBonus)));
            restoration = (int)Math.min(Integer.MAX_VALUE,restoration + addition);
        }
        if (reserve) restoration = Math.min(restockRoom,restoration);
        else if (!PickaxeRepair.acceptsAllInputs(wear,restoration,count)) return WorkshopOperation.blocked(Status.EXCESS_REPAIR);
        if (restoration<=0) return WorkshopOperation.blocked(Status.REPAIR_MATERIAL);
        ItemStack output = base.copy();
        output.setDamageValue(Math.max(0, wear - restoration));
        output.set(EquipmentContent.PICKAXE_CONDITION.get(), condition.repaired(count));
        output.remove(EquipmentContent.MATERIAL_COOLING.get());
        return new WorkshopOperation(output, ItemStack.EMPTY, Status.READY, wear - output.getDamageValue()).withPaymentSummary(count);
    }

    private static boolean needsRepair(ItemStack gear, PickaxeCondition condition) {
        return gear.getDamageValue() > 0 || condition.broken();
    }

    @Nullable
    private static RepairInput repairInput(ServerLevel level, List<RepairSource> sources, ItemStack input) {
        for (var source : sources) {
            int units = source.units(level, input);
            if (units > 0) return new RepairInput(source, units);
        }
        return null;
    }

    @Nullable
    private static Function<ItemStack,ModifierRepairInputs.Use> repairPriorityCheck(ServerLevel level, ItemStack gear) {
        if (!needsRepair(gear, PickaxeCondition.get(gear))) return null;
        var kind = EquipmentContent.gearKind(gear);
        if (kind != null && kind.hasReserve()
                && gear.getMaxDamage()-gear.getDamageValue() >= EquipmentStatMigration.ammunitionRestockLimit(level,gear,kind)) return null;
        var sources = repairSources(level, gear);
        if (sources.stream().noneMatch(RepairSource::workshopStock)) return null;
        var stockTypes = new HashMap<ModifierRepairInputs.Stock,ModifierRepairInputs.Use>();
        return stack -> stockTypes.computeIfAbsent(new ModifierRepairInputs.Stock(stack), stock -> {
            var match = repairInput(level,sources,stack);
            if (match == null) return ModifierRepairInputs.Use.NONE;
            return match.source().workshopStock() ? ModifierRepairInputs.Use.WORKSHOP : ModifierRepairInputs.Use.REGULAR;
        });
    }

    static boolean canService(ItemStack base) {
        return base.getCount() == 1 && base.getMaxDamage() > 0 && (base.getItem() instanceof TravelerArmorItem
                || base.getItem() instanceof ModularEquipment && base.has(DataComponents.TOOL));
    }

    private static void refreshForService(ServerLevel level, ItemStack base, ToolKind kind) {
        if (kind.hasReserve() && !base.has(EquipmentContent.AMMO_BASE_DURABILITY.get())) {
            double reserve = baseReserve(level, base, kind, ClassicExtras.baseDurability(base));
            base.set(EquipmentContent.AMMO_BASE_DURABILITY.get(), Math.round(reserve * kind.durabilityPerRound()));
        }
        ClassicWearTraits.refresh(level, base);
    }

    private static double baseReserve(ServerLevel level, ItemStack ammunition, ToolKind kind, int savedCapacity) {
        var raw = ammunition.get(EquipmentContent.AMMO_BASE_DURABILITY.get());
        if (raw != null) return (double) raw / kind.durabilityPerRound();
        var fitted = EquipmentContent.traitParts(ammunition);
        if (fitted.size() < kind.roles().size()) return savedCapacity;
        var catalog = MaterialReload.get(level.getServer().getResourceManager());
        try {
            var stats = fitted.stream().map(part -> catalog.calculate(part.material(), part.model())).toList();
            double calculated = ToolAssemblyStats.rangedCapacity(kind, stats);
            if (Math.max(1, Math.ceil(calculated)) == savedCapacity) return calculated;
        } catch (IllegalArgumentException ignored) {
            // An old pack may have removed a model. Its recorded base reserve can still be restocked.
        }
        return savedCapacity;
    }

    private static WorkshopOperation modifierOperation(ServerLevel level,ItemStack base,List<ItemStack> inputs,boolean incompleteHint) {
        var occupied = inputs.stream().filter(stack -> !stack.isEmpty()).toList();
        var recipes = ClassicModifierCatalog.current(level);
        var tool = serviceDefinition(level, base);
        var match = recipes.match(occupied, base, tool);
        if (match.isEmpty()) {
            var progress = recipes.progressPayment(null,occupied,base,tool);
            if (progress != null) return applyProgress(level,base,tool,progress);
            if (incompleteHint) {
                var payment = recipes.partialPayment(level,occupied,base,tool);
                if (payment != null) return payment;
            }
            return recipes.hasPartialMatch(occupied)
                    ? WorkshopOperation.blocked(Status.MIXED_MODIFIER_INPUTS) : null;
        }
        var selected = match.get();
        var recipe = selected.value();
        if (!recipe.hasRequiredUpgrade(base)) return WorkshopOperation.blocked(Status.MODIFIER_PREREQUISITE);
        if (recipe.reachedLevelLimit(base)) return WorkshopOperation.blocked(Status.MODIFIER_COMPLETE);
        var finish = EquipmentFinish.byModifier(recipe.modifier());
        if (finish != null) return modifierResult(finish.apply(level,base,tool,recipe,occupied),recipe,0);
        var decoration = EquipmentDecorations.Workshop.byModifier(recipe.modifier());
        if (decoration != null) return modifierResult(decoration.apply(level,base,tool,occupied),recipe,0);
        if (!recipe.materials().isEmpty()) {
            var progress = recipes.progressPayment(selected,occupied,base,tool);
            return progress == null ? WorkshopOperation.blocked(Status.MODIFIER_RECIPE_PRIORITY) : applyProgress(level,base,tool,progress);
        }
        var separate = recipe.donorPart() ? recipes.donorPayment(level,recipe,occupied,base,tool) : recipe.matchStoredIngredient(occupied);
        var stock = recipe.donorPart() ? ItemStack.EMPTY : occupied.getFirst();
        if (separate != null) stock = occupied.get(separate.slot());
        var attachment = recipe.storeIngredient() ? TraitUpgrades.id(recipe.modifier()) : null;
        if (attachment != null && (TraitUpgrades.level(base,attachment)>0 || AttachedUpgradeItems.contains(base,attachment)))
            return WorkshopOperation.blocked(Status.MODIFIER_COMPLETE);
        if (attachment != null && separate == null) return WorkshopOperation.blocked(Status.MISMATCH);
        var operation = applyModifier(level,base,tool,recipe.modifier(),1,stock);
        if (attachment != null && operation.ready()) {
            if (TraitUpgrades.level(operation.output(),attachment)!=1) return WorkshopOperation.blocked(Status.MODIFIER_UNAVAILABLE);
            AttachedUpgradeItems.store(level.registryAccess(),operation.output(),attachment,stock);
        }
        if (operation.ready() && recipe.requiresStackedPayment(occupied.size())) {
            var debits = separate == null ? recipe.stackedPayment(occupied) : separate.counts();
            if (debits == null) return WorkshopOperation.blocked(Status.MISMATCH);
            var counts = new ArrayList<Integer>(inputs.size());
            int position = 0;
            for (var input : inputs) counts.add(input.isEmpty() ? 0 : debits[position++]);
            operation = operation.withPayments(counts);
        }
        operation = modifierResult(operation,recipe,0);
        if (separate != null && operation.ready()) {
            var key = recipe.donorPart() ? "container.forgebound.preview.modifier_donor" : "container.forgebound.preview.modifier_attachment";
            var used = Component.translatable(key,stock.getHoverName());
            operation = operation.describedAs(operation.servicePreview().orElseThrow().copy().append(" · ").append(used));
        }
        return operation;
    }

    private static WorkshopOperation applyProgress(ServerLevel level,ItemStack base,ToolDefinition tool,
                                                   ClassicModifierCatalog.ProgressPayment progress) {
        var recipe = progress.recipe();
        return modifierResult(applyModifier(level,base,tool,recipe.modifier(),progress.units(),null),recipe,progress.units());
    }

    private static WorkshopOperation modifierResult(WorkshopOperation operation,ClassicModifierRecipe recipe,int progress) {
        if (!operation.ready()) return operation;
        var name = ClassicModifierRecipe.modifierName(recipe.modifier());
        var description = progress > 0 ? Component.translatable("container.forgebound.preview.modifier_progress",name,progress)
                : Component.translatable("container.forgebound.preview.modifier_applied",name);
        return operation.describedAs(description).withByproduct(recipe.byproduct());
    }

    record ModifierOffers(int[] classic,java.util.Map<ResourceLocation,Integer> traits,ModifierRepairInputs repairInputs,
                          ModifierSeparateInputs separateInputs) {}

    static ModifierOffers modifierOffers(ServerLevel level,ItemStack stack,List<ItemStack> liveStock) {
        var ids = ClassicModifiers.Configuration.IDS;
        var offers = new int[ids.size()];
        if (stack.isEmpty()) return new ModifierOffers(offers,java.util.Map.of(),ModifierRepairInputs.EMPTY,ModifierSeparateInputs.EMPTY);
        if (!canService(stack)) {
            java.util.Arrays.fill(offers, ModifierAvailability.blocked(Status.INVALID_TOOL));
            return new ModifierOffers(offers,java.util.Map.of(),ModifierRepairInputs.EMPTY,ModifierSeparateInputs.EMPTY);
        }
        var base = stack.copy();
        EquipmentTraitStats.refresh(level, base);
        refreshForService(level, base, EquipmentContent.gearKind(base));
        var definition = serviceDefinition(level, base);
        for (int index = 0; index < ids.size(); index++) {
            String id = ids.get(index);
            var preview = applyModifier(level, base, definition, id, 1, null);
            var classic = ClassicModifiers.Kind.byId(id);
            var combat = ClassicCombatModifiers.Kind.byId(id);
            if (!preview.ready()) offers[index] = ModifierAvailability.blocked(preview.status());
            else if (classic != null) {
                offers[index] = ClassicModifiers.get(base).room(classic, definition.kind());
            } else if (combat != null) {
                offers[index] = ClassicCombatModifiers.get(base).room(combat);
            } else {
                offers[index] = 1;
            }
        }
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var traits = new java.util.TreeMap<net.minecraft.resources.ResourceLocation,Integer>();
        rules.upgrades().forEach((id, upgrade) -> {
            if (!upgrade.enabled()) return;
            var status = TraitUpgrades.status(rules, base, definition, id);
            traits.put(id, status == Status.READY ? 1 : ModifierAvailability.blocked(status));
        });
        var modifiers = ClassicModifierCatalog.current(level);
        modifiers.addRecipeRequirements(base,traits);
        if (!ModifierRemoval.candidates(base).isEmpty()) traits.put(ModifierRemoval.ID,1);
        for (var finish : EquipmentFinish.values()) {
            if (!finish.fits(base)) continue;
            var status = finish.status(rules,base,definition);
            traits.put(finish.id(),status == Status.READY ? 1 : ModifierAvailability.blocked(status));
        }
        for (var decoration : EquipmentDecorations.Workshop.values()) {
            if (!decoration.fits(base)) continue;
            var status = decoration.status(rules,base,definition);
            traits.put(decoration.id(),status == Status.READY ? 1 : ModifierAvailability.blocked(status));
        }
        modifiers.addScopedOffers(base,definition,offers,traits);
        var separateInputs = modifiers.addSeparateOffers(level,base,definition,offers,traits,liveStock);
        var repairPriority = repairPriorityCheck(level,base);
        var repairInputs = repairPriority == null ? ModifierRepairInputs.EMPTY : modifiers.addRepairOffers(offers,traits,repairPriority,separateInputs);
        return new ModifierOffers(offers,java.util.Map.copyOf(traits),repairInputs,separateInputs);
    }

    static boolean supportsClassicModifier(ToolDefinition definition, String id) {
        if (definition == null) return false;
        if (id.equals("diamond")) return definition.diamondUpgrade().isPresent();
        var combat = ClassicCombatModifiers.Kind.byId(id);
        return definition.classicModifiers().map(config -> config.allowed().contains(id)).orElse(false)
                && (combat == null || combat.supports(definition.kind()));
    }

    private static WorkshopOperation applyModifier(ServerLevel level, ItemStack base, ToolDefinition definition, String id,
                                                   int units, @org.jetbrains.annotations.Nullable ItemStack stock) {
        var upgrade = TraitUpgrades.id(id);
        if (upgrade != null) return TraitUpgrades.apply(level, base, definition, upgrade, stock);
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        if (!TraitUpgrades.installed(base).isEmpty()
                && TraitUpgrades.excludesClassic(rules,base,id)) {
            return WorkshopOperation.blocked(Status.MODIFIER_CONFLICT);
        }
        if (id.equals("diamond")) return upgradeDiamond(level,rules,definition,base);

        if (!supportsClassicModifier(definition, id)) {
            return WorkshopOperation.blocked(Status.MODIFIER_UNAVAILABLE);
        }
        var restrictive = modifierRestriction(rules,definition.classicModifiers().orElseThrow(),base,id);
        if (restrictive != null) return WorkshopOperation.blocked(restrictive);

        var classic = ClassicModifiers.Kind.byId(id);
        if (classic != null) return upgradeClassic(definition, base, classic, units);
        var combat = ClassicCombatModifiers.Kind.byId(id);
        if (combat != null) return upgradeCombat(definition, base, combat, units);
        if (id.equals("flux")) return upgradeFlux(level,definition,base,stock);
        return upgradeExtra(level, definition, base, ClassicExtras.Upgrade.valueOf(id.toUpperCase(java.util.Locale.ROOT)));
    }

    private static WorkshopOperation upgradeCombat(ToolDefinition definition, ItemStack base, ClassicCombatModifiers.Kind kind, int units) {
        var current = ClassicCombatModifiers.get(base);
        int progress = current.units(kind);
        int filled = progress % kind.perSlot;
        int slots = ClassicModifiers.remainingSlots(base, definition.initialModifierSlots());
        if (filled == 0 && slots == 0) return WorkshopOperation.blocked(Status.MODIFIER_SLOTS);
        int room = current.room(kind);
        if (units < 1) return WorkshopOperation.blocked(Status.MODIFIER_TIER_FULL);
        if (units > room) return WorkshopOperation.blocked(Status.MODIFIER_TIER_FULL,WorkshopOperation.progressLimit(room,units));
        var result = base.copy();
        result.set(EquipmentContent.COMBAT_MODIFIERS.get(), current.add(kind, units));
        ClassicModifiers.get(base).withRemainingSlots(slots - (filled == 0 ? 1 : 0)).write(result);
        if (filled == 0) UpgradePayments.changeClassicLevels(result,kind.id(),1);
        return new WorkshopOperation(result, ItemStack.EMPTY, Status.READY);
    }

    private static WorkshopOperation upgradeExtra(ServerLevel level, ToolDefinition definition, ItemStack base, ClassicExtras.Upgrade upgrade) {
        if (upgrade == ClassicExtras.Upgrade.SILKY) {
            var classic = ClassicModifiers.get(base);
            if (classic.autosmelt() || classic.luck().units() > 0 || base.getTagEnchantments().keySet().stream()
                    .anyMatch(enchantment -> enchantment.is(net.minecraft.world.item.enchantment.Enchantments.FORTUNE))) {
                return WorkshopOperation.blocked(Status.MODIFIER_CONFLICT);
            }
        }

        var previous = ClassicExtras.get(base);
        if (previous.level(upgrade) >= (upgrade == ClassicExtras.Upgrade.REINFORCED ? 10 : 1)) {
            return WorkshopOperation.blocked(Status.MODIFIER_COMPLETE);
        }
        int slots = ClassicModifiers.remainingSlots(base, definition.initialModifierSlots());
        int slotChange = upgrade.slotFlag == 0 ? -1 : 1;
        if (slotChange < 0 && slots == 0 || slotChange > 0 && slots == Integer.MAX_VALUE) {
            return WorkshopOperation.blocked(Status.MODIFIER_SLOTS);
        }

        var output = base.copy();
        previous.add(upgrade).write(output);
        if (upgrade == ClassicExtras.Upgrade.EMERALD) {
            int baseDurability = ClassicExtras.baseDurability(base);
            long durability = ClassicExtras.maximumDurability(output, baseDurability);
            if (baseDurability <= 0 || durability > Integer.MAX_VALUE) return WorkshopOperation.blocked(Status.MODEL);
            output.set(EquipmentContent.BASE_DURABILITY.get(), baseDurability);
            ClassicExtras.setMaximum(output, (int) durability, base.getDamageValue());
            refreshHarvestUpgrade(level, definition, output);
        }
        ClassicModifiers.get(base).withRemainingSlots(slots + slotChange).write(output);
        UpgradePayments.changeClassicLevels(output,upgrade.id(),1);
        if (upgrade == ClassicExtras.Upgrade.SILKY) ClassicExtras.applySilkyAttack(output, ClassicModifiers.get(output).meleeBonus(output));
        if (upgrade == ClassicExtras.Upgrade.REINFORCED && definition.kind().hasReserve()) EquipmentTraitStats.refresh(level, output);
        return new WorkshopOperation(output, ItemStack.EMPTY, Status.READY);
    }

    private static WorkshopOperation upgradeDiamond(ServerLevel level, MaterialTraits rules, ToolDefinition definition, ItemStack base) {
        if (base.has(EquipmentContent.DIAMOND_UPGRADE.get())) {
            return WorkshopOperation.blocked(Status.DIAMOND_ALREADY_APPLIED);
        }
        var config = definition == null ? null : definition.diamondUpgrade().orElse(null);
        if (config == null) {
            return WorkshopOperation.blocked(Status.DIAMOND_UNAVAILABLE);
        }
        var restricted = modifierRestriction(rules,definition.classicModifiers().orElse(null),base,"diamond");
        if (restricted != null) {
            return WorkshopOperation.blocked(restricted);
        }
        int slots = ClassicModifiers.remainingSlots(base, definition.initialModifierSlots());
        if (slots == 0) {
            return WorkshopOperation.blocked(Status.MODIFIER_SLOTS);
        }
        var output = base.copy();
        var upgrade = new DiamondUpgrade(slots - 1, config.raiseHarvestLevel());
        output.set(EquipmentContent.DIAMOND_UPGRADE.get(), upgrade);
        int baseDurability = ClassicExtras.baseDurability(base);
        long durability = ClassicExtras.maximumDurability(output, baseDurability);
        if (baseDurability <= 0 || durability > Integer.MAX_VALUE) return WorkshopOperation.blocked(Status.MODEL);
        if (output.has(EquipmentContent.CLASSIC_MODIFIERS.get()) || MaterialSlots.accounted(base) > 0) {
            ClassicModifiers.get(output).withRemainingSlots(slots - 1).write(output);
        }
        ClassicExtras.setMaximum(output, (int) durability, base.getDamageValue());
        refreshHarvestUpgrade(level, definition, output);
        UpgradePayments.changeClassicLevels(output,"diamond",1);
        return new WorkshopOperation(output, ItemStack.EMPTY, Status.READY);
    }

    private static void refreshHarvestUpgrade(ServerLevel level, ToolDefinition definition, ItemStack stack) {
        int floor = definition.harvestFloor(stack);
        if (floor > 0 && !HarvestFortification.refreshMining(level, definition, stack)) {
            ClassicExtras.applySavedHarvestFloor(stack, floor);
        }
    }

    private static WorkshopOperation upgradeClassic(ToolDefinition definition, ItemStack base, ClassicModifiers.Kind kind, int units) {
        if ((kind == ClassicModifiers.Kind.LUCK || kind == ClassicModifiers.Kind.AUTOSMELT)
                && ToolHarvestModifiers.hasSilkTouch(base)) {
            return WorkshopOperation.blocked(Status.MODIFIER_CONFLICT);
        }
        var previous = ClassicModifiers.get(base)
                .withRemainingSlots(ClassicModifiers.remainingSlots(base, definition.initialModifierSlots()));
        var ranged = base.get(EquipmentContent.RANGED_STATS.get());
        if (previous.isFull(kind) || kind == ClassicModifiers.Kind.REDSTONE && definition.kind().isLauncher()
                && (ranged == null || ranged.drawTicks(base) <= 5)) {
            return WorkshopOperation.blocked(Status.MODIFIER_COMPLETE);
        }
        if (previous.progress(kind) % kind.perSlot(definition.kind()) == 0 && previous.remainingSlots() == 0) {
            return WorkshopOperation.blocked(Status.MODIFIER_SLOTS);
        }
        var upgraded = previous.add(kind, units, definition.kind());
        if (upgraded == null) {
            int room = previous.room(kind,definition.kind());
            return units > room ? WorkshopOperation.blocked(Status.MODIFIER_TIER_FULL,WorkshopOperation.progressLimit(room,units))
                    : WorkshopOperation.blocked(Status.MODIFIER_TIER_FULL);
        }
        ItemStack output = base.copy();
        upgraded.write(output);
        if (upgraded.remainingSlots()<previous.remainingSlots()) UpgradePayments.changeClassicLevels(output,kind.id(),1);
        upgraded.applyStats(output, definition.kind(), previous);
        return new WorkshopOperation(output, ItemStack.EMPTY, Status.READY);
    }

    private static WorkshopOperation upgradeFlux(ServerLevel level, ToolDefinition definition, ItemStack base,
                                                @org.jetbrains.annotations.Nullable ItemStack battery) {
        int slots = ClassicModifiers.remainingSlots(base, definition.initialModifierSlots());
        boolean replacing = FluxUpgrade.hasBattery(base);
        if (battery == null) {
            return !replacing && slots == 0 ? WorkshopOperation.blocked(Status.MODIFIER_SLOTS)
                    : new WorkshopOperation(base, ItemStack.EMPTY, Status.READY);
        }
        var cell = FluxUpgrade.fromBattery(battery);
        if (cell == null) {
            return WorkshopOperation.blocked(Status.FLUX_BATTERY);
        }
        var previous = base.get(EquipmentContent.FLUX_UPGRADE.get());
        int requiredDurability = cell.capacity() / 1000;
        if (requiredDurability > base.getMaxDamage()) {
            return WorkshopOperation.blocked(Status.FLUX_CAPACITY,
                    Component.translatable("container.forgebound.preview.flux_durability",cell.capacity(),requiredDurability,base.getMaxDamage()));
        }
        if (previous != null && cell.capacity() <= previous.batteryCapacity()) {
            return WorkshopOperation.blocked(Status.FLUX_CAPACITY,
                    Component.translatable("container.forgebound.preview.flux_replacement",previous.batteryCapacity(),cell.capacity()));
        }
        if (previous != null && previous.totalCharge() > Long.MAX_VALUE - cell.charge()) {
            return WorkshopOperation.blocked(Status.FLUX_CHARGE_RETURN);
        }
        if (!replacing && slots == 0) {
            return WorkshopOperation.blocked(Status.MODIFIER_SLOTS);
        }
        var returned = replacing ? MountedFluxCell.replacement(level,base)
                : new FluxUpgrade.Detachment(ItemStack.EMPTY, Status.READY);
        if (returned.status() != Status.READY) return WorkshopOperation.blocked(returned.status());
        var output = base.copy();
        if (!replacing) {
            ClassicModifiers.get(base).withRemainingSlots(slots - 1).write(output);
            UpgradePayments.changeClassicLevels(output,"flux",1);
        }
        cell.installBattery(output,MaterialReload.traitRules(level.getServer().getResourceManager()));
        if (!returned.cell().isEmpty()
                && output.get(EquipmentContent.FLUX_UPGRADE.get()).overflow() > 0) {
            return WorkshopOperation.blocked(Status.FLUX_CHARGE_RETURN);
        }
        FluxUpgrade.recordBattery(level,output,battery);
        return new WorkshopOperation(output, ItemStack.EMPTY, Status.READY).withByproduct(returned.cell());
    }

    static Status modifierRestriction(MaterialTraits rules, ClassicModifiers.Configuration config, ItemStack base, String id) {
        if (config != null) {
            if (config.conflicts(base, id)) {
                return Status.MODIFIER_CONFLICT;
            }
            if (config.lacksPrerequisite(rules,base,id)) {
                return Status.MODIFIER_PREREQUISITE;
            }
        }
        return null;
    }

    static ToolDefinition serviceDefinition(ServerLevel level,ItemStack base) {
        if (base.getItem() instanceof TravelerArmorItem travel) {
            var profile = travel.profile(level, base);
            return profile == null ? null : travel.workshopDefinition(profile);
        }
        var id = EquipmentContent.definitionOf(base);
        if (id != null) {
            try {
                var definition = MaterialReload.tool(level.getServer().getResourceManager(), id);
                if (definition.kind() == EquipmentContent.gearKind(base)) {
                    return definition;
                }
            } catch (IllegalArgumentException ignored) {
                // A removed definition cannot authorize new upgrades.
            }
        }
        return null;
    }

}
