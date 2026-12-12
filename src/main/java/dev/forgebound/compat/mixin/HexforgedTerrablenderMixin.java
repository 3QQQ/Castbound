package dev.forgebound.compat.mixin;

import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.veroxuniverse.hexforged_artifices.worldgen.ModTerrablender", remap = false)
abstract class HexforgedTerrablenderMixin {
    @Unique private static boolean forgebound$deferred;
    @Unique private static boolean forgebound$inCommonSetup;

    @Shadow(remap = false)
    public static void register() {
        throw new AssertionError();
    }

    @Inject(method = "register()V", at = @At("HEAD"), cancellable = true, require = 0)
    private static void forgebound$deferRegion(CallbackInfo callback) {
        if (forgebound$inCommonSetup || !forgebound$isVersion("hexforged_artifices", "0.0.2-alpha")
                || !forgebound$isVersion("aeroblender", "1.0.0")) return;
        // AeroBlender's Regions mixin reads TerraBlender's config when Regions is first initialized.
        forgebound$deferred = true;
        callback.cancel();
    }

    @Inject(method = "registerSurfaceRules()V", at = @At("HEAD"), require = 0)
    private static void forgebound$registerRegionDuringCommonSetup(CallbackInfo callback) {
        if (!forgebound$deferred) return;
        forgebound$deferred = false;
        forgebound$inCommonSetup = true;
        register();
    }

    @Unique
    private static boolean forgebound$isVersion(String mod, String version) {
        return ModList.get().getModContainerById(mod)
                .filter(container -> container.getModInfo().getVersion().toString().equals(version)).isPresent();
    }
}
