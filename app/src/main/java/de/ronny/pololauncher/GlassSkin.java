package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;

/**
 * Flaechen und Farben fuer Einstellungen, Unterseiten und Dialoge. Es gibt nur noch den
 * MBUX-Stil: Alles liefert die schlichten Varianten aus {@link MbuxTheme}.
 */
final class GlassSkin {
    static final int TEXT = MbuxTheme.TEXT;
    static final int MUTED = MbuxTheme.MUTED;
    static final int ACCENT = MbuxTheme.ACCENT;
    static final int GREEN = 0xff62e68d;
    static final int WARNING = 0xffff8b72;

    private GlassSkin() {}

    /** Dunkler Dialog passend zum Stil. */
    static android.app.AlertDialog.Builder dialog(Context c) {
        return new android.app.AlertDialog.Builder(c, android.R.style.Theme_Material_Dialog_Alert);
    }

    static Drawable background(Context c) {
        return MbuxTheme.background(c);
    }

    static Drawable panel(Context c, boolean bright) {
        return MbuxTheme.card(c, 22);
    }

    static Drawable chip(Context c) {
        return MbuxTheme.card(c, 15);
    }

    static RippleDrawable touch(Context c, boolean selected) {
        return MbuxTheme.touch(c, selected);
    }
}
