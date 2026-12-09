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

    /** Hintergrund: reines Schwarz (OLED), die Karten heben sich selbst ab. */
    static Drawable background(Context c) {
        return new android.graphics.drawable.ColorDrawable(0xff000000);
    }

    /** Glas-Karte: dunkel mit sehr leichtem Verlauf und feinem Rand (bewusst dezent). */
    static Drawable card(Context c, int radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff0e141d, 0xff090d14});
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(dp(c, 1), 0x22ffffff);
        return d;
    }

    /** Nur der feine Rand, fuer Flaechen die selbst nichts fuellen (Karte). */
    static Drawable border(Context c, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x00000000);
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(dp(c, 1), 0x22ffffff);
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

    /** Tippbare Flaeche fuer Menues: Karte, gewaehlt mit Akzentrand. */
    static android.graphics.drawable.RippleDrawable touch(Context c, boolean selected) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                selected ? new int[]{0xff10243a, 0xff0b1828} : new int[]{0xff0e141d, 0xff090d14});
        d.setCornerRadius(dp(c, 17));
        d.setStroke(dp(c, selected ? 2 : 1), selected ? 0xaa44b0ff : 0x22ffffff);
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x3644b0ff), d, null);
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
