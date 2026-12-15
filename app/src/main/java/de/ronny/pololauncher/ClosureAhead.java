package de.ronny.pololauncher;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Early warning for road closures ahead (pure Java). Looks along the driving direction: a closure counts when
 * a piece of its line lies ahead within the warning distance, close to the straight path and running roughly
 * along it (a closed side street crossing the road does not count). The warning distance grows with speed
 * (about 35 seconds), at least 250 m and at most 1500 m. The app knows no route, so it can only look ahead.
 */
final class ClosureAhead {
    static final double MIN_SPEED_MS = 1.4;          // about 5 km/h
    static final double SECONDS_AHEAD = 35.0;
    static final double MIN_AHEAD_M = 250.0, MAX_AHEAD_M = 1500.0;
    private static final long SHOW_MS = 15_000L;      // banner stays this long per closure
    private static final long KEEP_MS = 4_000L;       // banner stays this long after the closure left the view
    private static final long QUIET_MS = 10L * 60_000L; // the same closure is announced again only after this

    static final class Warning {
        final RoadClosures.Item item;
        final int meters;
        Warning(RoadClosures.Item item, int meters) { this.item = item; this.meters = meters; }
    }

    static double lookahead(double speedMs) {
        return Math.max(MIN_AHEAD_M, Math.min(MAX_AHEAD_M, speedMs * SECONDS_AHEAD));
    }

    /** Nearest closure ahead (full closures before restrictions), or null. Bearing in degrees, speed in m/s. */
    static Warning find(List<RoadClosures.Item> items, long nowMs, boolean restrictions,
                        double lat, double lon, double bearingDeg, double speedMs) {
        if (items.isEmpty() || Double.isNaN(bearingDeg) || speedMs < MIN_SPEED_MS) return null;
        double reach = lookahead(speedMs);
        double mLat = 111_320.0, mLon = 111_320.0 * Math.cos(Math.toRadians(lat));
        double hx = Math.sin(Math.toRadians(bearingDeg)), hy = Math.cos(Math.toRadians(bearingDeg));
        Warning bestFull = null, bestPart = null;
        for (RoadClosures.Item item : items) {
            if (!RoadClosures.active(item, nowMs)) continue;
            if (item.kind != RoadClosures.FULL && !(restrictions && item.kind == RoadClosures.PART)) continue;
            double d = nearestAhead(item, lat, lon, mLat, mLon, hx, hy, reach);
            if (d < 0) continue;
            Warning w = new Warning(item, (int) Math.round(d));
            if (item.kind == RoadClosures.FULL) { if (bestFull == null || w.meters < bestFull.meters) bestFull = w; }
            else if (bestPart == null || w.meters < bestPart.meters) bestPart = w;
        }
        return bestFull != null ? bestFull : bestPart;
    }

