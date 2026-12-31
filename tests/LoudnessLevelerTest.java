package de.ronny.pololauncher;

public class LoudnessLevelerTest {
    static int fails;
    static void check(boolean ok, String name) { if (!ok) { fails++; System.out.println("FAIL: " + name); } }

    /** Plays a sine of the given RMS level for the given seconds; returns the RMS (dBFS) of the last second. */
    static double run(LoudnessLeveler l, double inDb, double seconds, int mode) {
        int rate = 48000, ch = 2, chunk = 1024;
        double amp = Math.pow(10, inDb / 20) * Math.sqrt(2) * 32768;
        short[] buf = new short[chunk * ch];
        long total = (long) (seconds * rate);
        long t = 0;
        double sum = 0; long cnt = 0;
        while (t < total) {
            for (int f = 0; f < chunk; f++) {
                short v = (short) Math.round(Math.min(32767, amp) * Math.sin(2 * Math.PI * 440 * (t + f) / rate));
                buf[f * ch] = v; buf[f * ch + 1] = v;
            }
            l.process(buf, buf.length, ch, rate, mode);
            if (t > total - rate) for (short v : buf) { sum += (double) v * v; cnt++; }
            t += chunk;
        }
        return 10 * Math.log10(sum / cnt / (32768.0 * 32768.0) + 1e-12);
    }

    public static void main(String[] args) {
        // off: bytes unchanged
        short[] a = {100, -200, 300, -400};
        short[] b = a.clone();
        new LoudnessLeveler().process(b, 4, 2, 48000, LoudnessLeveler.OFF);
        check(java.util.Arrays.equals(a, b), "off leaves the signal alone");

        double loud = run(new LoudnessLeveler(), -9, 40, LoudnessLeveler.MEDIUM);
        check(loud < -15.5 && loud > -19.5, "loud station is brought down to about -18 (" + loud + ")");
        double quiet = run(new LoudnessLeveler(), -26, 60, LoudnessLeveler.MEDIUM);
        check(quiet > -21 && quiet < -19, "quiet station is raised, limited to +6 dB (" + quiet + ")");
        double quietStrong = run(new LoudnessLeveler(), -26, 60, LoudnessLeveler.STRONG);
        check(quietStrong > -19 && quietStrong < -17, "strong raises up to the target (" + quietStrong + ")");
        double silence = run(new LoudnessLeveler(), -90, 20, LoudnessLeveler.STRONG);
        check(silence < -85, "silence is not pumped up (" + silence + ")");

        // the difference between two stations gets smaller
        LoudnessLeveler l = new LoudnessLeveler();
        double s1 = run(l, -10, 40, LoudnessLeveler.MEDIUM);
        double s2 = run(l, -24, 60, LoudnessLeveler.MEDIUM);
        check(Math.abs(s1 - s2) < 6, "14 dB difference shrinks (" + s1 + " / " + s2 + ")");

        // no clipping, even with a hot signal after a quiet one
        LoudnessLeveler hot = new LoudnessLeveler();
        run(hot, -30, 30, LoudnessLeveler.STRONG);
        short[] buf = new short[2048];
        for (int i = 0; i < buf.length; i++) buf[i] = (short) ((i / 2) % 2 == 0 ? 30000 : -30000);
        hot.process(buf, buf.length, 2, 48000, LoudnessLeveler.STRONG);
        int peak = 0;
        for (short v : buf) peak = Math.max(peak, Math.abs(v));
        check(peak <= 31000, "limiter holds the peak (" + peak + ")");

        System.out.println(fails == 0 ? "LoudnessLevelerTest OK" : "LoudnessLevelerTest FAILED");
        if (fails != 0) System.exit(1);
    }
}
