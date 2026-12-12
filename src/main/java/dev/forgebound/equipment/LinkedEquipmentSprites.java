package dev.forgebound.equipment;

import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.serialization.MapCodec;
import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialInput;
import dev.forgebound.material.MaterialReload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.SpriteSourceType;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceMetadata;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterSpriteSourceTypesEvent;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntUnaryOperator;
import java.util.stream.Stream;

/** Builds linked equipment variants from textures in the client's active resource packs. */
@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
final class LinkedEquipmentSprites implements SpriteSource {
    private static final SpriteSourceType TYPE = new SpriteSourceType(MapCodec.unit(LinkedEquipmentSprites::new));
    private static final ResourceLocation INDEX = id("forgebound/equipment_appearance.json");
    private static final int MAX_PALETTE_PIXELS = 512 * 512;
    private static final Map<String, ResourceLocation> FALLBACKS = Map.of(
            "iron", ResourceLocation.withDefaultNamespace("textures/item/iron_ingot.png"),
            "stone", ResourceLocation.withDefaultNamespace("textures/block/stone.png"),
            "cobalt", ResourceLocation.withDefaultNamespace("textures/item/lapis_lazuli.png"));
    private static final List<ResourceLocation> SHIELD_MASKS = Stream.of(
            "item/defense/travelers/shield/wood_tconstruct_wood",
            "item/defense/travelers/shield/wood_broken_tconstruct_wood",
            "item/defense/plate/shield/core_tconstruct_wood",
            "item/defense/plate/shield/core_broken_tconstruct_wood").map(LinkedEquipmentSprites::id).toList();
    private static volatile Appearance appearance = Appearance.EMPTY;
    private static final Map<ResourceLocation, ResourceLocation> wearableTextures = new HashMap<>();
    private record NativePalette(ResourceLocation source, EquipmentPalette colors) {}
    private record ShieldWood(ResourceLocation texture,int color) {}
    private record WoodPixels(int[] pixels,int stride,int width,int height,int color) {}
    private record Appearance(Map<ResourceLocation, NativePalette> equipment, Map<ResourceLocation, NativePalette> parts,
                              Map<ResourceLocation, ResourceLocation> partMaterials, Map<ResourceLocation,Integer> signColors,
                              Map<ResourceLocation,ShieldWood> shieldWoods) {
        private static final Appearance EMPTY = new Appearance(Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    @SubscribeEvent
    public static void register(RegisterSpriteSourceTypesEvent event) {
        event.register(id("linked_equipment"), TYPE);
    }

    @Override public SpriteSourceType type() { return TYPE; }

    @Override public void run(ResourceManager resources, Output output) {
        var resource = resources.getResource(INDEX).orElse(null);
        if (resource == null) {
            appearance = Appearance.EMPTY;
            return;
        }
        var palettes = new HashMap<ResourceLocation, NativePalette>();
        var equipment = new HashMap<ResourceLocation, NativePalette>();
        var parts = new HashMap<ResourceLocation, NativePalette>();
        var original = new HashMap<String, NativePalette>();
        var byItem = new HashMap<ResourceLocation, Optional<ResourceLocation>>();
        var appliedSources = new HashSet<ResourceLocation>();
        try (var reader = resource.openAsReader()) {
            var config = JsonParser.parseReader(reader).getAsJsonObject();
            var namedPalettes = config.getAsJsonObject("palettes");
            var stock = config.getAsJsonObject("stock_palettes");
            var data = localData(resources);
            var rules = MaterialReload.materialInputRules(data).values();
            var inputs = inputCandidates(resources, rules);
            var textureSources = new HashMap<ResourceLocation, ResourceLocation>();
            rules.stream().filter(MaterialInput::enabled).filter(rule -> rule.textureSource().isPresent())
                    .sorted(Comparator.comparing(MaterialInput::custom).thenComparingInt(MaterialInput::packPriority))
                    .forEach(rule -> textureSources.put(rule.material(),rule.textureSource().orElseThrow()));
            var families = new LinkedHashMap<ResourceLocation, String>();
            rules.stream().filter(MaterialInput::enabled).forEach(rule -> families.putIfAbsent(rule.material(), fallbackFamily(rule)));
            if (stock != null) stock.keySet().forEach(material -> families.putIfAbsent(ResourceLocation.parse(material), "stone"));
            for (var entry : families.entrySet()) {
                var material = entry.getKey();
                var explicit = textureSources.get(material);
                var chosen = explicit == null ? null : palettes.computeIfAbsent(explicit,id -> readPalette(resources,id));
                if (chosen != null) appliedSources.add(material);
                if (chosen == null && namedPalettes != null && stock != null && stock.has(material.toString())) {
                    String name = stock.get(material.toString()).getAsString();
                    chosen = original.computeIfAbsent(name, key -> originalPalette(namedPalettes, key));
                }
                for (var items = inputs.getOrDefault(material, List.of()).iterator(); chosen == null && items.hasNext();) {
                    var itemId = items.next();
                    var sprite = byItem.computeIfAbsent(itemId, id -> Optional.ofNullable(itemTexture(resources, id))).orElse(null);
                    if (sprite != null) chosen = palettes.computeIfAbsent(sprite, id -> readPalette(resources, id));
                }
                if (chosen != null) parts.put(material, chosen);
                if (chosen == null) {
                    var fallback = FALLBACKS.get(entry.getValue());
                    if (fallback != null) chosen = palettes.computeIfAbsent(fallback, id -> readPalette(resources, id));
                }
                if (chosen != null) equipment.put(material, chosen);
            }
            var used = new HashSet<>(equipment.values());
            var partTemplates = new HashSet<>(ids(config, "part_templates").toList());
            for (var template : ids(config, "templates").toList()) {
                addVariants(resources, output, template, used, partTemplates.contains(template));
            }
            var colors = new HashMap<ResourceLocation,Integer>();
            var signColors = resources.getResource(id("forgebound/battlesign_colors.json"));
            if (signColors.isPresent()) try (var colorReader = signColors.get().openAsReader()) {
                JsonParser.parseReader(colorReader).getAsJsonObject().entrySet().forEach(entry ->
                        colors.put(ResourceLocation.parse(entry.getKey()), Integer.parseInt(entry.getValue().getAsString(),16)));
            }
            appliedSources.forEach(colors::remove);
            var shieldWoods = buildShieldWoods(resources,output);
            appearance = new Appearance(Map.copyOf(equipment), Map.copyOf(parts), MaterialReload.authoredPartMaterials(data), Map.copyOf(colors),shieldWoods);
        } catch (IOException | RuntimeException failure) {
            appearance = Appearance.EMPTY;
            Forgebound.LOGGER.warn("Could not load linked equipment appearances", failure);
        }
    }

    static ResourceManager localData(ResourceManager resources) {
        // Borrow the client pack handles so the same local mod/data definitions drive the atlas.
        return new MultiPackResourceManager(PackType.SERVER_DATA, resources.listPacks().toList());
    }

    private static String fallbackFamily(MaterialInput rule) {
        var model = rule.model().map(ResourceLocation::getPath).orElse("");
        return model.contains("metal") ? "iron" : model.contains("crystal") ? "cobalt" : "stone";
    }

    private record Candidate(ResourceLocation item, boolean exact) {}

    static Map<ResourceLocation, List<ResourceLocation>> inputCandidates(ResourceManager resources, Iterable<MaterialInput> rules) {
        var tags = new HashMap<ResourceLocation, Set<ResourceLocation>>();
        var byItem = new LinkedHashMap<ResourceLocation, List<MaterialInput>>();
        for (var rule : rules) {
            var candidates = new LinkedHashSet<>(rule.items());
            for (var tag : rule.tags()) candidates.addAll(tags.computeIfAbsent(tag, key -> taggedItems(resources, key, new HashSet<>())));
            for (var item : candidates) if (rule.acceptsDefaultState(item))
                byItem.computeIfAbsent(item, ignored -> new ArrayList<>()).add(rule);
        }
        var byMaterial = new LinkedHashMap<ResourceLocation, List<Candidate>>();
        byItem.forEach((item, matches) -> {
            var selected = MaterialReload.selectedInputs(matches, item);
            if (selected.isEmpty()) return;
            var material = selected.getFirst().material();
            if (selected.stream().anyMatch(rule -> !rule.material().equals(material))) return;
            boolean exact = selected.stream().anyMatch(rule -> rule.items().contains(item));
            byMaterial.computeIfAbsent(material, ignored -> new ArrayList<>()).add(new Candidate(item, exact));
        });
        var result = new HashMap<ResourceLocation, List<ResourceLocation>>();
        byMaterial.forEach((material, candidates) -> result.put(material, candidates.stream()
                .sorted(Comparator.comparing(Candidate::exact).reversed()).map(Candidate::item).toList()));
        return Map.copyOf(result);
    }

    private static Stream<ResourceLocation> ids(JsonObject config, String field) {
        return config.get(field) instanceof JsonArray entries
                ? entries.asList().stream().map(value -> ResourceLocation.parse(value.getAsString())) : Stream.empty();
    }

    static int signColor(ResourceLocation material) {
        var classic = appearance.signColors().get(material);
        if (classic != null) return classic;
        var palette = appearance.equipment().get(material);
        if (palette == null) return PickaxeLayerModel.fallbackPartColor(material) & 0xFFFFFF;
        return representativeColor(palette.colors()) & 0xFFFFFF;
    }

    private static int representativeColor(EquipmentPalette colors) {
        if (colors == null) return -1;
        int pixel = colors.render(0xFFADADAD);
        return 0xFF000000 | (pixel & 255) << 16 | (pixel & 0xFF00) | (pixel >>> 16 & 255);
    }

    @Nullable
    static ResourceLocation shieldFinishVariant(ResourceLocation mask,ResourceLocation stock) {
        var wood = appearance.shieldWoods().get(stock);
        return wood == null ? null : shieldFinishId(mask,wood.texture());
    }

    static int shieldFinishColor(ResourceLocation stock) {
        var wood = appearance.shieldWoods().get(stock);
        return wood == null ? -1 : wood.color();
    }

    private static ResourceLocation shieldFinishId(ResourceLocation mask,ResourceLocation texture) {
        return id("shield_finish/" + variantId(mask,texture).getPath());
    }

    private static Map<ResourceLocation,ShieldWood> buildShieldWoods(ResourceManager resources,Output output) {
        var masks = new LinkedHashMap<ResourceLocation, net.minecraft.server.packs.resources.Resource>();
        for (var mask : SHIELD_MASKS) resources.getResource(textureFile(mask)).ifPresent(resource -> masks.put(mask,resource));
        if (masks.isEmpty()) return Map.of();

        var stocks = new HashMap<ResourceLocation,ShieldWood>();
        var images = new HashMap<ResourceLocation,WoodPixels>();
        var items = new LinkedHashSet<>(taggedItems(resources,ResourceLocation.withDefaultNamespace("planks"),new HashSet<>()));
        items.addAll(taggedItems(resources,EquipmentFinish.WOODS,new HashSet<>()));
        for (var item : items) {
            var texture = itemTexture(resources,item);
            if (texture == null) continue;
            var wood = images.computeIfAbsent(texture,id -> readWood(resources,id));
            if (wood != null) stocks.put(item,new ShieldWood(texture,wood.color()));
        }
        for (var entry : masks.entrySet()) {
            var mask = entry.getKey();
            try (var stream = entry.getValue().open()) {
                byte[] stencil = stream.readAllBytes();
                images.forEach((texture,wood) -> {
                    var sprite = shieldFinishId(mask,texture);
                    output.add(sprite,ignored -> makeShieldFinish(sprite,stencil,wood));
                });
            } catch (IOException ignored) {
                // The normal shield layer remains available when its cosmetic stencil cannot be read.
            }
        }
        return Map.copyOf(stocks);
    }

    @Nullable
    private static WoodPixels readWood(ResourceManager resources,ResourceLocation texture) {
        var resource = resources.getResource(texture).orElse(null);
        if (resource == null) return null;
        try (var stream = resource.open(); var image = NativeImage.read(stream)) {
            if ((long) image.getWidth() * image.getHeight() > MAX_PALETTE_PIXELS) return null;
            var animation = resource.metadata().getSection(AnimationMetadataSection.SERIALIZER).orElse(AnimationMetadataSection.EMPTY);
            var frame = animation.calculateFrameSize(image.getWidth(),image.getHeight());
            var pixels = image.getPixelsRGBA();
            return new WoodPixels(pixels,image.getWidth(),frame.width(),frame.height(),representativeColor(EquipmentPalette.sample(pixels)));
        } catch (IOException ignored) {
            return null;
        }
    }

    private static SpriteContents makeShieldFinish(ResourceLocation sprite,byte[] stencil,WoodPixels wood) {
        try {
            var image = NativeImage.read(stencil);
            int width = image.getWidth();
            int height = image.getHeight();
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int color = wood.pixels()[(y * wood.height() / height) * wood.stride() + x * wood.width() / width];
                    int opacity = (image.getPixelRGBA(x,y) >>> 24) * (color >>> 24) / 255;
                    image.setPixelRGBA(x,y,opacity << 24 | color & 0xFFFFFF);
                }
            }
            return new SpriteContents(sprite,AnimationMetadataSection.EMPTY.calculateFrameSize(width,height),image,ResourceMetadata.EMPTY);
        } catch (IOException ignored) {
            return null;
        }
    }

