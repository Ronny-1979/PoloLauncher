package de.ronny.pololauncher;

/** What the web radio is doing right now (set by WebRadioService, read by the tile and the radio page). */
final class WebRadioState {
    private static volatile WebStation station;
    private static volatile boolean active;
    private static volatile boolean playing;
    private static volatile boolean buffering;
    private static volatile String title = "";
    private static volatile String error = "";

    private WebRadioState() {}

    /** The service is running with a station (playing, paused or buffering). */
    static boolean active() { return active; }
    static boolean playing() { return active && playing; }
    static boolean buffering() { return active && buffering; }
    static WebStation station() { return station; }
    static String title() { return title; }
    static String error() { return error; }

    static void set(WebStation s, boolean isActive, boolean isPlaying, boolean isBuffering) {
        station = s;
        active = isActive;
        playing = isPlaying;
        buffering = isBuffering;
    }

    static void setTitle(String t) { title = t == null ? "" : t; }
    static void setError(String e) { error = e == null ? "" : e; }

    static void clear() {
        active = false;
        playing = false;
        buffering = false;
        title = "";
    }
}
