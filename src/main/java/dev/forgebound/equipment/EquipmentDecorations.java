package dev.forgebound.equipment;

import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.compat.recipes.BrowserRecipe;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BannerItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipeInput;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Native decoration components are independent of the fitted material components. */
public final class EquipmentDecorations {
    static final ResourceLocation ARMOR_TRIM = EquipmentContent.id("armor_trim");

    private EquipmentDecorations() {}

    enum Workshop {
        DYE("dyed", "dye", 1),
        TRIM("trim", "trim", 2),
        BANNER("banner", "banner", 1);

        private static final Map<String,Workshop> MODIFIERS = Map.of(DYE.id.toString(),DYE,TRIM.id.toString(),TRIM,BANNER.id.toString(),BANNER);
        private final ResourceLocation id;
        private final String operation;
        private final int inputCount;

        Workshop(String id,String operation,int inputCount) {
            this.id = EquipmentContent.id(id);
            this.operation = operation;
            this.inputCount = inputCount;
        }

        static Workshop byModifier(String modifier) {
            return MODIFIERS.get(modifier);
        }

        ResourceLocation id() { return id; }

        boolean validRecipe(ClassicModifierRecipe recipe) {
            return !recipe.donorPart() && recipe.materials().isEmpty() && (this == DYE ? !recipe.ingredients().isEmpty()
                    : recipe.ingredients().size() == inputCount);
        }

        boolean repeatsIngredient(ClassicModifierRecipe recipe) {
            return this == DYE && recipe.ingredients().size() == 1;
        }

        private boolean supportsKind(ToolKind kind) {
            if (kind == null) return false;
            return switch (this) {
                case DYE -> kind.isPlateArmor() || kind.isShield();
                case TRIM -> kind.isPlateArmor();
                case BANNER -> kind.isShield();
            };
        }

        boolean supports(ToolDefinition definition) {
            return definition != null && supportsKind(definition.kind())
                    && definition.classicModifiers().flatMap(ClassicModifiers.Configuration::traitUpgrades)
                            .map(allowed -> allowed.contains(id)).orElse(true);
        }

        boolean dependsOnItemTags() { return this != BANNER; }

        boolean fits(ItemStack gear) {
            if (!supportsKind(EquipmentContent.gearKind(gear)) || EquippedToolParts.get(gear) == null) return false;
            return switch (this) {
                case DYE -> gear.is(ItemTags.DYEABLE);
                case TRIM -> gear.is(ItemTags.TRIMMABLE_ARMOR);
                case BANNER -> true;
            };
        }

        WorkshopOperation.Status status(MaterialTraits rules,ItemStack gear,ToolDefinition definition) {
            if (!supports(definition) || !fits(gear)) return WorkshopOperation.Status.MODIFIER_UNAVAILABLE;
            var restriction = ToolMaintenance.modifierRestriction(rules,definition.classicModifiers().orElse(null),gear,id.toString());
            return restriction == null ? WorkshopOperation.Status.READY : restriction;
        }

        List<Component> details() {
            return List.of(Component.translatable("recipe.forgebound.decoration.no_slot"),
                    Component.translatable("recipe.forgebound.decoration.workshop_" + operation));
        }

        WorkshopOperation apply(ServerLevel level,ItemStack gear,ToolDefinition definition,List<ItemStack> inputs) {
            var status = status(MaterialReload.traitRules(level.getServer().getResourceManager()),gear,definition);
            if (status != WorkshopOperation.Status.READY) return WorkshopOperation.blocked(status);
            var result = gear.copy();
            switch (this) {
                case DYE -> {
                    var nativeResult = craftingResult(level,gear,inputs);
                    if (nativeResult.getItem() != gear.getItem() || !nativeResult.has(DataComponents.DYED_COLOR))
                        return WorkshopOperation.blocked(WorkshopOperation.Status.MISMATCH);
                    result.set(DataComponents.DYED_COLOR,nativeResult.get(DataComponents.DYED_COLOR));
                }
                case TRIM -> {
                    var trim = trimResult(level,gear,inputs.getFirst(),inputs.getLast());
                    if (!trim.has(DataComponents.TRIM)) trim = trimResult(level,gear,inputs.getLast(),inputs.getFirst());
                    if (trim.getItem() != gear.getItem() || !trim.has(DataComponents.TRIM))
                        return WorkshopOperation.blocked(WorkshopOperation.Status.MISMATCH);
                    result.set(DataComponents.TRIM,trim.get(DataComponents.TRIM));
                }
                case BANNER -> {
                    if (!(inputs.getFirst().getItem() instanceof BannerItem))
                        return WorkshopOperation.blocked(WorkshopOperation.Status.MISMATCH);
                    var blankShield = gear.copy();
                    blankShield.remove(DataComponents.BASE_COLOR);
                    blankShield.remove(DataComponents.BANNER_PATTERNS);
                    var decorated = craftingResult(level,blankShield,inputs);
                    if (decorated.getItem() != gear.getItem() || !hasBanner(decorated))
                        return WorkshopOperation.blocked(WorkshopOperation.Status.MISMATCH);
                    result.set(DataComponents.BASE_COLOR,decorated.get(DataComponents.BASE_COLOR));
                    result.set(DataComponents.BANNER_PATTERNS,decorated.get(DataComponents.BANNER_PATTERNS));
                }
            }
            if (ItemStack.isSameItemSameComponents(gear,result)) return WorkshopOperation.blocked(WorkshopOperation.Status.MODIFIER_COMPLETE);
            if (this == TRIM) EquipmentTraitStats.refresh(level,result);
            return new WorkshopOperation(result,ItemStack.EMPTY,WorkshopOperation.Status.READY);
        }
    }

