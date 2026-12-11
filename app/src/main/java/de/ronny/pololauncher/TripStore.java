package de.ronny.pololauncher;

import android.content.Context;
import android.content.SharedPreferences;

/** Letzte fertige Fahrt (zum Anzeigen) und der Schalter für die Fahrt-Zusammenfassung. */
final class TripStore {
    private static final String NAME = "trip_summary";
    /** Eine fertige Fahrt wird nur gezeigt, wenn sie nicht länger als so lange her ist. */
    static final long SHOW_WITHIN_MS = 20L * 60_000L;

    private TripStore() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", true); }

    static void setEnabled(Context c, boolean value) { prefs(c).edit().putBoolean("enabled", value).apply(); }

    static void save(Context c, TripSummary.Result r, long wallNowMs) {
        prefs(c).edit().putBoolean("pending", true)
                .putFloat("km", (float) r.distanceKm).putLong("ms", r.durationMs)
                .putFloat("speed", (float) r.averageSpeedKmh)
                .putFloat("cons", Double.isNaN(r.averageConsumption) ? -1f : (float) r.averageConsumption)
                .putLong("at", wallNowMs).apply();
    }

    /** Die noch nicht gezeigte, frische Fahrt oder null. */
    static TripSummary.Result pending(Context c, long wallNowMs) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("pending", false)) return null;
        long age = wallNowMs - p.getLong("at", 0L);
        if (age < 0L || age > SHOW_WITHIN_MS) return null;
        float cons = p.getFloat("cons", -1f);
        return new TripSummary.Result(p.getFloat("km", 0f), p.getLong("ms", 0L), p.getFloat("speed", 0f),
                cons < 0f ? Double.NaN : cons);
    }

    static void markShown(Context c) { prefs(c).edit().putBoolean("pending", false).apply(); }
}
