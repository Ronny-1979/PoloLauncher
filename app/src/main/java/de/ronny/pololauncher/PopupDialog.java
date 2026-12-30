package de.ronny.pololauncher;

import android.app.AlertDialog;
import android.content.Context;

/** Dark dialog whose "cancel" (tap outside, Back) first plays the closing animation instead of vanishing at once. */
final class PopupDialog extends AlertDialog {
    private Runnable cancelAnimation;

    PopupDialog(Context context) {
        super(context, android.R.style.Theme_Material_Dialog_Alert);
    }

    void setCancelAnimation(Runnable animation) { cancelAnimation = animation; }

    @Override public void cancel() {
        if (cancelAnimation != null) cancelAnimation.run();
        else super.cancel();
    }
}
