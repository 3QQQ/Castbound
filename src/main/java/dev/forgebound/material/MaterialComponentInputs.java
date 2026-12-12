package dev.forgebound.material;

import com.google.gson.JsonPrimitive;
import com.google.gson.JsonParser;
import com.google.gson.JsonParseException;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Exact scalar values from registered component codecs distinguish variants of one base item. */
final class MaterialComponentInputs {
    private static final ResourceLocation APOTHIC_GEM = ResourceLocation.parse("apotheosis:gem");

    private MaterialComponentInputs() {}

    static boolean matches(ItemStack stack, Map<ResourceLocation, String> values) {
        for (var entry : values.entrySet()) {
            var type = BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(entry.getKey()).orElse(null);
            if (type == null || encoded(stack, type).filter(entry.getValue()::equals).isEmpty()) return false;
        }
        return !isGemVariant(BuiltInRegistries.ITEM.getKey(stack.getItem()), values) || ApotheosisGemInputs.isAvailable(stack);
    }

    static List<ItemStack> examples(MaterialInput rule, ResourceLocation itemId) {
        if (isGemVariant(itemId, rule.componentValues())) {
            return ApotheosisGemInputs.examples(rule.componentValues().get(APOTHIC_GEM)).stream()
                    .filter(rule::acceptsState).toList();
        }
        var item = BuiltInRegistries.ITEM.getOptional(itemId);
        if (item.isEmpty()) return List.of();
        var stack = item.get().getDefaultInstance();
        for (var entry : rule.componentValues().entrySet()) {
            var type = BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(entry.getKey()).orElse(null);
            if (type == null || !set(stack, type, entry.getValue())) return List.of();
        }
        return stack.isEmpty() || !rule.acceptsState(stack) ? List.of() : List.of(stack);
    }

    private static boolean isGemVariant(ResourceLocation item, Map<ResourceLocation, String> values) {
        return item.equals(APOTHIC_GEM) && values.containsKey(APOTHIC_GEM) && ModList.get().isLoaded("apotheosis");
    }

    private static <T> Optional<String> encoded(ItemStack stack, DataComponentType<T> type) {
        T stored = stack.get(type);
        var codec = type.codec();
        if (stored == null || codec == null) return Optional.empty();
        return codec.encodeStart(JsonOps.INSTANCE,stored).result()
                .filter(com.google.gson.JsonElement::isJsonPrimitive).map(com.google.gson.JsonElement::getAsString);
    }

    private static <T> boolean set(ItemStack stack, DataComponentType<T> type, String expected) {
        var codec = type.codec();
        if (codec == null) return false;
        var value = codec.parse(JsonOps.INSTANCE,new JsonPrimitive(expected)).result().or(() -> {
            try {
                var scalar = JsonParser.parseString(expected);
                return scalar instanceof JsonPrimitive primitive && !primitive.isString()
                        ? codec.parse(JsonOps.INSTANCE, primitive).result() : Optional.empty();
            } catch (JsonParseException invalid) {
                return Optional.empty();
            }
        });
        value.ifPresent(found -> stack.set(type, found));
        return value.isPresent();
    }
}