    public static boolean acceptsBanner(ItemStack stack) {
        var kind = EquipmentContent.gearKind(stack);
        return kind != null && kind.isShield() && EquippedToolParts.get(stack) != null;
    }

    public static boolean hasBanner(ItemStack stack) {
        return acceptsBanner(stack) && stack.has(DataComponents.BASE_COLOR);
    }

    @org.jetbrains.annotations.Nullable
    public static ResourceLocation shieldFinish(ItemStack stack) {
        return EquipmentFinish.SHIELD.applied(stack);
    }

    @org.jetbrains.annotations.Nullable
    public static ResourceLocation armorFinish(ItemStack stack) {
        return EquipmentFinish.ARMOR.applied(stack);
    }

    public static List<BrowserRecipe> examples(ServerLevel level, List<EffectiveAssemblyCatalog.Recipe> assemblies,
                                               Optional<ItemStack> castShield) {
        var samples = new EnumMap<ToolKind,ItemStack>(ToolKind.class);
        for (var assembly : assemblies) {
            var kind = assembly.tool().kind();
            if (kind.isPlateArmor() || kind.isShield()) samples.putIfAbsent(kind,assembly.output());
        }
        castShield.ifPresent(shield -> samples.putIfAbsent(ToolKind.PLATE_SHIELD,shield));
        var result = new ArrayList<BrowserRecipe>();
        samples.forEach((kind,gear) -> {
            addDyeExample(level,result,kind,gear);
            if (kind.isPlateArmor()) {
                var template = Items.SENTRY_ARMOR_TRIM_SMITHING_TEMPLATE.getDefaultInstance();
                var metal = Items.AMETHYST_SHARD.getDefaultInstance();
                var trimmed = trimResult(level,gear,template,metal);
                if (trimmed.getItem() == gear.getItem() && trimmed.has(DataComponents.TRIM)) {
                    EquipmentTraitStats.refresh(level,trimmed);
                    result.add(example(kind,"trim",BrowserRecipe.Station.SMITHING_DECORATION,List.of(template,gear,metal),trimmed));
                }
            } else {
                var banner = Items.BLUE_BANNER.getDefaultInstance();
                var decorated = craftingResult(level,gear,List.of(banner));
                if (decorated.getItem() == gear.getItem() && hasBanner(decorated))
                    result.add(example(kind,"banner",BrowserRecipe.Station.CRAFTING_DECORATION,List.of(gear,banner),decorated));
            }
        });
        return List.copyOf(result);
    }

    private static void addDyeExample(ServerLevel level, List<BrowserRecipe> examples, ToolKind kind, ItemStack gear) {
        var pigment = Items.BLUE_DYE.getDefaultInstance();
        var dyed = craftingResult(level,gear,List.of(pigment));
        if (dyed.getItem() == gear.getItem() && dyed.has(DataComponents.DYED_COLOR))
            examples.add(example(kind,"dye",BrowserRecipe.Station.CRAFTING_DECORATION,List.of(gear,pigment),dyed));
    }

    private static ItemStack craftingResult(ServerLevel level,ItemStack gear,List<ItemStack> payment) {
        var grid = new ArrayList<ItemStack>(9);
        grid.add(gear);
        payment.forEach(stack -> grid.add(stack.copyWithCount(1)));
        int width = Math.min(3,grid.size());
        int height = Math.ceilDiv(grid.size(),width);
        while (grid.size() < width * height) grid.add(ItemStack.EMPTY);
        var input = CraftingInput.of(width,height,grid);
        return level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,level)
                .map(recipe -> recipe.value().assemble(input,level.registryAccess())).orElse(ItemStack.EMPTY);
    }

    private static ItemStack trimResult(ServerLevel level,ItemStack gear,ItemStack template,ItemStack material) {
        var input = new SmithingRecipeInput(template.copyWithCount(1),gear,material.copyWithCount(1));
        return level.getRecipeManager().getRecipeFor(RecipeType.SMITHING,input,level)
                .map(recipe -> recipe.value().assemble(input,level.registryAccess())).orElse(ItemStack.EMPTY);
    }

    private static BrowserRecipe example(ToolKind kind,String operation,BrowserRecipe.Station station,List<ItemStack> inputs,ItemStack result) {
        var id = BrowserRecipe.syntheticId(EquipmentContent.id("decoration/" + operation + "/" + kind.typeId().getPath()));
        var note = kind.isShield() && operation.equals("dye") ? "shield_dye" : operation;
        return new BrowserRecipe(id,station,inputs.stream().map(stack -> BrowserRecipe.Ingredient.items(List.of(stack),false)).toList(),
                List.of(BrowserRecipe.Ingredient.items(List.of(result),false)),0,0,false,
                List.of(Component.translatable("recipe.forgebound.decoration." + note))).withSingleBatchTransfer(true);
    }
}
