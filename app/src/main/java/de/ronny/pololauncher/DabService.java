package de.ronny.pololauncher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.view.KeyEvent;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Receives DAB+ with the USB stick (C100 / DTR-100) and plays it in the background (foreground service with notification).
 * The playing station is published through {@link WebRadioState}, so tile, favourites and steering-wheel keys treat it
 * like a web radio station; scan and reception details are in {@link DabState}.
 */
public final class DabService extends Service {
    private static final String CHANNEL = "webradio";
    private static final int NOTIFICATION_ID = 4330;
    private static final String ACTION_PLAY = "de.ronny.pololauncher.DAB_PLAY";
    private static final String ACTION_TOGGLE = "de.ronny.pololauncher.DAB_TOGGLE";
    private static final String ACTION_STOP = "de.ronny.pololauncher.DAB_STOP";
    private static final String ACTION_NEXT = "de.ronny.pololauncher.DAB_NEXT";
    private static final String ACTION_PREVIOUS = "de.ronny.pololauncher.DAB_PREVIOUS";
    private static final String ACTION_SCAN = "de.ronny.pololauncher.DAB_SCAN";
    private static final String EXTRA_STATION = "station";
    private static final long LINK_TIMEOUT_MS = 8_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Object tunerLock = new Object();
    private DabReceiver tuner;
    private DabUsb.Opened opened;
    private DabAudio audio = new DabAudio();
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private MediaSession session;
    private volatile WebStation station;
    private volatile boolean wantPlaying;
    private volatile boolean audioOn;
    private volatile int generation;
    /** The generation the tuner was last told to play; callbacks of an older station are ignored. */
    private volatile int tunedGeneration;
    private volatile boolean destroyed;
    private boolean pausedByFocus;
    private boolean reconnecting;
    private boolean receiversOn;
    private long lastScanNotification;

    // ---- Steuerung von außen ----

    /** Plays the DAB+ station; a running web radio is stopped first. */
    static void play(Context context, WebStation s) {
        if (s == null || !s.isDab()) return;
        if (WebRadioState.active() && !WebRadioState.dab()) WebRadioService.stop(context);
        start(context, ACTION_PLAY, s);
    }

    /** Pause/play of the current station. */
    static void toggle(Context context) { start(context, ACTION_TOGGLE, null); }

    static void stop(Context context) { if (WebRadioState.active() && WebRadioState.dab()) start(context, ACTION_STOP, null); }

    /** Station search of the module (takes a minute or two). */
    static void scan(Context context) { if (!DabState.scanning()) start(context, ACTION_SCAN, null); }

    private static void start(Context context, String action, WebStation s) {
        try {
            Intent intent = new Intent(context, DabService.class).setAction(action);
            if (s != null) intent.putExtra(EXTRA_STATION, s.toLine());
            context.startForegroundService(intent);
        } catch (Throwable error) {
            DiagLog.add("DAB: Dienst nicht gestartet (" + error.getClass().getSimpleName() + ")");
        }
    }

