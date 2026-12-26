package de.ronny.pololauncher;

import java.util.Locale;

/** Pure rules for the two fixed petrol stations: matching Tankerkönig list entries, formatting, comparison. */
final class FuelPriceLogic {
    /** Fixed targets, in display order. */
    static final String[] LABELS = {"MK-T", "HEM"};
    static final String[] PLACES = {"oschatz", "dahlen"};
    /** All stations in the popup (the first two also sit in the bottom bar). */
    static final String[] ALL_NAMES = {"Marktkauf", "HEM", "Aral", "Total", "bft"};
    static final String[] ALL_PLACES = {"Oschatz", "Dahlen", "Oschatz", "Lonnewitz", "Dahlen"};
    static final String[] ALL_SHORT = {"MK", "HEM", "AR", "TO", "bft"};
    /** Tankerkönig ids that are known; "" = looked up by name via the list search. */
    static final String[] FIXED_IDS = {"", "",
            "e1cd3d90-f0ba-4287-85ff-c0e31660cb5c",
            "62c5b3e1-6d19-424e-a8ca-3c3ea7c5946a",
            "aa370740-2b57-4b02-84f7-e13fbb9b73ab"};
    /** Search centre between Oschatz and Dahlen (Sachsen) and radius in km (API maximum is 25). */
    static final double CENTER_LAT = 51.30d, CENTER_LNG = 13.05d;
    static final int RADIUS_KM = 12;
    static final long PRICE_STALE_MS = 60L * 60L * 1000L;

    private FuelPriceLogic() {}

    static boolean matches(int target, String name, String brand, String place) {
        if (target < 0 || target >= LABELS.length) return false;
        String p = lower(place);
        if (!p.contains(PLACES[target])) return false;
        String n = lower(name) + " | " + lower(brand);
        if (target == 0) return n.contains("marktkauf");
        return java.util.regex.Pattern.compile("(^|[^a-zäöüß])hem([^a-zäöüß]|$)").matcher(n).find();
    }

    static String price(double euro) {
        if (!(euro > 0.5d) || euro > 9.999d) return "--";
        // The pump's 9/10 cent is left out on purpose: 2,199 is shown as 2,19 (cut off, not rounded).
        double cut = Math.floor(euro * 100d + 1e-6d) / 100d;
        return String.format(Locale.GERMANY, "%.2f €", cut);
    }

    static boolean hasPrice(double euro) { return euro > 0.5d && euro < 10d; }

    /**
     * Text, wenn kein gültiger Preis vorliegt: Wurde die Tankstelle schon einmal abgefragt und kommt kein Preis
     * mehr, gilt sie als geschlossen; ohne Tankstelle zeigt sich die Notiz (z. B. "offline"), sonst "--".
     */
    static String noPriceText(boolean hasStationId, long fetchedAtMs, String note) {
        if (!hasStationId) return note == null || note.isEmpty() ? "--" : note;
        return fetchedAtMs > 0L ? "geschlossen" : "--";
    }

    /** Index of the cheaper station among valid prices, or -1 if fewer than two valid prices / equal. */
    static int cheaper(double a, double b) {
        boolean va = a > 0.5d && a < 10d, vb = b > 0.5d && b < 10d;
        if (!va || !vb) return -1;
        if (Math.abs(a - b) < 0.0005d) return -1;
        return a < b ? 0 : 1;
    }

    private static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }
}
