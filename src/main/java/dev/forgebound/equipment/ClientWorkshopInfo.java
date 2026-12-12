package dev.forgebound.equipment;

import com.mojang.datafixers.util.Either;
import dev.forgebound.Forgebound;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialSync;
import dev.forgebound.metallurgy.FoundryInputMenu;
import dev.forgebound.metallurgy.FoundrySlotStatus;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
final class ClientWorkshopInfo {
    private static final long REQUEST_INTERVAL = 150_000_000L;
    private static final long REPLY_TIMEOUT = 1_000_000_000L;
    private static final long CACHE_LIFETIME = 30_000_000_000L;
    private static final int CACHE_SIZE = 128;
    private static final LinkedHashMap<ItemKey, Reading> CACHE = new LinkedHashMap<>(16, 0.75F, true);
    private static Connection connection;
    private static UUID revision;
    private static int serial;
    private static long lastRequest;
    private static ItemKey pending;

    private ClientWorkshopInfo() {}

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        PartTooltipSync.clear(event.getConnection());
        reset(null, null);
    }

    @SubscribeEvent
    public static void addInformation(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        var tooltip = event.getToolTip();
        if (EquippedToolParts.get(stack) != null) {
            var view = EquipmentTooltip.view(Screen.hasShiftDown(),Screen.hasControlDown());
            if (view != EquipmentTooltip.View.OVERVIEW) {
                var overview = new ArrayList<Component>();
                EquipmentStats.overview(stack,overview);
                tooltip.removeAll(overview);
                if (view == EquipmentTooltip.View.PARTS) {
                    tooltip.addAll(EquipmentTooltip.parts(stack,card(stack,WorkshopInspection.View.FITTED)));
                } else {
                    tooltip.addAll(EquipmentTooltip.details(stack,card(stack,WorkshopInspection.View.STANDARD)));
                    addStrikeProgress(stack,tooltip);
                }
            } else {
                if (stack.get(EquipmentContent.EQUIPMENT_TRAITS.get()) == null) tooltip.addAll(card(stack,WorkshopInspection.View.STANDARD).names());
                addStrikeProgress(stack,tooltip);
            }
            addAttachmentNames(stack,tooltip);
            if (view == EquipmentTooltip.View.OVERVIEW) {
                tooltip.add(hint("show_stats"));
                tooltip.add(hint("show_parts"));
            }
        } else if (ToolPart.roleOf(stack) != null) {
            if (Screen.hasShiftDown()) {
                var info = card(stack,WorkshopInspection.View.STANDARD);
                var fallback = info == WorkshopInspection.Card.EMPTY ? prefetched(stack) : null;
                tooltip.addAll(fallback != null ? fallback : info.rows(true));
                tooltip.addAll(ForgeboundApi.equipmentInformation(stack));
            } else {
                var published = prefetched(stack);
                tooltip.addAll(published != null ? published : card(stack,WorkshopInspection.View.STANDARD).names());
                tooltip.add(hint("show_stats"));
            }
        } else {
            tooltip.addAll(ForgeboundApi.equipmentInformation(stack));
            addAttachmentNames(stack,tooltip);
        }
        var foundry=hoveredFoundryInput(stack);
        if (foundry.state()!=FoundrySlotStatus.State.EMPTY) {
            var facts=card(stack,WorkshopInspection.View.MELTING).facts();
            tooltip.addAll(facts);
            for (var line : foundry.tooltip()) if (!facts.contains(line)) tooltip.add(line);
        }
    }

    private static FoundrySlotStatus hoveredFoundryInput(ItemStack stack) {
        if (!(Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> screen)
                || !(screen.getMenu() instanceof FoundryInputMenu menu)) return FoundrySlotStatus.EMPTY;
        var slot = screen.getSlotUnderMouse();
        return slot == null || slot.getItem()!=stack ? FoundrySlotStatus.EMPTY : menu.inputStatus(slot);
    }

    static List<Component> preview(ItemStack stack) {
        return preview(stack,true);
    }

    static List<Component> preview(ItemStack stack,boolean showAttachments) {
        var result = EquipmentTooltip.panel(stack,card(stack,WorkshopInspection.View.STANDARD),Screen.hasShiftDown());
        addStrikeProgress(stack,result);
        if (showAttachments) addAttachmentNames(stack,result);
        return result;
    }

    private static void addAttachmentNames(ItemStack stack,List<Component> lines) {
        var player = Minecraft.getInstance().player;
        if (player != null) EquipmentTooltip.appendAttachments(stack,player.registryAccess(),lines);
    }

    @SubscribeEvent
    public static void gatherAttachmentImages(RenderTooltipEvent.GatherComponents event) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        for (var image : AttachedUpgradeItems.tooltipImages(player.registryAccess(),event.getItemStack()))
            event.getTooltipElements().add(Either.right(image));
    }

    private static void addStrikeProgress(ItemStack stack,List<Component> lines) {
        var player = Minecraft.getInstance().player;
        if (player != null) EquipmentStats.appendStrikeProgress(stack,lines,player.getUUID(),player.level().getGameTime());
    }

    static List<Component> lines(ItemStack stack) {
        var details = card(stack,WorkshopInspection.View.STANDARD);
        if (details == WorkshopInspection.Card.EMPTY && ToolPart.roleOf(stack) != null) {
            var published = prefetched(stack);
            if (published != null) return published;
        }
        var lines = details.rows(Screen.hasShiftDown());
        addAttachmentNames(stack,lines);
        return lines;
    }

    private static Component hint(String key) {
        return Component.translatable("tooltip.forgebound."+key).withStyle(ChatFormatting.DARK_GRAY);
    }

    static boolean hasInspection(ItemStack stack) { return card(stack,WorkshopInspection.View.STANDARD) != WorkshopInspection.Card.EMPTY; }

    static List<Component> repairMaterials(ItemStack stack) { return card(stack,WorkshopInspection.View.REPAIR).facts(); }

    static WorkshopOperation.Status maintenanceStatus(ItemStack stack, ResourceLocation recipe, ItemStack stock) {
        return recipeStatus(card(stack,WorkshopInspection.View.MAINTENANCE), recipe, stock);
    }

    static WorkshopOperation.Status assemblyStatus(ResourceLocation recipe, ItemStack sample) {
        return recipeStatus(card(sample,WorkshopInspection.View.ASSEMBLY), recipe, sample);
    }

    private static WorkshopOperation.Status recipeStatus(WorkshopInspection.Card card, ResourceLocation recipe, ItemStack sample) {
        return card.recipeChecks().stream().filter(check -> check.recipe().equals(recipe) && ItemStack.matches(check.sample(), sample))
                .map(WorkshopInspection.RecipeCheck::status)
                .findFirst().orElse(WorkshopOperation.Status.INPUT);
    }

    private static List<Component> prefetched(ItemStack stack) {
        var listener = Minecraft.getInstance().getConnection();
        if (listener == null) return null;
        var network = listener.getConnection();
        var active = MaterialSync.clientRevision(network).orElse(null);
        return active == null ? null : PartTooltipSync.names(network,active,stack);
    }

    private static WorkshopInspection.Card card(ItemStack stack,WorkshopInspection.View view) {
        if (stack.isEmpty()) return WorkshopInspection.Card.EMPTY;
        var listener = Minecraft.getInstance().getConnection();
        if (listener == null) return WorkshopInspection.Card.EMPTY;
        var current = listener.getConnection();
        var active = MaterialSync.clientRevision(current).orElse(null);
        if (active == null) return WorkshopInspection.Card.EMPTY;
        if (current != connection || !active.equals(revision)) {
            reset(current, active);
        }
        long now = System.nanoTime();
        var reply = WorkshopInspection.take(current);
        if (reply != null && pending != null && active.equals(reply.revision()) && reply.serial() == serial) {
            CACHE.put(pending, new Reading(now, reply.card()));
            if (CACHE.size() > CACHE_SIZE) CACHE.pollFirstEntry();
            pending = null;
        }
        boolean recipeCheck = view == WorkshopInspection.View.MAINTENANCE || view == WorkshopInspection.View.ASSEMBLY;
        var key = new ItemKey(recipeCheck ? stack.copy() : WorkshopInspection.input(stack),view);
        var cached = CACHE.get(key);
        if (cached != null && now - cached.timestamp() < (recipeCheck ? REPLY_TIMEOUT : CACHE_LIFETIME)) return cached.card();
        if (now - lastRequest >= REQUEST_INTERVAL && (pending == null || now - lastRequest >= REPLY_TIMEOUT)) {
            pending = key;
            lastRequest = now;
            PacketDistributor.sendToServer(new WorkshopInspection.Request(active,++serial,key.stack(),key.view()));
        }
        return cached == null || recipeCheck ? WorkshopInspection.Card.EMPTY : cached.card();
    }

    private static void reset(Connection next, UUID nextRevision) {
        connection = next;
        revision = nextRevision;
        CACHE.clear();
        pending = null;
        lastRequest = 0;
    }

    private record Reading(long timestamp, WorkshopInspection.Card card) {}

    private record ItemKey(ItemStack stack,WorkshopInspection.View view) {
        @Override public boolean equals(Object other) {
            return other instanceof ItemKey key && view == key.view && ItemStack.isSameItemSameComponents(stack, key.stack);
        }
        @Override public int hashCode() { return 31*ItemStack.hashItemAndComponents(stack)+view.hashCode(); }
    }
}
