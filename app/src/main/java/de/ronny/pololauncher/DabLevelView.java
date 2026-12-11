package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * Pegelanzeige für die DAB-Kachel: je ein LED-Balken links und rechts am Rand (grün, gelb, rot).
 * Zeigt den echten Pegel, sobald der Visualizer Ton liefert, sonst eine Animation, solange Musik spielt.
 */
final class DabLevelView extends View {
    private static final int SEGMENTS = 14;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final AudioLevelTap tap = new AudioLevelTap();
    private final float[] shown = new float[2];
    private final float density;
    private boolean running;
    private long lastDraw;

    DabLevelView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setVisibility(INVISIBLE);
    }

    void setGain(float gain) { tap.setGain(gain); }

    void setRunning(boolean value) {
        if (running == value) return;
        running = value;
        if (value) {
            tap.start(getContext());
            lastDraw = SystemClock.uptimeMillis();
            setVisibility(VISIBLE);
            postInvalidateOnAnimation();
        } else {
            tap.stop();
            shown[0] = 0f;
            shown[1] = 0f;
            setVisibility(INVISIBLE);
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!running || getWidth() <= 0) return;
        long now = SystemClock.uptimeMillis();
        float dt = now - lastDraw;
        lastDraw = now;
        boolean real = tap.sawSignal();
        for (int ch = 0; ch < 2; ch++) {
            float target = real ? tap.level() : LevelMeter.simulated(now, ch);
            shown[ch] = LevelMeter.follow(shown[ch], target, dt);
        }
        float w = getWidth();
        float h = getHeight();
        float barW = density * 7f;
        float margin = density * 6f;
        float top = h * 0.22f;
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
                if (i < on) {
                    paint.setColor(LevelMeter.segmentColor(i, SEGMENTS));
                } else {
                    paint.setColor(0x1fffffff);
                }
                canvas.drawRoundRect(rect, density * 1.5f, density * 1.5f, paint);
            }
        }
        postInvalidateOnAnimation();
    }
}