    private static NativePalette originalPalette(JsonObject palettes, String name) {
        if (!(palettes.get(name) instanceof JsonObject colors)) return null;
        var stops = new TreeMap<Integer, Integer>();
        colors.entrySet().forEach(row -> stops.put(Integer.parseInt(row.getKey()),
                (int) Long.parseUnsignedLong(row.getValue().getAsString(), 16)));
        return stops.isEmpty() ? null : new NativePalette(id("textures/palettes/" + name + ".png"),
                EquipmentPalette.fromArgb(stops));
    }

    private static Set<ResourceLocation> taggedItems(ResourceManager resources, ResourceLocation tag,
                                                      Set<ResourceLocation> visiting) {
        if (visiting.size() >= 16 || !visiting.add(tag)) return Set.of();
        var values = new LinkedHashSet<String>();
        var file = tag.withPrefix("tags/item/").withSuffix(".json");
        for (var pack : resources.listPacks().toList()) {
            var input = pack.getResource(PackType.SERVER_DATA, file);
            if (input == null) continue;
            try (var reader = new InputStreamReader(input.get(), StandardCharsets.UTF_8)) {
                var json = JsonParser.parseReader(reader).getAsJsonObject();
                if (json.has("replace") && json.get("replace").getAsBoolean()) values.clear();
                if (json.get("values") instanceof JsonArray entries) {
                    for (var entry : entries) {
                        if (entry.isJsonPrimitive()) values.add(entry.getAsString());
                        else if (entry instanceof JsonObject object && object.has("id")) values.add(object.get("id").getAsString());
                    }
                }
            } catch (IOException | com.google.gson.JsonParseException | IllegalStateException ignored) {
                // A cosmetic palette cannot rely on an unreadable local tag.
            }
        }
        var items = new LinkedHashSet<ResourceLocation>();
        for (String value : values) {
            var id = ResourceLocation.tryParse(value.startsWith("#") ? value.substring(1) : value);
            if (id == null) continue;
            if (value.startsWith("#")) items.addAll(taggedItems(resources, id, visiting));
            else items.add(id);
            if (items.size() >= 256) break;
        }
        visiting.remove(tag);
        return items;
    }

