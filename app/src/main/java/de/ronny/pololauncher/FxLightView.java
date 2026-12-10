package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * Langsames, weiches Licht für die DAB-Kachel: ein heller Fleck wandert hin und her, am oberen Rand
 * läuft ein feiner Lichtstreifen. Zeichnet nur, solange {@link #setRunning(boolean)} true ist
 * (etwa 30 Bilder pro Sekunde, nur bei sichtbarer Kachel).
 */
final class FxLightView extends View {
    private static final long DRIFT_MS = 14_000L;
    private static final long SHEEN_MS = 5_000L;
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float radius;
    private float sheenWidth;
    private float lineHeight;
    private boolean running;

    FxLightView(Context context) {
        super(context);
        setWillNotDraw(false);
        lineHeight = context.getResources().getDisplayMetrics().density * 1.5f;
    }

    void setRunning(boolean value) {
        if (running == value) return;
        running = value;
        setVisibility(value ? VISIBLE : INVISIBLE);
        if (value) postInvalidateOnAnimation();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        radius = Math.max(1f, w * 0.55f);
        glow.setShader(new RadialGradient(0f, 0f, radius, 0x30ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
        sheenWidth = Math.max(1f, w * 0.4f);
        sheen.setShader(new LinearGradient(0f, 0f, sheenWidth, 0f,
                new int[]{0x00ffffff, 0xe6ffffff, 0x00ffffff}, null, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!running || getWidth() <= 0) return;
        long now = SystemClock.uptimeMillis();
        float phase = (now % (2 * DRIFT_MS)) / (float) DRIFT_MS;
        float p = phase < 1f ? phase : 2f - phase;
        float ease = p * p * (3f - 2f * p);
        float w = getWidth();
        float h = getHeight();
        float cx = -0.1f * w + ease * 0.75f * w;
        float cy = 0.05f * h + ease * 0.7f * h;
        canvas.save();
        canvas.translate(cx, cy);
        canvas.drawCircle(0f, 0f, radius, glow);
        canvas.restore();
        float s = (now % SHEEN_MS) / (float) SHEEN_MS;
        float left = -sheenWidth + s * (w + 2f * sheenWidth);
        canvas.save();
        canvas.translate(left, 0f);
        canvas.drawRect(0f, 0f, sheenWidth, lineHeight, sheen);
        canvas.restore();
        postInvalidateDelayed(33L);
    }
}
