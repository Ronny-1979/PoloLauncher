package de.ronny.pololauncher;

import java.io.IOException;
import java.util.List;

/** What the DAB service needs from a stick: scan, play, stop, signal level. */
abstract class DabReceiver {
    interface Transport {
        int write(int endpoint, byte[] data, int timeoutMs) throws IOException;
        int read(int endpoint, byte[] buffer, int timeoutMs) throws IOException;
        void close();
    }

    interface Listener {
        /** 16-bit little-endian interleaved PCM, whole sample frames; always from the same thread. */
        void onPcm(byte[] data, int sampleRate, int channels);
        default void onStarted() {}
        default void onServiceNotFound() {}
        default void onText(String text) {}
        default void onSlide(byte[] bytes) {}
        /** One AAC access unit with its AudioSpecificConfig. */
        default void onAac(byte[] asc, byte[] accessUnit, int outputRate) {}
        /** Audio that was lost on air: play this many milliseconds of silence to keep time. */
        default void onSilence(int ms) {}
    }

    interface ScanProgress { void onProgress(int percent, int found); }
    interface Sleeper { void sleep(long ms) throws InterruptedException; }
    interface Clock { long nowMs(); }
    interface Log { void line(String text); }

    abstract String description();

    /** Scans the band; blocks until done. Progress is reported as percent and number of stations found so far. */
    abstract List<DabEntry> scan(ScanProgress progress, long timeoutMs) throws IOException, InterruptedException;

    /** Starts the service; returns quickly, audio and text arrive through the listener. */
    abstract void play(DabEntry service, boolean serviceFollowing) throws InterruptedException;

    abstract void stop();

    abstract void close();

    /** 0..5, or -1 before the first reading. */
    abstract int level();

    /** Milliseconds since the stick last answered. */
    abstract long silentForMs();
}