    private static void addVariants(ResourceManager resources, Output output, ResourceLocation template,
                                    Set<NativePalette> palettes, boolean neutral) throws IOException {
        var resource = resources.getResource(textureFile(template)).orElse(null);
        if (resource == null) return;
        byte[] pixels;
        try (var stream = resource.open()) { pixels = stream.readAllBytes(); }
        int brightest = 0;
        if (neutral) try (var image = NativeImage.read(pixels)) {
            brightest = EquipmentPalette.brightestVisible(image.getPixelsRGBA());
        }
        int partRange = brightest;
        var metadata = resource.metadata();
        var animation = metadata.getSection(AnimationMetadataSection.SERIALIZER).orElse(AnimationMetadataSection.EMPTY);
        for (var palette : palettes) {
            var variant = variantId(template, palette.source());
            var namespace = palette.source().getNamespace();
            // A dark part can otherwise sample only the common shadow colors of distinct ingot textures.
            IntUnaryOperator recolor = partRange > 0 && partRange < 128
                    && !namespace.equals(Forgebound.MOD_ID) && !namespace.equals(ResourceLocation.DEFAULT_NAMESPACE)
                    ? pixel -> palette.colors().renderDarkPart(pixel, partRange) : palette.colors()::render;
            output.add(variant, loader -> makeSprite(variant, pixels, metadata, animation, recolor));
        }
        if (neutral) {
            var variant = neutralPart(template);
            output.add(variant, loader -> makeSprite(variant, pixels, metadata, animation, EquipmentPalette::grayscale));
        }
    }

