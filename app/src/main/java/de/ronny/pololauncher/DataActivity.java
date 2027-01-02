package de.ronny.pololauncher;

/**
 * Turns the device's total sent/received byte counters into "sending" / "receiving" flags for the two status arrows.
 * A flag is lit when at least {@link #MIN_BYTES} moved since the last call and stays lit for one more call, so short bursts
 * are visible. Pure logic; the caller reads the counters (android.net.TrafficStats).
 */
final class DataActivity {
    static final long MIN_BYTES = 300L;
    private long lastRx = -1L, lastTx = -1L;
    private int rxHold, txHold;
    private boolean supported = true;

    /** @return false when the counters are not available on this device (value below 0). */
    boolean supported() { return supported; }

    /** Feeds the current counters; call every ~500 ms. */
    void update(long rx, long tx) {
        if (rx < 0 || tx < 0) { supported = false; rxHold = 0; txHold = 0; lastRx = -1L; lastTx = -1L; return; }
        supported = true;
        // A counter that went backwards (reboot of the counter, network switch) is a new start, not traffic.
        boolean gotData = lastRx >= 0 && rx >= lastRx && rx - lastRx >= MIN_BYTES;
        boolean sentData = lastTx >= 0 && tx >= lastTx && tx - lastTx >= MIN_BYTES;
        lastRx = rx;
        lastTx = tx;
        rxHold = gotData ? 2 : Math.max(0, rxHold - 1);
        txHold = sentData ? 2 : Math.max(0, txHold - 1);
    }

    /** Forget the last reading (other network interface): the next update only sets the start value. */
    void reset() { lastRx = -1L; lastTx = -1L; rxHold = 0; txHold = 0; }

    boolean receiving() { return rxHold > 0; }

    boolean sending() { return txHold > 0; }
}
