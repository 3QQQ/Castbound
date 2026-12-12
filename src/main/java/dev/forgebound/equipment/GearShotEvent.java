package dev.forgebound.equipment;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.Event;

/** Fired on the server once a modular launcher's projectile has joined the world. */
public final class GearShotEvent extends Event {
    private final Player player;
    private final ItemStack gear;
    private final AbstractArrow projectile;
    private final ItemStack ammunition;

    GearShotEvent(Player player, ItemStack gear, AbstractArrow projectile, ItemStack ammunition) {
        this.player = player;
        this.gear = gear;
        this.projectile = projectile;
        this.ammunition = ammunition.copyWithCount(1);
    }

    public Player player() { return player; }
    public ItemStack gear() { return gear; }
    public AbstractArrow projectile() { return projectile; }
    public ItemStack ammunition() { return ammunition.copy(); }
}
