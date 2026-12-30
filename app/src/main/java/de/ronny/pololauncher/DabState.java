package de.ronny.pololauncher;

/** What the built-in DAB+ receiver is doing besides playing (scan, reception, stick, slideshow); the playing station lives in WebRadioState. */
final class DabState {
    private static volatile boolean scanning;
    private static volatile int scanPercent;
    private static volatile int scanFound;
    private static volatile int level = -1;
    private static volatile boolean following;
    private static volatile String status = "";
    private static volatile byte[] slide;
    private static volatile int scanVersion;

    private DabState() {}

    static boolean scanning() { return scanning; }
    static int scanPercent() { return scanPercent; }
    static int scanFound() { return scanFound; }
    /** Reception 0..5, -1 unknown. */
    static int level() { return level; }
    static boolean following() { return following; }
    /** Short status line, e.g. "Stick nicht gefunden"; empty when all is well. */
    static String status() { return status; }
    static byte[] slide() { return slide; }
    /** Counts finished scans so a page knows when to reload the list. */
    static int scanVersion() { return scanVersion; }

    static void setScan(boolean on, int percent, int found) { scanning = on; scanPercent = percent; scanFound = found; }
    static void scanFinished() { scanning = false; scanVersion++; }
    static void setReception(int newLevel, boolean newFollowing) { level = newLevel; following = newFollowing; }
    static void setStatus(String s) { status = s == null ? "" : s; }
    static void setSlide(byte[] bytes) { slide = bytes; }
}
