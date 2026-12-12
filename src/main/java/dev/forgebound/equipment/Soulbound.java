package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

final class Soulbound {
    private static final String RECOVERY = "forgebound:soulbound_recovery";
    private static final String HOTBAR_SLOT = "forgebound_hotbar_slot";
    private static final net.minecraft.resources.ResourceLocation TRAIT = EquipmentContent.id("soulbound");
    private static final TagKey<Item> BACKPACKS = TagKey.create(Registries.ITEM,EquipmentContent.id("retained_backpacks"));
    private static final Map<ServerPlayer,CapturedRetention> DEATH_RETENTION = new WeakHashMap<>();
    private static final Set<ServerPlayer> DELIVERING = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    private record CapturedRetention(DamageSource source, long tick, Map<ItemStack,Integer> slots, int backpacks) {}

    private Soulbound() {}

    static void register() {
        ForgeboundApi.registerTrait(TRAIT, new ForgeboundApi.Trait() {});
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, Soulbound::captureRetention);
        // Grave handlers at LOWEST collect the drops left after equipment retention.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, Soulbound::keepEquipment);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent event) -> returnEquipment(event.getEntity(), true));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> returnEquipment(event.getEntity(), true));
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post event) -> {
            if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 20 == 0
                    && player.getPersistentData().contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) {
                returnEquipment(player, false);
            }
        });
    }

    private static void captureRetention(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        DEATH_RETENTION.remove(player);
        if (player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
        var selected = captureHotbar(player);
        int backpacks = backpackAllowance(player);
        if (!selected.isEmpty() || backpacks > 0)
            DEATH_RETENTION.put(player,new CapturedRetention(event.getSource(),player.level().getGameTime(),selected,backpacks));
    }

    private static Map<ItemStack,Integer> captureHotbar(ServerPlayer player) {
        var legs = player.getItemBySlot(EquipmentSlot.LEGS);
        if (EquipmentContent.gearKind(legs) != ToolKind.PLATE_LEGGINGS) return Map.of();
        var levels = ForgeboundApi.traitLevels(player.serverLevel(),legs);
        boolean protects = TriggeredMaterialTraits.select(player,levels,TraitAction.Trigger.EQUIPPED).stream()
                .anyMatch(action -> action.rule().kind() == TraitAction.Kind.HOTBAR_RETENTION);
        if (!protects) return Map.of();
        var selected = new IdentityHashMap<ItemStack,Integer>();
        for (int index = 0; index < Inventory.getSelectionSize(); index++) {
            var stack = player.getInventory().getItem(index);
            if (!stack.isEmpty()) selected.put(stack,index);
        }
        return selected;
    }

    private static int backpackAllowance(ServerPlayer player) {
        int allowance = 0;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            for (var action : TriggeredMaterialTraits.select(player,inventory.getItem(slot),TraitAction.Trigger.EQUIPPED))
                if (action.rule().kind() == TraitAction.Kind.BACKPACK_RETENTION)
                    allowance = Math.max(allowance,(int)action.rule().equippedAmount(action.rank()));
        }
        return allowance;
    }

    private static void keepEquipment(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var captured = DEATH_RETENTION.remove(player);
        if (player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
        boolean valid = captured != null && captured.source() == event.getSource() && captured.tick() == player.level().getGameTime();
        Map<ItemStack,Integer> slots = valid ? captured.slots() : Map.of();
        int backpacks = valid ? captured.backpacks() : 0;
        var persistent = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        var retained = persistent.getList(RECOVERY, Tag.TAG_COMPOUND);
        var drops = event.getDrops().iterator();
        while (drops.hasNext()) {
            var stack = drops.next().getItem();
            Integer hotbarSlot = slots.get(stack);
            boolean soulbound = EquipmentContent.gearKind(stack) != null
                    && EquipmentActions.nativeTraits(player.serverLevel(),stack).containsKey(TRAIT);
            boolean backpack = hotbarSlot == null && !soulbound && backpacks > 0 && stack.is(BACKPACKS);
            if (hotbarSlot == null && !soulbound && !backpack) continue;
            int retainedCount = backpack ? Math.min(backpacks,stack.getCount()) : stack.getCount();
            var saved = retainedCount == stack.getCount() ? stack : stack.copyWithCount(retainedCount);
            if (retained.add(recoveryEntry(player,saved,hotbarSlot))) {
                if (retainedCount == stack.getCount()) drops.remove();
                else stack.shrink(retainedCount);
                if (backpack) backpacks -= retainedCount;
            }
        }
        if (!retained.isEmpty()) {
            persistent.put(RECOVERY, retained);
            player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persistent);
        }
    }

    static void deferRecovery(ServerPlayer player, ItemStack stack) {
        var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        var retained = persisted.getList(RECOVERY,Tag.TAG_COMPOUND);
        retained.add(recoveryEntry(player,stack,null));
        persisted.put(RECOVERY,retained);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG,persisted);
    }

    private static void returnEquipment(Player entity, boolean allowToss) {
        if (!(entity instanceof ServerPlayer player) || !player.isAlive()) return;
        var persistent = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        var retained = persistent.getList(RECOVERY, Tag.TAG_COMPOUND);
        if (retained.isEmpty() || !DELIVERING.add(player)) return;
        try {
            restoreHotbar(player, retained);
            for (int slot = 0; slot < retained.size();) {
                var entry = retained.getCompound(slot);
                var stack = ItemStack.parseOptional(player.registryAccess(), entry);
                if (stack.isEmpty()) {
                    slot++;
                    continue;
                }
                Integer preferred = entry.contains(HOTBAR_SLOT,Tag.TAG_INT) ? entry.getInt(HOTBAR_SLOT) : null;
                int count = stack.getCount();
                EquipmentDelivery.fillInventory(player, stack);
                if (stack.isEmpty()) {
                    retained.remove(slot);
                    continue;
                }
                // Save the actual remainder before offering it to a cancelable drop.
                if (stack.getCount() != count) retained.set(slot, recoveryEntry(player,stack,preferred));
                if (allowToss && EquipmentDelivery.tossRecovery(player, stack)) retained.remove(slot);
                else slot++;
            }
            if (retained.isEmpty()) persistent.remove(RECOVERY);
        } finally {
            DELIVERING.remove(player);
        }
    }

    private static void restoreHotbar(ServerPlayer player, ListTag retained) {
        for (int slot = 0; slot < retained.size();) {
            var entry = retained.getCompound(slot);
            int preferred = entry.contains(HOTBAR_SLOT,Tag.TAG_INT) ? entry.getInt(HOTBAR_SLOT) : -1;
            if (Inventory.isHotbarSlot(preferred) && player.getInventory().getItem(preferred).isEmpty()
                    && EquipmentDelivery.restoreSlot(player, ItemStack.parseOptional(player.registryAccess(),entry), preferred)) {
                retained.remove(slot);
            } else slot++;
        }
    }

    private static Tag recoveryEntry(ServerPlayer player, ItemStack stack, Integer preferred) {
        var saved = stack.save(player.registryAccess());
        if (preferred != null && saved instanceof CompoundTag item) item.putInt(HOTBAR_SLOT,preferred);
        return saved;
    }
}
