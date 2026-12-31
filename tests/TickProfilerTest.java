package de.ronny.pololauncher;

public class TickProfilerTest {
    static int fails;
    static void check(boolean ok, String name) { if (!ok) { fails++; System.out.println("FAIL: " + name); } }

    public static void main(String[] args) {
        TickProfiler p = new TickProfiler(new String[] {"a", "b"}, 1000L);
        check(p.report(0L) == null, "first call only starts the clock");
        // two ticks: a = 1 ms / 3 ms, b = 2 ms / 2 ms
        p.start(0L); p.mark(0, 1_000_000L); p.mark(1, 3_000_000L); p.end(3_000_000L);
        p.start(10_000_000L); p.mark(0, 13_000_000L); p.mark(1, 15_000_000L); p.end(15_000_000L);
        check(p.report(500L) == null, "too early");
        String line = p.report(1000L);
        check(line != null && line.contains("Ø 4,0 ms") && line.contains("max 5,0 ms") && line.contains("(2×)"), "totals: " + line);
        check(line != null && line.contains("a 2,0/3,0") && line.contains("b 2,0/2,0"), "sections: " + line);
        check(p.report(5000L) == null, "nothing measured since the last report");
        p.start(0L); p.mark(0, 500_000L); p.mark(1, 600_000L); p.end(600_000L);
        String second = p.report(5000L);
        check(second != null && second.contains("(1×)") && second.contains("a 0,5/0,5"), "counters were reset: " + second);
        System.out.println(fails == 0 ? "TickProfilerTest OK" : "TickProfilerTest FAILED");
        if (fails != 0) System.exit(1);
    }
}
