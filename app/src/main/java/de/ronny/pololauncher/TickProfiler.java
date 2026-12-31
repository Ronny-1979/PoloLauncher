package de.ronny.pololauncher;

/**
 * Measures where the time of a recurring UI step (the 500 ms main-page tick) goes, per named section, and turns it into
 * one short diagnostic line every few minutes. Main thread only; costs a few clock reads per tick.
 */
final class TickProfiler {
    private final String[] names;
    private final long[] sumNs;
    private final long[] maxNs;
    private final long intervalMs;
    private long ticks, totalSumNs, totalMaxNs;
    private long startNs, lastNs, lastReportMs = Long.MIN_VALUE;

    TickProfiler(String[] names, long intervalMs) {
        this.names = names.clone();
        this.sumNs = new long[names.length];
        this.maxNs = new long[names.length];
        this.intervalMs = intervalMs;
    }

    void start(long nowNs) { startNs = nowNs; lastNs = nowNs; }

    /** Ends section {@code index}: everything since the previous mark (or start) belongs to it. */
    void mark(int index, long nowNs) {
        long d = Math.max(0L, nowNs - lastNs);
        lastNs = nowNs;
        sumNs[index] += d;
        if (d > maxNs[index]) maxNs[index] = d;
    }

    void end(long nowNs) {
        long total = Math.max(0L, nowNs - startNs);
        ticks++;
        totalSumNs += total;
        if (total > totalMaxNs) totalMaxNs = total;
    }

    /** A report line when {@code intervalMs} have passed since the last one (and there is data), else null; resets the counters. */
    String report(long nowMs) {
        if (lastReportMs == Long.MIN_VALUE) { lastReportMs = nowMs; return null; }
        if (nowMs - lastReportMs < intervalMs || ticks == 0) return null;
        lastReportMs = nowMs;
        StringBuilder b = new StringBuilder("UI-Takt: Ø ").append(ms(totalSumNs / ticks)).append(" ms, max ")
                .append(ms(totalMaxNs)).append(" ms (").append(ticks).append("×); Anteile Ø/max ms:");
        for (int i = 0; i < names.length; i++) {
            b.append(' ').append(names[i]).append(' ').append(ms(sumNs[i] / ticks)).append('/').append(ms(maxNs[i]));
            sumNs[i] = 0L;
            maxNs[i] = 0L;
        }
        ticks = 0L;
        totalSumNs = 0L;
        totalMaxNs = 0L;
        return b.toString();
    }

    private static String ms(long ns) {
        long tenths = ns / 100_000L;
        return (tenths / 10) + "," + (tenths % 10);
    }
}
