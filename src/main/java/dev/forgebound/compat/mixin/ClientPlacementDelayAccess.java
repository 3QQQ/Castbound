package dev.forgebound.compat.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Minecraft.class)
public interface ClientPlacementDelayAccess {
    @Accessor("rightClickDelay") int forgebound$placementDelay();
    @Accessor("rightClickDelay") void forgebound$placementDelay(int delay);
}
