package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

enum EquipmentFinish {
    SHIELD("embellishment", "shield_finish"),
    ARMOR("armor_embellishment", "armor_finish");

    static final ResourceLocation WOODS = Forgebound.id("shield_wood_finishes");
    private final ResourceLocation id;
    private final String label;

    EquipmentFinish(String id,String label) {
        this.id = Forgebound.id(id);
        this.label = label;
    }

    ResourceLocation id() { return id; }

    @Nullable
    static EquipmentFinish byModifier(String modifier) {
        for (var finish : values()) if (finish.id.toString().equals(modifier)) return finish;
        return null;
    }

    List<Component> details() { return List.of(Component.translatable("recipe.forgebound." + label)); }

    boolean validRecipe(ClassicModifierRecipe recipe) {
        if (!recipe.materials().isEmpty()) return false;
        return this == SHIELD ? !recipe.donorPart() && recipe.ingredients().size() == 3
                : recipe.donorPart() && !recipe.ingredients().isEmpty() && recipe.ingredients().size() <= 7;
    }

    DataComponentType<ResourceLocation> component() {
        return this == SHIELD ? EquipmentContent.SHIELD_FINISH.get() : EquipmentContent.ARMOR_FINISH.get();
    }
    @Nullable
    static ItemStack matchingWood(ClassicModifierRecipe recipe,List<ItemStack> payment) {
        if (payment.size() != 3) return null;
        var ingredients = recipe.ingredients();
        for (int first = 0; first < payment.size(); first++) {
            var wood = payment.get(first);
            if (!(wood.getItem() instanceof BlockItem) || !ingredients.getFirst().test(wood)) continue;
            for (int last = 0; last < payment.size(); last++) {
                if (last == first) continue;
                var second = payment.get(last);
                if (ItemStack.isSameItemSameComponents(wood,second) && ingredients.getLast().test(second)
                        && ingredients.get(1).test(payment.get(3 - first - last))) return wood;
            }
        }
        return null;
    }

    WorkshopOperation.Status status(MaterialTraits rules,ItemStack stack,@Nullable ToolDefinition definition) {
        if (!supports(definition) || !fits(stack)) return WorkshopOperation.Status.MODIFIER_UNAVAILABLE;
        var restriction = ToolMaintenance.modifierRestriction(rules,definition.classicModifiers().orElse(null),stack,id.toString());
        return restriction == null ? WorkshopOperation.Status.READY : restriction;
    }

    boolean supports(@Nullable ToolDefinition definition) {
        return definition != null && supportsKind(definition.kind())
                && definition.classicModifiers().flatMap(ClassicModifiers.Configuration::traitUpgrades)
                        .map(allowed -> allowed.contains(id)).orElse(true);
    }

    private boolean supportsKind(@Nullable ToolKind kind) {
        return kind != null && (this == SHIELD ? kind.isShield() : kind.isPlateArmor());
    }

    boolean fits(ItemStack stack) {
        return supportsKind(EquipmentContent.gearKind(stack)) && EquippedToolParts.get(stack) != null;
    }

    @Nullable
    ResourceLocation applied(ItemStack stack) { return fits(stack) ? stack.get(component()) : null; }

    WorkshopOperation apply(ServerLevel level,ItemStack base,@Nullable ToolDefinition definition,
                            ClassicModifierRecipe recipe,List<ItemStack> payment) {
        var status = status(MaterialReload.traitRules(level.getServer().getResourceManager()),base,definition);
        if (status != WorkshopOperation.Status.READY) return WorkshopOperation.blocked(status);
        var selected = paymentMaterial(level,base,recipe,payment);
        if (selected == null) return WorkshopOperation.blocked(WorkshopOperation.Status.MISMATCH);
        if (selected.equals(applied(base))) return WorkshopOperation.blocked(WorkshopOperation.Status.MODIFIER_COMPLETE);
        var finished = base.copy();
        finished.set(component(),selected);
        return new WorkshopOperation(finished,ItemStack.EMPTY,WorkshopOperation.Status.READY);
    }

    @Nullable
    private ResourceLocation paymentMaterial(ServerLevel level,ItemStack base,ClassicModifierRecipe recipe,List<ItemStack> payment) {
        if (this == SHIELD) {
            var wood = matchingWood(recipe,payment);
            return wood == null ? null : BuiltInRegistries.ITEM.getKey(wood.getItem());
        }
        var material = armorMaterial(level);
        var different = recipe.donorStack(payment,changedFinish(material,applied(base)));
        if (!different.isEmpty()) return material.apply(different);
        var any = recipe.donorStack(payment,stack -> material.apply(stack) != null);
        return material.apply(any);
    }

    Predicate<ItemStack> differentArmorDonor(ServerLevel level,ItemStack base) {
        return changedFinish(armorMaterial(level),applied(base));
    }

    private static Predicate<ItemStack> changedFinish(Function<ItemStack,ResourceLocation> material,@Nullable ResourceLocation current) {
        return stock -> {
            var candidate = material.apply(stock);
            return candidate != null && !candidate.equals(current);
        };
    }

    private static Function<ItemStack,ResourceLocation> armorMaterial(ServerLevel level) {
        var resources = level.getServer().getResourceManager();
        var armor = armorTools(resources);
        return stack -> {
            var part = ToolPart.fromInput(resources,stack);
            return part != null && isArmorPlate(armor,part.id(),part.definition()) ? part.material() : null;
        };
    }

    static List<ItemStack> armorSamples(ServerLevel level) {
        var resources = level.getServer().getResourceManager();
        var armor = armorTools(resources);
        var catalog = ForgeboundApi.catalog(level);
        var choices = new LinkedHashMap<ResourceLocation,ItemStack>();
        MaterialReload.toolParts(resources).entrySet().stream().sorted(Comparator.comparing(java.util.Map.Entry::getKey))
                .forEach(entry -> {
                    var part = entry.getValue();
                    if (!choices.containsKey(part.material()) && isArmorPlate(armor,entry.getKey(),part))
                        catalog.partStack(entry.getKey()).ifPresent(stack -> choices.put(part.material(),stack));
                });
        return List.copyOf(choices.values());
    }

    private static List<ToolDefinition> armorTools(ResourceManager resources) {
        return MaterialReload.tools(resources).values().stream().filter(tool -> tool.kind().isPlateArmor()).toList();
    }

    private static boolean isArmorPlate(List<ToolDefinition> armor,ResourceLocation id,ToolPartDefinition part) {
        return part.role() == ToolPartDefinition.Role.HEAD && armor.stream().anyMatch(tool -> tool.acceptsPart(id,part,0));
    }

    static void append(ItemStack stack,List<Component> lines) {
        for (var finish : values()) {
            var selected = finish.applied(stack);
            if (selected == null) continue;
            var name = finish == ARMOR ? ToolPart.materialName(selected)
                    : BuiltInRegistries.ITEM.getOptional(selected).map(item -> item.getDefaultInstance().getHoverName())
                            .orElseGet(() -> Component.literal(selected.toString()));
            lines.add(Component.translatable("tooltip.forgebound." + finish.label,name));
        }
    }
}
