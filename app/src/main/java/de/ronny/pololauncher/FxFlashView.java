package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** Rahmen, der kurz in einer Warnfarbe aufleuchtet (z. B. rot bei einem Blitzer). Nimmt keine Berührungen an. */
final class FxFlashView extends View {
    private static final long DURATION_MS = 3_200L;
    private static final long FRAME_MS = 33L;
    private static final int PULSES = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float radiusPx;
    private final float density;
    private final int color;
    private long startedAt;

    FxFlashView(Context context, int radiusDp, int color) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        radiusPx = radiusDp * density;
        this.color = color;
        paint.setStyle(Paint.Style.STROKE);
        setWillNotDraw(false);
        setClickable(false);
        setVisibility(INVISIBLE);
    }

    void flash() {
        startedAt = SystemClock.uptimeMillis();
        setVisibility(VISIBLE);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        long elapsed = SystemClock.uptimeMillis() - startedAt;
        if (startedAt == 0L || elapsed >= DURATION_MS) { setVisibility(INVISIBLE); return; }
        float phase = elapsed / (float) DURATION_MS * PULSES;
        float pulse = (float) (0.5d - 0.5d * Math.cos(2d * Math.PI * (phase % 1f)));
        float fadeOut = 1f - elapsed / (float) DURATION_MS * 0.4f;
        float strength = pulse * fadeOut;
        int w = getWidth();
        int h = getHeight();
        for (int i = 0; i < 3; i++) {
            float width = (3f + i * 5f) * density;
            paint.setStrokeWidth(width);
            paint.setColor(color);
            paint.setAlpha((int) (strength * (i == 0 ? 230 : i == 1 ? 90 : 40)));
            float inset = width / 2f;
            rect.set(inset, inset, w - inset, h - inset);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, paint);
        }
        postInvalidateDelayed(FRAME_MS);
    }
}
