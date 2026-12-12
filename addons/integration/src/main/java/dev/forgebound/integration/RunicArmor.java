package dev.forgebound.integration;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Shares one paid armor upgrade between the providers' existing infusion and shield systems. */
public final class RunicArmor {
    public static final ResourceLocation UPGRADE = ResourceLocation.fromNamespaceAndPath(Integration.ID,"runic_shielding");
    static final ResourceLocation THAUMCRAFT_CAPACITY = ResourceLocation.fromNamespaceAndPath("thaumcraft","runic_shield_capacity");
    public static final ResourceLocation THAUMCRAFT_HARDENING = ResourceLocation.fromNamespaceAndPath("thaumcraft","runic_hardening");
    public static final ResourceLocation THAUMATURGE_CHARGE = ResourceLocation.fromNamespaceAndPath("thaumaturge","runic_charge");

    private RunicArmor() {}

    static void register() { ForgeboundApi.registerTrait(UPGRADE,new ForgeboundApi.Trait() {}); }

    public static boolean owns(ItemStack stack) {
        var kind = EquipmentContent.gearKind(stack);
        return kind != null && kind.isPlateArmor();
    }

    public static int rank(ItemStack stack) {
        return owns(stack) ? EquipmentContent.installedTraitUpgrade(stack,UPGRADE) : 0;
    }

    public static int capacity(ServerPlayer player,ItemStack stack) {
        return EquipmentContent.isWorkingGear(stack) && player.isAlive() && !player.isSpectator()
                ? capacity(ForgeboundApi.traitLevels(player.serverLevel(),stack).getOrDefault(UPGRADE,0)) : 0;
    }

    static int capacity(long rank) { return Math.clamp(rank,0,Integer.MAX_VALUE); }

    static boolean available() {
        return usesThaumcraftShield() || BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(THAUMATURGE_CHARGE);
    }

    public static boolean usesThaumcraftShield() {
        return BuiltInRegistries.ATTRIBUTE.containsKey(THAUMCRAFT_CAPACITY);
    }

    public static boolean canInfuse(ItemStack stack,int levels) {
        if (levels < 1 || levels > 64) return false;
        var world = Integration.nativeCraftingLevel();
        if (world == null) return EquipmentContent.isWorkingGear(stack);
        if (levels == 1) return EquipmentContent.canApplyExternalUpgrade(world,stack,UPGRADE);
        return !buyLevels(world,stack,levels).isEmpty();
    }

    public static ItemStack infused(ItemStack original,ItemStack nativeOutput,int levels,ResourceLocation nativeComponent) {
        var world = Integration.nativeCraftingLevel();
        if (world == null) return nativeOutput;
        if (levels < 1 || levels > 64) return original.copyWithCount(1);
        var candidate = nativeOutput.copyWithCount(1);
        BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(nativeComponent)
                .ifPresent(type -> preserve(type,original,candidate));
        var committed = buyLevels(world,candidate,levels);
        return committed.isEmpty() ? original.copyWithCount(1) : committed;
    }

    private static ItemStack buyLevels(ServerLevel world,ItemStack from,int levels) {
        var candidate = from;
        for (int step = 0; step < levels; step++) {
            candidate = EquipmentContent.externalUpgradeResult(world,candidate,UPGRADE);
            if (candidate.isEmpty()) return ItemStack.EMPTY;
        }
        return candidate;
    }

    private static <T> void preserve(DataComponentType<T> type,ItemStack original,ItemStack result) {
        var existing = original.get(type);
        if (existing == null) result.remove(type);
        else result.set(type,existing);
    }

}
