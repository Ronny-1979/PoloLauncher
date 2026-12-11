package de.ronny.pololauncher;

/**
 * Sammelt eine Fahrt (Strecke, Dauer, Verbrauch) aus den Fahrzeugdaten und meldet sie, wenn der Motor
 * abgestellt wurde. Reiner Java-Code ohne Android. Zeiten sind monotone Millisekunden.
 */
final class TripSummary {
    static final double MIN_DISTANCE_KM = 0.5d;
    static final long ENGINE_OFF_CONFIRM_MS = 20_000L;
    private static final long MAX_GAP_MS = 5_000L;

    static final class Result {
        final double distanceKm;
        final long durationMs;
        final double averageSpeedKmh;
        /** Liter je 100 km, NaN wenn nie ein brauchbarer Verbrauchswert vorlag. */
        final double averageConsumption;

        Result(double distanceKm, long durationMs, double averageSpeedKmh, double averageConsumption) {
            this.distanceKm = distanceKm;
            this.durationMs = durationMs;
            this.averageSpeedKmh = averageSpeedKmh;
            this.averageConsumption = averageConsumption;
        }
    }

    private long lastMs = -1L;
    private long engineOffSince = -1L;
    private boolean active;
    private double distanceKm;
    private long totalMs;
    private double weightedConsumption;
    private double consumptionDistanceKm;

    /**
     * @param rpm 0 = Motor aus, -1 = unbekannt, sonst Drehzahl
     * @param instConsumption l/100 km (Momentanverbrauch), NaN wenn unbekannt
     * @return die fertige Fahrt, sobald der Motor lange genug aus ist; sonst null
     */
    Result update(long nowMs, double speedKmh, int rpm, double instConsumption) {
        long dt = lastMs < 0L ? 0L : nowMs - lastMs;
        lastMs = nowMs;
        if (dt < 0L || dt > MAX_GAP_MS) dt = 0L;
        boolean speedKnown = !Double.isNaN(speedKmh) && !Double.isInfinite(speedKmh) && speedKmh >= 0d;
        boolean engineOff = rpm == 0;
        if (engineOff) {
            if (engineOffSince < 0L) engineOffSince = nowMs;
            if (active && nowMs - engineOffSince >= ENGINE_OFF_CONFIRM_MS) return finish();
            return null;
        }
        engineOffSince = -1L;
        if (!active && speedKnown && speedKmh >= 5d) active = true;
        if (!active) return null;
        totalMs += dt;
        if (speedKnown && dt > 0L) {
            double ds = speedKmh * dt / 3_600_000d;
            distanceKm += ds;
            if (!Double.isNaN(instConsumption) && instConsumption > 0d && instConsumption <= 40d && ds > 0d) {
                weightedConsumption += instConsumption * ds;
                consumptionDistanceKm += ds;
            }
        }
        return null;
    }

    /** Beendet die laufende Fahrt sofort (z. B. wenn der Dienst endet). Null, wenn keine nennenswerte Fahrt. */
    Result flush() {
        return active ? finish() : null;
    }

    private Result finish() {
        Result result = null;
        if (distanceKm >= MIN_DISTANCE_KM && totalMs > 0L) {
            double hours = totalMs / 3_600_000d;
            double average = consumptionDistanceKm > 0d ? weightedConsumption / consumptionDistanceKm : Double.NaN;
            result = new Result(distanceKm, totalMs, distanceKm / hours, average);
        }
        active = false;
        distanceKm = 0d;
        totalMs = 0L;
        weightedConsumption = 0d;
        consumptionDistanceKm = 0d;
        engineOffSince = -1L;
        return result;
    }
}
