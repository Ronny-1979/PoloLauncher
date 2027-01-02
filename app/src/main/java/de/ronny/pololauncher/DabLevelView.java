package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * Pegelanzeige für die DAB-Kachel in drei Darstellungen: LED-Balken links und rechts, Spektrum unten oder
 * Wellenform hinter dem Titel. Zeigt den echten Pegel aus dem Visualizer; ohne Signal bleibt sie leer.
 */
final class DabLevelView extends View {
    private static final int SEGMENTS = 14;
    private static final int FAINT_ALPHA = 90;
    /** Big popup: the spectrum keeps this distance to the popup on all four sides. */
    private static final float FULL_MARGIN_DP = 14f;
    /** Bar width on the tile (about), used to give the big popup the same look. */
    private static final float TILE_BAR_DP = 8.5f;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint colorSpecPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final AudioLevelTap tap = AudioLevelTap.shared();
    private final float[] shown = new float[2];
    private final float[] bandShown = new float[LevelMeter.SPECTRUM_BANDS];
    private final float density;
    private int mode = LevelMeter.MODE_BARS;
    private boolean running;
    private boolean fullHeight;
    private long lastDraw;
    private float waveLevel;
    private View[] cutouts = new View[0];
    private final int[] myPos = new int[2];
    private final int[] otherPos = new int[2];
    private final Path cutPath = new Path();

