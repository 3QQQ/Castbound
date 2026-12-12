package dev.forgebound.guide;

import net.minecraft.network.chat.Component;
import java.util.List;

/** A recipe that supplies its processing details to the encyclopedia. */
public interface GuideProcess {
    Component stationName();
    List<Component> processDetails();
}
