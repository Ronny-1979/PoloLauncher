package de.ronny.pololauncher;

/** Reine Rechenlogik der Pegelanzeige (ohne Android): Pegel aus Wellenform, Ballistik, Segmente, Simulation. */
final class LevelMeter {
    private LevelMeter() {}

    /** Darstellungen der Pegelanzeige (0 = aus). */
    static final String[] MODE_LABELS = {"Aus", "LED-Balken links und rechts", "Spektrum unten", "Wellenform hinter dem Titel", "Spektrum farbig (grün, gelb, rot)"};
    static final int MODE_OFF = 0, MODE_BARS = 1, MODE_SPECTRUM = 2, MODE_WAVE = 3, MODE_SPECTRUM_COLOR = 4;
    static final int SPECTRUM_BANDS = 18;

    /**
     * Gruppiert die FFT-Daten des Visualizers (Paare aus Real- und Imaginärteil, erstes Paar = Gleichanteil und
     * Nyquist) in {@code bands} Bänder mit logarithmischer Breite, je Band 0..1. Nicht kalibriert; die Höhen
     * werden leicht angehoben, weil Musik dort weniger Energie hat.
     */
    static float[] bandsFromFft(byte[] fft, int bands, float gain) {
        float[] out = new float[Math.max(0, bands)];
        if (fft == null || fft.length < 8 || bands <= 0) return out;
        int bins = fft.length / 2 - 1;
        int start = 1;
        for (int b = 0; b < bands; b++) {
            int end = (int) Math.round(Math.pow(bins, (b + 1) / (double) bands));
            if (end <= start) end = start + 1;
            if (end > bins + 1) end = bins + 1;
            double peak = 0d;
            for (int k = start; k < end && 2 * k + 1 < fft.length; k++) {
                double re = fft[2 * k], im = fft[2 * k + 1];
                peak = Math.max(peak, Math.sqrt(re * re + im * im));
            }
            double tilt = 1d + 1.2d * b / Math.max(1, bands - 1);
            double v = peak / 90d * (gain / 2d) * tilt;
            out[b] = (float) Math.max(0d, Math.min(1d, Math.pow(Math.min(1d, v), 0.9d)));
            start = Math.max(start, Math.min(end, bins));
        }
        return out;
    }

    /** Empfindlichkeitsstufen der Anzeige (Verstärkung); Standard ist {@link #DEFAULT_STEP}. */
    static final String[] STEP_LABELS = {"Sehr niedrig", "Niedrig", "Normal", "Hoch", "Sehr hoch"};
    static final float[] STEP_GAINS = {1.2f, 1.6f, 2.0f, 2.6f, 3.2f};
    static final int DEFAULT_STEP = 2;

    static float gainForStep(int step) {
        return STEP_GAINS[Math.max(0, Math.min(STEP_GAINS.length - 1, step))];
    }

    static float levelFromWaveform(byte[] wave) {
        return levelFromWaveform(wave, gainForStep(DEFAULT_STEP));
    }

    /** Effektivwert einer 8-Bit-Wellenform des Visualizers (unsigned, Mitte 128), skaliert auf 0..1. */
    static float levelFromWaveform(byte[] wave, float gain) {
        if (wave == null || wave.length == 0) return 0f;
        double sum = 0d;
        for (byte b : wave) {
            double v = ((b & 0xff) - 128) / 128d;
            sum += v * v;
        }
        double rms = Math.sqrt(sum / wave.length);
        return (float) Math.max(0d, Math.min(1d, Math.pow(Math.min(1d, rms * gain), 1.2d)));
    }

    /** Ist die Wellenform mehr als nur Stille (Rauschen um die Mitte)? */
    static boolean hasSignal(byte[] wave) {
        if (wave == null) return false;
        for (byte b : wave) if (Math.abs((b & 0xff) - 128) > 1) return true;
        return false;
    }

    /** Schnell hoch, langsam runter, wie bei einem Pegelmesser. */
    static float follow(float current, float target, float dtMs) {
        float dt = Math.max(0f, Math.min(200f, dtMs));
        if (target >= current) return Math.min(target, current + dt * 0.006f);
        return Math.max(target, current - dt * 0.0016f);
    }

    /** Wie viele von {@code count} Segmenten leuchten bei diesem Pegel. */
    static int segmentsOn(float level, int count) {
        if (count <= 0 || !(level > 0f)) return 0;
        return Math.max(0, Math.min(count, Math.round(Math.min(1f, level) * count)));
    }

    /** Farbe des Segments {@code index} (0 = unten): grün, gelb, rot. */
    static int segmentColor(int index, int count) {
        float p = count <= 1 ? 0f : index / (float) (count - 1);
        if (p < 0.6f) return 0xff6bd36b;
        if (p < 0.85f) return 0xffffd24a;
        return 0xffff4a4a;
    }

    /** Nur eine Animation, kein echter Ton: gleichmäßig bewegter Pegel zwischen 0,05 und 1. */
    static float simulated(long millis, int channel) {
        double t = millis / 1000d;
        double ph = channel * 1.7d;
        double v = 0.5d + 0.28d * Math.sin(t * 3d + ph) + 0.2d * Math.sin(t * 7.3d + ph * 2d)
                + 0.12d * Math.sin(t * 13d + ph * 3d);
        return (float) Math.max(0.05d, Math.min(1d, v));
    }
}
