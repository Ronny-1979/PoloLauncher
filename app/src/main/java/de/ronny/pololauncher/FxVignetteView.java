package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** Weiche, dunkle Ränder innen am Kartenrahmen (nur ein Mal gezeichnet, keine Animation). */
final class FxVignetteView extends View {
    private final Paint top = new Paint();
    private final Paint bottom = new Paint();
    private final Paint left = new Paint();
    private final Paint right = new Paint();
    private final float edge;

    FxVignetteView(Context context) {
        super(context);
        edge = context.getResources().getDisplayMetrics().density * 34f;
        setWillNotDraw(false);
        setClickable(false);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        int dark = 0x59000000;
        int clear = 0x00000000;
        top.setShader(new LinearGradient(0, 0, 0, edge, dark, clear, Shader.TileMode.CLAMP));
        bottom.setShader(new LinearGradient(0, h, 0, h - edge, dark, clear, Shader.TileMode.CLAMP));
        left.setShader(new LinearGradient(0, 0, edge, 0, dark, clear, Shader.TileMode.CLAMP));
        right.setShader(new LinearGradient(w, 0, w - edge, 0, dark, clear, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        canvas.drawRect(0, 0, w, edge, top);
        canvas.drawRect(0, h - edge, w, h, bottom);
        canvas.drawRect(0, 0, edge, h, left);
        canvas.drawRect(w - edge, 0, w, h, right);
    }
}
