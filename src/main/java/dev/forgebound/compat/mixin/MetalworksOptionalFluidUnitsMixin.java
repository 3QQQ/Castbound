package dev.forgebound.compat.mixin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.forgebound.compat.BuiltInCompatibilityPacks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.neoforged.neoforge.registries.DataMapLoader;
import net.neoforged.neoforge.registries.datamaps.DataMapType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.io.Reader;

@Mixin(value = DataMapLoader.class, remap = false)
abstract class MetalworksOptionalFluidUnitsMixin {
    private static final ResourceLocation UNIT_MAP = ResourceLocation.fromNamespaceAndPath("productivemetalworks", "unit_map");

    @WrapOperation(method = "readData", at = @At(value = "INVOKE",
            target = "Lcom/google/gson/JsonParser;parseReader(Ljava/io/Reader;)Lcom/google/gson/JsonElement;"))
    private static JsonElement forgebound$skipUnregisteredMetalworksFluids(Reader reader, Operation<JsonElement> parser,
            @Local Resource resource, @Local(argsOnly = true) DataMapType<?, ?> type) {
        var data = parser.call(reader);
        if (resource.sourcePackId().equals("mod/sgearmetalworks") && type.registryKey().equals(Registries.FLUID)
                && type.id().equals(UNIT_MAP) && BuiltInCompatibilityPacks.isVersion("sgearmetalworks", "1.21.1-1.5.0")
                && data instanceof JsonObject object && object.get("values") instanceof JsonObject values) {
            values.entrySet().removeIf(entry -> {
                var id = ResourceLocation.tryParse(entry.getKey());
                return id != null && id.getNamespace().equals("sgearmetalworks") && id.getPath().startsWith("molten_")
                        && !BuiltInRegistries.FLUID.containsKey(id);
            });
        }
        return data;
    }
}
