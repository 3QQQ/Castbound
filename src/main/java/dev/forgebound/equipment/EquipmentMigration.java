package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.IntStream;

/** Runs supported equipment upgrades when a saved stack enters a live server inventory. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class EquipmentMigration {
    private static final int MAX_DEPTH = 16;

    private EquipmentMigration() {}

    static boolean refresh(ServerLevel level, ItemStack stack) { return refresh(level,stack,0,false); }

    static boolean refreshProjectile(ServerLevel level, ItemStack stack) { return refresh(level,stack,0,true); }

    static void inventoryTick(Level level, Entity holder, ItemStack stack) {
        if (level instanceof ServerLevel server && refresh(server, stack) && holder instanceof ServerPlayer player) {
            player.getInventory().setChanged();
        }
    }

    private static boolean refresh(ServerLevel level, ItemStack stack, int depth, boolean preserveRoundStats) {
        if (stack.isEmpty()) return false;
        boolean changed = false;
        var equipped = EquippedToolParts.get(stack);
        if (equipped != null) {
            var resources = level.getServer().getResourceManager();
            var kind = EquipmentContent.gearKind(stack);
            changed = ToolPart.backfill(resources, stack, equipped, kind);
            changed |= EquipmentTraitStats.refresh(level,stack);
            if (!preserveRoundStats || kind == null || !kind.hasReserve()) changed |= EquipmentStatMigration.update(level,stack);
            changed |= ClassicWearTraits.refresh(level, stack);
        } else if (stack.getItem() instanceof TravelerArmorItem) {
            changed |= EquipmentTraitStats.refresh(level, stack);
        }
        if (depth < MAX_DEPTH) {
            changed |= children(level, stack, DataComponents.CHARGED_PROJECTILES, ChargedProjectiles::getItems, ChargedProjectiles::of, depth);
            changed |= children(level, stack, DataComponents.BUNDLE_CONTENTS,
                    bundle -> bundle.itemCopyStream().toList(), BundleContents::new, depth);
            changed |= children(level, stack, DataComponents.CONTAINER,
                    contents -> IntStream.range(0, contents.getSlots()).mapToObj(contents::getStackInSlot).toList(),
                    ItemContainerContents::fromItems, depth);
            changed |= children(level, stack, EquipmentContent.STORED_ITEMS.get(),
                    contents -> IntStream.range(0, contents.getSlots()).mapToObj(contents::getStackInSlot).toList(),
                    ItemContainerContents::fromItems, depth);
        }
        return changed;
    }

    private static <T> boolean children(ServerLevel level, ItemStack stack, DataComponentType<T> component,
                                       Function<T, List<ItemStack>> read, Function<List<ItemStack>, T> write, int depth) {
        var original = stack.get(component);
        if (original == null) return false;
        var items = read.apply(original);
        boolean preserveRoundStats = DataComponents.CHARGED_PROJECTILES.equals(component);
        List<ItemStack> updated = null;
        for (int slot = 0; slot < items.size(); slot++) {
            var child = items.get(slot);
            if (child.isEmpty()) continue;
            var candidate = child.copy();
            if (!refresh(level,candidate,depth+1,preserveRoundStats)) continue;
            if (updated == null) updated = new ArrayList<>(items);
            updated.set(slot, candidate);
        }
        if (updated == null) return false;
        stack.set(component, write.apply(updated));
        return true;
    }

    @SubscribeEvent
    public static void onPlayerLoaded(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) refreshPlayer(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        dev.forgebound.material.MaterialReload.finishMachineCosts(event.getPlayerList().getServer());
        event.getRelevantPlayers().forEach(EquipmentMigration::refreshPlayer);
    }

    private static void refreshPlayer(ServerPlayer player) {
        var level = player.serverLevel();
        boolean changed = refreshContainer(level, player.getInventory());
        refreshContainer(level, player.getEnderChestInventory());
        changed |= refreshMenu(level, player.containerMenu);
        if (changed) player.containerMenu.broadcastChanges();
    }

    @SubscribeEvent
    public static void onContainerOpened(PlayerContainerEvent.Open event) {
        if (event.getEntity().level() instanceof ServerLevel level && refreshMenu(level, event.getContainer())) {
            event.getContainer().broadcastChanges();
        }
    }

    private static boolean refreshMenu(ServerLevel level, net.minecraft.world.inventory.AbstractContainerMenu menu) {
        boolean changed = false;
        for (var slot : menu.slots) {
            if (refresh(level, slot.getItem())) {
                slot.setChanged();
                changed = true;
            }
        }
        return changed;
    }

    private static boolean refreshContainer(ServerLevel level, Container container) {
        boolean changed = false;
        for (int slot = 0; slot < container.getContainerSize(); slot++) changed |= refresh(level, container.getItem(slot));
        if (changed) container.setChanged();
        return changed;
    }

    @SubscribeEvent
    public static void onSavedEntityLoaded(EntityJoinLevelEvent event) {
        if (!event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)) return;
        switch (event.getEntity()) {
            case ItemEntity item -> {
                var stack = item.getItem().copy();
                if (refresh(level, stack)) item.setItem(stack);
            }
            case ItemFrame frame -> {
                var stack = frame.getItem().copy();
                if (refresh(level, stack)) frame.setItem(stack, false);
            }
            case ModularProjectile projectile -> projectile.migrateSavedAmmunition(level);
            case LivingEntity living -> {
                for (var slot : EquipmentSlot.values()) refresh(level, living.getItemBySlot(slot));
            }
            case Container container -> refreshContainer(level, container);
            default -> { }
        }
    }
}
