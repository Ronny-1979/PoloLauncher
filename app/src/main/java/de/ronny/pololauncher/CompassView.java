package de.ronny.pololauncher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;

/**
 * Live compass for the map corner: the dial turns so that the direction of travel is always at the
 * top (fixed pointer), "N" marks north on the dial and the middle shows the direction as text
 * (N, NO, O, SO, S, SW, W, NW). Bare ring with a soft shadow, like the info button.
 */
final class CompassView extends View {
    private static final String[] NAMES = {"N", "NO", "O", "SO", "S", "SW", "W", "NW"};

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint north = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointer = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path triangle = new Path();
    private final float dp;
    private float heading = Float.NaN;   // shown direction of travel, degrees
    private ValueAnimator animator;

    CompassView(Context context) {
        super(context);
        dp = context.getResources().getDisplayMetrics().density;
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeWidth(dp * 3.4f);
        halo.setColor(Color.argb(110, 0, 0, 0));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(dp * 1.8f);
        ring.setColor(GlassSkin.TEXT);
        tick.setStyle(Paint.Style.STROKE);
        tick.setStrokeWidth(dp * 1.6f);
        tick.setColor(GlassSkin.TEXT);
        north.setColor(Color.rgb(255, 82, 82));
        north.setTextAlign(Paint.Align.CENTER);
        north.setTypeface(Typeface.DEFAULT_BOLD);
        north.setTextSize(dp * 10f);
        north.setShadowLayer(dp * 2f, 0f, 0f, 0xCC000000);
        text.setColor(GlassSkin.TEXT);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextSize(dp * 15f);
        text.setShadowLayer(dp * 3f, 0f, 0f, 0xCC000000);
        pointer.setColor(Color.rgb(255, 193, 7));
        pointer.setStyle(Paint.Style.FILL);
        setContentDescription("Kompass: Fahrtrichtung");
    }

    /** Direction name for a heading in degrees. */
    static String name(float degrees) {
        int i = Math.round(((degrees % 360f) + 360f) % 360f / 45f) % 8;
        return NAMES[i];
    }

    /** Sets the direction of travel (NaN = unknown, dial hidden). Turns the dial the short way round. */
    void setHeading(float degrees) {
        if (Float.isNaN(degrees)) {
            if (!Float.isNaN(heading)) { heading = Float.NaN; invalidate(); }
            return;
        }
        float target = ((degrees % 360f) + 360f) % 360f;
        if (Float.isNaN(heading)) { heading = target; invalidate(); return; }
        float delta = ((target - heading + 540f) % 360f) - 180f;
        if (Math.abs(delta) < 0.5f) return;
        if (animator != null) animator.cancel();
        final float from = heading;
        animator = ValueAnimator.ofFloat(0f, delta);
        animator.setDuration(600L);
        animator.addUpdateListener(a -> {
            heading = (from + (Float) a.getAnimatedValue() + 360f) % 360f;
            invalidate();
        });
        animator.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f - dp * 3f;
        canvas.drawCircle(cx, cy, r, halo);
        canvas.drawCircle(cx, cy, r, ring);
        if (Float.isNaN(heading)) {
            text.setTextSize(dp * 15f);
            canvas.drawText("–", cx, cy + dp * 5f, text);
            return;
        }
        // dial: turns by -heading so the direction of travel sits at the top
        canvas.save();
        canvas.rotate(-heading, cx, cy);
        for (int k = 1; k <= 3; k++) { // E, S, W ticks (north is the letter)
            canvas.save();
            canvas.rotate(90f * k, cx, cy);
            canvas.drawLine(cx, cy - r + dp * 1f, cx, cy - r + dp * 5f, tick);
            canvas.restore();
        }
        canvas.drawText("N", cx, cy - r + dp * 14f, north);
        canvas.restore();
        canvas.restore();
        // fixed pointer at the top: points to the direction of travel
        triangle.reset();
        triangle.moveTo(cx, cy - r - dp * 1.5f);
        triangle.lineTo(cx - dp * 4f, cy - r - dp * 8f);
        triangle.lineTo(cx + dp * 4f, cy - r - dp * 8f);
        triangle.close();
        canvas.drawPath(triangle, pointer);
        canvas.drawText(name(heading), cx, cy + dp * 5.5f, text);
    }
}
