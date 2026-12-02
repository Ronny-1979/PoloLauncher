package de.ronny.pololauncher;

import java.util.ArrayList;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Road closures from the Baustelleninformationssystem Sachsen (Landesamt für Straßenbau und Verkehr,
 * CC BY 4.0, GeoJSON in UTM 33N). Pure Java: reading, coordinate conversion, date filter, GeoJSON output
 * for the map and a nearest-closure lookup for taps. No Android classes, so it is unit-tested on a JVM.
 */
final class RoadClosures {
    static final int FULL = 1;
    static final int PART = 2;
    static final String SOURCE_NAME =
            "Landesamt für Straßenbau und Verkehr des Landes Sachsen, Baustelleninformationssystem Sachsen";

    private static final TimeZone BERLIN = TimeZone.getTimeZone("Europe/Berlin");

    private RoadClosures() {}

    static final class Item {
        final String id, street, roadClass, place, detail, reason, art, detour, fromText, toText;
        final long fromMs, toMs;
        final int kind;
        final double[] lon, lat;

        Item(String id, String street, String roadClass, String place, String detail, String reason, String art,
             String detour, String fromText, String toText, long fromMs, long toMs, int kind, double[] lon, double[] lat) {
            this.id = id; this.street = street; this.roadClass = roadClass; this.place = place; this.detail = detail;
            this.reason = reason; this.art = art; this.detour = detour; this.fromText = fromText; this.toText = toText;
            this.fromMs = fromMs; this.toMs = toMs; this.kind = kind; this.lon = lon; this.lat = lat;
        }
    }

    static final class Parsed {
        final List<Item> items = new ArrayList<>();
        int features;
        int skipped;
        /** Time of the data in the file (newest time_stamp), 0 if unknown. */
        long stampMs;
    }

    /** Reads the GeoJSON text of the file "Baustelleninfo_Sperrungen_Sachsen.geojson". */
    static Parsed parse(String text) {
        Object rootValue = MiniJson.parse(text);
        if (!(rootValue instanceof Map)) throw new IllegalArgumentException("Kein GeoJSON-Objekt");
        Map<?, ?> root = (Map<?, ?>) rootValue;
        Object featuresValue = root.get("features");
        if (!(featuresValue instanceof List)) throw new IllegalArgumentException("Keine Feature-Liste");
        int zone = zoneOf(root.get("crs"));
        Parsed out = new Parsed();
        for (Object f : (List<?>) featuresValue) {
            out.features++;
            if (!(f instanceof Map)) { out.skipped++; continue; }
            Map<?, ?> feature = (Map<?, ?>) f;
            Object geometry = feature.get("geometry");
            Object propsValue = feature.get("properties");
            Map<?, ?> props = propsValue instanceof Map ? (Map<?, ?>) propsValue : java.util.Collections.emptyMap();
            Item item = item(geometry, props, zone);
            if (item == null) { out.skipped++; continue; }
            out.items.add(item);
            long stamp = stamp(str(props, "time_stamp"));
            if (stamp > out.stampMs) out.stampMs = stamp;
        }
        return out;
    }

    private static Item item(Object geometry, Map<?, ?> p, int zone) {
        if (!(geometry instanceof Map)) return null;
        Map<?, ?> g = (Map<?, ?>) geometry;
        if (!"LineString".equals(g.get("type"))) return null;
        Object coords = g.get("coordinates");
        if (!(coords instanceof List)) return null;
        List<?> list = (List<?>) coords;
        double[] lon = new double[list.size()];
        double[] lat = new double[list.size()];
        int n = 0;
        for (Object c : list) {
            if (!(c instanceof List) || ((List<?>) c).size() < 2) continue;
            Object x = ((List<?>) c).get(0), y = ((List<?>) c).get(1);
            if (!(x instanceof Double) || !(y instanceof Double)) continue;
            double[] ll = toWgs84(zone, (Double) x, (Double) y);
            if (ll == null) return null;
            // 5 decimals = about 1 m; drop repeated points
            double rl = Math.round(ll[0] * 1e5) / 1e5, rb = Math.round(ll[1] * 1e5) / 1e5;
            if (n > 0 && lon[n - 1] == rl && lat[n - 1] == rb) continue;
            lon[n] = rl; lat[n] = rb; n++;
        }
        if (n < 2) return null;
        String art = str(p, "Sperrung_Art_Klartext");
        int kind = classify(art);
        if (kind == 0) return null;
        String fromText = str(p, "Sperrung_von"), toText = str(p, "Sperrung_bis");
        long from = date(fromText, false), to = date(toText, true);
        if (from < 0 || to < 0 || to < from) return null;
        return new Item(str(p, "ID"), clean(str(p, "Strasse")), str(p, "Strassenklasse"), clean(str(p, "Ort")),
                clean(str(p, "Ortslage")), clean(str(p, "Sperrung_Grund")), art, clean(str(p, "Umleitung_ueber")),
                fromText, toText, from, to, kind,
                java.util.Arrays.copyOf(lon, n), java.util.Arrays.copyOf(lat, n));
    }

