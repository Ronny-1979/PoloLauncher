package de.ronny.pololauncher;

import java.util.ArrayList;
import java.util.List;

/** List operations for favourites and recently played stations (pure, no Android). */
final class WebStationList {
    static final int MAX_FAVORITES = 60;
    static final int MAX_RECENTS = 20;

    private WebStationList() {}

    static List<WebStation> parse(String text) {
        List<WebStation> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        for (String line : text.split("\n")) {
            WebStation s = WebStation.fromLine(line);
            if (s != null && indexOf(out, s.id) < 0) out.add(s);
        }
        return out;
    }

    static String serialize(List<WebStation> list) {
        StringBuilder b = new StringBuilder();
        for (WebStation s : list) b.append(s.toLine()).append('\n');
        return b.toString();
    }

    static int indexOf(List<WebStation> list, String id) {
        if (id == null) return -1;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(id)) return i;
        return -1;
    }

    /** Appends the station (no duplicates, capped). Returns true if the list changed. */
    static boolean add(List<WebStation> list, WebStation s) {
        if (s == null || indexOf(list, s.id) >= 0 || list.size() >= MAX_FAVORITES) return false;
        list.add(s);
        return true;
    }

    static boolean remove(List<WebStation> list, String id) {
        int i = indexOf(list, id);
        if (i < 0) return false;
        list.remove(i);
        return true;
    }

    /** Moves the station to the front (newest first), dropping older duplicates and extra entries. */
    static void pushRecent(List<WebStation> list, WebStation s) {
        if (s == null) return;
        remove(list, s.id);
        list.add(0, s);
        while (list.size() > MAX_RECENTS) list.remove(list.size() - 1);
    }

    /**
     * The next (delta > 0) or previous (delta < 0) station in the list, wrapping around. If the current station is not
     * in the list, the first (delta > 0) or last (delta < 0) one. Null for an empty list.
     */
    static WebStation neighbour(List<WebStation> list, String currentId, int delta) {
        if (list.isEmpty()) return null;
        int i = indexOf(list, currentId);
        if (i < 0) return delta >= 0 ? list.get(0) : list.get(list.size() - 1);
        int n = list.size();
        return list.get(((i + (delta >= 0 ? 1 : -1)) % n + n) % n);
    }
}
