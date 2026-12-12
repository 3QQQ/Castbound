package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.ItemAbility;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/** Wear is spread over a new tool's native durability. The recipe still requires the whole tool in its grid. */
final class AcquisitionToolWear {
    static final ResourceLocation QUARTZ = ResourceLocation.parse("ae2:quartz_cutting");
    static final ResourceLocation GLASS = ResourceLocation.parse("excessive_utilities:damage_glass_cutter");
    static final ResourceLocation BOARD = ResourceLocation.parse("farmersdelight:cutting");
    static final ResourceLocation PAINT = ResourceLocation.parse("excessive_utilities:keep_paintbrush");
    static final ResourceLocation TILL = ResourceLocation.parse("mysticalagriculture:farmland_till");
    static final ResourceLocation SMITHING = ResourceLocation.parse("bclib:smithing");
    private static final String ANVIL_HAMMERS = "wover:tools/hammers";
    private static final ResourceLocation CUTTER = ResourceLocation.parse("excessive_utilities:glass_cutter");
    private static final ResourceLocation BRUSH = ResourceLocation.parse("excessive_utilities:paintbrush");

    private AcquisitionToolWear() {}

    static int craftingUses(ItemStack tool, ItemStack remainder) {
        if (!tool.isDamageableItem() || remainder.getCount() != 1 || !remainder.is(tool.getItem())) return 0;
        int damage = remainder.getDamageValue() - tool.getDamageValue();
        int durability = tool.getMaxDamage() - tool.getDamageValue();
        if (damage <= 0 || durability <= damage) return 0;
        var restored = remainder.copy();
        restored.setDamageValue(tool.getDamageValue());
        if (!ItemStack.isSameItemSameComponents(tool, restored)) return 0;

        // Confirm the native tool is consumed on the estimated final use.
        int uses = Math.ceilDiv(durability, damage);
        var last = tool.copyWithCount(1);
        last.setDamageValue(tool.getDamageValue() + (uses - 1) * damage);
        return last.getCraftingRemainingItem().isEmpty() ? uses : 0;
    }

    static boolean supports(ResourceLocation serializer) {
        return serializer.equals(QUARTZ) || serializer.equals(GLASS) || serializer.equals(PAINT) || serializer.equals(TILL);
    }

    static void collect(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceLocation serializer,
                        AcquisitionProcessSources.Job job, Function<JsonElement, List<AcquisitionResource>> choices,
                        Function<JsonElement, AcquisitionRecipes.Product> result, Set<ResourceLocation> knives) {
        var operands = new ArrayList<JsonElement>();
        if (serializer.equals(QUARTZ) || serializer.equals(TILL)) {
            if (!(job.recipe().get("ingredients") instanceof JsonArray inputs)) return;
            for (var input : inputs) operands.add(input);
        } else {
            if (!(job.recipe().get("pattern") instanceof JsonObject shape) || !(shape.get("key") instanceof JsonObject key)
                    || !(shape.get("pattern") instanceof JsonArray rows)) return;
            for (var row : rows) for (char symbol : row.getAsString().toCharArray()) {
                if (symbol != ' ') operands.add(key.get(String.valueOf(symbol)));
            }
        }
        var tools = serializer.equals(QUARTZ) ? knives : serializer.equals(PAINT) ? Set.of(BRUSH) : Set.of(CUTTER);
        List<AcquisitionResource> selected = List.of();
        var standard = new ArrayList<AcquisitionRecipes.Input>();
        for (var operand : operands) {
            var choicesInSlot = choices.apply(operand);
            if (choicesInSlot.isEmpty()) return;
            var toolChoices = choicesInSlot.stream().filter(candidate -> serializer.equals(TILL)
                    ? BuiltInRegistries.ITEM.get(candidate.id()) instanceof HoeItem : tools.contains(candidate.id())).toList();
            if (toolChoices.isEmpty()) standard.add(new AcquisitionRecipes.Input(choicesInSlot, 1, false));
            else {
                // A single unambiguous tool slot reproduces the native rule without guessing the grid order.
                if (!selected.isEmpty() || toolChoices.size() != choicesInSlot.size()) return;
                selected = toolChoices;
            }
        }
        var output = result.apply(job.recipe().get("result"));
        if (output == null) return;
        for (var tool : selected) {
            var stack = BuiltInRegistries.ITEM.get(tool.id()).getDefaultInstance();
            int durability = serializer.equals(PAINT) ? 0 : stack.getMaxDamage();
            if (durability <= 0 && serializer.equals(GLASS)) continue;
            var inputs = new ArrayList<>(standard);
            inputs.add(wear(List.of(tool), stack.isDamageableItem() ? durability : 0));
            var mode = serializer.equals(PAINT) ? "paintbrush" : serializer.equals(TILL) ? "farmland_till" : "cutting_tool";
            AcquisitionProcessSources.emit(routes, job, inputs, Map.of(output.resource(), new AcquisitionProcessSources.Amount(output.count(), output.count())),
                    job.tier(), 0, mode + "/" + tool.id() + "/durability_" + durability);
        }
    }

    private record Cutting(AcquisitionResource material, AcquisitionResource tool) {}

