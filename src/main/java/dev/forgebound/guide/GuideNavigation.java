package dev.forgebound.guide;

import java.util.List;
import java.util.Set;

final class GuideNavigation {
    record Location(GuideData.Key key, int page, int scroll) {}

    record Reading(Location current, List<Location> history, GuideData.Key firstVisible, int indexOffset) {
        Reading presentIn(Set<GuideData.Key> entries) {
            var location = current != null && entries.contains(current.key()) ? current : null;
            var previous = history.stream().filter(saved -> entries.contains(saved.key())).toList();
            var anchor = firstVisible != null && entries.contains(firstVisible) ? firstVisible : null;
            return new Reading(location, previous, anchor, indexOffset);
        }
    }

    private GuideNavigation() {}

    static int page(int requested, int total) { return Math.min(requested, total - 1); }

    static int indexOffset(List<GuideData.Entry> entries, GuideData.Key anchor, int offset, int visible) {
        int last = Math.max(0, entries.size() - visible);
        if (anchor != null) {
            for (int index = 0; index < entries.size(); index++) {
                if (entries.get(index).key().equals(anchor)) return Math.min(index, last);
            }
        }
        return Math.clamp(offset, 0, last);
    }
}