    // ---- Dienst ----

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        audioManager = getSystemService(AudioManager.class);
        LoudnessSetting.mode(this);
        PlayerSettings.dabBuffer(this);
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Webradio", NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
        }
        createSession();
        IntentFilter filter = new IntentFilter(UsbReport.ACTION_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(usbReceiver, filter);
        receiversOn = true;
        handler.postDelayed(watchdog, 1500L);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        showForeground();
        String action = intent == null ? ACTION_STOP : intent.getAction();
        if (action == null) action = ACTION_STOP;
        switch (action) {
            case ACTION_PLAY: {
                WebStation s = WebStation.fromLine(intent.getStringExtra(EXTRA_STATION));
                if (s != null && s.isDab()) begin(s); else finishIfIdle();
                break;
            }
            case ACTION_TOGGLE:
                if (station == null) finishIfIdle();
                else if (wantPlaying) pausePlayback();
                else begin(station);
                break;
            case ACTION_NEXT:
            case ACTION_PREVIOUS:
                if (!WebRadioService.skip(this, ACTION_NEXT.equals(action) ? 1 : -1)) updateNotification();
                break;
            case ACTION_SCAN:
                if (wantPlaying) pausePlayback();
                if (!DabState.scanning()) { DabState.setScan(true, 0, 0); DabState.setStatus(""); exec.execute(this::runScan); }
                updateNotification();
                break;
            default:
                shutDown();
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        destroyed = true;
        generation++;
        audioOn = false;
        handler.removeCallbacksAndMessages(null);
        audio.release();
        abandonFocus();
        closeTunerAsync();
        WebRadioState.clear(true);
        DabState.setScan(false, 0, 0);
        if (receiversOn) { try { unregisterReceiver(usbReceiver); } catch (RuntimeException ignored) { /* not registered */ } receiversOn = false; }
        MediaSession ms = session;
        session = null;
        if (ms != null) { try { ms.setActive(false); ms.release(); } catch (RuntimeException ignored) { /* already gone */ } }
        exec.shutdownNow();
        super.onDestroy();
    }

    // ---- Wiedergabe ----

    /** Main thread: shows the station as "connecting" at once, then tunes on the worker thread. */
    private void begin(WebStation s) {
        final int gen = ++generation;
        station = s;
        wantPlaying = true;
        pausedByFocus = false;
        audioOn = false;
        audio.release();
        WebRadioState.setError("");
        WebRadioState.setTitle("");
        WebRadioState.set(s, true, false, true);
        DabState.setSlide(null);
        DabState.setStatus("");
        WebRadioStore.markPlayed(this, s);
        if (!requestFocus()) { fail("Audio nicht verfügbar"); return; }
        updateNotification();
        exec.execute(() -> tune(s, gen));
    }

    /** Worker thread: make sure the stick is connected, then select the service. */
    private void tune(WebStation s, int gen) {
        DabEntry entry = DabEntry.fromStation(s);
        if (entry == null) { postFail(gen, "Ungültiger DAB+-Sender"); return; }
        if (!ensureTuner(gen)) return;
        if (gen != generation) return;
        tunedGeneration = gen;
        audioOn = true;
        DabReceiver t;
        synchronized (tunerLock) { t = tuner; }
        if (t == null) return;
        try { t.play(entry, true); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    /** Worker thread only. The blocking open happens outside the lock, so the UI thread never waits for the stick. */
    private boolean ensureTuner(int gen) {
        synchronized (tunerLock) {
            if (tuner != null && tuner.silentForMs() < LINK_TIMEOUT_MS) return true;
        }
        closeTuner();
        UsbDevice device = DabUsb.find(this);
        if (device == null) { postFail(gen, "DAB+-Stick nicht gefunden"); return false; }
        if (!DabUsb.hasPermission(this, device)) {
            DabUsb.requestPermission(this, device);
            postFail(gen, "USB-Zugriff für den Stick erlauben");
            return false;
        }
        DabUsb.Opened o = null;
        DabReceiver t = null;
        try {
            o = DabUsb.open(this, device);
            Runnable audioPriority = () -> Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
            t = DabC100Tuner.open(o, listener, DiagLog::add, audioPriority);
            DiagLog.add("DAB: " + t.description());
            synchronized (tunerLock) {
                if (!destroyed) { tuner = t; opened = o; return true; }
            }
            // The service was shut down while the stick was being opened: give it back instead of keeping it busy.
            t.close();
            o.close();
            return false;
        } catch (IOException | RuntimeException error) {
            if (t != null) t.close();
            if (o != null) o.close();
            DiagLog.add("DAB: Stick nicht geöffnet (" + error.getClass().getSimpleName() + ": " + error.getMessage() + ")");
            postFail(gen, error instanceof IOException && error.getMessage() != null ? error.getMessage() : "DAB+-Stick nicht erreichbar");
            return false;
        }
    }

    private void closeTuner() {
        DabReceiver t;
        DabUsb.Opened o;
        synchronized (tunerLock) { t = tuner; o = opened; tuner = null; opened = null; }
        if (t != null) t.close();
        if (o != null) o.close();
    }

    private void closeTunerAsync() {
        final DabReceiver t;
        final DabUsb.Opened o;
        synchronized (tunerLock) { t = tuner; o = opened; tuner = null; opened = null; }
        if (t == null && o == null) return;
        Thread closer = new Thread(() -> { if (t != null) t.close(); if (o != null) o.close(); }, "dab-close");
        closer.setDaemon(true);
        closer.start();
    }

    private final DabReceiver.Listener listener = new DabReceiver.Listener() {
        @Override public void onPcm(byte[] data, int rate, int channels) { if (audioOn) audio.feedPcm(data, rate, channels); }

        @Override public void onStarted() {
            final int gen = generation;
            if (tunedGeneration != gen) return;
            handler.post(() -> {
                if (gen != generation || station == null) return;
                WebRadioState.setError("");
                DabState.setStatus("");
                WebRadioState.set(station, true, !pausedByFocus, false);
                WebRadioStore.setResumeWanted(DabService.this, true);
                updateNotification();
            });
        }

        @Override public void onServiceNotFound() {
            final int gen = generation;
            if (tunedGeneration == gen) postFail(gen, "Sender nicht gefunden – Sendersuche starten");
        }

        @Override public void onText(String text) {
            final int gen = generation;
            if (tunedGeneration != gen) return;
            handler.post(() -> {
                if (gen != generation) return;
                DiagLog.add("DAB: Text: " + text);
                WebRadioState.setTitle(text);
                updateNotification();
            });
        }

        @Override public void onSlide(byte[] bytes) { DabState.setSlide(bytes); }

        @Override public void onAac(byte[] asc, byte[] accessUnit, int outputRate) { if (audioOn) audio.feedAac(asc, accessUnit, outputRate); }

        @Override public void onSilence(int ms) { if (audioOn) audio.feedSilence(ms); }
    };

    private void pausePlayback() {
        generation++;
        wantPlaying = false;
        audioOn = false;
        if (resumeOwnedByDab()) WebRadioStore.setResumeWanted(this, false);
        DabReceiver t;
        synchronized (tunerLock) { t = tuner; }
        if (t != null) t.stop();
        audio.release();
        if (station != null) WebRadioState.set(station, true, false, false);
        updateNotification();
    }

    private void fail(String message) {
        WebRadioState.setError(message);
        DabState.setStatus(message);
        if (station != null) WebRadioState.set(station, true, false, false);
        updateNotification();
    }

    private void postFail(int gen, String message) {
        handler.post(() -> { if (gen == generation) fail(message); });
    }

    private boolean resumeOwnedByDab() { return WebRadioState.station() == null || WebRadioState.dab(); }

    private void finishIfIdle() {
        if (station == null && !DabState.scanning()) shutDown();
    }

    private void shutDown() {
        generation++;
        wantPlaying = false;
        audioOn = false;
        station = null;
        if (resumeOwnedByDab()) WebRadioStore.setResumeWanted(this, false);
        audio.release();
        abandonFocus();
        WebRadioState.clear(true);
        DabState.setSlide(null);
        closeTunerAsync();
        MediaSession ms = session;
        if (ms != null) { try { ms.setActive(false); } catch (RuntimeException ignored) { /* already gone */ } }
        stopForeground(true);
        stopSelf();
    }

    // ---- Suchlauf ----

    private void runScan() {
        boolean ok = false;
        try {
            if (!ensureTuner(generation)) { DabState.setStatus(WebRadioState.error().isEmpty() ? "DAB+-Stick nicht erreichbar" : WebRadioState.error()); return; }
            DabReceiver t;
            synchronized (tunerLock) { t = tuner; }
            if (t == null) return;
            List<DabEntry> found = t.scan((percent, count) -> {
                DabState.setScan(true, percent, count);
                long now = android.os.SystemClock.elapsedRealtime();
                if (now - lastScanNotification > 1000L) { lastScanNotification = now; handler.post(this::updateNotification); }
            }, 300_000L);
            DabStore.saveScan(this, found);
            for (WebStation st : DabStore.stations(this)) LogoCache.load(getApplicationContext(), st, bitmap -> { });
            DabState.setStatus(found.isEmpty() ? "Keine Sender gefunden – Antenne prüfen" : "");
            DiagLog.add("DAB: Suchlauf beendet, " + found.size() + " Sender");
            ok = true;
        } catch (IOException error) {
            DabState.setStatus("Suchlauf fehlgeschlagen");
            DiagLog.add("DAB: Suchlauf fehlgeschlagen (" + error.getMessage() + ")");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            DabState.scanFinished();
            final boolean done = ok;
            handler.post(() -> {
                if (station == null) shutDown(); else updateNotification();
                if (!done) updateNotification();
            });
        }
    }

    // ---- USB-Ereignisse ----

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;
            UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if (action.equals(UsbReport.ACTION_PERMISSION)) {
                if (!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) return;
            } else if (!DabUsb.matches(device)) {
                return;
            }
            if (action.equals(UsbManager.ACTION_USB_DEVICE_DETACHED)) {
                DiagLog.add("DAB: Stick abgezogen");
                closeTunerAsync();
                if (station != null && wantPlaying) fail("DAB+-Stick abgezogen");
                return;
            }
            // permission granted or stick plugged in: continue with what was wanted
            WebStation s = station;
            if (s != null && wantPlaying && s.isDab()) {
                final int gen = generation;
                exec.execute(() -> tune(s, gen));
            }
        }
    };

    /** Reception for the page and the link check: a silent module is a dead link, so reconnect and resume. */
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            DabReceiver t;
            synchronized (tunerLock) { t = tuner; }
            if (t != null) DabState.setReception(t.level());
            WebStation s = station;
            if (t != null && s != null && wantPlaying && !DabState.scanning() && !reconnecting && t.silentForMs() > LINK_TIMEOUT_MS) {
                reconnecting = true;
                final int gen = generation;
                DiagLog.add("DAB: Modul antwortet nicht, verbinde neu");
                exec.execute(() -> {
                    try { closeTuner(); tune(s, gen); } finally { reconnecting = false; }
                });
            }
            handler.postDelayed(this, 1500L);
        }
    };

    // ---- Audiofokus: wenn Webradio oder eine andere App übernimmt, endet DAB+ ----

    private boolean requestFocus() {
        if (audioManager == null) return false;
        if (focusRequest == null) {
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setOnAudioFocusChangeListener(this::onFocusChange, handler)
                    .build();
        }
        return audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    private void abandonFocus() {
        if (audioManager != null && focusRequest != null) audioManager.abandonAudioFocusRequest(focusRequest);
    }

    private void onFocusChange(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                DiagLog.add("DAB: Audiofokus verloren – beendet");
                shutDown();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (wantPlaying && station != null) {
                    pausedByFocus = true;
                    audioOn = false;
                    audio.release();
                    WebRadioState.set(station, true, false, false);
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                audio.setLevel(0.25f);
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                audio.setLevel(1f);
                if (pausedByFocus && wantPlaying && station != null) {
                    pausedByFocus = false;
                    audioOn = true;
                    WebRadioState.set(station, true, true, false);
                }
                pausedByFocus = false;
                break;
            default:
        }
    }

    // ---- Medien-Sitzung: Lenkradtasten gehen an das, was gerade läuft ----

    private void createSession() {
        try {
            session = new MediaSession(this, "dab");
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            session.setCallback(new MediaSession.Callback() {
                @Override public boolean onMediaButtonEvent(Intent intent) {
                    KeyEvent e = null;
                    if (intent != null) {
                        if (Build.VERSION.SDK_INT >= 33) e = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class);
                        else e = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                    }
                    if (e != null && e.getAction() == KeyEvent.ACTION_DOWN) DiagLog.add("DAB: Taste " + KeyEvent.keyCodeToString(e.getKeyCode()));
                    return super.onMediaButtonEvent(intent);
                }
                @Override public void onPlay() { if (station != null && !wantPlaying) begin(station); }
                @Override public void onPause() { if (wantPlaying) pausePlayback(); }
                @Override public void onStop() { shutDown(); }
                @Override public void onSkipToNext() { WebRadioService.skip(DabService.this, 1); }
                @Override public void onSkipToPrevious() { WebRadioService.skip(DabService.this, -1); }
            });
        } catch (Throwable error) {
            session = null;
            DiagLog.add("DAB: MediaSession " + error.getClass().getSimpleName());
        }
    }

    private void updateSession() {
        MediaSession ms = session;
        WebStation s = station;
        if (ms == null) return;
        try {
            if (s == null) { ms.setActive(false); return; }
            int state = !WebRadioState.error().isEmpty() ? PlaybackState.STATE_ERROR
                    : WebRadioState.buffering() ? PlaybackState.STATE_BUFFERING
                    : wantPlaying && !pausedByFocus ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
            ms.setPlaybackState(new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                            | PlaybackState.ACTION_STOP | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                    .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build());
            String title = WebRadioState.title();
            ms.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title.isEmpty() ? s.name : title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, s.name).build());
            if (!ms.isActive()) ms.setActive(true);
        } catch (RuntimeException ignored) { /* session is best effort */ }
    }

    // ---- Benachrichtigung ----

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
        PendingIntent open = PendingIntent.getActivity(this, 4331, new Intent(this, WebRadioActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        WebStation s = station;
        String text;
        if (DabState.scanning()) text = "Sendersuche " + DabState.scanPercent() + " % · " + DabState.scanFound() + " Sender";
        else if (!WebRadioState.error().isEmpty()) text = WebRadioState.error();
        else if (WebRadioState.buffering()) text = "Verbinde …";
        else text = WebRadioState.title().isEmpty() ? "DAB+" : WebRadioState.title();
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(s == null ? "DAB+" : s.name)
                .setContentText(text)
                .setOnlyAlertOnce(true).setOngoing(true).setContentIntent(open);
        if (s != null) {
            b.addAction(action(android.R.drawable.ic_media_previous, "Zurück", ACTION_PREVIOUS, 1));
            b.addAction(action(wantPlaying ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                    wantPlaying ? "Pause" : "Play", ACTION_TOGGLE, 2));
            b.addAction(action(android.R.drawable.ic_media_next, "Weiter", ACTION_NEXT, 3));
        }
        return b.build();
    }

    private Notification.Action action(int icon, String label, String action, int code) {
        PendingIntent pi = PendingIntent.getForegroundService(this, 4340 + code,
                new Intent(this, DabService.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), label, pi).build();
    }
}
