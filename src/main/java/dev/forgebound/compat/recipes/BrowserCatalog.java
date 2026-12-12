package dev.forgebound.compat.recipes;

import dev.forgebound.equipment.ClassicModifierCatalog;
import dev.forgebound.equipment.ClassicModifierRecipe;
import dev.forgebound.equipment.PartRecipe;
import dev.forgebound.equipment.EffectiveRecipeCatalog;
import dev.forgebound.equipment.EffectiveAssemblyCatalog;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.MaintenanceCatalog;
import dev.forgebound.equipment.WorkshopSources;
import dev.forgebound.metallurgy.AlloyRecipe;
import dev.forgebound.metallurgy.CastingRecipe;
import dev.forgebound.metallurgy.FoundrySupplies;
import dev.forgebound.metallurgy.MeltingRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static dev.forgebound.compat.recipes.BrowserRecipe.Ingredient;
import static dev.forgebound.compat.recipes.BrowserRecipe.Station;

public final class BrowserCatalog {
    private BrowserCatalog() {}

    static List<BrowserRecipe> load(ServerLevel level) {
        var rows = new ArrayList<BrowserRecipe>();
        var catalog = EffectiveRecipeCatalog.current(level);
        var modifiers = ClassicModifierCatalog.current(level);
        for (var entry : catalog.workshopRecipes(level)) {
            rows.addAll(processRows(level, entry, modifiers));
            addAlloyCharge(rows,entry,catalog.foundry());
        }
        addFluidFeeds(rows,catalog.foundry());
        addWorkshop(rows, catalog.forming());
        for (var pattern : PartRecipe.stencilPatterns()) {
            var id = BrowserRecipe.syntheticId(BuiltInRegistries.ITEM.getKey(pattern.getItem()).withPrefix("stencil/"));
            rows.add(new BrowserRecipe(id,Station.STENCIL,List.of(Ingredient.item(PartRecipe.blankPattern(),false)),
                    List.of(Ingredient.item(pattern,false)),0,0,false,List.of(Component.translatable("recipe.forgebound.stencil_select"))));
        }
        rows.sort(Comparator.comparing(BrowserRecipe::id));
        for (var assembly : catalog.assemblies(level)) rows.add(assemblyRow(assembly));
        rows.addAll(catalog.decorations(level));
        MaintenanceCatalog.recipes(level).forEach((id,examples)->examples.forEach(example->rows.add(maintenanceRow(id,example))));
        return List.copyOf(rows);
    }

    public static List<BrowserRecipe> processRows(ServerLevel level, EffectiveRecipeCatalog.Entry entry, ClassicModifierCatalog modifiers) {
        var holder = entry.holder();
        return switch (holder.value()) {
            case ClassicModifierRecipe modifier -> modifiers.browserRecipes(holder.id(), modifier);
            case BrowserProcess process -> EffectiveRecipeCatalog.current(level).machineRows(level,holder.id(),process);
            default -> foundryRow(entry).stream().toList();
        };
    }

    public static BrowserRecipe assemblyRow(EffectiveAssemblyCatalog.Recipe assembly) {
        var station = assembly.tool().kind().requiresForge() ? Station.FORGE_BUILDING : Station.BENCH_BUILDING;
        return new BrowserRecipe(assembly.viewerId(), station, assembly.inputs().stream().map(stack -> Ingredient.item(stack, false)).toList(),
                List.of(Ingredient.item(assembly.output(), false)), 0, 0, false, List.of(Component.translatable("recipe.forgebound.assembly_sample")));
    }

    public static BrowserRecipe maintenanceRow(ResourceLocation definition,MaintenanceCatalog.Example example) {
        var id = example.viewerId(definition);
        var kind = EquipmentContent.gearKind(example.equipment());
        var station = example.repair() ? Station.REPAIR : kind.requiresForge() ? Station.FORGE_REPLACE : Station.REPLACE;
        var inputs = List.of(Ingredient.item(example.equipment(),true),Ingredient.items(example.payments(),false));
        var outputs = new ArrayList<>(List.of(Ingredient.item(example.result(),false)));
        if (!example.returned().isEmpty()) outputs.add(Ingredient.item(example.returned(),false));
        var note = example.repair()
                ? net.minecraft.network.chat.Component.translatable(kind.hasReserve() ? "recipe.forgebound.restock_example" : "recipe.forgebound.repair_example",
                        example.equipment().getDamageValue()-example.result().getDamageValue())
                : net.minecraft.network.chat.Component.translatable("recipe.forgebound.swap_example",example.replacementSlot()+1);
        return new BrowserRecipe(id,station,inputs,List.copyOf(outputs),0,0,false,List.of(note),example.replacementSlot());
    }

    private static void addWorkshop(List<BrowserRecipe> rows, List<WorkshopSources.Forming> forming) {
        var patterns = new HashMap<String, ItemStack>();
        for (var route : forming) {
            var pattern = patterns.computeIfAbsent(route.pattern(), PartRecipe::patternStack);
            rows.add(partRow(route, pattern));
        }
    }

