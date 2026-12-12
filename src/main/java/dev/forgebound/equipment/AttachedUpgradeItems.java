package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/** Stores a paid upgrade's item in its original serialized form, independent of the installed providers. */
public final class AttachedUpgradeItems {
    static final Codec<Map<ResourceLocation, CompoundTag>> CODEC =
            Codec.unboundedMap(ResourceLocation.CODEC, CompoundTag.CODEC).xmap(Map::copyOf, Map::copyOf);

    private AttachedUpgradeItems() {}

    static boolean contains(ItemStack gear, ResourceLocation upgrade) {
        return entries(gear).containsKey(upgrade);
    }

    static Set<ResourceLocation> upgrades(ItemStack gear) {
        return entries(gear).keySet();
    }

    public static ItemStack get(HolderLookup.Provider registries, ItemStack gear, ResourceLocation upgrade) {
        var tag = entries(gear).get(upgrade);
        return tag == null ? ItemStack.EMPTY : ItemStack.parse(registries, tag).orElse(ItemStack.EMPTY);
    }

    public static ItemStack getActive(ServerLevel level,ItemStack gear,ResourceLocation upgrade) {
        if (!contains(gear,upgrade) || !EquipmentContent.isWorkingGear(gear)) return ItemStack.EMPTY;
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        return TraitUpgrades.activeLevels(rules,gear).containsKey(upgrade) ? get(level.registryAccess(),gear,upgrade) : ItemStack.EMPTY;
    }

    static void store(HolderLookup.Provider registries, ItemStack gear, ResourceLocation upgrade, ItemStack stock) {
        var updated = new TreeMap<>(entries(gear));
        updated.put(upgrade, (CompoundTag) stock.copyWithCount(1).save(registries));
        gear.set(EquipmentContent.UPGRADE_ITEMS.get(), Map.copyOf(updated));
    }

    /** Updates a paid item without changing its identity or replacing a newer stored state. */
    public static boolean replace(HolderLookup.Provider registries, ItemStack gear, ResourceLocation upgrade,
                                  ItemStack expected, ItemStack replacement) {
        if (expected.isEmpty() || replacement.isEmpty() || replacement.getCount()!=1
                || !expected.is(replacement.getItem()) || !ItemStack.matches(expected,get(registries,gear,upgrade))) return false;
        store(registries,gear,upgrade,replacement);
        return true;
    }

    public static void appendNativeTooltip(ItemTooltipEvent event, ResourceLocation upgrade, Predicate<ItemStack> supported) {
        var player=event.getEntity();
        if (player == null) return;
        var gear = event.getItemStack();
        var attachment = player instanceof ServerPlayer server ? getActive(server.serverLevel(),gear,upgrade)
                : synchronizedActive(gear,upgrade) ? get(player.registryAccess(),gear,upgrade) : ItemStack.EMPTY;
        if (!attachment.isEmpty() && supported.test(attachment)) {
            attachment.getItem().appendHoverText(attachment,event.getContext(),event.getToolTip(),event.getFlags());
        }
    }

    static boolean synchronizedActive(ItemStack gear,ResourceLocation upgrade) {
        return EquipmentContent.isWorkingGear(gear) && EquipmentTraitSummary.hasActiveUpgrade(gear,upgrade);
    }

    static List<TooltipComponent> tooltipImages(HolderLookup.Provider registries,ItemStack gear) {
        return upgrades(gear).stream().sorted().filter(upgrade -> synchronizedActive(gear,upgrade))
                .map(upgrade -> get(registries,gear,upgrade)).filter(item -> !item.isEmpty())
                .flatMap(item -> item.getTooltipImage().stream()).toList();
    }

    static void remove(ItemStack gear, ResourceLocation upgrade) {
        var updated = new TreeMap<>(entries(gear));
        updated.remove(upgrade);
        if (updated.isEmpty()) gear.remove(EquipmentContent.UPGRADE_ITEMS.get());
        else gear.set(EquipmentContent.UPGRADE_ITEMS.get(), Map.copyOf(updated));
    }

    private static Map<ResourceLocation, CompoundTag> entries(ItemStack gear) {
        return gear.getOrDefault(EquipmentContent.UPGRADE_ITEMS.get(), Map.of());
    }
}
