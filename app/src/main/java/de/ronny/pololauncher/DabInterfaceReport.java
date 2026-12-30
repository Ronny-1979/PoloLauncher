package de.ronny.pololauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.view.KeyEvent;

import java.util.List;

/** Diagnose text: which interfaces DABdream+ offers (media session, exported components) – shows whether stations can be selected from outside. */
final class DabInterfaceReport {
    private DabInterfaceReport() {}

    static String build(Context context) {
        StringBuilder b = new StringBuilder("DABdream+ Schnittstellen:\n");
        String pkg = DabNotificationListener.DAB_PACKAGE;
        try {
            MediaSessionManager manager = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> sessions = manager == null ? null
                    : manager.getActiveSessions(new ComponentName(context, DabNotificationListener.class));
            MediaController dab = null;
            if (sessions != null) for (MediaController c : sessions) if (pkg.equals(c.getPackageName())) dab = c;
            if (dab == null) b.append("  Media-Session: keine aktive (DABdream+ starten und Sender spielen lassen)\n");
            else {
                b.append("  Media-Session: Tag=").append(dab.getTag()).append("\n");
                PlaybackState state = dab.getPlaybackState();
                if (state == null) b.append("  Wiedergabestatus: keiner\n");
                else {
                    long a = state.getActions();
                    b.append("  Status=").append(state.getState()).append("  Aktionen=0x").append(Long.toHexString(a)).append(" [");
                    append(b, a, PlaybackState.ACTION_PLAY, "Play");
                    append(b, a, PlaybackState.ACTION_PAUSE, "Pause");
                    append(b, a, PlaybackState.ACTION_PLAY_PAUSE, "PlayPause");
                    append(b, a, PlaybackState.ACTION_STOP, "Stop");
                    append(b, a, PlaybackState.ACTION_SKIP_TO_PREVIOUS, "Zurück");
                    append(b, a, PlaybackState.ACTION_SKIP_TO_NEXT, "Weiter");
                    append(b, a, PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM, "Warteschlange-Eintrag");
                    append(b, a, PlaybackState.ACTION_PLAY_FROM_MEDIA_ID, "Spielen-per-ID");
                    append(b, a, PlaybackState.ACTION_PLAY_FROM_SEARCH, "Spielen-per-Suche");
                    append(b, a, PlaybackState.ACTION_PREPARE_FROM_MEDIA_ID, "Vorbereiten-per-ID");
                    append(b, a, PlaybackState.ACTION_FAST_FORWARD, "Vorspulen");
                    append(b, a, PlaybackState.ACTION_REWIND, "Zurückspulen");
                    append(b, a, PlaybackState.ACTION_SEEK_TO, "Springen");
                    b.append("]\n");
                    List<PlaybackState.CustomAction> custom = state.getCustomActions();
                    b.append("  Eigene Aktionen: ");
                    if (custom == null || custom.isEmpty()) b.append("keine");
                    else for (PlaybackState.CustomAction c : custom) b.append(c.getAction()).append('(').append(c.getName()).append(") ");
                    b.append("\n");
                }
                List<android.media.session.MediaSession.QueueItem> queue = dab.getQueue();
                b.append("  Warteschlange: ").append(queue == null ? 0 : queue.size()).append(" Einträge");
                if (queue != null) for (int i = 0; i < Math.min(5, queue.size()); i++)
                    b.append("\n    ").append(queue.get(i).getDescription().getTitle());
                b.append("\n");
                MediaMetadata meta = dab.getMetadata();
                b.append("  Metadaten-Felder: ").append(meta == null ? "keine" : meta.keySet().toString()).append("\n");
            }
        } catch (SecurityException denied) {
            b.append("  Media-Session: kein Zugriff (Medienzugriff erlauben)\n");
        } catch (Throwable error) {
            b.append("  Media-Session Fehler: ").append(error.getClass().getSimpleName()).append("\n");
        }
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES
                    | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS);
            b.append("  Version: ").append(info.versionName).append("\n  Aktivitäten:\n");
            if (info.activities != null) for (ActivityInfo a : info.activities) line(b, a.name, a.exported, pkg);
            b.append("  Dienste:\n");
            if (info.services != null) for (ServiceInfo s : info.services) line(b, s.name, s.exported, pkg);
            b.append("  Receiver:\n");
            if (info.receivers != null) for (ActivityInfo r : info.receivers) line(b, r.name, r.exported, pkg);
            b.append("  Provider:\n");
            if (info.providers != null) for (ProviderInfo p : info.providers) line(b, p.name, p.exported, pkg);
            b.append("  MediaBrowser-Dienst: ");
            List<ResolveInfo> browser = pm.queryIntentServices(new Intent("android.media.browse.MediaBrowserService").setPackage(pkg), 0);
            b.append(browser == null || browser.isEmpty() ? "nein" : "JA").append("\n  Media-Button-Receiver: ");
            List<ResolveInfo> buttons = pm.queryBroadcastReceivers(new Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(pkg), 0);
            b.append(buttons == null || buttons.isEmpty() ? "nein" : "JA").append("\n");
        } catch (Throwable error) {
            b.append("  Komponenten nicht lesbar: ").append(error.getClass().getSimpleName()).append("\n");
        }
        b.append("  (Hinweis: Sendertasten ").append(KeyEvent.keyCodeToString(KeyEvent.KEYCODE_MEDIA_NEXT)).append(" usw. siehe DAB-Steuerung)\n\n");
        return b.toString();
    }

    private static void append(StringBuilder b, long actions, long flag, String name) {
        if ((actions & flag) != 0) b.append(name).append(' ');
    }

    private static void line(StringBuilder b, String name, boolean exported, String pkg) {
        b.append("    ").append(exported ? "[extern] " : "[intern] ")
                .append(name != null && name.startsWith(pkg) ? name.substring(pkg.length()) : name).append("\n");
    }
}
