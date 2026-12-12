package dev.forgebound.equipment;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

final class WorkshopTabs {
    private final WorkshopLinks links;
    private final Map<WorkshopLinks.Station, AbstractWidget> buttons = new EnumMap<>(WorkshopLinks.Station.class);
    private final int x;

    WorkshopTabs(WorkshopLinks links, int menuId, int x, int y, Consumer<AbstractWidget> add) {
        this.links = links;
        this.x = x;
        for (var station : WorkshopLinks.Station.values()) {
            var icon = new ItemStack(station.block());
            var button = new StationModeButton(x, y, station.title(), () -> false,
                    graphics -> graphics.renderFakeItem(icon, 0, 0),
                    widget -> Minecraft.getInstance().gameMode.handleInventoryButtonClick(menuId, station.button()));
            buttons.put(station, button);
            add.accept(button);
        }
        update();
    }

    void update() {
        int left = x;
        for (var entry : buttons.entrySet()) {
            var button = entry.getValue();
            button.visible = links.contains(entry.getKey());
            if (button.visible) {
                button.setX(left);
                left += StationModeButton.SIZE + 2;
            }
        }
    }

    boolean contains(double mouseX, double mouseY) {
        return buttons.values().stream().anyMatch(button -> button.visible && button.isMouseOver(mouseX, mouseY));
    }

    List<Rect2i> areas() {
        return buttons.values().stream().filter(button -> button.visible)
                .map(button -> new Rect2i(button.getX(), button.getY(), button.getWidth(), button.getHeight())).toList();
    }
}
