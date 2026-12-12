package dev.forgebound.material;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolPartDefinition;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.core.HolderLookup;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.LinkedHashMap;
import java.util.Collection;

/** Recognizes stock parts and verifies default addon components using the registered item. */
final class AcquisitionStock {
    private static final String PART = "forgebound:part_definition";
    private static final String AUGMENTS = "titanium:augments";
    private static final FileToIdConverter PART_FILES = FileToIdConverter.json("forgebound/tool_parts");
    private final ResourceManager resources;
    private final RegistryOps<JsonElement> ops;
    private final Map<ResourceLocation, Optional<ToolPartDefinition>> loaded = new HashMap<>();
    private final Map<Item, Map<StackKey, Sample>> variants = new HashMap<>();

    record Sample(AcquisitionResource resource, ItemStack stack) {}
    private record StackKey(ItemStack stack) {
        @Override public int hashCode() { return ItemStack.hashItemAndComponents(stack); }
        @Override public boolean equals(Object other) {
            return other instanceof StackKey key && ItemStack.isSameItemSameComponents(stack, key.stack);
        }
    }

    AcquisitionStock(ResourceManager resources, RegistryOps<JsonElement> ops) {
        this.resources = resources;
        this.ops = ops;
    }

    /** Only fixed vanilla recipe results establish new component identities. An ingredient preview never supplies one. */
    void index(List<? extends RecipeHolder<?>> sorted, HolderLookup.Provider registries) {
        for (var holder : sorted) {
            var recipe = holder.value();
            if (!AcquisitionTableRecipes.fixed(recipe)) continue;
            var result = recipe.getResultItem(registries);
            if (result.isEmpty() || result.getComponentsPatch().isEmpty()) continue;
            var states = variants.computeIfAbsent(result.getItem(), unused -> new LinkedHashMap<>());
            var stack = result.copyWithCount(1);
            var key = new StackKey(stack);
            if (states.containsKey(key)) continue;
            var standard = standard(stack);
            if (standard == null && EquipmentContent.partId(stack) != null) continue;
            var resource = standard != null ? standard : AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(stack.getItem()))
                    .state("crafting/" + holder.id().getNamespace() + "/" + holder.id().getPath());
            states.put(key, new Sample(resource, stack));
        }
    }

    Collection<Sample> variants(Item item) { return variants.getOrDefault(item, Map.of()).values(); }

    Sample sample(ItemStack stack) {
        if (stack.isEmpty()) return null;
        var known = variants.getOrDefault(stack.getItem(), Map.of()).get(new StackKey(stack));
        if (known != null) return known;
        var standard = standard(stack);
        return standard == null ? null : new Sample(standard, stack.copyWithCount(1));
    }

    Sample recordEnchantment(ItemStack output) {
        var key = enchantment(output);
        if (key == null) return null;
        return record(output,key);
    }

    Sample record(ItemStack output, AcquisitionResource key) {
        var stack = output.copyWithCount(1);
        return variants.computeIfAbsent(stack.getItem(),unused -> new LinkedHashMap<>())
                .computeIfAbsent(new StackKey(stack),unused -> new Sample(key,stack));
    }

    static AcquisitionResource enchantment(ItemStack stack) {
        if (stack.isEmpty() || stack.getComponentsPatch().isEmpty()) return null;
        var enchantments = net.minecraft.world.item.enchantment.EnchantmentHelper.getEnchantmentsForCrafting(stack);
        if (enchantments.size() != 1) return null;
        var entry = enchantments.entrySet().iterator().next();
        var enchantment = entry.getKey().unwrapKey().orElse(null);
        if (enchantment == null) return null;
        var canonical = stack.getItem().getDefaultInstance();
        net.minecraft.world.item.enchantment.EnchantmentHelper.setEnchantments(canonical,enchantments);
        return ItemStack.isSameItemSameComponents(stack,canonical) ? AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(stack.getItem()))
                .state("enchantment/" + enchantment.location().getNamespace() + "/" + enchantment.location().getPath() + "/" + entry.getIntValue()) : null;
    }

    private AcquisitionResource standard(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (ItemStack.isSameItemSameComponents(stack, stack.getItem().getDefaultInstance())) return AcquisitionResource.item(id);
        if (id.getNamespace().equals("industrialforegoing")) {
            var standard = stack.getItem().getDefaultInstance();
            standard.getItem().verifyComponentsAfterLoad(standard);
            if (ItemStack.isSameItemSameComponents(stack, standard)) return AcquisitionResource.item(id);
        }
        var part = part(stack);
        if (EquipmentContent.partId(stack) != null) {
            return part != null && EquipmentContent.castCharge(stack) == null
                    && EquipmentContent.isStockPart(stack, part.id(), definition(part.id())) ? part : null;
        }
        var enchanted = enchantment(stack);
        if (enchanted != null) return enchanted;
        var encoded = ItemStack.STRICT_CODEC.encodeStart(ops, stack).result();
        if (encoded.isEmpty() || !(encoded.get() instanceof JsonObject json)) return null;
        var special = AcquisitionSigils.componentProduct(json);
        if (special == null) special = AcquisitionPotions.product(json, AcquisitionResource.Kind.ITEM);
        if (special != null) return special.resource();
        if (AcquisitionRecipes.workstationCarrier(id)) return AcquisitionWorkstationStacks.state(id, stack);
        return null;
    }

    ToolPartDefinition definition(ResourceLocation item) {
        return loaded.computeIfAbsent(item, id -> {
            var path = PART_FILES.idToFile(id);
            return resources.getResource(path).map(resource -> PackData.decode(path, resource, ToolPartDefinition.CODEC));
        }).orElse(null);
    }

    AcquisitionRecipes.Product componentProduct(JsonObject encoded) {
        if (!(encoded.get("components") instanceof JsonObject components)) return null;
        boolean modularPart = components.size() == 1 && components.has(PART);
        var itemId = encoded.has("id") ? ResourceLocation.tryParse(encoded.get("id").getAsString()) : null;
        boolean industrialStock = itemId != null && itemId.getNamespace().equals("industrialforegoing")
                && components.keySet().stream().allMatch(key -> key.equals(AUGMENTS) || key.startsWith("industrialforegoing:"));
        if (!modularPart && !industrialStock && (itemId == null || !variants.containsKey(BuiltInRegistries.ITEM.get(itemId)))) return null;
        var stack = ItemStack.STRICT_CODEC.parse(ops, encoded).result().orElse(ItemStack.EMPTY);
        if (stack.isEmpty()) return null;
        if (modularPart) {
            var key = part(stack);
            return key == null ? null : new AcquisitionRecipes.Product(key, stack.getCount());
        }
        var known = variants.getOrDefault(stack.getItem(), Map.of()).get(new StackKey(stack));
        if (known != null) return new AcquisitionRecipes.Product(known.resource(), stack.getCount());
        var item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        var stock = stack.getItem().getDefaultInstance();
        stock.getItem().verifyComponentsAfterLoad(stock);
        return ItemStack.isSameItemSameComponents(stack, stock)
                ? new AcquisitionRecipes.Product(AcquisitionResource.item(item), stack.getCount()) : null;
    }

    List<AcquisitionResource> ingredient(JsonObject encoded) {
        if (!encoded.has("type") || !encoded.get("type").getAsString().equals("neoforge:components")) return List.of();
        var ingredient = Ingredient.CODEC_NONEMPTY.parse(ops, encoded).result().orElse(null);
        if (ingredient == null) return List.of();
        var choices = new TreeSet<AcquisitionResource>();
        for (var display : ingredient.getItems()) {
            var plain = display.getItem().getDefaultInstance();
            if (ingredient.test(plain)) choices.add(AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(plain.getItem())));
            var candidate = sample(display);
            if (candidate != null && ingredient.test(candidate.stack())) choices.add(candidate.resource());
            for (var variant : variants(display.getItem())) if (ingredient.test(variant.stack())) choices.add(variant.resource());
        }
        return List.copyOf(choices);
    }

    AcquisitionResource part(ItemStack stack) {
        var id = EquipmentContent.partId(stack);
        if (id == null) return null;
        var part = definition(id);
        return part != null && part.role() == EquipmentContent.partRole(stack) ? new AcquisitionResource(AcquisitionResource.Kind.PART, id) : null;
    }
}
