package de.ronny.pololauncher;

import android.app.Application;

/** Process-wide initialization that must run before any launcher Activity. */
public final class PoloApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        CrashReporter.install(this);
        UiStallWatchdog.start(this);
        if (CrashReporter.hasCrash(this))
            DiagLog.add("Vorheriger App-Absturz gespeichert: " + CrashReporter.summary(this));
        // If ACC/Android killed a running Germany build, the persisted request survives the process.
        // START_REDELIVER_INTENT is the primary recovery path; this is the vendor-firmware fallback.
        // A power cut while a map file was being swapped can leave only the ".bak" of the old one: put it back first.
        // On a worker thread: listing the glyph folders must not delay the start.
        final android.content.Context app = this;
        Thread repair = new Thread(() -> {
            int repaired = GermanyOfflineStore.recoverInterruptedSwaps(app);
            if (repaired > 0) DiagLog.add("Karten: " + repaired + " unterbrochene Dateiersetzung(en) bereinigt");
        }, "map-file-repair");
        repair.setDaemon(true);
        repair.start();
        GermanyOfflineStore.autoResumePending(this);
    }
}
