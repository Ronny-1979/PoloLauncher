package de.ronny.pololauncher;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/** Price history of one station ("zeit:preis;..."), stored only when the price changes; yields yesterday's lowest price. */
final class FuelHistory {
    static final long KEEP_MS = 4L * 24L * 3_600_000L;
    static final int MAX_ENTRIES = 400;

    static final class Low {
        final double price;
        final long timeMs;
        Low(double price, long timeMs) { this.price = price; this.timeMs = timeMs; }
    }

    private FuelHistory() {}

    /** Returns the history with the sample added (unchanged if the price equals the last one or is invalid). */
    static String append(String history, long timeMs, double price) {
        if (!FuelPriceLogic.hasPrice(price) || timeMs <= 0L) return history == null ? "" : history;
        StringBuilder out = new StringBuilder();
        double lastPrice = Double.NaN;
        long lastTime = 0L;
        int count = 0;
        for (String part : split(history)) {
            long t = parseTime(part);
            double p = parsePrice(part);
            if (t <= 0L || !FuelPriceLogic.hasPrice(p) || timeMs - t > KEEP_MS || t > timeMs) continue;
            out.append(part).append(';');
            lastPrice = p;
            lastTime = t;
            count++;
        }
        if (count > 0 && Math.abs(lastPrice - price) < 0.0005d && lastTime <= timeMs) return out.toString();
        out.append(timeMs).append(':').append(String.format(Locale.US, "%.3f", price)).append(';');
        String text = out.toString();
        if (count + 1 > MAX_ENTRIES) {
            String[] parts = split(text);
            StringBuilder cut = new StringBuilder();
            for (int i = parts.length - MAX_ENTRIES; i < parts.length; i++) cut.append(parts[i]).append(';');
            text = cut.toString();
        }
        return text;
    }

    /**
     * Lowest price of the previous calendar day in the given zone. The price in force at the start of that day
     * (last sample before it) counts from 00:00. Null if nothing is known for that day.
     */
    static Low yesterdayLow(String history, long nowMs, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone, Locale.GERMANY);
        c.setTimeInMillis(nowMs);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        long todayStart = c.getTimeInMillis();
        c.add(Calendar.DAY_OF_YEAR, -1);
        long dayStart = c.getTimeInMillis();
        double carry = Double.NaN;
        Low best = null;
        for (String part : split(history)) {
            long t = parseTime(part);
            double p = parsePrice(part);
            if (t <= 0L || !FuelPriceLogic.hasPrice(p)) continue;
            if (t < dayStart) carry = p;
            else if (t < todayStart) {
                if (best == null || p < best.price - 1e-9) best = new Low(p, t);
            }
        }
        if (FuelPriceLogic.hasPrice(carry) && (best == null || carry < best.price - 1e-9)) {
            // The carried-over price held from midnight until the first sample of that day (or all day).
            best = new Low(carry, dayStart);
        }
        return best;
    }

    static String clock(long timeMs, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone, Locale.GERMANY);
        c.setTimeInMillis(timeMs);
        return String.format(Locale.GERMANY, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    private static String[] split(String history) {
        if (history == null || history.isEmpty()) return new String[0];
        return history.split(";");
    }

    private static long parseTime(String part) {
        int i = part.indexOf(':');
        if (i <= 0) return 0L;
        try { return Long.parseLong(part.substring(0, i)); } catch (NumberFormatException e) { return 0L; }
    }

    private static double parsePrice(String part) {
        int i = part.indexOf(':');
        if (i <= 0) return Double.NaN;
        try { return Double.parseDouble(part.substring(i + 1)); } catch (NumberFormatException e) { return Double.NaN; }
    }
}
