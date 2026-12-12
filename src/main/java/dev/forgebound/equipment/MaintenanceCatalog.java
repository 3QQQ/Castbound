package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.equipment.WorkshopOperation.Status;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

/** Maintenance views resolve stock through the same rules that settle a player's workbench result. */
public final class MaintenanceCatalog {
    private static final Map<MinecraftServer,Cached> ACTIVE = new WeakHashMap<>();
    private static final String RECIPE_GROUP = "maintenance";

    public record Stock(ItemStack item,int units) {}
    public record Example(ItemStack equipment,ItemStack material,ItemStack result,ItemStack returned,int replacementSlot,
                          ResourceLocation repairMaterial,List<ItemStack> alternatives) {
        public Example(ItemStack equipment,ItemStack material,ItemStack result,ItemStack returned,int replacementSlot) {
            this(equipment,material,result,returned,replacementSlot,null);
        }

        public Example(ItemStack equipment,ItemStack material,ItemStack result,ItemStack returned,int replacementSlot,
                       ResourceLocation repairMaterial) {
            this(equipment,material,result,returned,replacementSlot,repairMaterial,List.of());
        }

        public boolean repair() { return replacementSlot < 0; }

        public List<ItemStack> payments() { return alternatives.isEmpty() ? List.of(material) : alternatives; }

        public ResourceLocation viewerId(ResourceLocation definition) {
            String mode = repair() ? "repair" : "swap/" + replacementSlot;
            if (repairMaterial != null) mode += "/stock/" + repairMaterial.getNamespace() + "/" + repairMaterial.getPath();
            return BrowserRecipe.syntheticId(definition.withPrefix(RECIPE_GROUP + "/" + mode + "/"));
        }
    }

    public static boolean isExampleId(ResourceLocation id) { return BrowserRecipe.isSyntheticInGroup(id, RECIPE_GROUP); }

    private record PartKey(ResourceLocation id,ToolPartDefinition definition) {}
    private record DonorKey(ResourceLocation id,int slot,boolean primaryStock,boolean shield) {}
    private record Payment(int slot, Item item, DataComponentPatch components) {}

    private static final class Cached {
        final EffectiveRecipeCatalog source;
        final Map<DonorKey,List<ToolMaintenance.RepairSource>> donors = new HashMap<>();
        final List<Item> classicStock;
        final Map<PartKey,List<Stock>> byPart = new HashMap<>();
        Map<ResourceLocation,List<Example>> recipes;

        Cached(EffectiveRecipeCatalog source) {
            this.source = source;
            classicStock = BuiltInRegistries.ITEM.stream().filter(item -> PickaxeRepair.isRepairMaterial(item.getDefaultInstance())).toList();
        }
    }

    private MaintenanceCatalog() {}

    private static Cached current(ServerLevel level) {
        var source = EffectiveRecipeCatalog.current(level);
        var current = ACTIVE.get(level.getServer());
        if (current == null || current.source != source) {
            current = new Cached(source);
            ACTIVE.put(level.getServer(),current);
        }
        return current;
    }

    public static List<Stock> repairStock(ServerLevel level,ItemStack equipment) {
        if (EquipmentContent.gearKind(equipment) == null) return List.of();
        return repairStock(level,equipment,current(level));
    }

    private static List<Stock> repairStock(ServerLevel level,ItemStack equipment,Cached catalogue) {
        var seen = net.minecraft.world.item.ItemStackLinkedSet.createTypeAndComponentsSet();
        var found = new ArrayList<Stock>();
        for (var source : ToolMaintenance.repairSources(level,equipment)) {
            for (var stock : stockForSource(level,source,catalogue)) if (seen.add(stock.item())) found.add(stock);
        }
        return List.copyOf(found);
    }

    private static List<Stock> stockForSource(ServerLevel level,ToolMaintenance.RepairSource source,Cached catalogue) {
        if (source.ingredient() != null) return java.util.Arrays.stream(source.ingredient().getItems())
                .filter(source.ingredient()::test).map(item -> new Stock(item,2)).toList();
        if (source.item().isPresent()) return BuiltInRegistries.ITEM.getOptional(source.item().orElseThrow()).stream()
                .map(item -> new Stock(item.getDefaultInstance(),1)).toList();
        var part = source.part();
        return catalogue.byPart.computeIfAbsent(key(part),ignored -> stockFor(level,part,catalogue));
    }

