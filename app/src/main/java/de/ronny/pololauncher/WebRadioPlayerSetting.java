package de.ronny.pololauncher;

import android.content.Context;

/** Which player plays web radio: the system MediaPlayer (default) or the optional Media3 player. */
final class WebRadioPlayerSetting {
    private static final String PREFS = "launcher_audio";
    private static final String KEY = "webradio_media3";

    private WebRadioPlayerSetting() {}

    static boolean media3(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false);
    }

    static void setMedia3(Context c, boolean enabled) {
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, enabled).apply();
    }
}
