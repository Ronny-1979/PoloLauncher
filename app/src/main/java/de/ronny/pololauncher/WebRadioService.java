package de.ronny.pololauncher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.view.KeyEvent;

import java.util.List;

/** Plays one web radio stream in the background (foreground service with notification). */
public final class WebRadioService extends Service {
    private static final String CHANNEL = "webradio";
    private static final int NOTIFICATION_ID = 4310;
    private static final String ACTION_PLAY = "de.ronny.pololauncher.WEB_PLAY";
    private static final String ACTION_TOGGLE = "de.ronny.pololauncher.WEB_TOGGLE";
    private static final String ACTION_STOP = "de.ronny.pololauncher.WEB_STOP";
    private static final String ACTION_NEXT = "de.ronny.pololauncher.WEB_NEXT";
    private static final String ACTION_PREVIOUS = "de.ronny.pololauncher.WEB_PREVIOUS";
    private static final String EXTRA_STATION = "station";
    private static final int MAX_RETRIES = 8;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    /** Set instead of {@link #player} while the optional Media3 player plays. */
    private StreamPlayer exo;
    private WebStation station;
    private AudioManager audio;
    private AudioFocusRequest focusRequest;
    private PowerManager.WakeLock wakeLock;
    private MediaSession session;
    private boolean wantPlaying;
    private boolean pausedByFocus;
    private int retries;
    private volatile int generation;

    // ---- Steuerung von außen (Oberfläche, Kachel) ----

    /** Starts the station. A running DAB+ playback is paused first so both never play at once. */
    static void play(Context context, WebStation s) {
        if (s == null || !s.playable()) return;
        if (s.isDab()) { DabService.play(context, s); return; }
        if (WebRadioState.active() && WebRadioState.dab()) DabService.stop(context);
        start(context, ACTION_PLAY, s);
    }

    /** After a restart/boot: continues the last station if it was playing and nothing else is playing now. */
    static void resumeIfWanted(Context context) {
        try {
            if (!WebRadioStore.resumeWanted(context) || WebRadioState.active()) return;
            WebStation s = WebRadioStore.last(context);
            if (s == null) return;
            DiagLog.add("Webradio: setze " + s.name + " nach Neustart fort");
            if (s.isDab()) DabService.play(context, s); else start(context, ACTION_PLAY, s);
        } catch (Throwable error) {
            DiagLog.add("Webradio: Fortsetzen fehlgeschlagen (" + error.getClass().getSimpleName() + ")");
        }
    }

    /** Pause/play of the current station; without a running station the last one (or the first favourite) starts. */
    static void toggle(Context context) {
        if (WebRadioState.active()) {
            if (WebRadioState.dab()) DabService.toggle(context); else start(context, ACTION_TOGGLE, null);
            return;
        }
        WebStation s = WebRadioStore.last(context);
        if (s == null) {
            List<WebStation> favorites = WebRadioStore.favorites(context);
            if (!favorites.isEmpty()) s = favorites.get(0);
        }
        play(context, s);
    }

    /** Next (+1) / previous (-1) favourite. Returns false if there are no favourites. */
    static boolean skip(Context context, int delta) {
        WebStation current = WebRadioState.station();
        if (current == null) current = WebRadioStore.last(context);
        WebStation next = WebRadioStore.neighbourFavorite(context, current == null ? null : current.id, delta);
        if (next == null) return false;
        play(context, next);
        return true;
    }

    static void stop(Context context) {
        if (!WebRadioState.active()) return;
        if (WebRadioState.dab()) { DabService.stop(context); return; }
        start(context, ACTION_STOP, null);
    }

    private static void start(Context context, String action, WebStation s) {
        Intent intent = new Intent(context, WebRadioService.class).setAction(action);
        if (s != null) intent.putExtra(EXTRA_STATION, s.toLine());
        try {
            context.startForegroundService(intent);
        } catch (Throwable error) {
            DiagLog.add("Webradio: Dienst nicht gestartet (" + error.getClass().getSimpleName() + ")");
        }
    }