    DabLevelView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setVisibility(INVISIBLE);
        wavePaint.setStyle(Paint.Style.STROKE);
        wavePaint.setStrokeWidth(density * 2f);
        wavePaint.setColor(0xa0ffffff);
    }

    void setGain(float gain) { tap.setGain(gain); }

    /** Runde Tasten, hinter denen das Spektrum liegt: ihre Fläche wird ausgespart, damit sie im Vordergrund wirken. */
    void setCutouts(View... views) { cutouts = views; }

    void setMode(int value) {
        if (mode == value) return;
        mode = value;
        postInvalidateOnAnimation();
    }

    /** Spectrum over the whole height (big now-playing popup) instead of the strip at the bottom. */
    void setFullHeight(boolean value) {
        if (fullHeight == value) return;
        fullHeight = value;
        buildShaders();
        postInvalidateOnAnimation();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        buildShaders();
    }

    private void buildShaders() {
        int h = getHeight();
        if (h <= 0) return;
        float bottom = fullHeight ? h - density * FULL_MARGIN_DP : h - density * 8f;
        float top = fullHeight ? density * FULL_MARGIN_DP : bottom - h * 0.2f;
        specPaint.setShader(new LinearGradient(0f, bottom, 0f, top,
                0x40ffffff, 0xe0ffffff, Shader.TileMode.CLAMP));
        colorSpecPaint.setShader(new LinearGradient(0f, bottom, 0f, top,
                new int[]{0xff6bd36b, 0xffffd24a, 0xffff4a4a}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
    }

    void setRunning(boolean value) {
        if (running == value) return;
        running = value;
        if (value) {
            tap.acquire(getContext());
            lastDraw = SystemClock.uptimeMillis();
            setVisibility(VISIBLE);
            postInvalidateOnAnimation();
        } else {
            tap.release();
            shown[0] = 0f;
            shown[1] = 0f;
            waveLevel = 0f;
            java.util.Arrays.fill(bandShown, 0f);
            setVisibility(INVISIBLE);
        }
    }

    @Override protected void onDetachedFromWindow() {
        setRunning(false);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!running || getWidth() <= 0) return;
        long now = SystemClock.uptimeMillis();
        float dt = now - lastDraw;
        lastDraw = now;
        if (mode == LevelMeter.MODE_SPECTRUM || mode == LevelMeter.MODE_SPECTRUM_COLOR) {
            float[] live = tap.bands();
            for (int i = 0; i < bandShown.length; i++) {
                float target = i < live.length ? live[i] : 0f;
                bandShown[i] = LevelMeter.follow(bandShown[i], target, dt);
            }
            canvas.save();
            cutOutButtons(canvas);
            drawSpectrum(canvas);
            canvas.restore();
            // Unter den halbtransparenten Skip-Tasten scheint das Spektrum nur schwach durch.
            canvas.save();
            if (clipToButtons(canvas)) {
                specPaint.setAlpha(FAINT_ALPHA);
                colorSpecPaint.setAlpha(FAINT_ALPHA);
                drawSpectrum(canvas);
                specPaint.setAlpha(255);
                colorSpecPaint.setAlpha(255);
            }
            canvas.restore();
        } else if (mode == LevelMeter.MODE_WAVE) {
            float target = tap.level();
            waveLevel = LevelMeter.follow(waveLevel, target, dt);
            drawWave(canvas, now);
        } else if (mode == LevelMeter.MODE_BARS) {
            for (int ch = 0; ch < 2; ch++) {
                float target = tap.level();
                shown[ch] = LevelMeter.follow(shown[ch], target, dt);
            }
            drawBars(canvas);
        }
        postInvalidateOnAnimation();
    }

    private void drawBars(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float barW = density * 7f;
        float margin = density * 6f;
        float top = Math.min(density * 86f, h * 0.4f); // Logo und Sendername (12 + 64 dp) bleiben frei
        float bottom = h - density * 28f;
        float gap = density * 2f;
        float seg = (bottom - top - gap * (SEGMENTS - 1)) / SEGMENTS;
        if (seg <= 0f) return;
        for (int ch = 0; ch < 2; ch++) {
            float left = ch == 0 ? margin : w - margin - barW;
            int on = LevelMeter.segmentsOn(shown[ch], SEGMENTS);
            for (int i = 0; i < SEGMENTS; i++) {
                float y2 = bottom - i * (seg + gap);
                rect.set(left, y2 - seg, left + barW, y2);
                paint.setColor(i < on ? LevelMeter.segmentColor(i, SEGMENTS) : 0x1fffffff);
                canvas.drawRoundRect(rect, density * 1.5f, density * 1.5f, paint);
            }
        }
    }

    /** Beschränkt das Zeichnen auf die Fläche der Skip-Tasten; false, wenn keine sichtbar ist. */
    private boolean clipToButtons(Canvas canvas) {
        getLocationInWindow(myPos);
        cutPath.rewind();
        boolean any = false;
        for (View v : cutouts) {
            if (v == null || v.getWidth() <= 0 || !v.isShown()) continue;
            v.getLocationInWindow(otherPos);
            float r = v.getWidth() / 2f;
            cutPath.addCircle(otherPos[0] - myPos[0] + r, otherPos[1] - myPos[1] + v.getHeight() / 2f, r, Path.Direction.CW);
            any = true;
        }
        if (any) canvas.clipPath(cutPath);
        return any;
    }

    private void cutOutButtons(Canvas canvas) {
        getLocationInWindow(myPos);
        for (View v : cutouts) {
            if (v == null || v.getWidth() <= 0 || !v.isShown()) continue;
            v.getLocationInWindow(otherPos);
            float r = v.getWidth() / 2f;
            cutPath.rewind();
            cutPath.addCircle(otherPos[0] - myPos[0] + r, otherPos[1] - myPos[1] + v.getHeight() / 2f, r, Path.Direction.CW);
            canvas.clipOutPath(cutPath);
        }
    }

    private void drawSpectrum(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        int n = bandShown.length;
        float side = density * (fullHeight ? FULL_MARGIN_DP : 22f);
        float gap = density * 3f;
        float base = h - density * (fullHeight ? FULL_MARGIN_DP : 8f);
        float maxH = fullHeight ? h - 2f * density * FULL_MARGIN_DP : h * 0.2f;
        // Big popup: same thin bars as on the tile, so there are more of them; the bands are interpolated between.
        int bars = n;
        if (fullHeight && n > 1) {
            float slot = density * TILE_BAR_DP + gap;
            bars = Math.max(n, (int) ((w - 2f * side + gap) / slot));
        }
        float barW = (w - 2f * side - gap * (bars - 1)) / bars;
        if (barW <= 0f) return;
        for (int i = 0; i < bars; i++) {
            float value;
            if (bars == n) value = bandShown[i];
            else {
                float pos = i * (n - 1f) / (bars - 1f);
                int lo = (int) pos;
                int hi = Math.min(n - 1, lo + 1);
                value = bandShown[lo] + (bandShown[hi] - bandShown[lo]) * (pos - lo);
            }
            float bh = Math.max(density * 3f, value * maxH);
            float left = side + i * (barW + gap);
            rect.set(left, base - bh, left + barW, base);
            canvas.drawRoundRect(rect, density * 2f, density * 2f,
                    mode == LevelMeter.MODE_SPECTRUM_COLOR ? colorSpecPaint : specPaint);
        }
    }

    private void drawWave(Canvas canvas, long now) {
        float w = getWidth();
        float h = getHeight();
        float mid = h * 0.5f;
        float amp = density * 4f + waveLevel * h * 0.07f;
        double t = now / 1000d;
        path.rewind();
        float step = density * 4f;
        for (float x = 0f; x <= w + step; x += step) {
            double y = mid + Math.sin(x * 0.014d + t * 4d) * amp
                    + Math.sin(x * 0.038d + t * 6d) * amp * 0.45d;
            if (x == 0f) path.moveTo(x, (float) y); else path.lineTo(x, (float) y);
        }
        canvas.drawPath(path, wavePaint);
    }
}
