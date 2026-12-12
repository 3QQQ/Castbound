package dev.forgebound.equipment;

import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialReload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.WeakHashMap;

/** Assembly examples and part choices from the same active routes used by the workshop. */
public final class EffectiveAssemblyCatalog {
    private static final Map<MinecraftServer,Cached> CATALOGUES = new WeakHashMap<>();
    private static final ResourceLocation OAK = EquipmentContent.id("oak_white_12pct");
    private static final List<ResourceLocation> PREFERRED = List.of("c11000_annealed", "oak_white_12pct", "stone", "flint",
            "leather", "stock/string", "stock/feather", "iron_element_reference").stream().map(EquipmentContent::id).toList();
    // An addon can use the same stock and model for a specialized part. Keep the
    // ordinary part first when both variants are available for a teaching example.
    static final Comparator<ToolPart> STOCK_ORDER = Comparator.comparingInt(EffectiveAssemblyCatalog::stockOrder)
            .thenComparing(ToolPart::dataDefined).thenComparing(ToolPart::id);

    record Cached(EffectiveRecipeCatalog source, List<Recipe> recipes, List<ToolPart> parts, List<ItemStack> shields) {}
    private record Input(ToolPart part,ItemStack stack) {}
    private record Variant(List<ResourceLocation> fits,ResourceLocation pair,ResourceLocation primaryRoute,ResourceLocation longbowRoute) {}
    private record Match(ItemStack output,List<Input> used) {}

    public record Recipe(ResourceLocation id, ToolDefinition tool, List<List<ResourceLocation>> choices,
                         List<List<ItemStack>> partsBySlot, List<ItemStack> inputs, ItemStack output) {
        public ResourceLocation viewerId() { return BrowserRecipe.syntheticId(id.withPrefix("assembly/")); }
    }

    private EffectiveAssemblyCatalog() {}

    static List<Recipe> current(ServerLevel level,EffectiveRecipeCatalog source) {
        return catalogue(level,source).recipes();
    }

    static Cached catalogue(ServerLevel level,EffectiveRecipeCatalog source) {
        var server = level.getServer();
        var found = CATALOGUES.get(server);
        if (found == null || found.source() != source) {
            found = collect(level,source);
            CATALOGUES.put(server,found);
        }
        return found;
    }

    static Optional<Recipe> publishedSample(ServerLevel level, ItemStack sample) {
        var definition = EquipmentContent.gearDefinition(sample);
        if (definition == null) return Optional.empty();
        return EffectiveRecipeCatalog.current(level).assemblies(level).stream()
                .filter(recipe -> recipe.id().equals(definition) && ItemStack.matches(recipe.output(), sample)).findFirst();
    }

