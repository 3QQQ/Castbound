package dev.forgebound.equipment;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;

import java.util.EnumSet;
import java.util.Set;

final class WorkshopPatterns {
    private static final String KEY = "forgebound:unlocked_patterns";

    private WorkshopPatterns() {}

    static EnumSet<ToolPattern> read(ServerPlayer player) {
        var known = EnumSet.noneOf(ToolPattern.class);
        var saved = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(KEY);
        for (var pattern : ToolPattern.values()) {
            if (saved.getBoolean(pattern.getSerializedName())) known.add(pattern);
        }
        return known;
    }

    static void remember(ServerPlayer player, Set<ToolPattern> patterns) {
        var data = player.getPersistentData();
        var profile = data.getCompound(Player.PERSISTED_NBT_TAG);
        var saved = profile.getCompound(KEY);
        for (var pattern : patterns) saved.putBoolean(pattern.getSerializedName(), true);
        profile.put(KEY, saved);
        data.put(Player.PERSISTED_NBT_TAG, profile);
    }

    static void learnFrom(Set<ToolPattern> known, Container inventory, int slots) {
        for (int index = 0; index < slots; index++) {
            var pattern = ToolPattern.of(inventory.getItem(index));
            if (pattern != null) known.add(pattern);
        }
    }
}