    static void smithing(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, AcquisitionProcessSources.Job job,
                         Function<JsonElement, List<AcquisitionResource>> items,
                         Function<JsonElement, AcquisitionRecipes.Product> product) {
        var recipe = job.recipe();
        var subjects = items.apply(recipe.get("input"));
        var output = product.apply(recipe.get("result"));
        int quantity = recipe.has("inputCount") ? recipe.get("inputCount").getAsInt() : 1;
        int damage = recipe.has("damage") ? recipe.get("damage").getAsInt() : 1;
        if (subjects.isEmpty() || output == null || quantity < 1 || damage < 0) return;

        var hammerIngredient = new JsonObject();
        hammerIngredient.addProperty("tag", ANVIL_HAMMERS);
        var tools = items.apply(hammerIngredient);
        if (recipe.has("allowedTools") && !recipe.get("allowedTools").isJsonNull()) {
            var allowed = new JsonObject();
            allowed.addProperty("tag", recipe.get("allowedTools").getAsString());
            var accepted = Set.copyOf(items.apply(allowed));
            tools = tools.stream().filter(accepted::contains).toList();
        }
        var byUses = new TreeMap<Integer, List<AcquisitionResource>>();
        for (var tool : tools) {
            var stack = BuiltInRegistries.ITEM.get(tool.id()).getDefaultInstance();
            int durability = stack.getMaxDamage();
            if (damage > 0 && stack.isDamageableItem() && damage > durability) continue;
            int uses = damage > 0 && stack.isDamageableItem() ? durability / damage : 0;
            byUses.computeIfAbsent(uses, unused -> new ArrayList<>()).add(tool);
        }
        var subject = new AcquisitionRecipes.Input(subjects, quantity, false);
        var products = Map.of(output.resource(), new AcquisitionProcessSources.Amount(output.count(), output.count()));
        byUses.forEach((uses, hammers) -> AcquisitionProcessSources.emit(routes, job, List.of(subject, wear(hammers, uses)),
                products, job.tier(), 0, "anvil_hammer/wear_" + damage + "/uses_" + uses));
    }

    static void cuttingBoard(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, List<AcquisitionProcessSources.Job> jobs,
                             Function<JsonElement, List<AcquisitionResource>> items, Function<JsonElement, AcquisitionRecipes.Product> product) {
        var available = new HashMap<JsonElement, Map<Integer, List<AcquisitionResource>>>();
        var claimed = new HashSet<Cutting>();
        for (var job : jobs) {
            if (!(job.recipe().get("ingredients") instanceof JsonArray ingredients) || ingredients.size() != 1
                    || !(job.recipe().get("result") instanceof JsonArray products) || !job.recipe().has("tool")) continue;
            var substrates = items.apply(ingredients.get(0));
            if (substrates.isEmpty()) continue;
            var tools = available.computeIfAbsent(job.recipe().get("tool"), value -> boardTools(value, items));
            var outputs = new LinkedHashMap<AcquisitionResource, AcquisitionProcessSources.Amount>();
            for (var entry : products) {
                if (!(entry instanceof JsonObject rule)) continue;
                var result = product.apply(rule.get("item"));
                double chance = rule.has("chance") ? rule.get("chance").getAsFloat() : 1;
                if (result == null || chance <= 0 || chance > 1) continue;
                var total = new AcquisitionProcessSources.Amount(chance == 1 ? result.count() : 0, result.count() * chance);
                outputs.merge(result.resource(), total, AcquisitionProcessSources.Amount::add);
            }
            for (var substrate : substrates) for (var group : tools.entrySet()) {
                var confirmed = group.getValue().stream().filter(tool -> claimed.add(new Cutting(substrate, tool))).toList();
                if (confirmed.isEmpty() || job.tier() == 0) continue;
                var inputs = List.of(new AcquisitionRecipes.Input(List.of(substrate), 1, false), wear(confirmed, group.getKey()));
                AcquisitionProcessSources.emit(routes, job, inputs, outputs, job.tier(), 0, "cutting_board/fortune_0/durability_" + group.getKey());
            }
        }
    }

    private static Map<Integer, List<AcquisitionResource>> boardTools(JsonElement predicate,
                                                                        Function<JsonElement, List<AcquisitionResource>> items) {
        var tools = new TreeSet<AcquisitionResource>();
        addBoardTools(predicate, items, tools);
        var groups = new TreeMap<Integer, List<AcquisitionResource>>();
        boolean hasStockTools = tools.stream().anyMatch(AcquisitionToolWear::stockTool);
        for (var tool : tools) {
            if (hasStockTools && !stockTool(tool)) continue;
            var stack = BuiltInRegistries.ITEM.get(tool.id()).getDefaultInstance();
            int life = stack.isDamageableItem() ? stack.getMaxDamage() : 0;
            groups.computeIfAbsent(life, unused -> new ArrayList<>()).add(tool);
        }
        return groups;
    }

    private static boolean stockTool(AcquisitionResource tool) {
        return tool.id().getNamespace().equals("minecraft") || tool.id().getNamespace().equals("farmersdelight");
    }

    private static void addBoardTools(JsonElement predicate, Function<JsonElement, List<AcquisitionResource>> items, Set<AcquisitionResource> result) {
        if (predicate instanceof JsonArray any) {
            for (var entry : any) addBoardTools(entry, items, result);
        } else if (predicate instanceof JsonObject ability && ability.has("type") && ability.has("action")
                && ability.get("type").getAsString().equals("farmersdelight:item_ability")) {
            var action = ItemAbility.get(ability.get("action").getAsString());
            for (var item : BuiltInRegistries.ITEM) {
                if (item.getDefaultInstance().canPerformAction(action)) result.add(AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(item)));
            }
        } else {
            result.addAll(items.apply(predicate));
        }
    }

    static AcquisitionRecipes.Input wear(List<AcquisitionResource> choices, int uses) {
        return new AcquisitionRecipes.Input(choices, 1, uses == 0, uses > 0 ? 1.0 / uses : 0);
    }
}