    private static List<Stock> stockFor(ServerLevel level,ToolPart part,Cached catalogue) {
        var candidates = net.minecraft.world.item.ItemStackLinkedSet.createTypeAndComponentsSet();
        catalogue.classicStock.forEach(item -> candidates.add(item.getDefaultInstance()));
        for (var item : catalogue.source.itemsByMaterial().getOrDefault(part.material(),List.of())) {
            BuiltInRegistries.ITEM.getOptional(item).ifPresent(value -> candidates.add(value.getDefaultInstance()));
        }
        candidates.addAll(catalogue.source.variantsByMaterial().getOrDefault(part.material(),List.of()));
        var values = new ArrayList<Stock>();
        for (var stack : candidates) {
            if (ToolPart.roleOf(stack) != null || stack.getItem() instanceof ModularEquipment) continue;
            int units = PickaxeRepair.materialValue(level,part,stack);
            if (units>0) values.add(new Stock(stack,units));
        }
        values.sort(Comparator.comparing((Stock stock)->stock.units() > 2)
                .thenComparing(stock->!BuiltInRegistries.ITEM.getKey(stock.item().getItem()).getPath().endsWith("ingot"))
                .thenComparing(stock->BuiltInRegistries.ITEM.getKey(stock.item().getItem())));
        return List.copyOf(values);
    }

    public static Map<ResourceLocation,List<Example>> recipes(ServerLevel level) {
        var catalogue = current(level);
        if (catalogue.recipes == null) {
            var results = new LinkedHashMap<ResourceLocation,List<Example>>();
            var sharedStockMaterials = sharedUpgradeStockMaterials(level);
            var assemblies = catalogue.source.assemblies(level);
            var heads = replacementHeads(level,assemblies);
            for (var assembly : assemblies) {
                var examples = new ArrayList<Example>();
                addRepair(level,assembly.output(),catalogue,examples);
                addMaterialRepairs(level,assembly,catalogue,examples,sharedStockMaterials);
                addReplacements(level,assembly,examples,heads);
                if (!examples.isEmpty()) results.put(assembly.id(),List.copyOf(examples));
            }
            for (var entry : catalogue.source.recipes()) {
                var casting = entry.casting();
                if (casting == null || casting.replating()) continue;
                var id = EquipmentContent.gearDefinition(casting.output());
                if (id == null || results.containsKey(id)) continue;
                var examples = new ArrayList<Example>();
                addRepair(level,casting.output(),catalogue,examples);
                if (!examples.isEmpty()) results.put(id,List.copyOf(examples));
            }
            TravelerArmorItem.configured(level).forEach(item -> {
                var examples = new ArrayList<Example>();
                var sample = item.getDefaultInstance();
                addRepair(level,sample,catalogue,examples);
                if (!examples.isEmpty()) results.put(EquipmentContent.gearDefinition(sample),List.copyOf(examples));
            });
            catalogue.recipes = java.util.Collections.unmodifiableMap(results);
        }
        return catalogue.recipes;
    }

    private static void addRepair(ServerLevel level,ItemStack sample,Cached catalogue,List<Example> examples) {
        var worn = sample.copy();
        if (worn.getMaxDamage()<=1) return;
        worn.setDamageValue(Math.max(1,worn.getMaxDamage()/2));
        var stocks = repairStock(level,worn,catalogue);
        for (var stock : stocks) {
            var operation = ToolMaintenance.service(level,worn,List.of(stock.item()));
            if (!operation.ready() || operation.restoredWear()<=0) continue;
            examples.add(repairExample(level,worn,stock,operation,null,stocks));
            break;
        }
        for (var source : ToolMaintenance.repairSources(level,worn)) {
            if (source.item().isPresent()) addSourceExample(level,worn,stockForSource(level,source,catalogue),source.item().orElseThrow(),examples);
        }
    }

    private static boolean addSourceExample(ServerLevel level,ItemStack worn,List<Stock> stock,ResourceLocation stockId,List<Example> examples) {
        for (var choice : stock) {
            var operation = ToolMaintenance.service(level,worn,List.of(choice.item()));
            if (!operation.ready() || operation.restoredWear()<=0) continue;
            if (examples.stream().noneMatch(example -> example.repair() && ItemStack.isSameItemSameComponents(example.material(),choice.item())))
                examples.add(repairExample(level,worn,choice,operation,stockId,stock));
            return true;
        }
        return false;
    }

    private static Example repairExample(ServerLevel level,ItemStack worn,Stock initial,WorkshopOperation result,
                                         ResourceLocation stockId,List<Stock> stocks) {
        var item = initial.item().copy();
        if (item.getComponentsPatch().isEmpty()) return new Example(worn,item,result.output(),ItemStack.EMPTY,-1,stockId);
        var source = dev.forgebound.api.v1.ForgeboundApi.identify(level,item);
        if (source.size()!=1) return new Example(worn,item,result.output(),ItemStack.EMPTY,-1,stockId);
        var payments = new ArrayList<ItemStack>();
        payments.add(item);
        for (var candidate : stocks) {
            var alternative = candidate.item();
            if (candidate.units()!=initial.units() || !alternative.is(item.getItem())
                    || ItemStack.isSameItemSameComponents(item,alternative)
                    || !dev.forgebound.api.v1.ForgeboundApi.identify(level,alternative).equals(source)) continue;
            var preview = ToolMaintenance.service(level,worn,List.of(alternative));
            if (preview.ready() && ItemStack.matches(result.output(),preview.output())) payments.add(alternative.copy());
        }
        return new Example(worn,item,result.output(),ItemStack.EMPTY,-1,stockId,List.copyOf(payments));
    }

