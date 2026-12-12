package dev.forgebound.equipment;

import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Server block use after NeoForge's permission listeners have completed. */
public final class ResolvedBlockUseEvent extends Event {
    private final PlayerInteractEvent.RightClickBlock interaction;

    public ResolvedBlockUseEvent(PlayerInteractEvent.RightClickBlock interaction) {
        this.interaction = interaction;
    }

    public PlayerInteractEvent.RightClickBlock interaction() { return interaction; }
}