    /** Distance along the heading to the first usable point of the line, or -1. */
    private static double nearestAhead(RoadClosures.Item item, double lat, double lon, double mLat, double mLon,
                                       double hx, double hy, double reach) {
        // cheap reject: bounding box of the line (in metres around the car) farther than the look-ahead
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < item.lon.length; i++) {
            double x = (item.lon[i] - lon) * mLon, y = (item.lat[i] - lat) * mLat;
            if (x < minX) minX = x; if (x > maxX) maxX = x;
            if (y < minY) minY = y; if (y > maxY) maxY = y;
        }
        double margin = reach + 30.0;
        if (minX > margin || maxX < -margin || minY > margin || maxY < -margin) return -1;
        double best = -1;
        for (int i = 0; i + 1 < item.lon.length; i++) {
            double ax = (item.lon[i] - lon) * mLon, ay = (item.lat[i] - lat) * mLat;
            double bx = (item.lon[i + 1] - lon) * mLon, by = (item.lat[i + 1] - lat) * mLat;
            double sx = bx - ax, sy = by - ay, len = Math.hypot(sx, sy);
            if (len < 0.5) continue;
            // the piece must run roughly along the heading (either way), not across it
            double along = Math.abs(sx * hx + sy * hy) / len;
            if (along < 0.7) continue;
            int steps = (int) Math.ceil(len / 8.0);
            for (int s = 0; s <= steps; s++) {
                double t = steps == 0 ? 0 : (double) s / steps;
                double px = ax + sx * t, py = ay + sy * t;
                double d = px * hx + py * hy;
                if (d < 0 || d > reach) continue;
                double lateral = Math.abs(px * hy - py * hx);
                if (lateral > 20.0 + 0.06 * d) continue;
                if (best < 0 || d < best) best = d;
            }
        }
        return best;
    }

    /** Banner text, e.g. "Vollsperrung in 800 m: Wellerswalder Weg, bis 23.12. · Kanalbau" */
    static String text(Warning w) {
        RoadClosures.Item item = w.item;
        String kind = item.kind == RoadClosures.FULL ? "Vollsperrung" : (item.art.isEmpty() ? "Einschränkung" : item.art);
        StringBuilder s = new StringBuilder(kind).append(" in ").append(distanceText(w.meters));
        String where = item.street;
        if (where.matches("^[A-Z]{1,2} ?\\d+.*") && !item.place.isEmpty()) where = where + " " + item.place;
        else if (where.isEmpty()) where = item.place;
        if (!where.isEmpty()) s.append(": ").append(where);
        String until = shortDate(item.toText);
        if (!until.isEmpty()) s.append(", bis ").append(until);
        String reason = shortReason(item.reason);
        if (!reason.isEmpty()) s.append(" · ").append(reason);
        return s.toString();
    }

    /** Grund der Sperrung, auf eine Zeile im Banner gekürzt (höchstens 30 Zeichen). */
    static String shortReason(String text) {
        if (text == null) return "";
        String t = text.trim().replaceAll("\\s+", " ");
        return t.length() <= 30 ? t : t.substring(0, 29).trim() + "…";
    }

    static String distanceText(int meters) {
        if (meters >= 950) return String.format(java.util.Locale.GERMANY, "%.1f km", meters / 1000.0);
        return (Math.max(50, Math.round(meters / 50f) * 50)) + " m";
    }

    /** "23.12.2026  18 Uhr" -> "23.12."; empty if not a date. */
    static String shortDate(String text) {
        if (text == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,2}\\.\\d{1,2}\\.)").matcher(text.trim());
        return m.find() ? m.group(1) : "";
    }

    /** What the screen should show right now; remembers which closure it already announced. */
    static final class Tracker {
        private String shownId;
        private long shownSinceMs, lastSeenMs;
        private Banner last;
        private final Map<String, Long> announced = new HashMap<>();

        /** @return banner (text and level) or null when no banner should be shown. */
        synchronized Banner update(List<RoadClosures.Item> items, long nowMs, boolean restrictions, double lat, double lon,
                                   double bearingDeg, double speedMs) {
            Warning w = find(items, nowMs, restrictions, lat, lon, bearingDeg, speedMs);
            if (shownId != null) {
                if (nowMs - shownSinceMs > SHOW_MS) {
                    announced.put(shownId, nowMs); shownId = null;
                } else if (w != null && w.item.id.equals(shownId)) {
                    lastSeenMs = nowMs;
                    last = new Banner(text(w), w.item.kind == RoadClosures.FULL);
                    return last;
                } else if (nowMs - lastSeenMs < KEEP_MS) {
                    return last;
                } else {
                    announced.put(shownId, nowMs); shownId = null;
                }
            }
            if (w == null) return null;
            Long when = announced.get(w.item.id);
            if (when != null && nowMs - when < QUIET_MS) return null;
            shownId = w.item.id; shownSinceMs = nowMs; lastSeenMs = nowMs;
            last = new Banner(text(w), w.item.kind == RoadClosures.FULL);
            return last;
        }
    }

    static final class Banner {
        final String text;
        final boolean full;
        Banner(String text, boolean full) { this.text = text; this.full = full; }
    }
}
