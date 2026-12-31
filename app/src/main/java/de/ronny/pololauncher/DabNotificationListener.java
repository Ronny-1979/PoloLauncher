package de.ronny.pololauncher;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.service.notification.NotificationListenerService;

/**
 * Only holds the notification access that Android requires to list the active media sessions (CarPlay detection,
 * diagnosis); it does not read any notification.
 */
public final class DabNotificationListener extends NotificationListenerService {
    private static volatile boolean connected;

    /** True when the user has granted this listener notification access in Android. */
    static boolean accessGranted(Context context) {
        String flat = android.provider.Settings.Secure.getString(
                context.getContentResolver(), "enabled_notification_listeners");
        if (flat == null || flat.isEmpty()) return false;
        ComponentName mine = new ComponentName(context, DabNotificationListener.class);
        for (String value : flat.split(":")) {
            if (mine.equals(ComponentName.unflattenFromString(value))) return true;
        }
        return false;
    }

    @Override public void onListenerConnected() {
        super.onListenerConnected();
        connected = true;
    }

    @Override public void onListenerDisconnected() {
        connected = false;
        super.onListenerDisconnected();
    }

    public static void requestReconnect(Context context) {
        try {
            ComponentName component = new ComponentName(context, DabNotificationListener.class);
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (!connected && manager != null && manager.isNotificationListenerAccessGranted(component)) {
                NotificationListenerService.requestRebind(component);
            }
        } catch (Throwable ignored) {}
    }
}