    /** 0 = do not show (parking bans), FULL = Vollsperrung, everything else is a restriction. */
    static int classify(String art) {
        if (art == null) return PART;
        String a = art.toLowerCase(Locale.GERMANY);
        if (a.contains("halte") || a.contains("parkverbot")) return 0;
        return a.equals("vollsperrung") ? FULL : PART;
    }

    private static String str(Map<?, ?> m, String key) {
        Object v = m.get(key);
        return v instanceof String ? (String) v : "";
    }

    private static String clean(String s) { return s == null ? "" : s.trim().replaceAll("\\s+", " "); }

    /** "02.12.2026" or "10.08.2026  06 Uhr" in Berlin time; end dates without an hour last until 23:59:59. -1 = bad. */
    static long date(String s, boolean end) {
        if (s == null) return -1L;
        String t = s.trim();
        if (t.length() < 10) return -1L;
        try {
            int day = Integer.parseInt(t.substring(0, 2));
            if (t.charAt(2) != '.' || t.charAt(5) != '.') return -1L;
            int month = Integer.parseInt(t.substring(3, 5));
            int year = Integer.parseInt(t.substring(6, 10));
            int hour = end ? 23 : 0, minute = end ? 59 : 0, second = end ? 59 : 0;
            String rest = t.substring(10).trim();
            if (!rest.isEmpty()) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d{1,2})\\s*Uhr").matcher(rest);
                if (m.find()) { hour = Integer.parseInt(m.group(1)); minute = 0; second = end ? 59 : 0; }
            }
            if (month < 1 || month > 12 || day < 1 || day > 31 || hour > 23) return -1L;
            GregorianCalendar c = new GregorianCalendar(BERLIN, Locale.GERMANY);
            c.clear();
            c.set(year, month - 1, day, hour, minute, second);
            return c.getTimeInMillis();
        } catch (RuntimeException e) {
            return -1L;
        }
    }

    /** "20261202170048.46" -> epoch ms (Berlin time), 0 if unreadable. */
    static long stamp(String s) {
        if (s == null || s.length() < 14) return 0L;
        try {
            GregorianCalendar c = new GregorianCalendar(BERLIN, Locale.GERMANY);
            c.clear();
            c.set(Integer.parseInt(s.substring(0, 4)), Integer.parseInt(s.substring(4, 6)) - 1,
                    Integer.parseInt(s.substring(6, 8)), Integer.parseInt(s.substring(8, 10)),
                    Integer.parseInt(s.substring(10, 12)), Integer.parseInt(s.substring(12, 14)));
            return c.getTimeInMillis();
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    static boolean active(Item item, long nowMs) { return nowMs >= item.fromMs && nowMs <= item.toMs; }

    // ---- coordinates -------------------------------------------------------------------------------

    /** UTM zone from the GeoJSON crs member: 25832 -> 32, 25833 -> 33, none/4326 -> 0 (already lon/lat). */
    static int zoneOf(Object crs) {
        if (!(crs instanceof Map)) return 0;
        Object props = ((Map<?, ?>) crs).get("properties");
        String name = props instanceof Map ? String.valueOf(((Map<?, ?>) props).get("name")) : "";
        if (name.contains("25833")) return 33;
        if (name.contains("25832")) return 32;
        if (name.contains("4326") || name.contains("CRS84")) return 0;
        throw new IllegalArgumentException("Unbekanntes Koordinatensystem: " + name);
    }

    /** {lon, lat} in WGS84, or null if the point is implausible. zone 0 = values already are lon/lat. */
    static double[] toWgs84(int zone, double x, double y) {
        double lon, lat;
        if (zone == 0) { lon = x; lat = y; }
        else {
            double[] ll = utmToWgs84(zone, x, y);
            lon = ll[0]; lat = ll[1];
        }
        if (!(lat > 40d && lat < 60d && lon > 3d && lon < 20d)) return null;
        return new double[] {lon, lat};
    }

    /** Inverse UTM (northern hemisphere, GRS80/WGS84), series after Snyder; error far below 1 m inside +-3 degrees. */
    static double[] utmToWgs84(int zone, double easting, double northing) {
        final double a = 6378137.0, f = 1 / 298.257222101, k0 = 0.9996;
        double e2 = f * (2 - f), ep2 = e2 / (1 - e2);
        double x = easting - 500000.0;
        double m = northing / k0;
        double mu = m / (a * (1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256));
        double e1 = (1 - Math.sqrt(1 - e2)) / (1 + Math.sqrt(1 - e2));
        double p = mu + (3 * e1 / 2 - 27 * Math.pow(e1, 3) / 32) * Math.sin(2 * mu)
                + (21 * e1 * e1 / 16 - 55 * Math.pow(e1, 4) / 32) * Math.sin(4 * mu)
                + (151 * Math.pow(e1, 3) / 96) * Math.sin(6 * mu)
                + (1097 * Math.pow(e1, 4) / 512) * Math.sin(8 * mu);
        double s = Math.sin(p), c = Math.cos(p), t = Math.tan(p);
        double n1 = a / Math.sqrt(1 - e2 * s * s);
        double t1 = t * t, c1 = ep2 * c * c;
        double r1 = a * (1 - e2) / Math.pow(1 - e2 * s * s, 1.5);
        double d = x / (n1 * k0);
        double lat = p - (n1 * t / r1) * (d * d / 2
                - (5 + 3 * t1 + 10 * c1 - 4 * c1 * c1 - 9 * ep2) * Math.pow(d, 4) / 24
                + (61 + 90 * t1 + 298 * c1 + 45 * t1 * t1 - 252 * ep2 - 3 * c1 * c1) * Math.pow(d, 6) / 720);
        double lon0 = (zone * 6 - 183) * Math.PI / 180.0;
        double lon = lon0 + (d - (1 + 2 * t1 + c1) * Math.pow(d, 3) / 6
                + (5 - 2 * c1 + 28 * t1 - 3 * c1 * c1 + 8 * ep2 + 24 * t1 * t1) * Math.pow(d, 5) / 120) / c;
        return new double[] {Math.toDegrees(lon), Math.toDegrees(lat)};
    }

    // ---- output ------------------------------------------------------------------------------------

    /** GeoJSON FeatureCollection (WGS84) of the closures that are in force at nowMs. Property k: "f" full, "p" restriction. */
    static String featureCollection(List<Item> items, long nowMs, boolean restrictions) {
        StringBuilder out = new StringBuilder(64 * 1024).append("{\"type\":\"FeatureCollection\",\"features\":[");
        boolean first = true;
        for (Item item : items) {
            if (!active(item, nowMs)) continue;
            if (item.kind == PART && !restrictions) continue;
            if (!first) out.append(',');
            first = false;
            out.append("{\"type\":\"Feature\",\"properties\":{\"k\":\"").append(item.kind == FULL ? 'f' : 'p')
                    .append("\"},\"geometry\":{\"type\":\"LineString\",\"coordinates\":[");
            for (int i = 0; i < item.lon.length; i++) {
                if (i > 0) out.append(',');
                out.append('[').append(coord(item.lon[i])).append(',').append(coord(item.lat[i])).append(']');
            }
            out.append("]}}");
            double[] mid = midpoint(item);
            out.append(",{\"type\":\"Feature\",\"properties\":{\"k\":\"").append(item.kind == FULL ? "sf" : "sp")
                    .append("\"},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
                    .append(coord(mid[0])).append(',').append(coord(mid[1])).append("]}}");
        }
        return out.append("]}").toString();
    }

    /** Point halfway along the line (by length): {lon, lat}. Where the sign is drawn. */
    static double[] midpoint(Item item) {
        int n = item.lon.length;
        if (n == 1) return new double[] {item.lon[0], item.lat[0]};
        double cos = Math.cos(Math.toRadians(item.lat[0]));
        double total = 0d;
        for (int i = 1; i < n; i++) total += Math.hypot((item.lon[i] - item.lon[i - 1]) * cos, item.lat[i] - item.lat[i - 1]);
        double half = total / 2d, run = 0d;
        for (int i = 1; i < n; i++) {
            double seg = Math.hypot((item.lon[i] - item.lon[i - 1]) * cos, item.lat[i] - item.lat[i - 1]);
            if (seg > 0d && run + seg >= half) {
                double t = (half - run) / seg;
                return new double[] {item.lon[i - 1] + (item.lon[i] - item.lon[i - 1]) * t,
                        item.lat[i - 1] + (item.lat[i] - item.lat[i - 1]) * t};
            }
            run += seg;
        }
        return new double[] {item.lon[n - 1], item.lat[n - 1]};
    }

    private static String coord(double v) {
        String s = String.format(Locale.US, "%.5f", v);
        return s;
    }

    static int countActive(List<Item> items, long nowMs, boolean restrictions) {
        int n = 0;
        for (Item item : items) if (active(item, nowMs) && (restrictions || item.kind == FULL)) n++;
        return n;
    }

    /** Active closure whose line passes closest to the point within maxMeters, or null (full closures win ties). */
    static Item nearest(List<Item> items, long nowMs, boolean restrictions, double lat, double lon, double maxMeters) {
        Item best = null;
        double bestDist = Double.MAX_VALUE;
        double mPerDegLat = 111_320.0, mPerDegLon = 111_320.0 * Math.cos(Math.toRadians(lat));
        for (Item item : items) {
            if (!active(item, nowMs)) continue;
            if (item.kind == PART && !restrictions) continue;
            double d = distance(item, lat, lon, mPerDegLat, mPerDegLon);
            if (d > maxMeters) continue;
            boolean closer = best == null || d < bestDist - 0.5
                    || (Math.abs(d - bestDist) <= 0.5 && item.kind == FULL && best.kind != FULL);
            if (closer) { best = item; bestDist = d; }
        }
        return best;
    }

    private static double distance(Item item, double lat, double lon, double mLat, double mLon) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < item.lon.length; i++) {
            double ax = (item.lon[i] - lon) * mLon, ay = (item.lat[i] - lat) * mLat;
            double bx = (item.lon[i + 1] - lon) * mLon, by = (item.lat[i + 1] - lat) * mLat;
            double dx = bx - ax, dy = by - ay;
            double len2 = dx * dx + dy * dy;
            double t = len2 <= 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len2));
            double px = ax + t * dx, py = ay + t * dy;
            best = Math.min(best, Math.sqrt(px * px + py * py));
        }
        return best;
    }

    /** Short text for the tap info: kind and street, place, reason, until when, detour. */
    static String describe(Item item) {
        StringBuilder s = new StringBuilder(item.art.isEmpty() ? "Sperrung" : item.art);
        if (!item.street.isEmpty()) s.append(" · ").append(item.street);
        String where = item.place;
        if (!item.detail.isEmpty() && !item.detail.equalsIgnoreCase("siehe Anlage"))
            where = where.isEmpty() ? item.detail : where + ", " + item.detail;
        if (!where.isEmpty()) s.append('\n').append(shorten(where, 110));
        if (!item.reason.isEmpty()) s.append('\n').append(shorten(item.reason, 90));
        s.append('\n').append("bis ").append(item.toText.trim().replaceAll("\\s+", " "));
        if (!item.detour.isEmpty()) s.append('\n').append("Umleitung: ").append(shorten(item.detour, 140));
        return s.toString();
    }

    private static String shorten(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
