package de.ronny.pololauncher;

/**
 * Evens out the loudness of different stations: measures the average level over a few seconds and moves the gain
 * slowly towards a fixed target (loud stations are turned down, quiet ones up, within limits). Does not compress
 * within a song. A limiter keeps the result below clipping. Works on 16-bit interleaved PCM, in place.
 */
final class LoudnessLeveler {
    static final int OFF = 0, MEDIUM = 1, STRONG = 2;

    private static final float TARGET_DB = -18f;
    private static final float GATE_DB = -55f;           // below this nothing is measured (pauses, silence)
    private static final float MEASURE_UP_S = 0.8f;      // louder than measured: follow quickly
    private static final float MEASURE_DOWN_S = 3.5f;    // quieter than measured: follow slowly
    private static final float CUT_DB_PER_S = 12f;
    private static final float BOOST_DB_PER_S = 2.5f;
    private static final float PEAK_LIMIT = 31000f;

    private float levelDb = Float.NaN;
    private float gainDb;
    private int lastMode = OFF;

    /** Start of a new station or stream: forget the old measurement. */
    void reset() {
        levelDb = Float.NaN;
        gainDb = 0f;
    }

    float gainDb() { return gainDb; }

    void process(short[] s, int n, int channels, int rate, int mode) {
        if (mode != lastMode) {
            lastMode = mode;
            if (mode == OFF) gainDb = 0f;
        }
        if (mode == OFF || n <= 0 || channels <= 0 || rate <= 0) return;
        float maxBoost = mode == STRONG ? 10f : 6f;
        float maxCut = mode == STRONG ? 14f : 9f;
        int frames = n / channels;
        if (frames <= 0) return;
        float dt = (float) frames / rate;

        double sum = 0;
        int peak = 0;
        for (int i = 0; i < n; i++) {
            int v = s[i];
            sum += (double) v * v;
            int a = v < 0 ? -v : v;
            if (a > peak) peak = a;
        }
        float rmsDb = (float) (10 * Math.log10(sum / n / (32768.0 * 32768.0) + 1e-12));
        if (rmsDb > GATE_DB) {
            if (Float.isNaN(levelDb)) levelDb = rmsDb;
            float tau = rmsDb > levelDb ? MEASURE_UP_S : MEASURE_DOWN_S;
            levelDb += (rmsDb - levelDb) * (1f - (float) Math.exp(-dt / tau));
            float want = Math.max(-maxCut, Math.min(maxBoost, TARGET_DB - levelDb));
            if (want < gainDb) gainDb = Math.max(want, gainDb - CUT_DB_PER_S * dt);
            else gainDb = Math.min(want, gainDb + BOOST_DB_PER_S * dt);
        }
        float g0 = lastLinear;
        float g1 = (float) Math.pow(10, gainDb / 20.0);
        float top = Math.max(g0, g1) * peak;
        if (top > PEAK_LIMIT) {
            float k = PEAK_LIMIT / top;
            g0 *= k;
            g1 *= k;
            gainDb = (float) (20 * Math.log10(g1));
        }
        for (int f = 0; f < frames; f++) {
            float g = g0 + (g1 - g0) * f / frames;
            for (int c = 0; c < channels; c++) {
                int i = f * channels + c;
                float v = s[i] * g;
                s[i] = (short) (v > 32767f ? 32767 : v < -32768f ? -32768 : Math.round(v));
            }
        }
        lastLinear = g1;
    }

    private float lastLinear = 1f;
}