    private static SpriteContents makeSprite(ResourceLocation id, byte[] pixels, ResourceMetadata metadata,
                                             AnimationMetadataSection animation, IntUnaryOperator recolor) {
        try {
            var image = NativeImage.read(pixels);
            image.applyToAllPixels(recolor);
            return new SpriteContents(id, animation.calculateFrameSize(image.getWidth(), image.getHeight()), image, metadata);
        } catch (IOException failure) {
            return null;
        }
    }

    static ResourceLocation variant(ResourceLocation template, ResourceLocation material) {
        var palette = appearance.equipment().get(material);
        return palette == null ? null : variantId(template, palette.source());
    }

    static ResourceLocation partVariant(ResourceLocation template, ResourceLocation material) {
        var palette = appearance.parts().get(material);
        return palette == null ? null : variantId(template, palette.source());
    }

    static ResourceLocation partMaterial(ResourceLocation part) {
        if (part == null) return null;
        var material = WorkshopDefaults.materialOf(part);
        return material != null ? material : appearance.partMaterials().get(part);
    }

    static ResourceLocation neutralPart(ResourceLocation template) {
        return id("linked_equipment/neutral/" + template.getNamespace() + '/' + template.getPath());
    }

    private static ResourceLocation variantId(ResourceLocation template, ResourceLocation source) {
        var path = source.getPath();
        return id("linked_equipment/" + template.getPath() + "/" + source.getNamespace() + "/"
                + path.substring("textures/".length(), path.length() - ".png".length()));
    }

