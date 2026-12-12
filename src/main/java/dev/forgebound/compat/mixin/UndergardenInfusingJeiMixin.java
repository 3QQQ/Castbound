package dev.forgebound.compat.mixin;

import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.Arrays;

@Pseudo
@Mixin(targets = "quek.undergarden.compat.jei.category.InfusingJEIRecipeCategory", remap = false)
abstract class UndergardenInfusingJeiMixin {
    @ModifyArg(method = "<clinit>", at = @At(value = "INVOKE",
            target = "Lmezz/jei/api/recipe/RecipeType;create(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Class;)Lmezz/jei/api/recipe/RecipeType;"),
            index = 2, require = 0)
    private static Class<?> forgebound$useInfusingInterface(Class<?> type) {
        if (!ModList.get().isLoaded("jei") || !type.getName().equals("quek.undergarden.recipe.InfuserConversionRecipe")) return type;
        // The category already accepts both conversion and item infusions through this interface.
        return Arrays.stream(type.getInterfaces())
                .filter(candidate -> candidate.getName().equals("quek.undergarden.recipe.InfusingRecipe"))
                .findFirst().orElse(type);
    }
}
