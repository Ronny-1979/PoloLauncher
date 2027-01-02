package de.ronny.pololauncher;

import android.content.Context;

/** Web radio player options of the radio page: buffer size and resuming after the start. */
final class PlayerSettings {
    private static final String PREFS = "launcher_audio";
    private static final String KEY_BUFFER = "webradio_buffer";
    private static final String KEY_RESUME = "webradio_autoresume";

    private PlayerSettings() {}

    static int buffer(Context c) {
        int v = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_BUFFER, BufferModes.DEFAULT);
        return BufferModes.clamp(v);
    }

    static void setBuffer(Context c, int mode) {
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_BUFFER, BufferModes.clamp(mode)).apply();
    }

    static boolean autoResume(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_RESUME, true);
    }

    static void setAutoResume(Context c, boolean on) {
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_RESUME, on).apply();
    }
}
