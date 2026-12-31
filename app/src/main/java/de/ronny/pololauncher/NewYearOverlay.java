package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import java.util.Calendar;
import java.util.Random;

/**
 * Silvester / Neujahr: slowly falling confetti over the whole launcher on 31 Dec and 1 Jan, a burst
 * and a greeting at midnight. Touch-transparent, 30 frames per second at most, off on every other day.
 */
final class NewYearOverlay extends View {
    private static final int[] COLORS = {0xffffd166, 0xffe8edf5, 0xff44b0ff, 0xfff4a6c0, 0xffb8f2a5, 0xffffffff};
    private static final int BASE = 26;
    private static final int BURST = 110;

    private final Random random = new Random();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] x = new float[BASE + BURST];
    private final float[] y = new float[BASE + BURST];
    private final float[] speed = new float[BASE + BURST];
    private final float[] size = new float[BASE + BURST];
    private final float[] phase = new float[BASE + BURST];
    private final float[] spin = new float[BASE + BURST];
    private final int[] color = new int[BASE + BURST];
    private int active = BASE;
    private boolean running;
    private long last;
    private long burstUntil;
    private long greetingStart;
    private int shownDay = -1;
    private long nextDayCheck;
    private int year;
    private final float density;

    private static final int ROCKETS = 3;
    private static final int SPARKS = 32;
    private final int[] rkState = new int[ROCKETS];
    private final float[] rkX = new float[ROCKETS];
    private final float[] rkY = new float[ROCKETS];
    private final float[] rkVy = new float[ROCKETS];
    private final float[] rkTarget = new float[ROCKETS];
    private final float[] rkAge = new float[ROCKETS];
    private final int[] rkColor = new int[ROCKETS];
    private final float[] spVx = new float[ROCKETS * SPARKS];
    private final float[] spVy = new float[ROCKETS * SPARKS];
    private long nextLaunch;

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!running) return;
            invalidate();
            postDelayed(this, 33L);
        }
    };

    NewYearOverlay(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setClickable(false);
        setFocusable(false);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(44 * density);
        text.setColor(Color.WHITE);
        text.setShadowLayer(8 * density, 0, 2 * density, 0xcc000000);
    }

    /** True on 31 December and 1 January. */
    static boolean today() {
        Calendar c = Calendar.getInstance();
        int m = c.get(Calendar.MONTH), d = c.get(Calendar.DAY_OF_MONTH);
        return (m == Calendar.DECEMBER && d == 31) || (m == Calendar.JANUARY && d == 1);
    }

    void start() {
        if (running) return;
        Calendar c = Calendar.getInstance();
        shownDay = c.get(Calendar.DAY_OF_YEAR);
        boolean visible = today();
        setVisibility(visible ? VISIBLE : GONE);
        if (!visible) return;
        running = true;
        last = SystemClock.uptimeMillis();
        post(frame);
    }

    void stop() {
        running = false;
        removeCallbacks(frame);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        for (int i = 0; i < x.length; i++) spawn(i, true, w, h);
    }

    private void spawn(int i, boolean anywhere, int w, int h) {
        x[i] = random.nextFloat() * Math.max(1, w);
        y[i] = anywhere ? random.nextFloat() * Math.max(1, h) : -random.nextFloat() * 40 * density;
        speed[i] = (28 + random.nextFloat() * 42) * density;
        size[i] = (4 + random.nextFloat() * 5) * density;
        phase[i] = random.nextFloat() * 6.28f;
        spin[i] = random.nextFloat() * 6.28f;
        color[i] = COLORS[random.nextInt(COLORS.length)];
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!running) return;
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(0.1f, (now - last) / 1000f);
        last = now;
        int w = getWidth(), h = getHeight();

        if (now >= nextDayCheck) {
            nextDayCheck = now + 1000L;
            Calendar c = Calendar.getInstance();
            int day = c.get(Calendar.DAY_OF_YEAR);
            if (day != shownDay) {
                boolean newYear = c.get(Calendar.MONTH) == Calendar.JANUARY && c.get(Calendar.DAY_OF_MONTH) == 1;
                shownDay = day;
                if (newYear) {
                    year = c.get(Calendar.YEAR);
                    burstUntil = now + 14_000L;
                    greetingStart = now;
                    for (int i = BASE; i < x.length; i++) spawn(i, false, w, h);
                } else if (!today()) { setVisibility(GONE); stop(); return; }
            }
        }
        active = now < burstUntil ? x.length : BASE;

        for (int i = 0; i < active; i++) {
            y[i] += speed[i] * dt;
            if (y[i] > h + 20 * density) {
                if (i >= BASE && now >= burstUntil - 1500L) { y[i] = h + 1000; continue; }
                spawn(i, false, w, h);
            }
            float sway = (float) Math.sin(phase[i] + now / 900.0 * (0.6 + i % 3 * 0.3)) * 16 * density;
            float px = x[i] + sway;
            float flip = (float) Math.abs(Math.sin(spin[i] + now / 350.0));
            paint.setColor(color[i]);
            paint.setAlpha(i < BASE ? 170 : 230);
            if (i % 3 == 0) canvas.drawCircle(px, y[i], size[i] * 0.45f, paint);
            else canvas.drawRect(px - size[i] * 0.5f, y[i] - size[i] * 0.5f * flip, px + size[i] * 0.5f, y[i] + size[i] * 0.5f * flip, paint);
        }

        drawRockets(canvas, dt, now, w, h);

        if (greetingStart > 0) {
            long age = now - greetingStart;
            if (age < 9000L) {
                float alpha = age < 800 ? age / 800f : age > 7000 ? (9000 - age) / 2000f : 1f;
                text.setAlpha(Math.round(255 * Math.max(0f, Math.min(1f, alpha))));
                canvas.drawText("Frohes neues Jahr " + year + "!", w / 2f, h * 0.45f, text);
            } else greetingStart = 0;
        }
    }

    private void drawRockets(Canvas canvas, float dt, long now, int w, int h) {
        if (now >= nextLaunch) {
            boolean festive = now < burstUntil;
            nextLaunch = now + (festive ? 700 + random.nextInt(1100) : 3500 + random.nextInt(3500));
            for (int r = 0; r < ROCKETS; r++) {
                if (rkState[r] != 0) continue;
                rkState[r] = 1;
                rkX[r] = w * (0.15f + random.nextFloat() * 0.7f);
                rkY[r] = h;
                rkTarget[r] = h * (0.14f + random.nextFloat() * 0.26f);
                rkVy[r] = -(h - rkTarget[r]) / 1.15f;
                rkAge[r] = 0f;
                rkColor[r] = COLORS[random.nextInt(COLORS.length - 1)];
                break;
            }
        }
        for (int r = 0; r < ROCKETS; r++) {
            if (rkState[r] == 0) continue;
            if (rkState[r] == 1) {
                rkY[r] += rkVy[r] * dt;
                float trail = 5 * density;
                for (int k = 3; k >= 0; k--) {
                    paint.setColor(0xffffe9b0);
                    paint.setAlpha(210 - k * 50);
                    canvas.drawCircle(rkX[r] + (float) Math.sin(now / 60.0 + k) * density, rkY[r] + k * trail, (3.2f - k * 0.55f) * density, paint);
                }
                if (rkY[r] <= rkTarget[r]) {
                    rkState[r] = 2;
                    rkAge[r] = 0f;
                    int style = random.nextInt(3);
                    for (int i = 0; i < SPARKS; i++) {
                        double angle = i * (Math.PI * 2 / SPARKS) + random.nextFloat() * 0.1;
                        float v = (style == 1 && i % 2 == 0 ? 0.55f : 1f) * (95 + random.nextFloat() * (style == 2 ? 90 : 25)) * density;
                        spVx[r * SPARKS + i] = (float) Math.cos(angle) * v;
                        spVy[r * SPARKS + i] = (float) Math.sin(angle) * v;
                    }
                }
            } else {
                rkAge[r] += dt;
                float t = rkAge[r];
                if (t > 1.9f) { rkState[r] = 0; continue; }
                float fade = 1f - t / 1.9f;
                paint.setColor(rkColor[r]);
                for (int i = 0; i < SPARKS; i++) {
                    float drag = 1f - 0.28f * t;
                    float px = rkX[r] + spVx[r * SPARKS + i] * t * drag;
                    float py = rkY[r] + spVy[r * SPARKS + i] * t * drag + 38 * density * t * t;
                    paint.setAlpha(Math.round(255 * fade * (0.6f + 0.4f * (float) Math.abs(Math.sin(now / 80.0 + i)))));
                    canvas.drawCircle(px, py, (2.6f - t * 0.8f) * density, paint);
                }
            }
        }
    }
}
