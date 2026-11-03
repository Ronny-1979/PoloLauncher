package de.ronny.pololauncher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * Grobe Umrisse (Bounding Boxes) aller Karten-Regionen aus {@link RegionCatalog}.
 *
 * Der Offline-Stil bekommt pro Paket eine eigene MapLibre-Quelle samt rund 200 Ebenen. Alle 14
 * gleichzeitig zu laden wuerde die Karte unnoetig ausbremsen; es werden nur die Pakete eingebunden,
 * die an der aktuellen Position (plus Puffer) liegen. Reine Java-Klasse, ohne Android-Abhaengigkeit.
 */
final class GermanyRegionIndex {
    /** Alle Katalog-Regionen (Deutschland zuerst, Reihenfolge wie GermanyOfflineStore.REGION_KEYS). */
    static final String[] KEYS = RegionCatalog.keys();

    /** Installierte Regionen; null = alle (Tests). Nur diese werden an der Position ausgewaehlt. */
    private static volatile java.util.Set<String> available;

    static void setAvailable(java.util.Set<String> keys) { available = keys; }

    private static boolean usable(int index) {
        java.util.Set<String> a = available;
        return a == null || a.contains(KEYS[index]);
    }

    private GermanyRegionIndex() {}

    /** Abstand zur Box in Grad (Laengengrad mit cos(lat) gewichtet); 0 = innerhalb. */
    static double distanceDegrees(int index, double lat, double lon) {
        double[] b = RegionCatalog.at(index).box;
        double dLat = lat < b[1] ? b[1] - lat : lat > b[3] ? lat - b[3] : 0d;
        double dLon = lon < b[0] ? b[0] - lon : lon > b[2] ? lon - b[2] : 0d;
        dLon *= Math.cos(Math.toRadians(lat));
        return Math.hypot(dLat, dLon);
    }

    private static double area(int index) {
        double[] b = RegionCatalog.at(index).box;
        return (b[2] - b[0]) * (b[3] - b[1]);
    }

    /**
     * Bis zu {@code max} Pakete, deren Box naeher als {@code marginDegrees} liegt, nach Naehe
     * sortiert (bei Gleichstand kleinere Box zuerst, damit z. B. Hamburg vor Niedersachsen steht).
     * Die Sortierung ist unabhaengig vom Rand: ein kleinerer Rand liefert immer ein Praefix.
     */
    static List<String> select(double lat, double lon, double marginDegrees, int max) {
        Integer[] order = new Integer[KEYS.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        final double[] dist = new double[KEYS.length];
        for (int i = 0; i < dist.length; i++) dist[i] = distanceDegrees(i, lat, lon);
        Arrays.sort(order, (a, b) -> {
            int c = Double.compare(dist[a], dist[b]);
            if (c != 0) return c;
            c = Double.compare(area(a), area(b));
            return c != 0 ? c : Integer.compare(a, b);
        });
        List<String> out = new ArrayList<>();
        for (int idx : order) {
            if (out.size() >= max) break;
            if (dist[idx] <= marginDegrees && usable(idx)) out.add(KEYS[idx]);
        }
        return out;
    }

    /** True, wenn alle Pakete in Sichtnaehe (kleiner Rand) bereits im aktuellen Stil stecken. */
    static boolean covered(Collection<String> loaded, double lat, double lon, double marginDegrees, int max) {
        return loaded.containsAll(select(lat, lon, marginDegrees, max));
    }

    /** Position ausserhalb aller Pakete (Ausland): nichts auswaehlbar. */
    static boolean insideGermanyPackages(double lat, double lon) {
        return !select(lat, lon, 0.0d, 1).isEmpty();
    }
}
