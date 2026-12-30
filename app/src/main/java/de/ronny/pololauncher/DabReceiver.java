package de.ronny.pololauncher;

import java.io.IOException;
import java.util.List;

/** What the DAB service needs from a stick: scan, play, stop, signal level. One implementation per stick family. */
abstract class DabReceiver {
    abstract String description();

    /** Scans the band; blocks until done. Progress is reported as percent and number of stations found so far. */
    abstract List<DabEntry> scan(DabTuner.ScanProgress progress, long timeoutMs) throws IOException, InterruptedException;

    /** Starts the service; returns quickly, audio and text arrive through the listener. */
    abstract void play(DabEntry service, boolean serviceFollowing) throws InterruptedException;

    abstract void stop();

    abstract void close();

    /** 0..5, or -1 before the first reading. */
    abstract int level();

    abstract boolean following();

    /** Milliseconds since the stick last answered. */
    abstract long silentForMs();
}
