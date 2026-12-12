package dev.forgebound.compat.mixin;

import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractFurnaceBlockEntity.class)
public interface MaterialFurnaceAccess {
    @Accessor("cookingProgress") int forgebound$cookingProgress();
    @Accessor("cookingProgress") void forgebound$cookingProgress(int progress);
    @Accessor("cookingTotalTime") int forgebound$cookingTime();
}
