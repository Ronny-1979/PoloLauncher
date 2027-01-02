package de.ronny.pololauncher;

public class PlayerSettingsTest {
    static int fails;
    static void check(boolean ok, String name) { if (!ok) { fails++; System.out.println("FAIL: " + name); } }

    public static void main(String[] args) {
        for (int mode = -3; mode < 6; mode++) {
            int[] ms = BufferModes.ms(mode);
            check(ms.length == 4, "four values for mode " + mode);
            // Media3 requires: max >= min >= forPlayback and min >= afterRebuffer
            check(ms[1] >= ms[0] && ms[0] >= ms[2] && ms[0] >= ms[3] && ms[2] > 0, "valid buffer durations for mode " + mode);
        }
        check(BufferModes.ms(0)[0] < BufferModes.ms(1)[0] && BufferModes.ms(1)[0] < BufferModes.ms(2)[0], "buffer grows with mode");
        check(BufferModes.clamp(-1) == 0 && BufferModes.clamp(9) == 2, "clamp");
        check(BufferModes.LABELS.length == 3 && BufferModes.DEFAULT == 1, "labels and default");
        System.out.println(fails == 0 ? "PlayerSettingsTest OK" : "PlayerSettingsTest FAILED");
        if (fails != 0) System.exit(1);
    }
}
