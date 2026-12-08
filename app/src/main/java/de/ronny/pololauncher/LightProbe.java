package de.ronny.pololauncher;

import android.content.Context;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

/**
 * Reine Diagnose: schreibt ins Diagnose-Log, was sich in den Android-Einstellungen aendert
 * (System, Secure, Global) und wie der Nachtmodus steht. Zweck: herausfinden, ob das Radio das
 * Licht-Signal (orange Leitung) an Android weitergibt. Aendert kein Verhalten der App.
 */
final class LightProbe {
    private static final int MAX_ENTRIES = 300;
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int logged;
    private boolean running;
    private final ContentObserver observer = new ContentObserver(handler) {
        @Override public void onChange(boolean selfChange, Uri uri) {
            report(uri);
        }
        @Override public void onChange(boolean selfChange) {
            report(null);
        }
    };

    LightProbe(Context context) {
        this.context = context.getApplicationContext();
    }

    void start() {
        if (running) return;
        running = true;
        try {
            context.getContentResolver().registerContentObserver(Settings.System.CONTENT_URI, true, observer);
            context.getContentResolver().registerContentObserver(Settings.Secure.CONTENT_URI, true, observer);
            context.getContentResolver().registerContentObserver(Settings.Global.CONTENT_URI, true, observer);
        } catch (RuntimeException e) {
            DiagLog.add("Licht-Diagnose: Beobachter nicht moeglich " + e.getClass().getSimpleName());
        }
        DiagLog.add("Licht-Diagnose gestartet: " + state());
    }

    void stop() {
        if (!running) return;
        running = false;
        try { context.getContentResolver().unregisterContentObserver(observer); }
        catch (RuntimeException ignored) {}
    }

    private String state() {
        StringBuilder out = new StringBuilder();
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        out.append("uiMode=").append(night == Configuration.UI_MODE_NIGHT_YES ? "NACHT"
                : night == Configuration.UI_MODE_NIGHT_NO ? "TAG" : "?");
        try {
            out.append(" helligkeit=").append(Settings.System.getInt(context.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, -1));
        } catch (RuntimeException ignored) {}
        return out.toString();
    }

    private void report(Uri uri) {
        if (logged >= MAX_ENTRIES) return;
        logged++;
        String name = uri == null ? "?" : String.valueOf(uri.getLastPathSegment());
        String value = "";
        try {
            if (uri != null && uri.toString().contains("/system/"))
                value = "=" + Settings.System.getString(context.getContentResolver(), name);
            else if (uri != null && uri.toString().contains("/secure/"))
                value = "=" + Settings.Secure.getString(context.getContentResolver(), name);
            else if (uri != null && uri.toString().contains("/global/"))
                value = "=" + Settings.Global.getString(context.getContentResolver(), name);
        } catch (RuntimeException ignored) {}
        String shown = uri == null ? "?" : uri.toString().replaceAll("^content://settings/", "");
        DiagLog.add("Licht-Diagnose: Einstellung " + shown + value + " | " + state());
    }
}
