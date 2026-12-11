package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * Hintergrund der Wetterkachel: Farbverlauf je nach aktuellem Wetter (Sonne, klare Nacht, Wolken,
 * Regen, Schnee, Gewitter, Nebel) mit leichter Bewegung. Bewegung nur, solange
 * {@link #setRunning(boolean)} true ist (rund 20 Bilder pro Sekunde); sonst steht ein ruhiges Bild.
 * Beim Wetterwechsel blendet der Verlauf weich über.
 */
final class WeatherBackgroundView extends View {
    private static final int STARS = 22;
    private static final int DROPS = 26;
    private static final int FLAKES = 22;
    private static final long FADE_MS = 900L;
    private static final long FRAME_MS = 50L;

    private static final int[][] GRADIENTS = {
            {0xff1f5ea8, 0xff9a5218},   // SUN
            {0xff050a1c, 0xff18295c},   // MOON
            {0xff2a5a96, 0xff4f729c},   // SUN_CLOUD
            {0xff0a1230, 0xff2a3a66},   // MOON_CLOUD
            {0xff40587a, 0xff526a89},   // CLOUD
            {0xff4c5561, 0xff5f6772},   // FOG
            {0xff1b2838, 0xff3c5068},   // RAIN
            {0xff34456a, 0xff51668a},   // SNOW
            {0xff161a2b, 0xff3a3f5c},   // THUNDER
            {0xff151d30, 0xff2c3a52},   // CLOUD bei Nacht
            {0xff1a2029, 0xff343c48},   // FOG bei Nacht
            {0xff182036, 0xff35466a},   // SNOW bei Nacht
    };

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint soft = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrim = new Paint();
    private final Path moon = new Path();
    private final Path moonCut = new Path();
    private final float density;
    private final float[] starX = new float[STARS];
    private final float[] starY = new float[STARS];
    private final float[] starPhase = new float[STARS];
    private final float[] dropX = new float[DROPS];
    private final float[] dropY = new float[DROPS];
    private final float[] dropSpeed = new float[DROPS];
    private final float[] flakeX = new float[FLAKES];
    private final float[] flakeY = new float[FLAKES];
    private final float[] flakeSpeed = new float[FLAKES];
    private final Shader[] gradientShader = new Shader[GRADIENTS.length];
    private Shader glowShader;
    private Shader cloudShader;
    private Shader fogShader;
    private int kind = -1;
    private int previousKind = -1;
    private long kindChangedAt;
    private boolean running;

    WeatherBackgroundView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        Random random = new Random(7);
        for (int i = 0; i < STARS; i++) {
            starX[i] = random.nextFloat(); starY[i] = random.nextFloat() * 0.8f; starPhase[i] = random.nextFloat();
        }
        for (int i = 0; i < DROPS; i++) {
            dropX[i] = random.nextFloat() * 1.1f; dropY[i] = random.nextFloat(); dropSpeed[i] = 0.9f + random.nextFloat() * 0.7f;
        }
        for (int i = 0; i < FLAKES; i++) {
            flakeX[i] = random.nextFloat(); flakeY[i] = random.nextFloat(); flakeSpeed[i] = 0.08f + random.nextFloat() * 0.1f;
        }
        line.setStrokeWidth(1.5f * density);
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    /** Wetterart setzen; null oder unbekannt = kein Hintergrund. */
    void setKind(WeatherForecast.IconKind weather, boolean daylight) {
        int next = indexOf(weather, daylight);
        if (next == kind) return;
        previousKind = kind;
        kind = next;
        kindChangedAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void setRunning(boolean value) {
        if (running == value) return;
        running = value;
        invalidate();
    }

    /** Schriftfarbe der Wetterzeile: auf den dunklen Verläufen das gewohnte Grau, auf den helleren Weiß. */
    static int descriptionColor(WeatherForecast.IconKind weather, boolean daylight, int mutedColor) {
        int k = indexOf(weather, daylight);
        boolean dark = k == 1 || k == 3 || k == 6 || k == 8 || k >= 9;
        return dark ? mutedColor : 0xfff2f6ff;
    }

    /** Bewölkt, Nebel und Schnee haben bei Nacht eigene, dunkle Verläufe (Index 9 bis 11). */
    private static int indexOf(WeatherForecast.IconKind weather, boolean daylight) {
        int k = indexOf(weather);
        if (!daylight) {
            if (k == 4) return 9;
            if (k == 5) return 10;
            if (k == 7) return 11;
        }
        return k;
    }

    /** Art der Effekte (Wolken, Nebel, Schnee …) zu einem Verlaufsindex. */
    private static int effectKind(int index) {
        return index == 9 ? 4 : index == 10 ? 5 : index == 11 ? 7 : index;
    }

    private static int indexOf(WeatherForecast.IconKind weather) {
        if (weather == null) return -1;
        switch (weather) {
            case SUN: return 0;
            case MOON: return 1;
            case SUN_CLOUD: return 2;
            case MOON_CLOUD: return 3;
            case CLOUD: return 4;
            case FOG: return 5;
            case RAIN: return 6;
            case SNOW: return 7;
            case THUNDER: return 8;
            default: return -1;
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        for (int i = 0; i < GRADIENTS.length; i++) {
            gradientShader[i] = new LinearGradient(0, 0, w * 0.35f, h, GRADIENTS[i][0], GRADIENTS[i][1], Shader.TileMode.CLAMP);
        }
        float r = Math.max(w, h) * 0.45f;
        glowShader = new RadialGradient(0, 0, r, new int[]{0x70fff0b0, 0x40ffc050, 0x00ffc050},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP);
        cloudShader = new RadialGradient(0, 0, 100f, 0x40ffffff, 0x00ffffff, Shader.TileMode.CLAMP);
        fogShader = new RadialGradient(0, 0, 100f, 0x30ffffff, 0x00ffffff, Shader.TileMode.CLAMP);
        scrim.setShader(new LinearGradient(0, h * 0.45f, 0, h, 0x00000000, 0x4d000000, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || kind < 0) return;
        long now = SystemClock.uptimeMillis();
        float t = running ? now / 1000f : 0f;
        float fade = Math.min(1f, (now - kindChangedAt) / (float) FADE_MS);
        if (previousKind >= 0 && fade < 1f) {
            drawGradient(canvas, previousKind, 255, w, h);
            drawGradient(canvas, kind, (int) (255 * fade), w, h);
        } else {
            drawGradient(canvas, kind, 255, w, h);
        }
        drawEffects(canvas, effectKind(kind), t, w, h, fade);
        canvas.drawRect(0, 0, w, h, scrim);
        if (running || fade < 1f) postInvalidateDelayed(FRAME_MS);
    }

    private void drawGradient(Canvas canvas, int index, int alpha, int w, int h) {
        fill.setShader(gradientShader[index]);
        fill.setAlpha(alpha);
        canvas.drawRect(0, 0, w, h, fill);
        fill.setShader(null);
        fill.setAlpha(255);
    }

    private void drawEffects(Canvas canvas, int k, float t, int w, int h, float alpha) {
        int a = (int) (255 * alpha);
        boolean day = k == 0 || k == 2;
        boolean night = k == 1 || k == 3;
        if (day) {
            float pulse = 1f + 0.06f * (float) Math.sin(t * 1.5f);
            soft.setShader(glowShader);
            soft.setAlpha(k == 0 ? a : a * 6 / 10);
            canvas.save();
            canvas.translate(w * 0.92f, h * 0.05f);
            canvas.scale(pulse, pulse);
            canvas.drawCircle(0, 0, Math.max(w, h) * 0.45f, soft);
            canvas.restore();
        }
        if (night) {
            fill.setColor(0xffffffff);
            for (int i = 0; i < (k == 1 ? STARS : 10); i++) {
                float tw = 0.55f + 0.45f * (float) Math.sin(t * 2.2f + starPhase[i] * 6.28f);
                fill.setAlpha((int) (a * tw));
                canvas.drawCircle(starX[i] * w, starY[i] * h, 1.1f * density, fill);
            }
            fill.setAlpha(255);
            if (k == 1) drawMoon(canvas, w * 0.9f, h * 0.2f, 13f * density, a);
        }
        if (k == 2 || k == 3 || k == 4) drawClouds(canvas, t, w, h, a, k == 4 ? 3 : 2);
        if (k == 5) drawFog(canvas, t, w, h, a);
        if (k == 6 || k == 8) drawRain(canvas, t, w, h, a);
        if (k == 7) drawSnow(canvas, t, w, h, a);
        if (k == 8) {
            float phase = (t % 6f) / 6f;
            float flash = phase > 0.91f && phase < 0.94f ? 0.5f
                    : phase > 0.95f && phase < 0.97f ? 0.35f : 0f;
            if (flash > 0f) {
                fill.setColor(0xffcfd8ff);
                fill.setAlpha((int) (flash * a));
                canvas.drawRect(0, 0, w, h, fill);
                fill.setAlpha(255);
            }
        }
        soft.setShader(null);
    }

    private void drawMoon(Canvas canvas, float cx, float cy, float r, int alpha) {
        moon.reset();
        moonCut.reset();
        moon.addCircle(cx, cy, r, Path.Direction.CW);
        moonCut.addCircle(cx + r * 0.55f, cy - r * 0.2f, r * 0.9f, Path.Direction.CW);
        moon.op(moonCut, Path.Op.DIFFERENCE);
        fill.setColor(0xfff4f0d8);
        fill.setAlpha(alpha);
        canvas.drawPath(moon, fill);
        fill.setAlpha(255);
    }

    private void drawClouds(Canvas canvas, float t, int w, int h, int alpha, int count) {
        soft.setShader(cloudShader);
        soft.setAlpha(alpha);
        for (int i = 0; i < count; i++) {
            float speed = 0.012f + i * 0.004f;
            float span = 1.5f;
            float x = (((t * speed + i * 0.43f) % span) - 0.25f) * w;
            float y = h * (0.22f + i * 0.28f);
            canvas.save();
            canvas.translate(x, y);
            canvas.scale(w * 0.0030f, h * 0.0034f);
            canvas.drawCircle(0, 0, 100f, soft);
            canvas.restore();
        }
    }

    private void drawFog(Canvas canvas, float t, int w, int h, int alpha) {
        soft.setShader(fogShader);
        soft.setAlpha(alpha);
        for (int i = 0; i < 3; i++) {
            float shift = (float) Math.sin(t * (0.25f + i * 0.08f) + i) * 0.12f;
            canvas.save();
            canvas.translate(w * (0.5f + shift), h * (0.2f + i * 0.3f));
            canvas.scale(w * 0.0085f, h * 0.0034f);
            canvas.drawCircle(0, 0, 100f, soft);
            canvas.restore();
        }
    }

    private void drawRain(Canvas canvas, float t, int w, int h, int alpha) {
        line.setColor(0xffaad2ff);
        line.setAlpha(alpha * 7 / 10);
        float len = 14f * density;
        for (int i = 0; i < DROPS; i++) {
            float travel = (dropY[i] + t * dropSpeed[i] * 0.9f) % 1f;
            float y = travel * (h + len) - len;
            float x = dropX[i] * w - travel * 12f * density;
            canvas.drawLine(x, y, x - 3f * density, y + len, line);
        }
    }

    private void drawSnow(Canvas canvas, float t, int w, int h, int alpha) {
        fill.setColor(0xffffffff);
        fill.setAlpha(alpha * 9 / 10);
        for (int i = 0; i < FLAKES; i++) {
            float travel = (flakeY[i] + t * flakeSpeed[i]) % 1f;
            float x = flakeX[i] * w + (float) Math.sin(t * 0.8f + i) * 6f * density;
            canvas.drawCircle(x, travel * (h + 8f * density) - 4f * density, 1.8f * density, fill);
        }
        fill.setAlpha(255);
    }
}
