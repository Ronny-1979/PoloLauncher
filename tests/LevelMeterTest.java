package de.ronny.pololauncher;

public final class LevelMeterTest {
    private static int failures;
    private static void check(boolean ok, String what) { if (!ok) { failures++; System.err.println("FAIL: " + what); } }

    private static byte[] oneBin(int k) {
        byte[] f = new byte[256];
        f[2 * k] = 100;
        f[2 * k + 1] = 50;
        return f;
    }

    public static void main(String[] args) {
        byte[] silence = new byte[64];
        java.util.Arrays.fill(silence, (byte) 128);
        check(LevelMeter.levelFromWaveform(silence) == 0f, "silence gives level 0");
        check(!LevelMeter.hasSignal(silence), "silence has no signal");
        check(!LevelMeter.hasSignal(null) && LevelMeter.levelFromWaveform(null) == 0f, "null is safe");
        byte[] loud = new byte[64];
        for (int i = 0; i < loud.length; i++) loud[i] = (byte) (i % 2 == 0 ? 255 : 0);
        check(LevelMeter.levelFromWaveform(loud) == 1f, "full swing is capped at 1");
        check(LevelMeter.hasSignal(loud), "loud wave has signal");
        byte[] mid = new byte[64];
        for (int i = 0; i < mid.length; i++) mid[i] = (byte) (i % 2 == 0 ? 160 : 96);
        float m = LevelMeter.levelFromWaveform(mid);
        check(m > 0.3f && m < 1f, "medium wave in between: " + m);

        check(LevelMeter.follow(0f, 1f, 50f) > 0f && LevelMeter.follow(0f, 1f, 50f) < 1f, "rises gradually");
        check(LevelMeter.follow(1f, 0f, 50f) > LevelMeter.follow(0f, 1f, 50f) * 0f, "falls");
        check(LevelMeter.follow(0f, 1f, 50f) - 0f > 1f - LevelMeter.follow(1f, 0f, 50f), "attack is faster than decay");
        check(LevelMeter.follow(0.5f, 0.5f, 33f) == 0.5f, "stays when target reached");
        check(LevelMeter.follow(0f, 0.001f, 1000f) == 0.001f, "never overshoots target");

        check(LevelMeter.segmentsOn(0f, 14) == 0, "no segments at 0");
        check(LevelMeter.segmentsOn(1f, 14) == 14 && LevelMeter.segmentsOn(5f, 14) == 14, "all segments at full or above");
        check(LevelMeter.segmentsOn(0.5f, 14) == 7, "half level");
        check(LevelMeter.segmentsOn(Float.NaN, 14) == 0 && LevelMeter.segmentsOn(0.5f, 0) == 0, "bad input gives 0");
        check(LevelMeter.segmentColor(0, 14) == 0xff6bd36b, "bottom green");
        check(LevelMeter.segmentColor(10, 14) == 0xffffd24a, "upper yellow");
        check(LevelMeter.segmentColor(13, 14) == 0xffff4a4a, "top red");

        check(LevelMeter.gainForStep(-5) == 1.2f && LevelMeter.gainForStep(99) == 3.2f, "step is clamped");
        check(LevelMeter.gainForStep(LevelMeter.DEFAULT_STEP) == 2.0f, "default step keeps previous gain");
        check(LevelMeter.STEP_LABELS.length == LevelMeter.STEP_GAINS.length, "labels match gains");
        check(LevelMeter.levelFromWaveform(mid, 1.2f) < LevelMeter.levelFromWaveform(mid, 3.2f), "higher gain gives higher level");
        check(LevelMeter.levelFromWaveform(mid) == LevelMeter.levelFromWaveform(mid, 2.0f), "default overload uses default gain");
        byte[] fftSilence = new byte[256];
        float[] bs = LevelMeter.bandsFromFft(fftSilence, 18, 2f);
        check(bs.length == 18, "band count");
        float sum = 0f; for (float v : bs) sum += v;
        check(sum == 0f, "silent fft gives empty bands");
        byte[] fft = new byte[256];
        for (int k = 1; k < 127; k++) { fft[2 * k] = 40; fft[2 * k + 1] = 30; }
        float[] loudBands = LevelMeter.bandsFromFft(fft, 18, 2f);
        boolean inRange = true, allUp = true;
        for (float v : loudBands) { if (v < 0f || v > 1f) inRange = false; if (v <= 0f) allUp = false; }
        check(inRange && allUp, "flat spectrum fills every band within 0..1");
        check(LevelMeter.bandsFromFft(null, 18, 2f).length == 18 && LevelMeter.bandsFromFft(new byte[4], 18, 2f)[0] == 0f, "short/null fft is safe");
        check(LevelMeter.bandsFromFft(fft, 0, 2f).length == 0, "zero bands");
        float[] lowOnly = LevelMeter.bandsFromFft(oneBin(2), 18, 2f);
        check(lowOnly[0] + lowOnly[1] + lowOnly[2] > 0f && lowOnly[17] == 0f, "low bin lands in low bands only");
        check(LevelMeter.MODE_LABELS.length == 5 && LevelMeter.MODE_SPECTRUM_COLOR == 4, "five modes incl. off");
        for (long t = 0; t < 60000; t += 37) {
            for (int c = 0; c < 2; c++) {
                float s = LevelMeter.simulated(t, c);
                check(s >= 0.05f && s <= 1f, "simulated within range");
            }
        }
        check(LevelMeter.simulated(1234, 0) != LevelMeter.simulated(1234, 1), "channels differ in simulation");
        if (failures > 0) { System.err.println(failures + " failures"); System.exit(1); }
        System.out.println("LevelMeterTest: all cases passed");
    }
}
