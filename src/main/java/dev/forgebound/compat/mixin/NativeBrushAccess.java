package dev.forgebound.compat.mixin;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BrushItem;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(BrushItem.class)
public interface NativeBrushAccess {
    @Invoker("calculateHitResult")
    HitResult forgebound$brushHit(Player player);
}
