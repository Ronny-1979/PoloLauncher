package de.ronny.pololauncher;

public final class EveningDimTest {
    private static int failures;
    private static void check(boolean ok, String what) { if (!ok) { failures++; System.err.println("FAIL: " + what); } }
    private static int alpha(int c) { return c >>> 24; }

    public static void main(String[] args) {
        check(EveningDim.colorFor(30d) == 0, "no dimming in full daylight");
        check(EveningDim.colorFor(Double.NaN) == 0, "unknown elevation gives nothing");
        check(alpha(EveningDim.colorFor(-30d)) == 0x2e, "full night alpha");
        int previous = 0;
        for (double e = 8d; e >= -12d; e -= 0.5d) {
            int a = alpha(EveningDim.colorFor(e));
            check(a >= previous - 0 && a - previous <= 6, "alpha grows smoothly at " + e + " (" + previous + " -> " + a + ")");
            previous = a;
        }
        check(alpha(EveningDim.colorFor(0d)) > 0 && alpha(EveningDim.colorFor(0d)) < 0x2e, "dusk is in between");
        if (failures > 0) { System.err.println(failures + " failures"); System.exit(1); }
        System.out.println("EveningDimTest: all cases passed");
    }
}