    private static Set<ResourceLocation> sharedUpgradeStockMaterials(ServerLevel level) {
        var materials = new LinkedHashSet<ResourceLocation>();
        var choices = net.minecraft.world.item.ItemStackLinkedSet.createTypeAndComponentsSet();
        ClassicModifierCatalog.current(level).singlePaymentStock().forEach(choices::add);
        for (var item : choices) {
            materials.addAll(ForgeboundApi.identify(level,item));
            item.getTags().map(tag -> tag.location()).filter(tag -> tag.getPath().startsWith(PickaxeRepair.REPAIR_TAG_PREFIX)
                    && tag.getPath().length() > PickaxeRepair.REPAIR_TAG_PREFIX.length())
                    .map(tag -> tag.withPath(path -> path.substring(PickaxeRepair.REPAIR_TAG_PREFIX.length()))).forEach(materials::add);
        }
        return Set.copyOf(materials);
    }

    private static void addMaterialRepairs(ServerLevel level,EffectiveAssemblyCatalog.Recipe assembly,Cached catalogue,
                                           List<Example> examples,Set<ResourceLocation> sharedStockMaterials) {
        var kind = assembly.tool().kind();
        if (kind.hasReserve()) return;
        var resources = level.getServer().getResourceManager();
        var rules = MaterialReload.traitRules(resources);
        var shown = new LinkedHashSet<ResourceLocation>();
        for (int slot=0; slot<assembly.partsBySlot().size(); slot++) {
            int position = slot;
            boolean primaryStock = ToolMaintenance.primaryRepairSlot(kind,position,assembly.partsBySlot().size());
            for (var input : assembly.partsBySlot().get(slot)) {
                var id = EquipmentContent.castPartId(input);
                if (id == null) continue;
                var donors = catalogue.donors.computeIfAbsent(new DonorKey(id,slot,primaryStock,kind.isShield()),ignored -> {
                    var part = ToolPart.fromInput(resources,input,kind,position);
                    if (part == null) return List.of();
                    var fitted = ToolMaintenance.additionalRepairStock(rules,part,position);
                    if (!primaryStock || !kind.isShield() && !catalogue.source.variantsByMaterial().containsKey(part.material())
                            && !sharedStockMaterials.contains(part.material())) return fitted;
                    var sources = new ArrayList<ToolMaintenance.RepairSource>(fitted.size()+1);
                    sources.add(new ToolMaintenance.RepairSource(part,0,Optional.empty()));
                    sources.addAll(fitted);
                    return List.copyOf(sources);
                });
                for (var source : donors) {
                    var donor = source.part();
                    var stockId = source.item().orElse(donor.material());
                    if (shown.contains(stockId)) continue;
                    var stock = stockForSource(level,source,catalogue);
                    if (stock.isEmpty()) continue;
                    var sample = ItemStack.isSameItemSameComponents(assembly.inputs().get(slot),input) ? assembly.output()
                            : ToolAssembly.displaySwap(level,assembly.output(),kind,donor,slot).output();
                    if (sample.isEmpty() || sample.getMaxDamage()<=1) continue;
                    var worn = sample.copy();
                    worn.setDamageValue(Math.max(1,worn.getMaxDamage()/2));
                    if (addSourceExample(level,worn,stock,stockId,examples)) shown.add(stockId);
                }
            }
        }
    }

    private record HeadSlot(ToolKind kind,int slot) {}

