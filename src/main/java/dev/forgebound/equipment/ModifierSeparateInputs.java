package dev.forgebound.equipment;

import dev.forgebound.compat.recipes.BrowserRecipe;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** The current equipment's valid choices for a recipe's dedicated donor or retained item. */
final class ModifierSeparateInputs {
    static final ModifierSeparateInputs EMPTY = new ModifierSeparateInputs(Map.of());
    private static final StreamCodec<RegistryFriendlyByteBuf,Map<ResourceLocation,List<ItemStack>>> EXAMPLES =
            ByteBufCodecs.map(HashMap::new,ResourceLocation.STREAM_CODEC,ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list()));
    static final StreamCodec<RegistryFriendlyByteBuf,ModifierSeparateInputs> CODEC =
            EXAMPLES.map(ModifierSeparateInputs::new,ModifierSeparateInputs::legacyExamples);
    private static final StreamCodec<RegistryFriendlyByteBuf,Map<ResourceLocation,List<PaymentChoices>>> SUPPLEMENTAL =
            ByteBufCodecs.map(HashMap::new,ResourceLocation.STREAM_CODEC,PaymentChoices.CODEC.apply(ByteBufCodecs.list()));
    static final StreamCodec<RegistryFriendlyByteBuf,ModifierSeparateInputs> QUALIFIED_CODEC = StreamCodec.composite(
            EXAMPLES, inputs -> inputs.examples, SUPPLEMENTAL, inputs -> inputs.supplemental, ModifierSeparateInputs::new);

    private final Map<ResourceLocation,List<ItemStack>> examples;
    private final Map<ResourceLocation,Set<ModifierRepairInputs.Stock>> compatible;
    private final Map<ResourceLocation,List<PaymentChoices>> supplemental;

    record PaymentChoices(List<List<ItemStack>> inputs) {
        private static final StreamCodec<RegistryFriendlyByteBuf,PaymentChoices> CODEC = ItemStack.STREAM_CODEC
                .apply(ByteBufCodecs.list()).apply(ByteBufCodecs.list(8)).map(PaymentChoices::new,PaymentChoices::inputs);

        boolean matches(PaymentChoices other) {
            if (inputs.size() != other.inputs.size()) return false;
            for (int index = 0; index < inputs.size(); index++)
                if (!ItemStack.listMatches(inputs.get(index),other.inputs.get(index))) return false;
            return true;
        }

        boolean includes(BrowserRecipe recipe) {
            if (inputs.size() != recipe.inputs().size()) return false;
            for (int index = 0; index < inputs.size(); index++) {
                var allowed = inputs.get(index);
                if (recipe.inputs().get(index).items().stream()
                        .anyMatch(stack -> allowed.stream().noneMatch(item -> ItemStack.matches(item,stack)))) return false;
            }
            return true;
        }
    }

    ModifierSeparateInputs(Map<ResourceLocation,List<ItemStack>> examples) {
        this(examples,Map.of());
    }

    ModifierSeparateInputs(Map<ResourceLocation,List<ItemStack>> examples,Map<ResourceLocation,List<PaymentChoices>> supplemental) {
        this.examples = Map.copyOf(examples);
        this.supplemental = Map.copyOf(supplemental);
        compatible = examples.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                entry -> entry.getValue().stream().map(ModifierRepairInputs.Stock::new).collect(Collectors.toUnmodifiableSet())));
    }

    boolean matches(ModifierSeparateInputs other) {
        if (!compatible.equals(other.compatible) || !supplemental.keySet().equals(other.supplemental.keySet())) return false;
        for (var entry : supplemental.entrySet()) {
            var first = entry.getValue();
            var second = other.supplemental.get(entry.getKey());
            if (first.size() != second.size()) return false;
            for (int index = 0; index < first.size(); index++)
                if (!first.get(index).matches(second.get(index))) return false;
        }
        return true;
    }

    private Map<ResourceLocation,List<ItemStack>> legacyExamples() {
        return examples.entrySet().stream().filter(entry -> !entry.getValue().isEmpty())
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,Map.Entry::getValue));
    }

    boolean allows(BrowserRecipe recipe) {
        var candidates = compatible.get(recipe.id());
        return candidates == null || recipe.inputs().getFirst().items().stream()
                .allMatch(item -> candidates.contains(new ModifierRepairInputs.Stock(item))) || allowsSupplemental(recipe);
    }

    boolean allowsSupplemental(BrowserRecipe recipe) {
        return supplemental.getOrDefault(recipe.id(),List.of()).stream().anyMatch(choices -> choices.includes(recipe));
    }

    boolean hasSupplemental(ResourceLocation route) {
        return supplemental.containsKey(route);
    }

    List<BrowserRecipe> paymentLayouts(BrowserRecipe recipe) {
        var layouts = new ArrayList<BrowserRecipe>();
        var options = examples.get(recipe.id());
        if (options == null) layouts.add(recipe);
        else if (!options.isEmpty()) {
            var inputs = new ArrayList<>(recipe.inputs().stream().map(BrowserRecipe.Ingredient::items).toList());
            inputs.set(0,options);
            layouts.add(recipe.withPaymentStock(inputs));
        }
        for (var choice : supplemental.getOrDefault(recipe.id(),List.of())) {
            if (choice.inputs().size() == recipe.inputs().size()) layouts.add(recipe.withPaymentStock(choice.inputs()));
        }
        return List.copyOf(layouts);
    }

    List<List<ItemStack>> withPublishedStock(ResourceLocation route,List<List<ItemStack>> inputs) {
        var options = examples.get(route);
        var extra = supplemental.getOrDefault(route,List.of());
        if (options == null && extra.isEmpty()) return inputs;
        var all = new LinkedHashMap<ModifierRepairInputs.Stock,ItemStack>();
        for (var item : inputs.getFirst()) all.put(new ModifierRepairInputs.Stock(item),item);
        if (options != null) for (var item : options) all.putIfAbsent(new ModifierRepairInputs.Stock(item),item);
        for (var choice : extra) for (var item : choice.inputs().getFirst())
            all.putIfAbsent(new ModifierRepairInputs.Stock(item),item);
        var stock = new ArrayList<>(inputs);
        stock.set(0,List.copyOf(all.values()));
        return List.copyOf(stock);
    }
}
