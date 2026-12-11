package de.ronny.pololauncher;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;

/**
 * Versucht, den echten Pegel des Ausgabetons mitzulesen (Android-Visualizer auf der Ausgabe-Mischung).
 * Das braucht die Berechtigung "Audio aufnehmen"; ob der DAB-Ton dieses Radios überhaupt durch Android läuft,
 * zeigt sich erst im Betrieb: kommt nur Stille an, bleibt {@link #sawSignal()} false und die Anzeige simuliert.
 */
final class AudioLevelTap {
    private Visualizer visualizer;
    private volatile float level;
    private volatile float[] bands = new float[LevelMeter.SPECTRUM_BANDS];
    private volatile boolean sawSignal;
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
                    if (LevelMeter.hasSignal(wave)) sawSignal = true;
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

    /** Mindestens einmal kam echter Ton an (nicht nur Stille). */
    boolean sawSignal() { return sawSignal; }
}