    public static BrowserRecipe partRow(WorkshopSources.Forming route) { return partRow(route, PartRecipe.patternStack(route.pattern())); }

    private static BrowserRecipe partRow(WorkshopSources.Forming route, ItemStack pattern) {
        var outputs = new ArrayList<Ingredient>();
        outputs.add(Ingredient.item(route.result(), false));
        if (!route.byproduct().isEmpty()) outputs.add(Ingredient.item(route.byproduct(), false));
        var id = route.generated() ? BrowserRecipe.syntheticId(route.id()) : route.id();
        var inputs = List.of(Ingredient.item(pattern, true),
                Ingredient.items(route.inputs().stream().map(input -> input.copyWithCount(route.count())).toList(), false));
        return new BrowserRecipe(id, Station.PART_BUILDER, inputs, List.copyOf(outputs), 0, 0, false)
                .withSingleBatchTransfer(route.singleBatchTransfer());
    }

    private static void addAlloyCharge(List<BrowserRecipe> rows,EffectiveRecipeCatalog.Entry entry,FoundrySupplies supplies) {
        var holder = entry.holder();
        if (holder.value() instanceof AlloyRecipe recipe) {
            var charge = supplies.charges().get(holder.id());
            if (charge != null) rows.add(new BrowserRecipe(
                    BrowserRecipe.syntheticId(holder.id().withPrefix("alloy_charge/")),Station.ALLOY_FEED,
                    charge.items().stream().map(stock -> Ingredient.items(stock,false)).toList(),
                    List.of(Ingredient.fluid(recipe.result().copyWithAmount(recipe.result().getAmount()*charge.batches()))),0,0,false,
                    List.of(Component.translatable("recipe.forgebound.alloy_charge",charge.batches(),charge.items().size()))));
        }
    }

    /** Shared process diagram for the printed handbook and recipe viewers. */
    public static Optional<BrowserRecipe> foundryRow(EffectiveRecipeCatalog.Entry entry) {
        var holder = entry.holder();
        var id = entry.generated() ? BrowserRecipe.syntheticId(holder.id()) : holder.id();
        return switch (holder.value()) {
            case MeltingRecipe recipe -> {
                var items = entry.inputs();
                yield items.isEmpty() ? Optional.empty() : Optional.of(new BrowserRecipe(id, Station.MELTER,
                        List.of(Ingredient.items(items, false)), List.of(Ingredient.fluid(recipe.fluid())),
                        recipe.temperature(), 0, entry.recyclingLimit()));
            }
            case AlloyRecipe recipe -> Optional.of(new BrowserRecipe(id, Station.SMELTERY,
                    recipe.inputs().stream().map(Ingredient::fluid).toList(), List.of(Ingredient.fluid(recipe.result())), 0, 0, false,
                    List.of(Component.translatable("recipe.forgebound.alloy_fluid_feed"))));
            case CastingRecipe recipe -> {
                var preview = entry.casting();
                if (preview == null) yield Optional.empty();
                var inputs = new ArrayList<Ingredient>();
                if (!preview.molds().isEmpty()) {
                    inputs.add(Ingredient.items(preview.molds(), !recipe.consumeMold()));
                }
                inputs.add(Ingredient.fluid(preview.liquid(recipe)));
                var notes = new ArrayList<Component>();
                if (recipe.treatsWorkpiece()) notes.add(Component.translatable("recipe.forgebound." + recipe.treatment().getSerializedName()));
                else notes.add(Component.translatable(preview.molds().isEmpty() ? "recipe.forgebound.cast_empty" : "recipe.forgebound.cast_load"));
                if (preview.replating()) notes.add(Component.translatable("recipe.forgebound.shield_replate"));
                yield Optional.of(new BrowserRecipe(id, recipe.basin() ? Station.CASTING_BASIN : Station.CASTING_TABLE,
                        List.copyOf(inputs), List.of(Ingredient.item(preview.output(), false)), 0, recipe.coolingTicks(), false,List.copyOf(notes)));
            }
            default -> Optional.empty();
        };
    }

    private static void addFluidFeeds(List<BrowserRecipe> rows,FoundrySupplies supplies) {
        supplies.containers().forEach((fluidId,feed) -> {
            var outputs = new ArrayList<>(List.of(Ingredient.fluid(feed.liquid())));
            if (!feed.returned().isEmpty()) outputs.add(Ingredient.item(feed.returned(),false));
            rows.add(new BrowserRecipe(BrowserRecipe.syntheticId(fluidId.withPrefix("fluid_feed/")),Station.FLUID_FEED,
                    List.of(Ingredient.item(feed.source(),false)),List.copyOf(outputs),0,0,false,
                    List.of(Component.translatable("recipe.forgebound.bucket_to_drain"))));
        });
    }

}
