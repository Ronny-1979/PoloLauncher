package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Vector dock symbols: no icon-font dependency on the head unit. */
final class DockIconView extends View {
    static final int MAPS = 2;
    static final int CARPLAY = 3;
    static final int YOUTUBE = 4;
    static final int SETTINGS = 5;
    static final int APPS = 6;
    static final int PLUS = 7;

    private final int kind;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    DockIconView(Context context, int kind) {
        super(context);
        this.kind = kind;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = Math.min(getWidth(), getHeight());
        if (size <= 0) return;
        canvas.save();
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        canvas.scale(size / 48f, size / 48f);
        paint.setColor(GlassSkin.TEXT);
        paint.setStrokeWidth(3.1f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.STROKE);
        switch (kind) {
            case MAPS: maps(canvas); break;
            case CARPLAY: phone(canvas); break;
            case YOUTUBE: youtube(canvas); break;
            case SETTINGS: settings(canvas); break;
            case PLUS: plus(canvas); break;
            default: apps(canvas);
        }
        canvas.restore();
    }

    /** Empty slot: dashed rounded square with a plus. */
    private void plus(Canvas c) {
        paint.setStrokeWidth(2.6f);
        paint.setColor(GlassSkin.MUTED);
        android.graphics.DashPathEffect dash = new android.graphics.DashPathEffect(new float[] {5f, 4f}, 0f);
        paint.setPathEffect(dash);
        c.drawRoundRect(5f, 5f, 43f, 43f, 9f, 9f, paint);
        paint.setPathEffect(null);
        paint.setStrokeWidth(3.4f);
        paint.setColor(GlassSkin.TEXT);
        c.drawLine(24f, 15f, 24f, 33f, paint);
        c.drawLine(15f, 24f, 33f, 24f, paint);
    }

    private void maps(Canvas c) {
        Path pin = new Path();
        pin.moveTo(24, 42);
        pin.cubicTo(20, 36, 12, 27, 12, 20);
        pin.cubicTo(12, 4, 36, 4, 36, 20);
        pin.cubicTo(36, 27, 28, 36, 24, 42);
        pin.close();
        c.drawPath(pin, paint);
        c.drawCircle(24, 20, 4.7f, paint);
    }

    private void phone(Canvas c) {
        c.drawRoundRect(13, 5, 35, 43, 4, 4, paint);
        c.drawLine(20, 10, 28, 10, paint);
        c.drawLine(22, 38, 26, 38, paint);
        Path play = new Path();
        play.moveTo(21, 18);
        play.lineTo(21, 31);
        play.lineTo(30, 24.5f);
        play.close();
        c.drawPath(play, paint);
    }

    private void youtube(Canvas c) {
        // Same cream outline as the other dock icons, instead of a red logo.
        c.drawRoundRect(5, 12, 43, 36, 8, 8, paint);
        Path play = new Path();
        play.moveTo(20, 17.5f);
        play.lineTo(20, 30.5f);
        play.lineTo(31, 24);
        play.close();
        c.drawPath(play, paint);
    }

    private void apps(Canvas c) {
        paint.setStyle(Paint.Style.FILL);
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                float left = 10 + col * 11;
                float top = 10 + row * 11;
                c.drawRoundRect(left, top, left + 6, top + 6, 1.5f, 1.5f, paint);
            }
        }
        paint.setStyle(Paint.Style.STROKE);
    }

    private void settings(Canvas c) {
        for (int i = 0; i < 8; i++) {
            double angle = Math.PI * i / 4;
            float x = (float) Math.cos(angle);
            float y = (float) Math.sin(angle);
            c.drawLine(24 + x * 13, 24 + y * 13, 24 + x * 19, 24 + y * 19, paint);
        }
        c.drawCircle(24, 24, 13, paint);
        c.drawCircle(24, 24, 5, paint);
    }
}
