package de.ronny.pololauncher;

/**
 * Sanfte Abend-Dimmung der ganzen Oberfläche: bei Sonnenuntergang ein warmer, leichter Schleier, der
 * langsam in ein dezentes Abdunkeln übergeht. Rein rechnerisch (Sonnenhöhe in Grad), ohne Android.
 */
final class EveningDim {
    private EveningDim() {}

    private static final double START_ELEVATION = 8d;    // darüber: keine Dimmung
    private static final double WARM_FULL = -2d;         // hier ist der warme Schleier am stärksten
    private static final double NIGHT_FULL = -10d;       // ab hier ist es voll abgedunkelt
    private static final int WARM_ALPHA = 0x16;
    private static final int NIGHT_ALPHA = 0x2e;

    /** ARGB-Farbe für den Schleier bei dieser Sonnenhöhe (Alpha 0 = nichts). */
    static int colorFor(double sunElevationDegrees) {
        double e = sunElevationDegrees;
        if (Double.isNaN(e) || e >= START_ELEVATION) return 0;
        if (e >= WARM_FULL) {
            double t = (START_ELEVATION - e) / (START_ELEVATION - WARM_FULL);
            return argb((int) Math.round(WARM_ALPHA * t), 255, 154, 60);
        }
        double t = Math.min(1d, (WARM_FULL - e) / (WARM_FULL - NIGHT_FULL));
        int alpha = (int) Math.round(WARM_ALPHA + (NIGHT_ALPHA - WARM_ALPHA) * t);
        int r = (int) Math.round(255 * (1d - t));
        int g = (int) Math.round(154 * (1d - t));
        int b = (int) Math.round(60 + (12 - 60) * t);
        return argb(alpha, r, g, b);
    }

    private static int argb(int a, int r, int g, int b) {
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
