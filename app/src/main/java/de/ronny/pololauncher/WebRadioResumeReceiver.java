package de.ronny.pololauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a full restart of the radio: continues the web radio if it was playing before. */
public final class WebRadioResumeReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        WebRadioService.resumeIfWanted(context);
    }
}
