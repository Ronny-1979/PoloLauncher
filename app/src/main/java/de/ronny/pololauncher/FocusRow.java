package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Row of five station logos, the middle one large. The list is circular. The five views are built
 * once and only rebound on a move, so swiping stays smooth.
 */
final class FocusRow extends LinearLayout {
    interface Listener {
        void onPick(WebStation station, boolean center);
        void onLong(WebStation station);
        void onFocus(int index);
    }

    private static final float[] ALPHAS = {0.4f, 0.7f, 1f, 0.7f, 0.4f};

    private final float density;
    private final Slot[] slots = new Slot[5];
    private final Listener listener;
    private List<WebStation> stations;
    private int focus;

    private static final class Slot {
        FrameLayout cell;
        TextView initials;
        ImageView image;
        WebStation bound;
    }

    /** Offset -2..2 is shown unless it would repeat a station that is already visible. */
    static boolean visible(int offset, int count) {
        int a = Math.abs(offset);
        return a == 0 || a * 2 < count || (a * 2 == count && offset > 0);
    }

    static int wrap(int index, int count) {
        return ((index % count) + count) % count;
    }

    FocusRow(Context context, int[] sizesDp, boolean longPress, Listener listener) {
        super(context);
        this.listener = listener;
        density = context.getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);
        for (int k = 0; k < 5; k++) {
            final int offset = k - 2;
            final Slot slot = new Slot();
            slots[k] = slot;
            slot.cell = new FrameLayout(context);
            int size = sizesDp[k];
            int box = k == 2 ? size + 10 : size;
            if (k == 2) {
                slot.cell.setBackground(GlassSkin.touch(context, true));
                slot.cell.setPadding(px(5), px(5), px(5), px(5));
            }
            slot.cell.setAlpha(ALPHAS[k]);
            FrameLayout logo = new FrameLayout(context);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xfff2f5fa);
            bg.setCornerRadius(px(k == 2 ? 14 : 10));
            logo.setBackground(bg);
            slot.initials = new TextView(context);
            slot.initials.setTextSize(k == 2 ? 34 : 18);
            slot.initials.setTextColor(0xff1a2a44);
            slot.initials.setTypeface(Typeface.DEFAULT_BOLD);
            slot.initials.setGravity(Gravity.CENTER);
            slot.initials.setIncludeFontPadding(false);
            logo.addView(slot.initials, new FrameLayout.LayoutParams(-1, -1));
            slot.image = new ImageView(context);
            slot.image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            slot.image.setPadding(px(5), px(5), px(5), px(5));
            logo.addView(slot.image, new FrameLayout.LayoutParams(-1, -1));
            slot.cell.addView(logo, new FrameLayout.LayoutParams(-1, -1));
            slot.cell.setOnClickListener(v -> {
                if (slot.bound == null) return;
                if (offset != 0) { move(offset); return; }
                this.listener.onPick(slot.bound, true);
            });
            if (longPress && k == 2) slot.cell.setOnLongClickListener(v -> {
                if (slot.bound != null) this.listener.onLong(slot.bound);
                return true;
            });
            Fx.press(slot.cell);
            LayoutParams lp = new LayoutParams(px(box), px(box));
            if (k > 0) lp.leftMargin = px(k == 2 || k == 3 ? 20 : 12);
            addView(slot.cell, lp);
        }
    }

    void setStations(List<WebStation> list, int start) {
        stations = list;
        focus = list.isEmpty() ? 0 : wrap(start, list.size());
        bind();
    }

    int focus() { return focus; }

    void move(int step) {
        slide(step, step > 0 ? px(34) : -px(34));
    }

    private void slide(int step, float from) {
        if (stations == null || stations.size() < 2) return;
        focus = wrap(focus + step, stations.size());
        bind();
        setTranslationX(from);
        animate().cancel();
        animate().translationX(0).setDuration(180)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).withLayer().start();
    }

    /** Finger drag: the row follows the finger. */
    void drag(float dx) {
        animate().cancel();
        float limit = px(120);
        setTranslationX(Math.max(-limit, Math.min(limit, dx * 0.7f)));
    }

    /** Finger lifted after a drag: switch station if pulled far enough, otherwise snap back. */
    void release(float dx) {
        float t = getTranslationX();
        int step = dx < -px(50) ? 1 : dx > px(50) ? -1 : 0;
        if (step == 0 || stations == null || stations.size() < 2) {
            animate().cancel();
            animate().translationX(0).setDuration(150).withLayer().start();
        } else slide(step, t + step * px(100));
    }

    /** Horizontal swipe anywhere on the host view moves the row; other touches pass through. */
    static final class Swiper {
        interface Sender { boolean send(android.view.MotionEvent event); }
        private final android.view.ViewConfiguration config;
        private FocusRow row;
        private float downX, downY;
        private boolean tracking, dragging;

        Swiper(Context context) { config = android.view.ViewConfiguration.get(context); }

        void setRow(FocusRow row) { this.row = row; }

        /** Returns true when the event was consumed by the drag. */
        boolean handle(android.view.MotionEvent ev, Sender superDispatch) {
            if (row == null) return false;
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downX = ev.getX(); downY = ev.getY(); tracking = true; dragging = false;
                    return false;
                case android.view.MotionEvent.ACTION_MOVE: {
                    if (!tracking) return dragging;
                    float dx = ev.getX() - downX, dy = ev.getY() - downY;
                    if (!dragging) {
                        if (Math.abs(dx) > config.getScaledTouchSlop() * 2 && Math.abs(dx) > Math.abs(dy) * 1.3f) {
                            dragging = true;
                            android.view.MotionEvent cancel = android.view.MotionEvent.obtain(ev);
                            cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
                            superDispatch.send(cancel);
                            cancel.recycle();
                        } else return false;
                    }
                    row.drag(dx);
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL: {
                    boolean was = dragging;
                    if (was) row.release(ev.getX() - downX);
                    tracking = false; dragging = false;
                    return was;
                }
                default:
                    return dragging;
            }
        }
    }

    private void bind() {
        int n = stations == null ? 0 : stations.size();
        for (int k = 0; k < 5; k++) {
            final Slot slot = slots[k];
            if (n == 0 || !visible(k - 2, n)) {
                slot.bound = null;
                slot.cell.setVisibility(INVISIBLE);
                continue;
            }
            final WebStation s = stations.get(wrap(focus + k - 2, n));
            slot.cell.setVisibility(VISIBLE);
            if (slot.bound != null && slot.bound.id.equals(s.id)) { slot.bound = s; continue; }
            slot.bound = s;
            slot.initials.setText(s.initials());
            slot.initials.setVisibility(VISIBLE);
            slot.image.setImageBitmap(null);
            Bitmap cached = LogoCache.peek(s);
            if (cached != null) { slot.image.setImageBitmap(cached); slot.initials.setVisibility(GONE); }
            else LogoCache.load(getContext(), s, bitmap -> {
                if (slot.bound != null && slot.bound.id.equals(s.id)) {
                    slot.image.setImageBitmap(bitmap);
                    slot.initials.setVisibility(GONE);
                }
            });
        }
        if (n > 0) listener.onFocus(focus);
    }

    private int px(int dp) { return Math.round(dp * density); }
}
