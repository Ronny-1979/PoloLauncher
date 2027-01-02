package de.ronny.pololauncher;

/** Buffer sizes of the web radio player (Media3 load control), without Android dependencies. */
final class BufferModes {
    static final String[] LABELS = {"Klein", "Normal", "Groß"};
    static final int DEFAULT = 1;
    /** minBuffer, maxBuffer, bufferForPlayback, bufferForPlaybackAfterRebuffer (ms) per mode. */
    private static final int[][] MS = {
            {5_000, 15_000, 1_000, 2_000},
            {15_000, 50_000, 2_500, 5_000},
            {30_000, 120_000, 5_000, 10_000}};

    private BufferModes() {}

    static int clamp(int mode) { return Math.max(0, Math.min(MS.length - 1, mode)); }

    static int[] ms(int mode) { return MS[clamp(mode)].clone(); }
}
