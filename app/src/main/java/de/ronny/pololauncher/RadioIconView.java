package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Play, pause and star symbols for the web radio page, drawn as geometry (no icon font). */
final class RadioIconView extends View {
    static final int PLAY = 0;
    static final int PAUSE = 1;
    static final int STAR = 2;
    static final int STAR_FILLED = 3;
    static final int RADIO = 4;

    private int kind;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    RadioIconView(Context context, int kind) {
        super(context);
        this.kind = kind;
    }

    void setKind(int value) {
        if (kind == value) return;
        kind = value;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float size = Math.min(getWidth(), getHeight());
        if (size <= 0) return;
        c.save();
        c.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        c.scale(size / 48f, size / 48f);
        paint.setColor(kind == STAR_FILLED ? 0xffffc933 : GlassSkin.TEXT);
        paint.setStrokeWidth(3.1f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(Paint.Style.FILL);
        switch (kind) {
            case PLAY: {
                Path p = new Path();
                p.moveTo(14, 8); p.lineTo(40, 24); p.lineTo(14, 40); p.close();
                c.drawPath(p, paint);
                break;
            }
            case PAUSE:
                c.drawRoundRect(11, 8, 20, 40, 2.5f, 2.5f, paint);
                c.drawRoundRect(28, 8, 37, 40, 2.5f, 2.5f, paint);
                break;
            case RADIO:
                paint.setStyle(Paint.Style.STROKE);
                c.drawRoundRect(6, 18, 42, 40, 5, 5, paint);
                c.drawLine(14, 18, 34, 8, paint);
                c.drawCircle(17, 29, 5, paint);
                c.drawLine(27, 26, 36, 26, paint);
                c.drawLine(27, 32, 36, 32, paint);
                break;
            default: {
                Path star = new Path();
                for (int i = 0; i < 10; i++) {
                    double angle = -Math.PI / 2 + i * Math.PI / 5;
                    float r = i % 2 == 0 ? 20f : 8.5f;
                    float x = 24f + (float) Math.cos(angle) * r;
                    float y = 25f + (float) Math.sin(angle) * r;
                    if (i == 0) star.moveTo(x, y); else star.lineTo(x, y);
                }
                star.close();
                if (kind == STAR) paint.setStyle(Paint.Style.STROKE);
                c.drawPath(star, paint);
            }
        }
        c.restore();
    }
}
