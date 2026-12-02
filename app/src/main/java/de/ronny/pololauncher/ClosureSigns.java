package de.ronny.pololauncher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Road-sign bitmaps for the closure overlay, drawn in code (no image files). */
final class ClosureSigns {
    private static final int SIZE = 96;

    private ClosureSigns() {}

    /** Red disc with a white bar ("Verbot der Einfahrt"). */
    static Bitmap full() {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float m = SIZE / 2f;
        p.setColor(0xFFFFFFFF);
        c.drawCircle(m, m, m - 2, p);
        p.setColor(0xFFD32F2F);
        c.drawCircle(m, m, m - 8, p);
        p.setColor(0xFFFFFFFF);
        c.drawRoundRect(m - 28, m - 7, m + 28, m + 7, 4, 4, p);
        return b;
    }

    /** White triangle with red border and an exclamation mark ("Gefahrstelle"), for restrictions. */
    static Bitmap part() {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path outer = triangle(48, 6, 90, 84, 6, 84);
        p.setStyle(Paint.Style.FILL_AND_STROKE);
        p.setStrokeWidth(8);
        p.setColor(0xFFF57C00);
        c.drawPath(outer, p);
        p.setStrokeWidth(0);
        p.setColor(0xFFFFFFFF);
        c.drawPath(triangle(48, 24, 76, 74, 20, 74), p);
        p.setColor(0xFF222222);
        c.drawRoundRect(44, 38, 52, 60, 3, 3, p);
        c.drawCircle(48, 67, 4.5f, p);
        return b;
    }

    private static Path triangle(float x1, float y1, float x2, float y2, float x3, float y3) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
        return path;
    }
}
