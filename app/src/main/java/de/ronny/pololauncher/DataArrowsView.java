package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Two small triangles: up = data sent (red), down = data received (green); dim grey when idle. */
final class DataArrowsView extends View {
    private static final int IDLE = 0xff555555;
    private static final int SEND = 0xffff3b30;
    private static final int RECEIVE = 0xff34d058;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path up = new Path();
    private final Path down = new Path();
    private boolean sending, receiving;

    DataArrowsView(Context context) {
        super(context);
        setContentDescription("Datenverkehr");
    }

    /** Redraws only when a state changed. */
    void setState(boolean send, boolean receive) {
        if (send == sending && receive == receiving) return;
        sending = send;
        receiving = receive;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float tri = Math.min(w * 0.46f, h * 0.7f);
        up.reset();
        up.moveTo(w * 0.25f, h * 0.5f - tri * 0.5f - h * 0.08f);
        up.lineTo(w * 0.25f + tri * 0.5f, h * 0.5f + tri * 0.5f - h * 0.08f);
        up.lineTo(w * 0.25f - tri * 0.5f, h * 0.5f + tri * 0.5f - h * 0.08f);
        up.close();
        down.reset();
        down.moveTo(w * 0.75f, h * 0.5f + tri * 0.5f + h * 0.08f);
        down.lineTo(w * 0.75f + tri * 0.5f, h * 0.5f - tri * 0.5f + h * 0.08f);
        down.lineTo(w * 0.75f - tri * 0.5f, h * 0.5f - tri * 0.5f + h * 0.08f);
        down.close();
        paint.setColor(sending ? SEND : IDLE);
        canvas.drawPath(up, paint);
        paint.setColor(receiving ? RECEIVE : IDLE);
        canvas.drawPath(down, paint);
    }
}
