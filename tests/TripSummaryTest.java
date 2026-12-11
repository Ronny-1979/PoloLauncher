package de.ronny.pololauncher;

public final class TripSummaryTest {
    private static int failures;
    private static void check(boolean ok, String what) { if (!ok) { failures++; System.err.println("FAIL: " + what); } }

    public static void main(String[] args) {
        // 10 Minuten mit 60 km/h = 10 km, 6 l/100 km
        TripSummary t = new TripSummary();
        long now = 0;
        TripSummary.Result r = null;
        for (int i = 0; i <= 1200; i++) { now = i * 500L; r = t.update(now, 60d, 2000, 6d); check(r == null, "no result while driving"); }
        for (int i = 0; i < 50; i++) {
            now += 500L;
            r = t.update(now, 0d, 0, Double.NaN);
            if (r != null) break;
        }
        check(r != null, "finishes after the engine was off for 20 s");
        if (r != null) {
            check(Math.abs(r.distanceKm - 10d) < 0.05d, "distance 10 km, was " + r.distanceKm);
            check(Math.abs(r.averageSpeedKmh - 60d) < 1d, "average speed 60, was " + r.averageSpeedKmh);
            check(Math.abs(r.averageConsumption - 6d) < 0.01d, "consumption 6, was " + r.averageConsumption);
            check(Math.abs(r.durationMs - 600_000L) < 2_000L, "duration 10 min, was " + r.durationMs);
        }
        // zu kurze Fahrt (unter 0,5 km) wird verworfen
        t = new TripSummary();
        now = 0;
        for (int i = 0; i < 20; i++) { now += 500L; t.update(now, 20d, 1500, 7d); }
        check(t.flush() == null, "tiny trip is dropped");
        // Motor kurz aus (unter 20 s) beendet die Fahrt nicht
        t = new TripSummary();
        now = 0;
        for (int i = 0; i < 600; i++) { now += 500L; t.update(now, 50d, 2000, 5d); }
        for (int i = 0; i < 10; i++) { now += 500L; check(t.update(now, 0d, 0, Double.NaN) == null, "short stop continues the trip"); }
        for (int i = 0; i < 100; i++) { now += 500L; t.update(now, 50d, 2000, 5d); }
        check(t.flush() != null, "trip continues after a short stop");
        // unbekannter Verbrauch -> NaN
        t = new TripSummary();
        now = 0;
        for (int i = 0; i < 1000; i++) { now += 500L; t.update(now, 60d, -1, Double.NaN); }
        TripSummary.Result noCons = t.flush();
        check(noCons != null && Double.isNaN(noCons.averageConsumption), "no consumption data gives NaN");
        // Lücke in den Daten (Standby) zählt nicht als Fahrzeit
        t = new TripSummary();
        now = 0;
        for (int i = 0; i < 700; i++) { now += 500L; t.update(now, 60d, 2000, 6d); }
        now += 3_600_000L;
        for (int i = 0; i < 10; i++) { now += 500L; t.update(now, 60d, 2000, 6d); }
        TripSummary.Result gap = t.flush();
        check(gap != null && gap.durationMs < 400_000L, "gap is not counted as trip time");
        if (failures > 0) { System.err.println(failures + " failures"); System.exit(1); }
        System.out.println("TripSummaryTest: all cases passed");
    }
}
