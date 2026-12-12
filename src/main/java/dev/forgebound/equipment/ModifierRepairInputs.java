package dev.forgebound.equipment;

import dev.forgebound.compat.recipes.BrowserRecipe;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** The repair classification of alternatives on otherwise payable, ambiguous modifier routes. */
final class ModifierRepairInputs {
    enum Use { NONE, REGULAR, WORKSHOP }

    record Stock(Item item,DataComponentPatch components) {
        Stock(ItemStack stack) { this(stack.getItem(),stack.getComponentsPatch()); }
    }

    static final ModifierRepairInputs EMPTY = new ModifierRepairInputs(List.of(),List.of(),List.of());
    static final StreamCodec<RegistryFriendlyByteBuf,ModifierRepairInputs> CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list()), inputs -> List.copyOf(inputs.recipes),
            ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list()), inputs -> inputs.regular,
            ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list()), inputs -> inputs.workshop, ModifierRepairInputs::new);

    private final Set<ResourceLocation> recipes;
    private final List<ItemStack> regular;
    private final List<ItemStack> workshop;
    private final Map<Stock,Use> repair;

    private ModifierRepairInputs(List<ResourceLocation> recipes,List<ItemStack> regular,List<ItemStack> workshop) {
        this.recipes = java.util.Collections.unmodifiableSet(new LinkedHashSet<>(recipes));
        this.regular = List.copyOf(regular);
        this.workshop = List.copyOf(workshop);
        var stock = new LinkedHashMap<Stock,Use>();
        regular.forEach(item -> stock.put(new Stock(item),Use.REGULAR));
        workshop.forEach(item -> stock.put(new Stock(item),Use.WORKSHOP));
        repair = Map.copyOf(stock);
    }

    boolean matches(ModifierRepairInputs other) {
        return recipes.equals(other.recipes) && repair.equals(other.repair);
    }

    boolean knows(ResourceLocation recipe) { return recipes.contains(recipe); }

    boolean canRepair(BrowserRecipe recipe) {
        return canRepair(recipe.inputs().stream().map(BrowserRecipe.Ingredient::items).toList(),this::use);
    }

    private Use use(ItemStack item) {
        return repair.getOrDefault(new Stock(item),Use.NONE);
    }

    List<BrowserRecipe> paymentLayouts(BrowserRecipe recipe) {
        var choices = recipe.inputs().stream().map(BrowserRecipe.Ingredient::items).toList();
        if (!canRepair(choices,this::use)) return List.of(recipe);
        var layouts = new LinkedHashSet<List<List<ItemStack>>>();
        var withoutWorkshopStock = choices.stream()
                .map(slot -> slot.stream().filter(item -> use(item) != Use.WORKSHOP).toList()).toList();
        if (withoutWorkshopStock.stream().noneMatch(List::isEmpty)) layouts.add(withoutWorkshopStock);
        // A single non-repair material also makes the whole payment an upgrade, even alongside repair stock.
        for (int slot = 0; slot < choices.size(); slot++) {
            var nonRepair = choices.get(slot).stream().filter(item -> use(item) == Use.NONE).toList();
            if (nonRepair.isEmpty()) continue;
            var payment = new ArrayList<>(choices);
            payment.set(slot,nonRepair);
            layouts.add(List.copyOf(payment));
        }
        return layouts.stream().map(recipe::withPaymentStock).toList();
    }

    static boolean canRepair(List<List<ItemStack>> choices,Function<ItemStack,Use> type) {
        boolean workshop = false;
        for (var slot : choices) {
            boolean repairable = false;
            for (var item : slot) {
                var use = type.apply(item);
                repairable |= use != Use.NONE;
                workshop |= use == Use.WORKSHOP;
            }
            if (!repairable) return false;
        }
        return workshop;
    }

    static final class Builder {
        private final List<ResourceLocation> recipes = new ArrayList<>();
        private final Map<Stock,ItemStack> regular = new LinkedHashMap<>();
        private final Map<Stock,ItemStack> workshop = new LinkedHashMap<>();

        void add(ResourceLocation recipe,List<List<ItemStack>> choices,Function<ItemStack,Use> type) {
            recipes.add(recipe);
            for (var slot : choices) for (var item : slot) {
                switch (type.apply(item)) {
                    case REGULAR -> regular.putIfAbsent(new Stock(item),item.copyWithCount(1));
                    case WORKSHOP -> workshop.putIfAbsent(new Stock(item),item.copyWithCount(1));
                    case NONE -> {}
                }
            }
        }

        ModifierRepairInputs build() {
            return recipes.isEmpty() ? EMPTY : new ModifierRepairInputs(recipes,List.copyOf(regular.values()),List.copyOf(workshop.values()));
        }
    }
}
