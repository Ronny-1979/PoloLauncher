package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * Sehr dezenter Wetter-Überzug über der Karte: ein paar feine Regenstriche, Schneeflocken oder ein
 * leichter Dunstschleier. Die Karte bleibt gut lesbar (wenige, schwache Teilchen). Bewegung nur,
 * solange {@link #setRunning(boolean)} true ist; nimmt keine Berührungen an.
 */
final class MapWeatherOverlayView extends View {
    private static final int DROPS = 16;
    private static final int FLAKES = 14;
    private static final long FRAME_MS = 50L;

    enum Mode { NONE, RAIN, SNOW, FOG }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final float[] x = new float[DROPS];
    private final float[] y = new float[DROPS];
    private final float[] speed = new float[DROPS];
    private Mode mode = Mode.NONE;
    private boolean running;
    private boolean night = true;

    MapWeatherOverlayView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setClickable(false);
        Random random = new Random(11);
        for (int i = 0; i < DROPS; i++) {
            x[i] = random.nextFloat() * 1.1f; y[i] = random.nextFloat(); speed[i] = 0.7f + random.nextFloat() * 0.6f;
        }
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(1.2f * density);
    }

    void setKind(WeatherForecast.IconKind weather) {
        Mode next = Mode.NONE;
        if (weather == WeatherForecast.IconKind.RAIN || weather == WeatherForecast.IconKind.THUNDER) next = Mode.RAIN;
        else if (weather == WeatherForecast.IconKind.SNOW) next = Mode.SNOW;
        else if (weather == WeatherForecast.IconKind.FOG) next = Mode.FOG;
        if (next == mode) return;
        mode = next;
        setVisibility(next == Mode.NONE ? INVISIBLE : VISIBLE);
        invalidate();
    }

    /** Die Tageskarte ist hell: dort brauchen Regen, Schnee und Nebel dunklere Farben, sonst sieht man nichts. */
    void setNight(boolean value) {
        if (night == value) return;
        night = value;
        invalidate();
    }

    void setRunning(boolean value) {
        if (running == value) return;
        running = value;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || mode == Mode.NONE) return;
        float t = running ? SystemClock.uptimeMillis() / 1000f : 0f;
        if (mode == Mode.RAIN) {
            paint.setColor(night ? 0xffbfdcff : 0xff2f5f9e);
            paint.setAlpha(night ? 46 : 95);
            float len = 14f * density;
            for (int i = 0; i < DROPS; i++) {
                float travel = (y[i] + t * speed[i] * 0.8f) % 1f;
                float py = travel * (h + len) - len;
                float px = x[i] * w - travel * 10f * density;
                canvas.drawLine(px, py, px - 2.5f * density, py + len, paint);
            }
        } else if (mode == Mode.SNOW) {
            paint.setColor(night ? 0xffffffff : 0xff6a8cb8);
            paint.setAlpha(night ? 120 : 170);
            for (int i = 0; i < FLAKES && i < DROPS; i++) {
                float travel = (y[i] + t * speed[i] * 0.07f) % 1f;
                float px = x[i] * w + (float) Math.sin(t * 0.7f + i) * 6f * density;
                canvas.drawCircle(px, travel * h, 1.6f * density, paint);
            }
        } else {
            paint.setColor(night ? 0xffdfe6ee : 0xff8c98aa);
            paint.setAlpha(night ? 22 : 40);
            canvas.drawRect(0, 0, w, h, paint);
        }
        if (running) postInvalidateDelayed(FRAME_MS);
    }
}
