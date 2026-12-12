package dev.forgebound.equipment;

import com.google.gson.JsonParseException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.equipment.ToolPartDefinition.Role;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.DyedItemColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.RenderTypeGroup;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.geometry.IGeometryBakingContext;
import net.neoforged.neoforge.client.model.geometry.IGeometryLoader;
import net.neoforged.neoforge.client.model.geometry.IUnbakedGeometry;
import net.neoforged.neoforge.client.model.geometry.UnbakedGeometryHelper;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
record PickaxeLayerModel(Layer handle, Layer head, Optional<Layer> binding, Optional<Layer> brokenHead,
                         Optional<Layer> brokenHandle, Optional<Layer> accessory, Optional<Layer> extra,
                         Map<String, ResourceLocation> modifierTextures, List<DrawFrame> rangedFrames)
        implements IUnbakedGeometry<PickaxeLayerModel> {
    private static final List<String> MODIFIER_LAYER_ORDER =
            List.of("diamond", "redstone", "quartz", "moss", "luck", "autosmelt", "flux", "emerald", "reinforced", "silky",
                    "knockback", "fiery", "necrotic", "beheading", "smite", "arthropods");
    private static final int EQUIPMENT_DYE_TINT = 33;
    private static final Codec<PickaxeLayerModel> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Layer.CODEC.fieldOf("handle").forGetter(PickaxeLayerModel::handle),
            Layer.CODEC.fieldOf("head").forGetter(PickaxeLayerModel::head),
            Layer.CODEC.optionalFieldOf("binding").forGetter(PickaxeLayerModel::binding),
            Layer.CODEC.optionalFieldOf("broken_head").forGetter(PickaxeLayerModel::brokenHead),
            Layer.CODEC.optionalFieldOf("broken_handle").forGetter(PickaxeLayerModel::brokenHandle),
            Layer.CODEC.optionalFieldOf("accessory").forGetter(PickaxeLayerModel::accessory),
            Layer.CODEC.optionalFieldOf("extra").forGetter(PickaxeLayerModel::extra),
            Codec.unboundedMap(Codec.STRING, ResourceLocation.CODEC)
                    .optionalFieldOf("modifier_textures", Map.of()).forGetter(PickaxeLayerModel::modifierTextures),
            DrawFrame.CODEC.listOf().optionalFieldOf("ranged_frames", List.of()).forGetter(PickaxeLayerModel::rangedFrames)
    ).apply(instance, PickaxeLayerModel::new));

    @SubscribeEvent
    public static void registerLoader(ModelEvent.RegisterGeometryLoaders event) {
        IGeometryLoader<PickaxeLayerModel> loader =
                (json, context) -> CODEC.parse(JsonOps.INSTANCE, json).getOrThrow(JsonParseException::new);
        event.register(ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "pickaxe_layers"), loader);
        event.register(ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "tool_layers"), loader);
        IGeometryLoader<SharedToolModel> shared = (json, context) -> new SharedToolModel(EquipmentContent.id("item/modular_pickaxe"));
        event.register(ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "shared_pickaxe"), shared);
        IGeometryLoader<SharedToolModel> sharedTool = (json, context) -> new SharedToolModel(ResourceLocation.CODEC
                .fieldOf("base_model").codec().parse(JsonOps.INSTANCE, json).getOrThrow(JsonParseException::new));
        event.register(EquipmentContent.id("shared_tool"), sharedTool);
        IGeometryLoader<PartIcon> partIcon = (json, context) -> new PartIcon(PartIcon.CODEC
                .parse(JsonOps.INSTANCE, json).getOrThrow(JsonParseException::new));
        event.register(EquipmentContent.id("part_icon"), partIcon);
        IGeometryLoader<EquipmentIcon> equipmentIcon = (json, context) -> new EquipmentIcon(EquipmentIconLayers.CODEC
                .parse(JsonOps.INSTANCE, json).getOrThrow(JsonParseException::new));
        event.register(EquipmentContent.id("equipment_icon"), equipmentIcon);
    }

    @SubscribeEvent
    public static void registerPartColors(RegisterColorHandlersEvent.Item event) {
        var carriers = Arrays.stream(Role.values()).map(EquipmentContent::partCarrier)
                .toArray(DataToolPartItem[]::new);
        event.register((stack, tint) -> {
            if (tint != PartIcon.MATERIAL_TINT) return -1;
            var material = LinkedEquipmentSprites.partMaterial(EquipmentContent.partId(stack));
            return material == null ? -1 : fallbackPartColor(material);
        }, carriers);
        var dyedEquipment = Arrays.stream(ToolKind.values()).filter(kind -> kind.isPlateArmor() || kind.isShield())
                .map(kind -> EquipmentContent.createTool(kind.typeId(),kind).getItem())
                .toArray(net.minecraft.world.item.Item[]::new);
        event.register((stack, tint) -> tint == EQUIPMENT_DYE_TINT ? DyedItemColor.getOrDefault(stack,-1) : -1,dyedEquipment);
        event.register((stack,tint) -> tint == 0 ? 0xFFFFDEA0 : -1,EquipmentContent.NETHER_STAR_FRAGMENT.get());
    }

    static int fallbackPartColor(ResourceLocation material) {
        int color = material.toString().hashCode() * 0x9E3779B9;
        float hue = (color >>> 22) / 1024.0F;
        float saturation = 0.28F + ((color >>> 17) & 31) / 128.0F;
        float value = 0.62F + ((color >>> 12) & 31) / 100.0F;
        return 0xFF000000 | Mth.hsvToRgb(hue, saturation, value);
    }

    static ResourceLocation partTemplate(ResourceLocation part, Map<ResourceLocation, ResourceLocation> sprites, ResourceLocation defaultSprite) {
        var exact = sprites.get(part);
        return exact != null ? exact : sprites.getOrDefault(WorkshopDefaults.iconOf(part), defaultSprite);
    }

    private record PartIcon(Map<ResourceLocation, ResourceLocation> parts) implements IUnbakedGeometry<PartIcon> {
        private static final int MATERIAL_TINT = 1;
        private static final Codec<Map<ResourceLocation, ResourceLocation>> CODEC =
                Codec.unboundedMap(ResourceLocation.CODEC, ResourceLocation.CODEC).fieldOf("parts").codec();

        @Override
        public BakedModel bake(IGeometryBakingContext context, ModelBaker baker, Function<Material, TextureAtlasSprite> sprites,
                               ModelState state, ItemOverrides overrides) {
            var variants = new HashMap<ResourceLocation, BakedModel>();
            var linked = new HashMap<ResourceLocation, BakedModel>();
            var selection = new HashMap<>(parts);
            var explicit = dev.forgebound.api.v1.ForgeboundApi.partSprites();
            selection.putAll(explicit);
            var stockTemplates = new HashMap<ResourceLocation, ResourceLocation>();
            parts.forEach((part, template) -> {
                var material = LinkedEquipmentSprites.partMaterial(part);
                if (material != null && !material.getPath().startsWith("stock/")) stockTemplates.put(template, material);
            });
            selection.forEach((part, texture) -> {
                var sprite = sprites.apply(new Material(InventoryMenu.BLOCK_ATLAS, texture));
                if (!sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation())) {
                    variants.put(part, icon(context, sprite, state, ItemOverrides.EMPTY));
                }
            });
            var particle = context.getMaterial("particle");
            var particleSprite = sprites.apply(particle);
            return icon(context, particleSprite, state, new ItemOverrides() {
                @Override
                public BakedModel resolve(BakedModel original, ItemStack stack, @Nullable ClientLevel level,
                                          @Nullable LivingEntity entity, int seed) {
                    var id = stack.getOrDefault(EquipmentContent.PART_DEFINITION.get(), stack.get(EquipmentContent.TOOL_DEFINITION.get()));
                    if (id == null) return original;
                    var exact = variants.get(id);
                    var material = LinkedEquipmentSprites.partMaterial(id);
                    var authored = selection.get(id);
                    boolean borrowed = material != null && material.getPath().startsWith("stock/")
                            && stockTemplates.containsKey(authored) && !explicit.containsKey(id);
                    if (exact != null && !borrowed) return exact;
                    var base = WorkshopDefaults.iconOf(id);
                    var template = partTemplate(id, selection, particle.texture());
                    if (material == null) return variants.getOrDefault(base, original);
                    var variant = LinkedEquipmentSprites.partVariant(template, material);
                    var textured = iconFor(variant, 0);
                    if (textured != null) return textured;
                    var neutral = iconFor(LinkedEquipmentSprites.neutralPart(template), MATERIAL_TINT);
                    return neutral != null ? neutral : variants.getOrDefault(base, original);
                }

                private BakedModel iconFor(@Nullable ResourceLocation texture, int tint) {
                    if (texture == null) return null;
                    return linked.computeIfAbsent(texture, key -> {
                        var sprite = sprites.apply(new Material(InventoryMenu.BLOCK_ATLAS, key));
                        return sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation()) ? null
                                : icon(context, sprite, state, ItemOverrides.EMPTY, tint);
                    });
                }
            });
        }

        private static BakedModel icon(IGeometryBakingContext context, TextureAtlasSprite sprite,
                                       ModelState state, ItemOverrides overrides) {
            return icon(context, sprite, state, overrides, 0);
        }

        private static BakedModel icon(IGeometryBakingContext context, TextureAtlasSprite sprite,
                                       ModelState state, ItemOverrides overrides, int tint) {
            return buildIcon(context, overrides, bakeLayer(sprite,state,1,tint), List.of());
        }
    }

    private record EquipmentIcon(EquipmentIconLayers layers) implements IUnbakedGeometry<EquipmentIcon> {
        @Override
        public BakedModel bake(IGeometryBakingContext context, ModelBaker baker, Function<Material, TextureAtlasSprite> sprites,
                               ModelState modelState, ItemOverrides overrides) {
            var state = UnbakedGeometryHelper.composeRootTransformIntoModelState(modelState,context.getRootTransform());
            var base = bakeLayer(sprites.apply(context.getMaterial("layer0")),state,1);
            var visuals = new HashMap<ResourceLocation,Visual>();
            for (var layer : layers.layers()) {
                var texture = layer.texture();
                var sprite = sprites.apply(new Material(InventoryMenu.BLOCK_ATLAS,texture));
                if (!sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation())) {
                    visuals.computeIfAbsent(texture,id -> bakeLayer(sprite,state,1.25F+visuals.size()*.125F));
                }
            }
            var variants = com.google.common.cache.CacheBuilder.newBuilder().maximumSize(128)
                    .<List<Visual>,BakedModel>build();
            return buildIcon(context,new ItemOverrides() {
                @Override
                public BakedModel resolve(BakedModel original, ItemStack stack, @Nullable ClientLevel level,
                                          @Nullable LivingEntity entity, int seed) {
                    var override = overrides.resolve(original,stack,level,entity,seed);
                    if (override != null && override != original) return override;
                    var visible = layers.activeTextures(stack).stream().map(visuals::get).filter(java.util.Objects::nonNull).toList();
                    return visible.isEmpty() ? original : variants.asMap().computeIfAbsent(visible, key ->
                            buildIcon(context,ItemOverrides.EMPTY,base,key));
                }
            },base,List.of());
        }
    }

    // ItemModelGenerator copies only the child's own geometry when baking generated item models.
    // Delegate to the full shared model, including resource-pack overrides.
    private record SharedToolModel(ResourceLocation base) implements IUnbakedGeometry<SharedToolModel> {
        @Override
        public void resolveParents(Function<ResourceLocation, UnbakedModel> models, IGeometryBakingContext context) {
            models.apply(base).resolveParents(models);
        }

        @Override
        public BakedModel bake(IGeometryBakingContext context, ModelBaker baker,
                               Function<Material, TextureAtlasSprite> sprites, ModelState state, ItemOverrides overrides) {
            return baker.bake(base, state, sprites);
        }
    }

    @Override
    public BakedModel bake(IGeometryBakingContext context, ModelBaker baker,
                           Function<Material, TextureAtlasSprite> sprites, ModelState modelState, ItemOverrides overrides) {
        var state = UnbakedGeometryHelper.composeRootTransformIntoModelState(modelState, context.getRootTransform());
        var unassembled = sprites.apply(context.getMaterial("particle"));
        // Tinkers' Construct 1 draws handle, head, then binding. Extrude outer layers slightly
        // farther on both faces to preserve that order at overlapping pixels in 3D.
        var handles = handle.bake(sprites, state, 1.0F);
        var brokenHandles = brokenHandle.map(layer -> layer.bake(sprites, state, 1.0F)).orElse(handles);
        var heads = head.bake(sprites, state, 1.25F);
        var brokenHeads = brokenHead.map(layer -> layer.bake(sprites, state, 1.25F)).orElse(heads);
        var bindings = binding.map(layer -> layer.bake(sprites, state, 1.5F));
        var accessories = accessory.map(layer -> layer.bake(sprites, state, 1.5F));
        var extraLayers = extra.map(layer -> layer.bake(sprites, state, 1.75F));
        var frames = rangedFrames.stream().map(frame -> frame.bake(sprites, state)).toList();
        var modifiers = new HashMap<String, Visual>();
        for (int index = 0; index < MODIFIER_LAYER_ORDER.size(); index++) {
            String id = MODIFIER_LAYER_ORDER.get(index);
            var texture = modifierTextures.get(id);
            if (texture != null) {
                var sprite = sprites.apply(new Material(InventoryMenu.BLOCK_ATLAS, texture));
                if (!sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation())) {
                    modifiers.put(id, bakeLayer(sprite, state, 2.0F + index * 0.125F));
                }
            }
        }

        // Like Tinkers' Construct's ToolModel, pick a baked variant from the stack on render.
        // The key only contains configured visuals and the whole cache is replaced on resource reload.
        var variants = new ConcurrentHashMap<Appearance, BakedModel>();
        var dyedLayers = new ConcurrentHashMap<Visual,Visual>();
        var trimmedLayers = new ConcurrentHashMap<ResourceLocation,Visual>();
        var bannerModels = new ConcurrentHashMap<BakedModel,BakedModel>();
        var stackOverrides = new ItemOverrides() {
            @Override
            public BakedModel resolve(BakedModel original, ItemStack stack, @Nullable ClientLevel level,
                                      @Nullable LivingEntity entity, int seed) {
                InstalledParts parts = InstalledParts.read(stack);
                if (parts == null) {
                    return original;
                }
                var override = overrides.resolve(original, stack, level, entity, seed);
                if (override != null && override != original) {
                    return override.getOverrides().resolve(override, stack, level, entity, seed);
                }
                if (EquipmentDecorations.hasBanner(stack)) {
                    return bannerModels.computeIfAbsent(original,model -> new BakedModelWrapper<>(model) {
                        @Override public boolean isCustomRenderer() { return true; }
                    });
                }
                var kind = parts.kind();
                boolean broken = PickaxeCondition.get(stack).broken();
                int drawFrame = broken ? 0 : drawFrame(stack, entity, frames.size());
                var frame = drawFrame == 0 ? null : frames.get(drawFrame - 1);
                var displayedBinding = frame == null ? bindings : frame.binding();
                // The crossbow string occupies the accessory layer. Drop the string when it snaps.
                var displayedAccessory = broken && kind == ToolKind.CROSSBOW ? Optional.<BakedLayer>empty()
                        : frame == null ? accessories : frame.accessory();
                var displayedExtra = frame == null ? extraLayers : frame.extra();
                List<Visual> extras = new ArrayList<>();
                if (kind.isPlateArmor()) {
                    var trimTexture = trimTexture(stack,kind);
                    if (trimTexture != null) {
                        var overlay = trimmedLayers.computeIfAbsent(trimTexture,texture -> {
                            var sprite = sprites.apply(new Material(InventoryMenu.BLOCK_ATLAS,texture));
                            return sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation())
                                    ? null : bakeLayer(sprite,state,1.375F);
                        });
                        if (overlay != null) extras.add(overlay);
                    }
                }
                if (parts.slots().size() == 3) displayedBinding.ifPresent(layer -> extras.add(layer.get(parts.part(2))));
                if (parts.slots().size() == 4) {
                    displayedAccessory.ifPresent(layer -> extras.add(layer.get(parts.part(2))));
                    displayedExtra.ifPresent(layer -> extras.add(layer.get(parts.part(3))));
                }
                var progress = ClassicModifiers.get(stack);
                addModifierLayer(extras, modifiers, "diamond", stack.has(EquipmentContent.DIAMOND_UPGRADE.get()));
                addModifierLayer(extras, modifiers, "redstone", progress.redstone() > 0);
                addModifierLayer(extras, modifiers, "quartz", progress.quartz() > 0);
                addModifierLayer(extras, modifiers, "moss", progress.moss() > 0);
                addModifierLayer(extras, modifiers, "luck", progress.luck().units() > 0);
                addModifierLayer(extras, modifiers, "autosmelt", progress.autosmelt());
                addModifierLayer(extras, modifiers, "flux", FluxUpgrade.hasBattery(stack));
                var classic = ClassicExtras.get(stack);
                addModifierLayer(extras, modifiers, "emerald", classic.emerald());
                addModifierLayer(extras, modifiers, "reinforced", classic.reinforced() > 0);
                addModifierLayer(extras, modifiers, "silky", classic.silky());
                var combat = ClassicCombatModifiers.get(stack);
                for (var modifier : ClassicCombatModifiers.Kind.values()) {
                    addModifierLayer(extras, modifiers, modifier.id(), combat.units(modifier) > 0);
                }
                var handleArt = (frame != null ? frame.handle() : broken ? brokenHandles : handles).get(parts.part(1));
                var headLayer = frame != null ? frame.head() : broken ? brokenHeads : heads;
                var headArt = headLayer.get(parts.part(0));
                var armorFinish = EquipmentDecorations.armorFinish(stack);
                if (armorFinish != null) headArt = headLayer.get(armorFinish,headArt);
                var finish = EquipmentDecorations.shieldFinish(stack);
                if (finish != null) headArt = headLayer.getFinish(finish,headArt);
                if (stack.has(DataComponents.DYED_COLOR)) {
                    if (kind.isShield()) headArt = dyedLayers.computeIfAbsent(headArt,PickaxeLayerModel::tintMaterial);
                    if (kind.isPlateArmor() || kind == ToolKind.TRAVELERS_SHIELD) {
                        handleArt = dyedLayers.computeIfAbsent(handleArt,PickaxeLayerModel::tintMaterial);
                    }
                }
                var appearance = new Appearance(handleArt,headArt,List.copyOf(extras));
                return variants.computeIfAbsent(appearance, key -> {
                    var model = builder(context, key.head().sprite(), ItemOverrides.EMPTY);
                    key.handle().quads().forEach(model::addUnculledFace);
                    key.head().quads().forEach(model::addUnculledFace);
                    key.extras().forEach(layer -> layer.quads().forEach(model::addUnculledFace));
                    return model.build(RenderTypeGroup.EMPTY);
                });
            }
        };
        var model = builder(context, unassembled, stackOverrides);
        bakeLayer(unassembled, state, 1.0F).quads().forEach(model::addUnculledFace);
        return model.build(RenderTypeGroup.EMPTY);
    }

    private static Visual tintMaterial(Visual base) {
        var faces = base.quads().stream().map(quad -> new BakedQuad(quad.getVertices(),EQUIPMENT_DYE_TINT,
                quad.getDirection(),quad.getSprite(),quad.isShade(),quad.hasAmbientOcclusion())).toList();
        return new Visual(base.sprite(),faces);
    }

    @Nullable
    private static ResourceLocation trimTexture(ItemStack stack,ToolKind kind) {
        var trim = stack.get(DataComponents.TRIM);
        if (trim == null) return null;
        var shape = DefenseContent.armorType(kind).getName();
        return ResourceLocation.withDefaultNamespace("trims/items/" + shape + "_trim_" + trim.material().value().assetName());
    }

    private static int drawFrame(ItemStack stack, @Nullable LivingEntity holder, int frames) {
        if (frames == 0) return 0;
        var stats = RangedStats.effective(stack);
        if (stats == null || stats.drawTicks() == 0) return 0;
        if (!stack.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).isEmpty()) return frames;
        int elapsed = 0;
        var windup = stack.get(EquipmentContent.RANGED_WINDUP.get());
        int drawTicks = stats.drawTicks(stack, holder);
        if (windup != null) {
            drawTicks = stack.getOrDefault(EquipmentContent.RANGED_WINDUP_TOTAL.get(),drawTicks);
            elapsed = drawTicks - windup;
        } else if (holder != null && holder.getUseItem() == stack) elapsed = holder.getTicksUsingItem();
        return Math.clamp((int) Math.ceil((double) elapsed * frames / drawTicks), 0, frames);
    }

    record DrawFrame(Layer head, Layer handle, Optional<Layer> binding, Optional<Layer> accessory, Optional<Layer> extra) {
        static final Codec<DrawFrame> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Layer.CODEC.fieldOf("head").forGetter(DrawFrame::head),
                Layer.CODEC.fieldOf("handle").forGetter(DrawFrame::handle),
                Layer.CODEC.optionalFieldOf("binding").forGetter(DrawFrame::binding),
                Layer.CODEC.optionalFieldOf("accessory").forGetter(DrawFrame::accessory),
                Layer.CODEC.optionalFieldOf("extra").forGetter(DrawFrame::extra)
        ).apply(instance, DrawFrame::new));

        BakedFrame bake(Function<Material, TextureAtlasSprite> sprites, ModelState state) {
            return new BakedFrame(head.bake(sprites, state, 1.25F), handle.bake(sprites, state, 1.0F),
                    binding.map(layer -> layer.bake(sprites, state, 1.5F)),
                    accessory.map(layer -> layer.bake(sprites, state, 1.5F)),
                    extra.map(layer -> layer.bake(sprites, state, 1.75F)));
        }
    }

    private record BakedFrame(BakedLayer head, BakedLayer handle, Optional<BakedLayer> binding,
                              Optional<BakedLayer> accessory, Optional<BakedLayer> extra) {}

    private static void addModifierLayer(List<Visual> layers, Map<String, Visual> textures, String id, boolean present) {
        Visual visual = textures.get(id);
        if (present && visual != null) {
            layers.add(visual);
        }
    }

    private static SimpleBakedModel.Builder builder(IGeometryBakingContext context, TextureAtlasSprite particle,
                                                    ItemOverrides overrides) {
        return new SimpleBakedModel.Builder(false, context.useBlockLight(), false, context.getTransforms(), overrides)
                .particle(particle).item();
    }

    private static BakedModel buildIcon(IGeometryBakingContext context,ItemOverrides overrides,Visual base,List<Visual> layers) {
        var model = builder(context,base.sprite(),overrides);
        base.quads().forEach(model::addUnculledFace);
        for (var layer : layers) layer.quads().forEach(model::addUnculledFace);
        return model.build(RenderTypeGroup.EMPTY);
    }

    private static Visual bakeLayer(TextureAtlasSprite sprite, ModelState state, float depth) {
        return bakeLayer(sprite, state, depth, 0);
    }

    private static Visual bakeLayer(TextureAtlasSprite sprite, ModelState state, float depth, int tint) {
        var elements = UnbakedGeometryHelper.createUnbakedItemElements(tint, sprite);
        elements.forEach(element -> {
            element.from.z = 8 + (element.from.z - 8) * depth;
            element.to.z = 8 + (element.to.z - 8) * depth;
        });
        return new Visual(sprite, UnbakedGeometryHelper.bakeElements(elements, material -> sprite, state));
    }

    private record Visual(TextureAtlasSprite sprite, List<BakedQuad> quads) {}

    private record Appearance(Visual handle, Visual head, List<Visual> extras) {}

    record Layer(ResourceLocation fallback, Map<ResourceLocation, ResourceLocation> materials,
                 Map<ResourceLocation, Emissive> emissive) {
        private static final Codec<Layer> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("fallback").forGetter(Layer::fallback),
                Codec.unboundedMap(ResourceLocation.CODEC, ResourceLocation.CODEC)
                        .optionalFieldOf("materials", Map.of()).forGetter(Layer::materials),
                Codec.unboundedMap(ResourceLocation.CODEC, Emissive.CODEC)
                        .optionalFieldOf("emissive", Map.of()).forGetter(Layer::emissive)
        ).apply(instance, Layer::new));

        private BakedLayer bake(Function<Material, TextureAtlasSprite> sprites, ModelState state, float depth) {
            Map<ResourceLocation, Visual> byTexture = new HashMap<>();
            Function<ResourceLocation, Visual> getVisual = texture -> byTexture.computeIfAbsent(texture, id ->
                    bakeLayer(sprites.apply(new Material(InventoryMenu.BLOCK_ATLAS, id)), state, depth));
            Visual defaultVisual = getVisual.apply(fallback);
            Function<ResourceLocation, Visual> linked = material -> {
                var variant = LinkedEquipmentSprites.variant(fallback, material);
                if (variant == null) return null;
                var visual = getVisual.apply(variant);
                return visual.sprite().contents().name().equals(MissingTextureAtlasSprite.getLocation()) ? null : visual;
            };
            Function<ResourceLocation, Visual> finish = stock -> {
                var variant = LinkedEquipmentSprites.shieldFinishVariant(fallback,stock);
                if (variant == null) return null;
                var visual = getVisual.apply(variant);
                return visual.sprite().contents().name().equals(MissingTextureAtlasSprite.getLocation()) ? null : visual;
            };
            Map<ResourceLocation, Visual> byMaterial = new HashMap<>();
            materials.forEach((material, texture) -> {
                Visual visual = getVisual.apply(texture);
                if (!visual.sprite().contents().name().equals(MissingTextureAtlasSprite.getLocation())) {
                    byMaterial.put(material, visual);
                }
            });
            emissive.forEach((material, overlay) -> {
                var sprite = sprites.apply(new Material(InventoryMenu.BLOCK_ATLAS, overlay.texture()));
                if (!sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation())) {
                    // Keep the mask on top of this part and below the next part's face.
                    var glow = bakeLayer(sprite, state, depth + 0.0625F);
                    QuadTransformers.settingEmissivity(overlay.light()).processInPlace(glow.quads());
                    var base = byMaterial.containsKey(material) ? byMaterial.get(material) : linked.apply(material);
                    var quads = new ArrayList<>(base.quads());
                    quads.addAll(glow.quads());
                    byMaterial.put(material, new Visual(base.sprite(), List.copyOf(quads)));
                }
            });
            return new BakedLayer(defaultVisual, byMaterial, linked, finish);
        }
    }

    private record Emissive(ResourceLocation texture, int light) {
        private static final Codec<Emissive> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("texture").forGetter(Emissive::texture),
                Codec.intRange(0, 15).fieldOf("light").forGetter(Emissive::light)
        ).apply(instance, Emissive::new));
    }

    private record BakedLayer(Visual fallback, Map<ResourceLocation, Visual> materials, Function<ResourceLocation, Visual> linked,
                              Function<ResourceLocation, Visual> finish) {
        private Visual get(@Nullable ToolPart part) {
            return part == null ? fallback : get(part.material(),fallback);
        }

        private Visual get(ResourceLocation material,Visual original) {
            var direct = materials.get(material);
            if (direct != null) return direct;
            var generated = linked.apply(material);
            return generated == null ? original : generated;
        }

        private Visual getFinish(ResourceLocation stock,Visual original) {
            var replacement = finish.apply(stock);
            return replacement == null ? original : replacement;
        }
    }
}
