package de.ronny.pololauncher;

import java.util.Calendar;
import java.util.TimeZone;

public class FuelHistoryTest {
    static int fails;
    static void check(boolean ok, String name) { if (!ok) { fails++; System.out.println("FAIL: " + name); } }

    static long at(TimeZone z, int day, int h, int m) {
        Calendar c = Calendar.getInstance(z);
        c.clear();
        c.set(2026, Calendar.DECEMBER, day, h, m, 0);
        return c.getTimeInMillis();
    }

    public static void main(String[] a) {
        TimeZone z = TimeZone.getTimeZone("Europe/Berlin");
        String h = "";
        h = FuelHistory.append(h, at(z, 24, 20, 0), 1.739);
        h = FuelHistory.append(h, at(z, 25, 6, 5), 1.699);
        h = FuelHistory.append(h, at(z, 25, 6, 15), 1.699);
        check(h.split(";").length == 2, "same price not stored twice");
        h = FuelHistory.append(h, at(z, 25, 14, 10), 1.679);
        h = FuelHistory.append(h, at(z, 25, 21, 0), 1.729);
        long now = at(z, 26, 17, 0);
        FuelHistory.Low low = FuelHistory.yesterdayLow(h, now, z);
        check(low != null && Math.abs(low.price - 1.679) < 1e-6, "low price");
        check(low != null && FuelHistory.clock(low.timeMs, z).equals("14:10"), "low time " + (low == null ? "-" : FuelHistory.clock(low.timeMs, z)));
        String only = FuelHistory.append("", at(z, 24, 20, 0), 1.739);
        FuelHistory.Low carry = FuelHistory.yesterdayLow(only, now, z);
        check(carry != null && Math.abs(carry.price - 1.739) < 1e-6 && FuelHistory.clock(carry.timeMs, z).equals("00:00"), "carry-over from earlier");
        check(FuelHistory.yesterdayLow("", now, z) == null, "no data");
        check(FuelHistory.yesterdayLow(FuelHistory.append("", at(z, 26, 8, 0), 1.70), now, z) == null, "only today -> none");
        String bad = FuelHistory.append("x;;1:abc;", at(z, 26, 8, 0), Double.NaN);
        check(bad.equals("x;;1:abc;") || bad.isEmpty() || !bad.contains("NaN"), "invalid price ignored");
        String old = FuelHistory.append(FuelHistory.append("", at(z, 20, 8, 0), 1.5), at(z, 26, 8, 0), 1.7);
        check(old.split(";").length == 1, "old samples dropped");
        System.out.println(fails == 0 ? "FuelHistoryTest OK" : "FuelHistoryTest FAILED");
        if (fails != 0) System.exit(1);
    }
}
