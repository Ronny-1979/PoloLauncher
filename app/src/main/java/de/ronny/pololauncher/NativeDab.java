package de.ronny.pololauncher;

import android.content.Context;

/** Setting: DAB+ is received by the launcher itself (USB stick) instead of DABdream+. */
final class NativeDab {
    private NativeDab() {}

    static boolean enabled(Context c) {
        return c.getSharedPreferences("cockpit_media", Context.MODE_PRIVATE).getBoolean("native_dab", true);
    }

    /** Native DAB+ is used whenever the setting is on (the stick is looked for when playing). */
    static boolean active(Context c) {
        return enabled(c);
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences("cockpit_media", Context.MODE_PRIVATE).edit().putBoolean("native_dab", on).apply();
    }
}
