package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.metallurgy.CastingRecipe;
import dev.forgebound.metallurgy.MeltingRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** Foundry recipes for workshop parts with a confirmed liquid material. */
public final class PartCastingDefaults {
    private static final Codec<ToolPattern> PATTERN = StringRepresentable.fromEnum(ToolPattern::values);
    private static final int COOLING_TICKS = 50;

    private PartCastingDefaults() {}

    public static Map<ResourceLocation, Integer> ingotUnits(Map<ResourceLocation, Profile> profiles) {
        var units = new HashMap<ResourceLocation, Integer>();
        profiles.values().forEach(profile -> profile.metals().forEach(metal -> {
            if (BuiltInRegistries.FLUID.containsKey(metal.fluid())) {
                units.merge(metal.fluid(), metal.ingotAmount(), (first, second) -> first.equals(second) ? first : 0);
            }
        }));
        units.values().removeIf(amount -> amount <= 0);
        return Map.copyOf(units);
    }

    public record Form(ResourceLocation cast, Optional<ResourceLocation> sample) {
        static final Codec<Form> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("cast").forGetter(Form::cast),
                ResourceLocation.CODEC.optionalFieldOf("sample").forGetter(Form::sample)
        ).apply(fields, Form::new));
    }

    public record Metal(ResourceLocation material, ResourceLocation fluid, int temperature, int ingotAmount,
                        Map<ToolPattern, ResourceLocation> parts) {
        static final Codec<Metal> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("material").forGetter(Metal::material),
                ResourceLocation.CODEC.fieldOf("fluid").forGetter(Metal::fluid),
                Codec.intRange(21, 10000).fieldOf("temperature").forGetter(Metal::temperature),
                Codec.intRange(1, 10000).optionalFieldOf("ingot_amount", 144).forGetter(Metal::ingotAmount),
                Codec.unboundedMap(PATTERN, ResourceLocation.CODEC).optionalFieldOf("parts", Map.of()).forGetter(Metal::parts)
        ).apply(fields, Metal::new));
    }

    public record Profile(Map<ToolPattern, Form> forms, Optional<ResourceLocation> formsFrom, List<Metal> metals, boolean castingOnly) {
        public static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.unboundedMap(PATTERN, Form.CODEC).optionalFieldOf("forms", Map.of()).forGetter(Profile::forms),
                ResourceLocation.CODEC.optionalFieldOf("forms_from").forGetter(Profile::formsFrom),
                Metal.CODEC.listOf(0, 128).fieldOf("metals").forGetter(Profile::metals),
                Codec.BOOL.optionalFieldOf("casting_only", false).forGetter(Profile::castingOnly)
        ).apply(fields, Profile::new));
    }

    public record Recipes(List<RecipeHolder<CastingRecipe>> casting,
                          Map<ResourceLocation, RecipeHolder<MeltingRecipe>> recycling,
                          Map<RecyclingInput, RecipeHolder<MeltingRecipe>> chargedRecycling,
                          Set<StockForm> castingOnly) {}

    public record StockForm(String pattern, ResourceLocation material) {}

    /** The least cap a declared profile could give this part before generated plans are resolved. */
    public static int declaredChargeLimit(Map<ResourceLocation, Profile> profiles, ResourceLocation part,
                                          ResourceLocation fluid, int paid) {
        int cap = paid;
        for (var profile : profiles.values()) {
            var inherited = profile.formsFrom().map(profiles::get).map(Profile::forms).orElse(Map.of());
            for (var pattern : ToolPattern.values()) {
                if (!profile.forms().containsKey(pattern) && !inherited.containsKey(pattern)) continue;
                for (var metal : profile.metals()) {
                    if (!metal.fluid().equals(fluid) || !partId(pattern, metal).equals(part)) continue;
                    cap = Math.min(cap, castingAmount(pattern, metal));
                }
            }
        }
        return cap;
    }

    private static ResourceLocation partId(ToolPattern pattern, Metal metal) {
        return metal.parts().getOrDefault(pattern, WorkshopDefaults.partId(pattern.getSerializedName(), metal.material()));
    }

    private static int castingAmount(ToolPattern pattern, Metal metal) {
        return Math.ceilDiv(pattern.units * metal.ingotAmount(), 2);
    }

    /** Conservative cast-only checks for declared recipes before generated workshop plans are published. */
    public static boolean declaredCastingOnly(Map<ResourceLocation, Profile> profiles, StockForm stock,
                                              java.util.function.Function<ResourceLocation, ToolPartDefinition> definitions) {
        for (var profile : profiles.values()) {
            if (!profile.castingOnly()) continue;
            var pattern = java.util.Arrays.stream(ToolPattern.values())
                    .filter(form -> form.getSerializedName().equals(stock.pattern())).findFirst().orElse(null);
            if (pattern == null) continue;
            var form = profile.forms().get(pattern);
            if (form == null && profile.formsFrom().isPresent()) {
                var source = profiles.get(profile.formsFrom().orElseThrow());
                if (source != null) form = source.forms().get(pattern);
            }
            if (form == null) continue;
            var sample = form.sample().map(definitions).orElse(null);
            if (sample != null && sample.material().equals(stock.material())) continue;
            if (profile.metals().stream().anyMatch(metal -> metal.material().equals(stock.material())
                    && BuiltInRegistries.FLUID.containsKey(metal.fluid()))) return true;
        }
        return false;
    }

    public record RecyclingInput(ResourceLocation part, ResourceLocation fluid) {}

    private record CastingInput(ResourceLocation cast, ResourceLocation fluid) {}

    static List<Metal> metals(Map<ResourceLocation, Profile> profiles, ResourceLocation id) {
        var profile = profiles.get(id);
        if (profile == null) throw new IllegalArgumentException("Unknown part casting profile " + id);
        return profile.metals();
    }

    public static Recipes generate(Map<ResourceLocation, Profile> profiles, Map<ResourceLocation, WorkshopDefaults.Plan> plans,
                                   Map<ResourceLocation, ToolPartDefinition> parts) {
        var casting = new ArrayList<RecipeHolder<CastingRecipe>>();
        var recycling = new HashMap<ResourceLocation, RecipeHolder<MeltingRecipe>>();
        var chargedRecycling = new HashMap<RecyclingInput, RecipeHolder<MeltingRecipe>>();
        var inputs = new HashSet<CastingInput>();
        var molds = new HashSet<ResourceLocation>();
        var castingOnly = new HashSet<StockForm>();
        var nativeParts = EquipmentContent.nativeParts();
        for (var entry : new TreeMap<>(profiles).entrySet()) {
            var owner = entry.getKey();
            var profile = entry.getValue();
            var forms = new TreeMap<ToolPattern, Form>();
            profile.formsFrom().ifPresent(id -> {
                var source = profiles.get(id);
                if (source == null || source.formsFrom().isPresent() || source.forms().isEmpty()) {
                    throw new IllegalArgumentException(owner + ": expected directly declared casting forms in " + id);
                }
                forms.putAll(source.forms());
            });
            forms.putAll(profile.forms());
            var materials = new HashSet<ResourceLocation>();
            var repeated = new HashSet<ResourceLocation>();
            for (var metal : profile.metals()) if (!materials.add(metal.material())) repeated.add(metal.material());
            for (var row : forms.entrySet()) {
                var pattern = row.getKey();
                var form = row.getValue();
                var cast = BuiltInRegistries.ITEM.getOptional(form.cast()).orElseThrow(
                        () -> new IllegalArgumentException(owner + ": unknown cast " + form.cast()));
                if (profile.forms().containsKey(pattern) && form.sample().isPresent()) {
                    if (!molds.add(form.cast())) throw new IllegalArgumentException(owner + ": duplicate mold " + form.cast());
                    var sample = form.sample().orElseThrow();
                    var samplePart = stack(parts, nativeParts, sample, pattern.role);
                    var root = "casting/workshop_mold/" + owner.getPath() + "/" + pattern.getSerializedName();
                    var mold = partIngredient(samplePart);
                    casting.add(moldRecipe(owner.withPath(root + "/gold"), mold, cast, "molten_gold", 288));
                    casting.add(moldRecipe(owner.withPath(root + "/aluminum_brass"), mold, cast, "molten_aluminum_brass", 144));
                }
                var ingredient = Ingredient.of(cast);
                var sample = form.sample().map(id -> nativeParts.getOrDefault(id, parts.get(id))).orElse(null);
                for (var metal : profile.metals()) {
                    var fluid = BuiltInRegistries.FLUID.getOptional(metal.fluid());
                    if (fluid.isEmpty()) continue;
                    var partId = partId(pattern, metal);
                    if (!metal.parts().containsKey(pattern) && !plans.containsKey(partId)) continue;
                    var definition = nativeParts.getOrDefault(partId, parts.get(partId));
                    if (definition == null || !definition.material().equals(metal.material()) || definition.core().isPresent()) {
                        throw new IllegalArgumentException(owner + ": invalid stock part " + partId);
                    }
                    if (!inputs.add(new CastingInput(form.cast(), metal.fluid()))) {
                        throw new IllegalArgumentException(owner + ": duplicate casting inputs " + form.cast() + " and " + metal.fluid());
                    }
                    var result = stack(parts, nativeParts, partId, pattern.role);
                    int amount = castingAmount(pattern, metal);
                    if (amount > 10000) throw new IllegalArgumentException(owner + ": cast charge too large for " + partId);
                    var liquid = new FluidStack(fluid.orElseThrow(), amount);
                    var path = owner.getPath() + "/" + metal.material().getNamespace() + "/" + metal.material().getPath()
                            + "/" + pattern.getSerializedName();
                    if (repeated.contains(metal.material())) {
                        path += "/from/" + metal.fluid().getNamespace() + "/" + metal.fluid().getPath();
                    }
                    var castRecipe = new CastingRecipe(Optional.of(ingredient), liquid, result, false, false, COOLING_TICKS);
                    casting.add(new RecipeHolder<>(owner.withPath("casting/workshop_part/" + path), castRecipe));
                    // A stock part used as the initial mold sample must still be obtainable before casting it.
                    if (profile.castingOnly() && (sample == null || !sample.material().equals(metal.material()))) {
                        castingOnly.add(new StockForm(pattern.getSerializedName(), metal.material()));
                    }
                    var meltRecipe = new MeltingRecipe(partIngredient(result), liquid, metal.temperature());
                    var meltHolder = new RecipeHolder<>(owner.withPath("melting/workshop_part/" + path), meltRecipe);
                    if (chargedRecycling.putIfAbsent(new RecyclingInput(partId, metal.fluid()), meltHolder) != null) {
                        throw new IllegalArgumentException(owner + ": duplicate recycling output for " + partId + " and " + metal.fluid());
                    }
                    recycling.putIfAbsent(partId, meltHolder);
                }
            }
        }
        return new Recipes(List.copyOf(casting), Map.copyOf(recycling), Map.copyOf(chargedRecycling), Set.copyOf(castingOnly));
    }

    private static ItemStack stack(Map<ResourceLocation, ToolPartDefinition> parts, Map<ResourceLocation, ToolPartDefinition> nativeParts,
                                   ResourceLocation part, ToolPartDefinition.Role role) {
        var nativePart = nativeParts.get(part);
        var definition = nativePart == null ? parts.get(part) : nativePart;
        if (definition == null || definition.role() != role) throw new IllegalArgumentException("Invalid casting part " + part + " for " + role);
        return new ToolPart(part, definition, nativePart == null).asItem();
    }

    private static Ingredient partIngredient(ItemStack stack) {
        return EquipmentContent.partId(stack) == null ? Ingredient.of(stack) : DataComponentIngredient.of(false, stack);
    }

    private static RecipeHolder<CastingRecipe> moldRecipe(ResourceLocation id, Ingredient sample,
                                                         net.minecraft.world.item.Item cast, String fluid, int amount) {
        var liquid = new FluidStack(BuiltInRegistries.FLUID.get(EquipmentContent.id(fluid)), amount);
        return new RecipeHolder<>(id, new CastingRecipe(Optional.of(sample), liquid, new ItemStack(cast), false, false, COOLING_TICKS));
    }
}
