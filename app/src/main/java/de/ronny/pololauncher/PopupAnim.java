package de.ronny.pololauncher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;

import java.util.function.Consumer;

/** Grows a popup out of the tile that opened it (and shrinks it back when closing). Only transforms are animated. */
final class PopupAnim {
    static final long OPEN_MS = 340L;
    static final long CLOSE_MS = 320L;
    private static final java.util.Map<View, Boolean> CLOSING = new java.util.WeakHashMap<>();

    private PopupAnim() {}

    /** Linear interpolation. */
    static float lerp(float from, float to, float t) { return from + (to - from) * t; }

    /** Opens a dialog whose content grows out of {@code source}. */
    static void showDialog(Dialog dialog, View content, View source) {
        final Window window = dialog.getWindow();
        final float dim = window != null ? window.getAttributes().dimAmount : 0f;
        if (window != null) {
            window.setWindowAnimations(0);
            window.setDimAmount(0f);
        }
        content.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                content.getViewTreeObserver().removeOnPreDrawListener(this);
                play(content, source, true, p -> { if (window != null) window.setDimAmount(dim * p); }, null);
                return true;
            }
        });
    }

    /** Closes a dialog by shrinking its content back into {@code source}, then dismisses it. */
    static void closeDialog(Dialog dialog, View content, View source) {
        if (CLOSING.put(content, Boolean.TRUE) != null) return;
        final Window window = dialog.getWindow();
        final float dim = window != null ? window.getAttributes().dimAmount : 0f;
        play(content, source, false, p -> { if (window != null) window.setDimAmount(dim * p); }, dialog::dismiss);
    }

    /**
     * Runs the grow/shrink animation. {@code dim} receives the progress 0..1 (1 = fully open).
     * Without a usable source view the end state is applied immediately.
     */
    static void play(View content, View source, boolean opening, Consumer<Float> dim, Runnable end) {
        int[] src = new int[2];
        int[] dst = new int[2];
        boolean usable = source != null && source.isAttachedToWindow() && source.getWidth() > 0 && source.getHeight() > 0
                && content.getWidth() > 0 && content.getHeight() > 0;
        if (!usable) {
            resetTransform(content);
            dim.accept(opening ? 1f : 0f);
            if (end != null) end.run();
            return;
        }
        source.getLocationOnScreen(src);
        content.getLocationOnScreen(dst);
        // getLocationOnScreen includes the current transform; remove it so the target is the untransformed spot.
        final float baseX = dst[0] - content.getTranslationX();
        final float baseY = dst[1] - content.getTranslationY();
        final float startScaleX = Math.max(0.05f, (float) source.getWidth() / content.getWidth());
        final float startScaleY = Math.max(0.05f, (float) source.getHeight() / content.getHeight());
        final float startTx = src[0] - baseX;
        final float startTy = src[1] - baseY;
        content.setPivotX(0f);
        content.setPivotY(0f);
        // The content is drawn once into a GPU texture; each frame then only moves/scales/fades that texture
        // (without it the whole popup is re-rendered every frame, and alpha < 1 adds an offscreen pass).
        final int oldLayer = content.getLayerType();
        content.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        final float[] lastDim = {Float.NaN};
        ValueAnimator animator = ValueAnimator.ofFloat(opening ? 0f : 1f, opening ? 1f : 0f);
        animator.setDuration(opening ? OPEN_MS : CLOSE_MS);
        animator.setInterpolator(opening ? new DecelerateInterpolator(1.6f) : new android.view.animation.AccelerateDecelerateInterpolator());
        animator.addUpdateListener(a -> {
            float p = (Float) a.getAnimatedValue();
            content.setScaleX(lerp(startScaleX, 1f, p));
            content.setScaleY(lerp(startScaleY, 1f, p));
            content.setTranslationX(lerp(startTx, 0f, p));
            content.setTranslationY(lerp(startTy, 0f, p));
            content.setAlpha(Math.min(1f, 0.2f + p * 1.4f));
            // Changing the window dim is a call into the system server: do it in 1/12 steps, not every frame.
            float q = Math.round(p * 12f) / 12f;
            if (q != lastDim[0]) {
                lastDim[0] = q;
                dim.accept(q);
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                if (opening) resetTransform(content);
                content.setLayerType(oldLayer, null);
                if (end != null) end.run();
            }
        });
        animator.start();
    }

    private static void resetTransform(View v) {
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        v.setAlpha(1f);
    }
}
