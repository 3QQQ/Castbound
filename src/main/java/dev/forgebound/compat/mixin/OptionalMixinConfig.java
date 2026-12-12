package dev.forgebound.compat.mixin;

import dev.forgebound.compat.BuiltInCompatibilityPacks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.ArrayList;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;

public final class OptionalMixinConfig implements IMixinConfigPlugin {
    private String mixinPackage;

    @Override public void onLoad(String mixinPackage) { this.mixinPackage = mixinPackage; }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) { return true; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override public List<String> getMixins() {
        var mods = FMLLoader.getLoadingModList();
        if (mods == null) return List.of();
        if ("dev.forgebound.integration.mixin".equals(mixinPackage)) {
            var integration = new ArrayList<String>();
            if (mods.getModFileById("thaumcraft") != null) integration.add("ThaumcraftRunicInfusionMixin");
            if (mods.getModFileById("thaumaturge") != null) {
                integration.add("ThaumaturgeGogglesMixin");
                integration.add("ThaumaturgeRunicInfusionMixin");
                integration.add("ThaumaturgeRunicShieldMixin");
            }
            if (mods.getModFileById("malum") != null) integration.add("MalumSoulExposureMixin");
            if (mods.getModFileById("twilightforest") != null) integration.add("TwilightLichSpiritMixin");
            if (mods.getModFileById("embers") != null) integration.add("EmbersArmorGemMixin");
            var botania = mods.getModFileById("botania");
            if (botania != null && mods.getModFileById("pneumaticcraft") != null
                    && Files.isRegularFile(botania.getFile().findResource("velrondevs","botania","api","BotaniaAPI.class"))
                    && !Files.isRegularFile(botania.getFile().findResource("vazkii","botania","api","BotaniaAPI.class"))) {
                integration.add("PneumaticBotaniaApiMixin");
            }
            if (mods.getModFileById("ars_nouveau") != null) integration.add("ArsManaApparatusMixin");
            var dataEnergistics = mods.getModFileById("data_energistics");
            if (dataEnergistics != null && dataEnergistics.getMods().stream().anyMatch(mod ->
                    mod.getModId().equals("data_energistics") && mod.getVersion().toString().equals("3.4.0"))) {
                integration.add("DataRipperBatchMixin");
            }
            var engineering = mods.getModFileById("immersiveengineering");
            if (FMLLoader.getDist() == Dist.CLIENT && engineering != null && engineering.getMods().stream().anyMatch(mod ->
                    mod.getModId().equals("immersiveengineering") && mod.getVersion().toString().equals(BuiltInCompatibilityPacks.IE_VOLTMETER_VERSION))) {
                integration.add("ImmersiveVoltmeterOverlayMixin");
            }
            if (mods.getModFileById("irons_spellbooks") != null) {
                integration.add("IronUpgradeDataMixin");
                integration.add("IronArcaneAnvilMixin");
                integration.add("IronSpellContainerMixin");
                integration.add("IronShrivingMixin");
            }
            return integration;
        }
        var mixins = new ArrayList<String>();
        if (mods.getModFileById("theoneprobe") != null) mixins.add("TheOneProbeEquipmentMixin");
        var magitech = mods.getModFileById("magitech");
        if (magitech != null && magitech.getMods().stream().anyMatch(mod -> mod.getModId().equals("magitech")
                && mod.getVersion().toString().equals("2.4.8"))) {
            mixins.add("MagitechChargedFluoriteMixin");
        }
        if (mods.getModFileById("ftbultimine") != null) mixins.add("FtbUltimineCropHarvestMixin");
        if (mods.getModFileById("hexforged_artifices") != null && mods.getModFileById("aeroblender") != null) {
            mixins.add("HexforgedTerrablenderMixin");
        }
        if (mods.getModFileById("apothic_attributes") != null) {
            mixins.add("ApothicProtectionConfigAccess");
            mixins.add("ApothicProtectionMixin");
        }
        if (mods.getModFileById("apotheosis") != null) {
            mixins.add("ApotheosisLootCategoryMixin");
            mixins.add("ApotheosisProjectileMixin");
        }
        if (mods.getModFileById("malum") != null || mods.getModFileById("actuallyadditions") != null
                || mods.getModFileById("alltheores") != null && mods.getModFileById("immersiveengineering") != null
                || mods.getModFileById("chemica") != null && mods.getModFileById("create") != null) {
            mixins.add("OptionalRecipeDependenciesMixin");
        }
        if (FMLLoader.getDist() == Dist.CLIENT && mods.getModFileById("undergarden") != null && mods.getModFileById("jei") != null) {
            mixins.add("UndergardenInfusingJeiMixin");
        }
        return mixins;
    }

    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (!mixinClassName.equals("dev.forgebound.integration.mixin.PneumaticBotaniaApiMixin")) return;
        var original = "vazkii/botania/api/BotaniaAPI";
        var revived = "velrondevs/botania/api/BotaniaAPI";
        for (var method : targetClass.methods) {
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(original)
                        && (call.name.equals("instance") || call.name.equals("registerPaintableBlock") || call.name.equals("hasSolegnoliaAround"))) {
                    call.owner = revived;
                    call.desc = call.desc.replace(original, revived);
                }
            }
        }
    }
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