    // Changing a head can change the definition of the finished item. A single-head
    // definition (for example, the wooden pickaxe) still has valid replacements.
    private static Map<HeadSlot,List<ItemStack>> replacementHeads(ServerLevel level,List<EffectiveAssemblyCatalog.Recipe> assemblies) {
        var resources = level.getServer().getResourceManager();
        var candidates = new HashMap<HeadSlot,LinkedHashMap<ToolPart,ItemStack>>();
        for (var assembly : assemblies) {
            var kind = assembly.tool().kind();
            for (int slot=0;slot<kind.roles().size();slot++) {
                if (kind.roles().get(slot) != ToolPartDefinition.Role.HEAD) continue;
                var heads = candidates.computeIfAbsent(new HeadSlot(kind,slot),ignored -> new LinkedHashMap<>());
                for (var input : assembly.partsBySlot().get(slot)) {
                    var part = ToolPart.fromInput(resources,input,kind,slot);
                    if (part != null) heads.putIfAbsent(part,input);
                }
            }
        }
        var result = new HashMap<HeadSlot,List<ItemStack>>();
        candidates.forEach((slot,heads) -> result.put(slot,heads.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(EffectiveAssemblyCatalog.STOCK_ORDER))
                .map(Map.Entry::getValue).toList()));
        return result;
    }

    private static void addReplacements(ServerLevel level,EffectiveAssemblyCatalog.Recipe assembly,List<Example> examples,
                                        Map<HeadSlot,List<ItemStack>> heads) {
        var resources = level.getServer().getResourceManager();
        var kind = assembly.tool().kind();
        for (int slot=0;slot<assembly.partsBySlot().size();slot++) {
            for (var input : heads.getOrDefault(new HeadSlot(kind,slot),assembly.partsBySlot().get(slot))) {
                if (ItemStack.isSameItemSameComponents(assembly.inputs().get(slot),input)) continue;
                var part = ToolPart.fromInput(resources,input,kind,slot);
                if (part == null) continue;
                var operation = ToolAssembly.displaySwap(level,assembly.output(),kind,part,slot);
                if (!operation.ready()) continue;
                examples.add(new Example(assembly.output(),input.copy(),operation.output(),operation.returned(),slot));
                break;
            }
        }
    }

    static Status repairStatus(Player player,ResourceLocation recipe,ItemStack actual,ItemStack sample,ItemStack stock) {
        var kind = EquipmentContent.gearKind(actual);
        if (kind == null || stock.isEmpty()) return Status.INPUT;
        if (kind != EquipmentContent.gearKind(sample)) return Status.REPAIR_MATERIAL;
        if (actual.getDamageValue() <= 0 && !PickaxeCondition.get(actual).broken()) return Status.UNDAMAGED;
        if (player instanceof ServerPlayer user) return repairStatus(user, actual, stock);
        return player.level().isClientSide() ? ClientWorkshopInfo.maintenanceStatus(actual, recipe, stock) : Status.INPUT;
    }

    private static Status repairStatus(ServerPlayer user, ItemStack actual, ItemStack stock) {
        var operation = ToolMaintenance.service(user, actual, List.of(stock));
        return operation.ready() && operation.restoredWear() <= 0 ? Status.REPAIR_MATERIAL : operation.status();
    }

    static Status replacementStatus(Player player,ResourceLocation recipe,ItemStack actual,ItemStack sample,ItemStack replacement,int slot) {
        var kind = EquipmentContent.gearKind(actual);
        if (kind == null || replacement.isEmpty()) return Status.INPUT;
        if (kind != EquipmentContent.gearKind(sample) || slot < 0 || slot >= kind.roles().size()) return Status.MISMATCH;
        if (PickaxeCondition.get(actual).broken()) return Status.REPAIR_FIRST;
        if (player instanceof ServerPlayer user) return replacementStatus(user, actual, kind, replacement, slot);
        return player.level().isClientSide() ? ClientWorkshopInfo.maintenanceStatus(actual, recipe, replacement) : Status.INPUT;
    }

    private static Status replacementStatus(ServerPlayer user, ItemStack actual, ToolKind kind, ItemStack stock, int slot) {
        var part = ToolPart.fromInput(user.server.getResourceManager(), stock, kind, slot);
        return part == null ? Status.MISMATCH : ToolAssembly.swap(user, actual, kind, part, slot).status();
    }

    static List<WorkshopInspection.RecipeCheck> inspection(ServerPlayer user, ItemStack actual) {
        var kind = EquipmentContent.gearKind(actual);
        if (kind == null) return List.of();
        var results = new ArrayList<WorkshopInspection.RecipeCheck>();
        var payments = new HashMap<Payment, Status>();
        recipes(user.serverLevel()).forEach((definition, examples) -> {
            for (var example : examples) {
                if (EquipmentContent.gearKind(example.equipment()) != kind) continue;
                ResourceLocation recipe = example.viewerId(definition);
                for (var stock : example.payments()) {
                    var key = new Payment(example.replacementSlot(), stock.getItem(), stock.getComponentsPatch());
                    var status = payments.computeIfAbsent(key, ignored -> example.repair()
                            ? repairStatus(user, recipe, actual, example.equipment(), stock)
                            : replacementStatus(user, recipe, actual, example.equipment(), stock, example.replacementSlot()));
                    results.add(new WorkshopInspection.RecipeCheck(recipe, stock, status));
                }
            }
        });
        return List.copyOf(results);
    }

    private static PartKey key(ToolPart part) { return new PartKey(part.id(),part.definition()); }
}