    private static Cached collect(ServerLevel level,EffectiveRecipeCatalog source) {
        var resources = level.getServer().getResourceManager();
        var catalog = MaterialReload.get(resources);
        var parts = new LinkedHashMap<ResourceLocation,Input>();
        var shields = new ArrayList<ItemStack>();
        for (var route : source.forming()) {
            add(resources,parts,route.result());
            add(resources,parts,route.byproduct());
        }
        for (var entry : source.recipes()) {
            if (entry.casting() != null && !entry.casting().replating()) {
                var stack = entry.casting().output();
                if (EquipmentContent.gearKind(stack)==ToolKind.PLATE_SHIELD) shields.add(stack);
                else add(resources,parts,stack);
            } else if (entry.holder().value() instanceof CraftingRecipe recipe && !recipe.isSpecial()
                    && recipe.getIngredients().stream().noneMatch(ingredient -> !ingredient.isEmpty() && ingredient.getItems().length == 0)) {
                add(resources,parts,entry.output(level.registryAccess()));
            }
        }
        var byRole = new EnumMap<ToolPartDefinition.Role,List<Input>>(ToolPartDefinition.Role.class);
        var eligible = parts.values().stream().filter(input->allowed(catalog,input.part().definition(),ignored->true))
                .sorted(Comparator.comparing(Input::part,STOCK_ORDER)).toList();
        eligible.forEach(input->byRole.computeIfAbsent(input.part().role(),ignored->new ArrayList<>()).add(input));
        var shafts = ToolPart.arrowShaftInputs().stream().map(stack->new Input(ToolPart.fromInput(resources,stack,ToolKind.ARROW,1),stack))
                .filter(input->input.part()!=null && allowed(catalog,input.part().definition(),ignored->true)).toList();

        var byKind = new EnumMap<ToolKind,List<Map.Entry<ResourceLocation,ToolDefinition>>>(ToolKind.class);
        MaterialReload.tools(resources).entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry->
                byKind.computeIfAbsent(entry.getValue().kind(),ignored->new ArrayList<>()).add(entry));
        var result = new ArrayList<Recipe>();
        for (var kind : ToolKind.stationOrder(false)) {
            var variants = byKind.getOrDefault(kind,List.of());
            for (var entry : variants) {
                var options = choices(entry.getValue(),byRole,shafts);
                if (options.stream().anyMatch(List::isEmpty)) continue;
                var example = example(level,entry,options,variants);
                if (example == null) continue;
                result.add(new Recipe(entry.getKey(),entry.getValue(),options.stream().map(slot->slot.stream()
                        .map(input->input.part().id()).distinct().sorted().toList()).toList(),
                        options.stream().map(slot->slot.stream().map(Input::stack).toList()).toList(),
                        example.used().stream().map(input->input.stack().copyWithCount(1)).toList(),example.output()));
            }
        }
        return new Cached(source,List.copyOf(result),eligible.stream().map(Input::part).toList(),List.copyOf(shields));
    }

    static boolean allowed(MaterialCatalog catalog,ToolPartDefinition definition,Predicate<ResourceLocation> unlocked) {
        try {
            return catalog.blocker(definition.material(),definition.model(),unlocked).isEmpty()
                    && definition.core().map(core->catalog.blocker(core.material(),core.model(),unlocked).isEmpty()).orElse(true);
        } catch (IllegalArgumentException unavailable) {
            return false;
        }
    }

    /** The guide and the creative tab must lead with the same obtainable pickaxe. */
    public static Optional<Recipe> starterPickaxe(List<Recipe> recipes) {
        var head = EquipmentContent.id("oak_pickaxe_head");
        return recipes.stream().filter(row -> row.tool().kind()==ToolKind.PICKAXE
                && head.equals(EquipmentContent.partId(row.inputs().getFirst()))).findFirst();
    }

    static ItemStack unlockedExample(ServerLevel level, Recipe recipe, Predicate<ToolPartDefinition> allowed) {
        var resources = level.getServer().getResourceManager();
        var kind = recipe.tool().kind();
        boolean changed = false;
        var fitted = new ArrayList<Input>(recipe.inputs().size());
        for (int slot=0;slot<recipe.inputs().size();slot++) {
            var stack = recipe.inputs().get(slot);
            var part = ToolPart.fromInput(resources,stack,kind,slot);
            if (part == null || !allowed.test(part.definition())) {
                changed = true;
                part = null;
                for (var candidate : recipe.partsBySlot().get(slot)) {
                    var option = ToolPart.fromInput(resources,candidate,kind,slot);
                    if (option != null && allowed.test(option.definition())) {
                        stack = candidate;
                        part = option;
                        break;
                    }
                }
                if (part == null) return ItemStack.EMPTY;
            }
            fitted.add(new Input(part,stack));
        }
        if (!changed) return recipe.output();
        // Recheck competing definitions when the representative requires locked stock.
        var alternate = match(level,Map.entry(recipe.id(),recipe.tool()),fitted);
        return alternate == null ? ItemStack.EMPTY : alternate.output();
    }

    private static int stockOrder(ToolPart part) {
        // Basic handles and bindings are available before the player can cast metal parts.
        if (OAK.equals(part.material()) && (part.role() == ToolPartDefinition.Role.HANDLE
                || part.role() == ToolPartDefinition.Role.BINDING)) return -1;
        int index = PREFERRED.indexOf(part.material());
        return index < 0 ? PREFERRED.size() : index;
    }

    private static void add(ResourceManager resources,Map<ResourceLocation,Input> parts,ItemStack stack) {
        if (stack.isEmpty()) return;
        var part = ToolPart.fromInput(resources,stack);
        if (part != null) parts.putIfAbsent(part.id(),new Input(part,stack));
    }

    private static List<List<Input>> choices(ToolDefinition tool,Map<ToolPartDefinition.Role,List<Input>> byRole,List<Input> shafts) {
        var options = new ArrayList<List<Input>>();
        for (int slot=0; slot<tool.kind().roles().size(); slot++) {
            int index = slot;
            var available = byRole.getOrDefault(tool.kind().roles().get(slot),List.of()).stream();
            if (tool.kind() == ToolKind.ARROW && slot == 1) available = java.util.stream.Stream.concat(available,shafts.stream());
            options.add(available.filter(input->tool.accepts(input.part(),index)).toList());
        }
        return List.copyOf(options);
    }

    private static Match example(ServerLevel level,Map.Entry<ResourceLocation,ToolDefinition> entry,List<List<Input>> options,
                                 List<Map.Entry<ResourceLocation,ToolDefinition>> variants) {
        var chosen = new ArrayList<>(options.stream().map(List::getFirst).toList());
        var baseline = match(level,entry,chosen);
        if (baseline != null) return baseline;
        var resources = level.getServer().getResourceManager();
        for (var head : options.getFirst()) {
            chosen.set(0,head);
            var competing = variants.stream().filter(other->other.getValue().accepts(head.part(),0)).toList();
            var grouped = new ArrayList<List<Input>>();
            grouped.add(List.of(head));
            for (int slot=1; slot<options.size(); slot++) {
                int position = slot;
                var distinct = new LinkedHashMap<Variant,Input>();
                for (var input : options.get(slot)) {
                    var id = input.part().id();
                    var fits = competing.stream().filter(row->row.getValue().accepts(input.part(),position)).map(Map.Entry::getKey).toList();
                    var pair = position == 2 || position == 1 && input.part().role() == ToolPartDefinition.Role.HANDLE
                            ? MaterialReload.toolForPair(resources,head.part().id(),id) : null;
                    var primary = input.part().role() == ToolPartDefinition.Role.HEAD
                            ? MaterialReload.toolForHead(resources,id,input.part().model()) : null;
                    var longbow = input.part().role() == ToolPartDefinition.Role.HEAD ? MaterialReload.longbowForLimb(resources,id) : null;
                    distinct.putIfAbsent(new Variant(fits,pair,primary,longbow),input);
                }
                grouped.add(List.copyOf(distinct.values()));
            }
            var found = search(level,entry,grouped,chosen,1);
            if (found != null) return found;
        }
        return null;
    }

    private static Match search(ServerLevel level,Map.Entry<ResourceLocation,ToolDefinition> entry,List<List<Input>> groups,
                                List<Input> chosen,int slot) {
        if (slot == groups.size()) return match(level,entry,chosen);
        for (var input : groups.get(slot)) {
            chosen.set(slot,input);
            var found = search(level,entry,groups,chosen,slot+1);
            if (found != null) return found;
        }
        return null;
    }

    private static Match match(ServerLevel level,Map.Entry<ResourceLocation,ToolDefinition> entry,List<Input> chosen) {
        var kind = entry.getValue().kind();
        var input = ToolAssembly.fullInput(chosen.stream().map(Input::stack).toList());
        var selection = new ToolAssembly.Selection(StationLayout.ASSEMBLE,kind,kind.requiresForge(),false,false);
        var actual = ToolAssembly.definition(level.getServer().getResourceManager(),input,chosen.getFirst().part(),selection);
        if (!entry.getKey().equals(actual)) return null;
        var output = ToolAssembly.display(level,actual,kind,chosen.stream().map(Input::part).toList());
        return output.isEmpty() ? null : new Match(output,List.copyOf(chosen));
    }
}
