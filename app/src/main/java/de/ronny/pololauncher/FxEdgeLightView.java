package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * Ein Lichtpunkt mit Schweif wandert langsam um den Rahmen einer abgerundeten Fläche (untere Leiste).
 * Läuft nur, solange {@link #setRunning(boolean)} true ist (etwa 20 Bilder pro Sekunde); sonst bleibt
 * die View leer. Nimmt keine Berührungen an.
 */
final class FxEdgeLightView extends View {
    private static final long PERIOD_MS = 9_000L;
    private static final long FRAME_MS = 50L;
    private static final int STEPS = 10;
    private static final float TAIL_FRACTION = 0.16f;

    private final float radiusPx;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private final Path piece = new Path();
    private final PathMeasure measure = new PathMeasure();
    private float length;
    private boolean running;

    FxEdgeLightView(Context context, int radiusDp) {
        super(context);
        float density = context.getResources().getDisplayMetrics().density;
        radiusPx = radiusDp * density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f * density);
        paint.setStrokeCap(Paint.Cap.ROUND);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeWidth(4f * density);
        glow.setStrokeCap(Paint.Cap.ROUND);
        setWillNotDraw(false);
        setClickable(false);
    }

    void setRunning(boolean value) {
        if (running == value) return;
        running = value;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float inset = 1f;
        outline.reset();
        outline.addRoundRect(new RectF(inset, inset, w - inset, h - inset), radiusPx, radiusPx, Path.Direction.CW);
        measure.setPath(outline, true);
        length = measure.getLength();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!running || length <= 0f) return;
        float head = (SystemClock.uptimeMillis() % PERIOD_MS) / (float) PERIOD_MS * length;
        float tail = length * TAIL_FRACTION;
        float step = tail / STEPS;
        for (int i = 0; i < STEPS; i++) {
            float end = head - (STEPS - 1 - i) * step;
            float start = end - step;
            float strength = (i + 1f) / STEPS;
            // Schweif blau, Kopf weiß
            int color = i == STEPS - 1 ? 0xffffffff : 0xff44b0ff;
            paint.setColor(color);
            paint.setAlpha((int) (255 * strength * strength));
            glow.setColor(0xff44b0ff);
            glow.setAlpha((int) (60 * strength * strength));
            drawSegment(canvas, start, end);
        }
        postInvalidateDelayed(FRAME_MS);
    }

    private void drawSegment(Canvas canvas, float start, float end) {
        if (start < 0f) {
            segment(canvas, length + start, length);
            segment(canvas, 0f, end);
        } else {
            segment(canvas, start, end);
        }
    }

    private void segment(Canvas canvas, float from, float to) {
        if (to <= from) return;
        piece.reset();
        measure.getSegment(from, Math.min(to, length), piece, true);
        canvas.drawPath(piece, glow);
        canvas.drawPath(piece, paint);
    }
}
