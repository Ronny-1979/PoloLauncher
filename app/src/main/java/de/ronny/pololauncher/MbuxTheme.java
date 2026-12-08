package de.ronny.pololauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

/**
 * Optionales Aussehen "MBUX-Stil" (dunkles Glas, grosse Rundungen, eine Akzentfarbe).
 * Eigene Gestaltung nach dem Konzeptbild, kein Material von Mercedes-Benz. Standardmaessig aus;
 * ohne eingeschaltetes Theme wird nichts davon benutzt.
 */
final class MbuxTheme {
    static final int ACCENT = 0xff44b0ff;
    static final int TEXT = 0xffeaf1ff;
    static final int MUTED = 0xff9fb0cf;
    static final int ON_ACCENT = 0xff04101f;
    private static final String PREFS = "launcher_theme";
    private static final String KEY_MBUX = "mbux";

    private MbuxTheme() {}

    static boolean enabled(Context c) {
        return prefs(c).getBoolean(KEY_MBUX, false);
    }

    static void setEnabled(Context c, boolean value) {
        prefs(c).edit().putBoolean(KEY_MBUX, value).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Hintergrund: dunkelblauer Verlauf, oben links heller (radial). */
    static Drawable background(Context c) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff15233f, 0xff0a1020, 0xff060a14});
        d.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        d.setGradientCenter(0.28f, 0.18f);
        d.setGradientRadius(dp(c, 900));
        return d;
    }

    /** Glas-Karte: rgba(16,25,44,.78) mit feinem hellem Rand. */
    static Drawable card(Context c, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xc7101a2c);
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(dp(c, 1), 0x14ffffff);
        return d;
    }

    /** Nur der feine Rand, fuer Flaechen die selbst nichts fuellen (Karte). */
    static Drawable border(Context c, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x00000000);
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(dp(c, 1), 0x14ffffff);
        return d;
    }

    /** Helle Kachel (App-Platz, Wertefeld): rgba(255,255,255,.08). */
    static Drawable tile(Context c, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x14ffffff);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    /** Kleine Statuskapsel oben rechts: rgba(255,255,255,.07). */
    static Drawable pill(Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x12ffffff);
        d.setCornerRadius(dp(c, 999));
        return d;
    }

    static Drawable circle(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    /** Platzhalter hinter dem Cover. */
    static Drawable coverBackground(Context c, int radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff223a66, 0xff0f1b33});
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    static Drawable divider() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x1affffff, 0x1affffff});
    }

    private static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }
}
