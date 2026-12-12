package dev.forgebound.integration.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Lets the optional mixin plugin link PneumaticCraft's own Botania callbacks to the relocated API. */
@Pseudo
@Mixin(targets = {
        "me.desht.pneumaticcraft.common.thirdparty.botania.PlasticBrickDyeHandler",
        "me.desht.pneumaticcraft.common.thirdparty.botania.SolegnoliaHandler"
}, remap = false)
abstract class PneumaticBotaniaApiMixin {}
