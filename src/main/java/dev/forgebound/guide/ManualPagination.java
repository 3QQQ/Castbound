package dev.forgebound.guide;

import java.util.ArrayList;
import java.util.List;

/** Keeps body text and the list of playable references within a printed page. */
final class ManualPagination {
    static final int BOTTOM = 167;
    static final int TEXT_ROW = 10;
    static final int LINK_ROW = 11;
    private static final int GAP = 2;

    record Slice(int top, int textStart, int textEnd, int linkStart, int linkEnd) {}

    private ManualPagination() {}

    static List<Slice> split(int lines, int links, int firstTop, int continuedTop) {
        if (continuedTop > BOTTOM - GAP - TEXT_ROW - LINK_ROW) {
            throw new IllegalArgumentException("Continuation page has no room for text and references");
        }
        var pages = new ArrayList<Slice>();
        int line = 0;
        int link = 0;
        int top = firstTop;
        do {
            int available = Math.max(0, BOTTOM - GAP - top);
            int forLinks = line < lines ? Math.max(0, available - TEXT_ROW) : available;
            int nextLink = link + Math.min(links - link, forLinks / LINK_ROW);
            int nextLine = line + Math.min(lines - line, (available - (nextLink - link) * LINK_ROW) / TEXT_ROW);
            pages.add(new Slice(top, line, nextLine, link, nextLink));
            line = nextLine;
            link = nextLink;
            top = continuedTop;
        } while (line < lines || link < links);
        return List.copyOf(pages);
    }
}
