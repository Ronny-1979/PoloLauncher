package de.ronny.pololauncher;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;

/**
 * Versucht, den echten Pegel des Ausgabetons mitzulesen (Android-Visualizer auf der Ausgabe-Mischung).
 * Das braucht die Berechtigung "Audio aufnehmen"; ob der DAB-Ton dieses Radios überhaupt durch Android läuft,
 * zeigt sich erst im Betrieb: kommt nur Stille an, bleiben die Anzeigen leer.
 */
final class AudioLevelTap {
    private static final AudioLevelTap SHARED = new AudioLevelTap();
    private int users;
    private Context appContext;

    /** One tap for the tile and the big popup: two Visualizers on the output mix disturbed each other. */
    static AudioLevelTap shared() { return SHARED; }

    /** A display starts using the tap; the first one starts the Visualizer. */
    synchronized void acquire(Context context) {
        appContext = context.getApplicationContext();
        users++;
        if (visualizer == null) start(appContext);
    }

    /** A display is done with the tap; the last one stops the Visualizer. */
    synchronized void release() {
        users = Math.max(0, users - 1);
        if (users == 0) stop();
    }

    /** A new player started: the Visualizer may have lost the output, so it is created again while displays use it. */
    synchronized void restart() {
        if (users <= 0 || appContext == null) return;
        stop();
        start(appContext);
    }

    private Visualizer visualizer;
    private volatile float level;
    private volatile float[] bands = new float[LevelMeter.SPECTRUM_BANDS];
    private volatile float gain = LevelMeter.gainForStep(LevelMeter.DEFAULT_STEP);

    void setGain(float value) { gain = value; }

    boolean start(Context context) {
        if (visualizer != null) return true;
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false;
        try {
            Visualizer v = new Visualizer(0);
            v.setEnabled(false);
            v.setCaptureSize(Math.min(Visualizer.getCaptureSizeRange()[1], Math.max(Visualizer.getCaptureSizeRange()[0], 256)));
            v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer vis, byte[] wave, int samplingRate) {
                    level = LevelMeter.levelFromWaveform(wave, gain);
                }
                @Override public void onFftDataCapture(Visualizer vis, byte[] fft, int samplingRate) {
                    bands = LevelMeter.bandsFromFft(fft, LevelMeter.SPECTRUM_BANDS, gain);
                }
            }, Visualizer.getMaxCaptureRate() / 2, true, true);
            v.setEnabled(true);
            visualizer = v;
            return true;
        } catch (Throwable t) {
            visualizer = null;
            return false;
        }
    }

    void stop() {
        Visualizer v = visualizer;
        visualizer = null;
        if (v == null) return;
        try { v.setEnabled(false); } catch (Throwable ignored) {}
        try { v.release(); } catch (Throwable ignored) {}
    }

    float level() { return level; }

    float[] bands() { return bands; }
}
