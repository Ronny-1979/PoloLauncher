package de.ronny.pololauncher;

import android.content.Context;

import java.util.concurrent.CopyOnWriteArrayList;

/** Loudness levelling mode (off / medium / strong), shared by web radio and DAB+. */
final class LoudnessSetting {
    static final String[] LABELS = {"Aus", "Mittel", "Stark"};
    private static final String PREFS = "launcher_audio";
    private static final String KEY = "leveling";
    private static volatile int mode;
    private static volatile boolean loaded;
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    private LoudnessSetting() {}

    static int mode(Context c) {
        if (!loaded) {
            mode = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, LoudnessLeveler.OFF);
            loaded = true;
        }
        return mode;
    }

    /** Current mode without touching storage (audio thread); call {@link #mode(Context)} once beforehand. */
    static int cached() { return mode; }

    static void set(Context c, int value) {
        int v = Math.max(0, Math.min(2, value));
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, v).apply();
        mode = v;
        loaded = true;
        for (Runnable r : LISTENERS) r.run();
    }

    static void listen(Runnable r) { LISTENERS.add(r); }

    static void unlisten(Runnable r) { LISTENERS.remove(r); }
}
