package de.ronny.pololauncher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Kleine, abschaltbare Effekte (Einstellung "Effekte"): Druck-Reaktion, Einblenden, Puls. */
final class Fx {
    private Fx() {}

    /** Taste gibt beim Drücken kurz nach. Das Klicken selbst bleibt unverändert (Listener gibt false zurück). */
    static void press(View view) {
        final Context context = view.getContext();
        view.setOnTouchListener((v, event) -> {
            if (!MbuxTheme.fxEnabled(context)) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80L).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    /** Text oder Bild wird weich eingeblendet und rutscht leicht von unten ein. */
    static void fadeIn(View view, float dyPx) {
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationY(dyPx);
        view.animate().alpha(1f).translationY(0f).setStartDelay(120L).setDuration(450L).start();
    }

    /** Sanfter Puls: Schatten der Taste wird abwechselnd stärker und schwächer. */
    static ValueAnimator pulse(final View button, final float lowPx, final float highPx) {
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            button.setOutlineSpotShadowColor(0xffffffff);
            button.setOutlineAmbientShadowColor(0xffffffff);
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(1200L);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> button.setElevation(lowPx + (highPx - lowPx) * (float) a.getAnimatedValue()));
        return animator;
    }
}