    static ResourceLocation wearable(String layer, ResourceLocation material) {
        var palette = appearance.equipment().get(material);
        if (palette == null) return null;
        var template = wearableTemplate(layer);
        var id = variantId(template, palette.source());
        return wearableTextures.computeIfAbsent(id, ignored -> {
            var client = Minecraft.getInstance();
            try {
                var image = wearableImage(client.getResourceManager(), layer, material);
                if (image == null) return null;
                client.getTextureManager().register(id, new DynamicTexture(image));
                return id;
            } catch (IOException failure) {
                return null;
            }
        });
    }

    static NativeImage wearableImage(ResourceManager resources, String layer, ResourceLocation material) throws IOException {
        var palette = appearance.equipment().get(material);
        if (palette == null) return null;
        var source = resources.getResource(textureFile(wearableTemplate(layer))).orElse(null);
        if (source == null) return null;
        try (var stream = source.open()) {
            var image = NativeImage.read(stream);
            image.applyToAllPixels(palette.colors()::render);
            return image;
        }
    }

    private static ResourceLocation wearableTemplate(String layer) {
        return id("tinker_armor/plate/" + layer + "_tconstruct_" + (layer.startsWith("plating_") ? "copper" : "leather"));
    }

    static void clearWearableCache() {
        var textureManager = Minecraft.getInstance().getTextureManager();
        wearableTextures.keySet().forEach(textureManager::release);
        wearableTextures.clear();
    }

    static ResourceLocation itemTexture(ResourceManager resources, ResourceLocation item) {
        var model = item.withPrefix("item/");
        var textures = new HashMap<String, String>();
        var visited = new HashSet<ResourceLocation>();
        while (visited.add(model) && visited.size() <= 8) {
            var next = resources.getResource(model.withPrefix("models/").withSuffix(".json")).orElse(null);
            if (next == null) break;
            try (var reader = next.openAsReader()) {
                var root = JsonParser.parseReader(reader).getAsJsonObject();
                if (root.get("textures") instanceof JsonObject map) {
                    for (var entry : map.entrySet()) {
                        if (entry.getValue().isJsonPrimitive()) textures.putIfAbsent(entry.getKey(), entry.getValue().getAsString());
                    }
                }
                JsonElement parent = root.get("parent");
                if (parent == null || !parent.isJsonPrimitive()) break;
                var parsed = ResourceLocation.tryParse(parent.getAsString());
                if (parsed == null) break;
                model = parsed;
            } catch (IOException | IllegalArgumentException | com.google.gson.JsonParseException invalid) {
                break;
            }
        }
        for (var layer : new String[]{"layer0", "particle", "all"}) {
            String texture = textures.get(layer);
            Set<String> seen = new HashSet<>();
            while (texture != null && texture.startsWith("#") && seen.add(texture)) texture = textures.get(texture.substring(1));
            if (texture == null || texture.startsWith("#")) continue;
            var id = ResourceLocation.tryParse(texture);
            if (id != null && resources.getResource(textureFile(id)).isPresent()) return textureFile(id);
        }
        var direct = textureFile(item.withPrefix("item/"));
        return resources.getResource(direct).isPresent() ? direct : null;
    }

    private static NativePalette readPalette(ResourceManager resources, ResourceLocation id) {
        var path = id.getPath();
        if (!path.startsWith("textures/") || !path.endsWith(".png")) return null;
        var resource = resources.getResource(id).orElse(null);
        if (resource == null) return null;
        try (var stream = resource.open(); var image = NativeImage.read(stream)) {
            var animation = resource.metadata().getSection(AnimationMetadataSection.SERIALIZER).orElse(AnimationMetadataSection.EMPTY);
            var frame = animation.calculateFrameSize(image.getWidth(), image.getHeight());
            if (frame.width() > 512 || frame.height() > 512 || (long) image.getWidth() * image.getHeight() > MAX_PALETTE_PIXELS) return null;
            var palette = EquipmentPalette.sample(image.getPixelsRGBA());
            return palette == null ? null : new NativePalette(id, palette);
        } catch (IOException failure) {
            return null;
        }
    }

    private static ResourceLocation textureFile(ResourceLocation sprite) { return sprite.withPrefix("textures/").withSuffix(".png"); }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, path); }

}
