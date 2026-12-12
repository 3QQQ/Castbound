package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialTraits;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Predicate;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class HelmetFeatures {
    private static final Map<ServerPlayer,ItemStack> TRACKED_MAPS = new WeakHashMap<>();
    enum Input { STORAGE,CYCLE_MAP,ZOOM,FLUID }

    record Optics(double scale,double zoom,boolean firebreath) {
        private static final Optics NONE = new Optics(1,0,false);
        static final Codec<Optics> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(.5,1.5).optionalFieldOf("scale",1d).forGetter(Optics::scale),
                Codec.doubleRange(0,.75).optionalFieldOf("zoom",0d).forGetter(Optics::zoom),
                Codec.BOOL.optionalFieldOf("firebreath",false).forGetter(Optics::firebreath)
        ).apply(fields,Optics::new));

        float fieldOfView(float base,boolean aiming) { return (float)(base*scale*(aiming ? 1-zoom : 1)); }
    }

    private HelmetFeatures() {}

    static boolean refresh(ItemStack stack,MaterialTraits rules,Map<ResourceLocation,Integer> active) {
        if (EquipmentContent.gearKind(stack) != ToolKind.PLATE_HELMET) return false;
        double scale = 1;
        double zoom = 0;
        boolean firebreath = false;
        for (var entry : active.entrySet()) {
            var rule = rules.action(entry.getKey()).orElse(null);
            if (rule == null) continue;
            switch (rule.kind()) {
                case NEARSIGHTED -> scale += rule.equippedAmount(entry.getValue());
                case FARSIGHTED -> scale -= rule.equippedAmount(entry.getValue());
                case HELMET_ZOOM -> zoom = Math.max(zoom,rule.equippedAmount(entry.getValue()));
                case FIREBREATH -> firebreath = true;
                default -> {}
            }
        }
        var key = EquipmentContent.HELMET_OPTICS.get();
        var result = new Optics(Math.clamp(scale,.5,1.5),Math.min(.75,zoom),firebreath);
        if (result.equals(stack.getOrDefault(key,Optics.NONE))) return false;
        if (result.equals(Optics.NONE)) stack.remove(key);
        else stack.set(key,result);
        return true;
    }

    static Optics optics(ItemStack helmet) {
        return EquipmentContent.isWorkingGear(helmet)
                ? helmet.getOrDefault(EquipmentContent.HELMET_OPTICS.get(),Optics.NONE) : Optics.NONE;
    }

    static Input input(ItemStack helmet,boolean control,boolean shift,boolean alt) {
        if (control) return shift && GearStorage.limits(helmet).maps() > 0 ? Input.CYCLE_MAP : Input.STORAGE;
        var optics = optics(helmet);
        if (optics.zoom() > 0 && (alt || shift && !optics.firebreath())) return Input.ZOOM;
        return Input.FLUID;
    }

    static ItemStack selectedMap(ItemStack helmet) {
        if (!EquipmentContent.isWorkingGear(helmet)) return ItemStack.EMPTY;
        int start = helmet.getOrDefault(EquipmentContent.HELMET_MAP_SELECTION.get(),0);
        int selection = findMap(helmet,start);
        return selection >= 0 ? GearStorage.get(helmet,GearStorage.Section.HELMET_MAP.start+selection) : ItemStack.EMPTY;
    }

    private static int findMap(ItemStack helmet,int start) {
        int capacity = GearStorage.limits(helmet).maps();
        for (int step = 0; step < capacity; step++) {
            int index = Math.floorMod(start+step,capacity);
            var candidate = GearStorage.get(helmet,GearStorage.Section.HELMET_MAP.start+index);
            if (candidate.getItem() instanceof MapItem && candidate.has(DataComponents.MAP_ID)) return index;
        }
        return -1;
    }

    static boolean cycleMap(ServerPlayer player) {
        if (!GearStorage.canInteract(player)) return false;
        var helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        EquipmentTraitStats.refresh(player.serverLevel(),helmet);
        if (!EquipmentContent.isWorkingGear(helmet)) return false;
        int current = findMap(helmet,helmet.getOrDefault(EquipmentContent.HELMET_MAP_SELECTION.get(),0));
        if (current < 0) return false;
        int next = findMap(helmet,current+1);
        helmet.set(EquipmentContent.HELMET_MAP_SELECTION.get(),next);
        player.getInventory().setChanged();
        var map = GearStorage.get(helmet,GearStorage.Section.HELMET_MAP.start+next);
        player.displayClientMessage(Component.translatable("tooltip.forgebound.helmet_map_selected",next+1,map.getHoverName()),true);
        return true;
    }

    static ItemStack displayedItem(ItemStack helmet,int index) {
        return EquipmentContent.isWorkingGear(helmet) && index < GearStorage.limits(helmet).display()
                ? GearStorage.get(helmet,GearStorage.Section.HELMET_DISPLAY.start+index) : ItemStack.EMPTY;
    }

    public static boolean containsTrackedMap(Player player,Predicate<ItemStack> predicate) {
        if (!player.isAlive() || player.isSpectator()) return false;
        var map = selectedMap(player.getItemBySlot(EquipmentSlot.HEAD));
        return !map.isEmpty() && predicate.test(map);
    }

    @SubscribeEvent
    public static void updateMap(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        var selected = player.isAlive() && !player.isSpectator() ? selectedMap(helmet) : ItemStack.EMPTY;
        var prior = TRACKED_MAPS.get(player);
        if (prior != null && !Objects.equals(prior.get(DataComponents.MAP_ID),selected.get(DataComponents.MAP_ID))) {
            var data = MapItem.getSavedData(prior,player.serverLevel());
            if (data != null) data.tickCarriedBy(player,prior);
            TRACKED_MAPS.remove(player);
        }
        if (!(selected.getItem() instanceof MapItem map)) return;
        if (!TRACKED_MAPS.containsKey(player)) TRACKED_MAPS.put(player,selected);
        selected.inventoryTick(player.serverLevel(),player,EquipmentSlot.HEAD.getIndex(),true);
        var packet = map.getUpdatePacket(selected,player.serverLevel(),player);
        if (packet != null) player.connection.send(packet);
    }
}