    // ---- Dienst ----

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        audio = getSystemService(AudioManager.class);
        LoudnessSetting.listen(levelingChanged);
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Webradio", NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
        }
        createSession();
    }

    // ---- Medien-Sitzung: Lenkradtasten gehen an das, was gerade läuft ----

    private void createSession() {
        try {
            session = new MediaSession(this, "webradio");
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            session.setCallback(new MediaSession.Callback() {
                @Override public boolean onMediaButtonEvent(Intent intent) {
                    KeyEvent e = null;
                    if (intent != null) {
                        if (Build.VERSION.SDK_INT >= 33) e = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class);
                        else e = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                    }
                    if (e != null && e.getAction() == KeyEvent.ACTION_DOWN) DiagLog.add("Webradio: Taste " + KeyEvent.keyCodeToString(e.getKeyCode()));
                    return super.onMediaButtonEvent(intent);
                }
                @Override public void onPlay() { if (station != null && !wantPlaying) { retries = 0; startStation(station); } }
                @Override public void onPause() { if (wantPlaying) pausePlayback(); }
                @Override public void onStop() { shutDown(); }
                @Override public void onSkipToNext() { skip(WebRadioService.this, 1); }
                @Override public void onSkipToPrevious() { skip(WebRadioService.this, -1); }
            });
        } catch (Throwable error) {
            session = null;
            DiagLog.add("Webradio: MediaSession " + error.getClass().getSimpleName());
        }
    }

    private void updateSession() {
        MediaSession ms = session;
        if (ms == null) return;
        try {
            if (station == null) { ms.setActive(false); return; }
            int state = !WebRadioState.error().isEmpty() ? PlaybackState.STATE_ERROR
                    : WebRadioState.buffering() ? PlaybackState.STATE_BUFFERING
                    : wantPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
            ms.setPlaybackState(new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                            | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                    .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build());
            String title = WebRadioState.title();
            ms.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title.isEmpty() ? station.name : title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, station.name).build());
            if (!ms.isActive()) ms.setActive(true);
        } catch (Throwable ignored) { /* session is best effort */ }
    }

    private void releaseSession() {
        MediaSession ms = session;
        if (ms == null) return;
        try { ms.setActive(false); } catch (Throwable ignored) { /* already gone */ }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        showForeground();
        String action = intent == null ? ACTION_STOP : intent.getAction();
        if (action == null) action = ACTION_STOP;
        switch (action) {
            case ACTION_PLAY:
                WebStation s = WebStation.fromLine(intent.getStringExtra(EXTRA_STATION));
                if (s != null) { retries = 0; startStation(s); } else shutDown();
                break;
            case ACTION_TOGGLE:
                if (station == null) shutDown();
                else if (wantPlaying) pausePlayback();
                else { retries = 0; startStation(station); }
                break;
            case ACTION_NEXT:
            case ACTION_PREVIOUS:
                if (!skip(this, ACTION_NEXT.equals(action) ? 1 : -1)) updateNotification();
                break;
            default:
                shutDown();
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        LoudnessSetting.unlisten(levelingChanged);
        generation++;
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        abandonFocus();
        releaseWakeLock();
        WebRadioState.clear(false);
        MediaSession ms = session;
        session = null;
        if (ms != null) { try { ms.setActive(false); ms.release(); } catch (Throwable ignored) { /* already gone */ } }
        super.onDestroy();
    }

    private void startStation(WebStation s) {
        generation++;
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        station = s;
        wantPlaying = true;
        pausedByFocus = false;
        WebRadioState.setError("");
        WebRadioState.setTitle("");
        WebRadioState.set(s, true, false, true);
        WebRadioStore.markPlayed(this, s);
        WebRadioStore.setResumeWanted(this, true);
        if (!requestFocus()) {
            fail("Audio nicht verfügbar");
            return;
        }
        acquireWakeLock();
        if (WebRadioPlayerSetting.media3(this) && startExo(s)) {
            updateNotification();
            return;
        }
        try {
            MediaPlayer mp = new MediaPlayer();
            player = mp;
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(s.url);
            mp.setOnPreparedListener(p -> {
                if (p != player || !wantPlaying) return;
                retries = 0;
                applyLeveling();
                p.start();
                WebRadioState.set(station, true, true, false);
                updateNotification();
                startIcyPolling(station, generation);
            });
            mp.setOnInfoListener((p, what, extra) -> {
                if (p != player) return false;
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) WebRadioState.set(station, true, false, true);
                else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) WebRadioState.set(station, true, wantPlaying, false);
                return false;
            });
            mp.setOnErrorListener((p, what, extra) -> { if (p == player) retryOrFail("MediaPlayer " + what + "/" + extra); return true; });
            mp.setOnCompletionListener(p -> { if (p == player && wantPlaying) retryOrFail("Stream beendet"); });
            mp.prepareAsync();
            DiagLog.add("Webradio: starte " + s.name);
        } catch (Throwable error) {
            retryOrFail(error.getClass().getSimpleName());
        }
        updateNotification();
    }

    /** Media3 player: audio and title come over one connection. Returns false if it cannot be used (the system player then takes over). */
    private boolean startExo(WebStation s) {
        final int gen = generation;
        try {
            StreamPlayer.Events events = new StreamPlayer.Events() {
                private boolean current() { return gen == generation && exo != null; }
                @Override public void onPlaying() {
                    if (!current() || !wantPlaying) return;
                    retries = 0;
                    applyLeveling();
                    WebRadioState.set(station, true, true, false);
                    updateNotification();
                }
                @Override public void onBuffering(boolean buffering) {
                    if (!current()) return;
                    if (buffering) WebRadioState.set(station, true, false, true);
                    else WebRadioState.set(station, true, wantPlaying && !pausedByFocus, false);
                }
                @Override public void onError(String reason) { if (current()) retryOrFail("Media3 " + reason); }
                @Override public void onEnded() { if (current() && wantPlaying) retryOrFail("Stream beendet"); }
                @Override public void onTitle(String title) {
                    if (!current()) return;
                    DiagLog.add("Webradio: Titel: " + title);
                    WebRadioState.setTitle(title);
                    updateNotification();
                }
            };
            exo = new ExoStreamPlayer(this, s.url, events);
            DiagLog.add("Webradio: starte " + s.name + " (Media3-Player)");
            return true;
        } catch (Throwable error) {
            exo = null;
            DiagLog.add("Webradio: Media3-Player nicht nutzbar (" + error.getClass().getSimpleName() + ") – Standard-Player");
            return false;
        }
    }

    private void retryOrFail(String reason) {
        DiagLog.add("Webradio: " + reason);
        releasePlayer();
        if (!wantPlaying || station == null) return;
        if (retries < MAX_RETRIES) {
            retries++;
            WebRadioState.set(station, true, false, true);
            final WebStation again = station;
            final int gen = generation;
            handler.postDelayed(() -> { if (gen == generation && wantPlaying) startStationKeepRetries(again); }, Math.min(10_000L, 2_000L * retries));
        } else {
            fail("Sender nicht erreichbar");
        }
    }

    private void startStationKeepRetries(WebStation s) {
        int keep = retries;
        startStation(s);
        retries = keep;
    }

    private void fail(String message) {
        wantPlaying = false;
        generation++;
        WebRadioState.setError(message);
        WebRadioState.set(station, true, false, false);
        releasePlayer();
        abandonFocus();
        releaseWakeLock();
        updateNotification();
    }

    private void pausePlayback() {
        if (!WebRadioState.dab()) WebRadioStore.setResumeWanted(this, false);
        wantPlaying = false;
        generation++;
        releasePlayer();
        // Pause: neither the CPU wake lock nor the audio focus is needed until playback is requested again.
        abandonFocus();
        releaseWakeLock();
        WebRadioState.set(station, true, false, false);
        updateNotification();
    }

    private void shutDown() {
        if (!WebRadioState.dab()) WebRadioStore.setResumeWanted(this, false);
        wantPlaying = false;
        generation++;
        releasePlayer();
        abandonFocus();
        releaseWakeLock();
        WebRadioState.clear(false);
        releaseSession();
        stopForeground(true);
        stopSelf();
    }

    private android.media.audiofx.DynamicsProcessing leveling;
    private final Runnable levelingChanged = () -> handler.post(this::applyLeveling);

    /** Web radio goes through MediaPlayer, so the levelling is a compressor with make-up gain on its audio session. */
    private void applyLeveling() {
        releaseLeveling();
        MediaPlayer mp = player;
        StreamPlayer x = exo;
        int mode = LoudnessSetting.mode(this);
        int sessionId = mp != null ? mp.getAudioSessionId() : x != null ? x.audioSessionId() : 0;
        // Session 0 would be the global output mix: never attach the levelling there.
        if (sessionId <= 0 || mode == LoudnessLeveler.OFF || android.os.Build.VERSION.SDK_INT < 28) return;
        try {
            boolean strong = mode == LoudnessLeveler.STRONG;
            android.media.audiofx.DynamicsProcessing.Config config = new android.media.audiofx.DynamicsProcessing.Config.Builder(
                    android.media.audiofx.DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION, 2, false, 0, true, 1, false, 0, true).build();
            android.media.audiofx.DynamicsProcessing.MbcBand band = new android.media.audiofx.DynamicsProcessing.MbcBand(
                    true, 20000f, 30f, 600f, strong ? 4f : 3f, strong ? -42f : -36f, 6f, -80f, 1f, 0f, strong ? 11f : 7f);
            android.media.audiofx.DynamicsProcessing.Limiter limiter = new android.media.audiofx.DynamicsProcessing.Limiter(
                    true, true, 0, 5f, 150f, 10f, -2f, 0f);
            for (int ch = 0; ch < 2; ch++) {
                config.setMbcBandByChannelIndex(ch, 0, band);
                config.setLimiterByChannelIndex(ch, limiter);
            }
            android.media.audiofx.DynamicsProcessing dp = new android.media.audiofx.DynamicsProcessing(0, sessionId, config);
            dp.setEnabled(true);
            leveling = dp;
            DiagLog.add("Webradio: Lautstärkeangleichung " + LoudnessSetting.LABELS[mode]);
        } catch (Throwable error) {
            DiagLog.add("Webradio: Lautstärkeangleichung nicht verfügbar (" + error.getClass().getSimpleName() + ")");
        }
    }

    private void releaseLeveling() {
        android.media.audiofx.DynamicsProcessing dp = leveling;
        leveling = null;
        if (dp != null) try { dp.release(); } catch (Throwable ignored) { /* already gone */ }
    }

    private void releasePlayer() {
        releaseLeveling();
        StreamPlayer x = exo;
        exo = null;
        if (x != null) try { x.release(); } catch (Throwable ignored) { /* already gone */ }
        MediaPlayer mp = player;
        player = null;
        if (mp == null) return;
        try { mp.setOnPreparedListener(null); mp.setOnErrorListener(null); mp.setOnCompletionListener(null); mp.setOnInfoListener(null); mp.reset(); } catch (Throwable ignored) { /* already gone */ }
        try { mp.release(); } catch (Throwable ignored) { /* already gone */ }
    }

    // ---- Audiofokus: wenn DAB+ (oder eine andere App) übernimmt, endet das Webradio ----

    private boolean requestFocus() {
        if (audio == null) return false;
        if (focusRequest == null) {
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setOnAudioFocusChangeListener(this::onFocusChange, handler)
                    .build();
        }
        return audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void abandonFocus() {
        if (audio != null && focusRequest != null) audio.abandonAudioFocusRequest(focusRequest);
    }

    private void onFocusChange(int change) {
        MediaPlayer mp = player;
        StreamPlayer x = exo;
        boolean have = mp != null || x != null;
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                DiagLog.add("Webradio: Audiofokus verloren – beendet");
                shutDown();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (have && wantPlaying) {
                    try {
                        if (mp != null) mp.pause(); else x.pause();
                        pausedByFocus = true;
                        WebRadioState.set(station, true, false, false);
                    } catch (Throwable ignored) { /* ignore */ }
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                try {
                    if (mp != null) mp.setVolume(0.25f, 0.25f); else if (x != null) x.setVolume(0.25f);
                } catch (Throwable ignored) { /* ignore */ }
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                if (have) {
                    try {
                        if (mp != null) mp.setVolume(1f, 1f); else x.setVolume(1f);
                        if (pausedByFocus && wantPlaying) {
                            if (mp != null) mp.start(); else x.resume();
                            WebRadioState.set(station, true, true, false);
                        }
                    } catch (Throwable ignored) { /* ignore */ }
                }
                pausedByFocus = false;
                break;
            default:
        }
    }

    // ---- Titel aus dem ICY-Datenstrom ----

    /** Shows every new title from the stream's metadata (permanent connection on Wi-Fi, short looks on mobile data). */
    private void startIcyPolling(WebStation s, int gen) {
        Thread t = new Thread(() -> {
            boolean loggedStart = false;
            while (gen == generation) {
                try {
                    boolean has = IcyClient.watch(s.url, title -> {
                        DiagLog.add("Webradio: Titel: " + title);
                        handler.post(() -> {
                            if (gen != generation) return;
                            WebRadioState.setTitle(title);
                            updateNotification();
                        });
                    }, () -> gen != generation, onMeteredNetwork());
                    if (!has) {
                        DiagLog.add("Webradio: Sender liefert keine Titeldaten");
                        return;
                    }
                } catch (Throwable error) {
                    if (!loggedStart) { loggedStart = true; DiagLog.add("Webradio: Titelabruf unterbrochen (" + error.getClass().getSimpleName() + ": " + error.getMessage() + ")"); }
                }
                try { Thread.sleep(5_000L); } catch (InterruptedException e) { return; }
            }
        }, "WebRadio-Icy");
        t.setDaemon(true);
        t.start();
    }

    /** Mobile data: the title is read in short looks instead of a second permanent stream. */
    private boolean onMeteredNetwork() {
        try {
            android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
            return cm != null && cm.isActiveNetworkMetered();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---- Benachrichtigung / Wakelock ----

    private void showForeground() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(NOTIFICATION_ID, n);
    }

    private void updateNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification());
        updateSession();
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 4311, new Intent(this, WebRadioActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = !WebRadioState.error().isEmpty() ? WebRadioState.error()
                : WebRadioState.buffering() ? "Verbinde …"
                : WebRadioState.title().isEmpty() ? "Webradio" : WebRadioState.title();
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(station == null ? "Webradio" : station.name)
                .setContentText(text)
                .setOnlyAlertOnce(true).setOngoing(true).setContentIntent(open);
        b.addAction(action(android.R.drawable.ic_media_previous, "Zurück", ACTION_PREVIOUS, 1));
        b.addAction(action(wantPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                wantPlaying ? "Pause" : "Play", ACTION_TOGGLE, 2));
        b.addAction(action(android.R.drawable.ic_media_next, "Weiter", ACTION_NEXT, 3));
        return b.build();
    }

    private Notification.Action action(int icon, String label, String action, int code) {
        PendingIntent pi = PendingIntent.getForegroundService(this, 4320 + code,
                new Intent(this, WebRadioService.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), label, pi).build();
    }

    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) return;
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm == null) return;
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PoloLauncher:webradio");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(6 * 60 * 60 * 1000L);
    }

    private void releaseWakeLock() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Throwable ignored) { /* ignore */ }
        wakeLock = null;
    }
}
