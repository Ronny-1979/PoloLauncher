package de.ronny.pololauncher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public final class MainActivity extends Activity {
    private static final double POLO_TANK_CAPACITY_L = 45d;

    private final Handler handler = new Handler(Looper.getMainLooper());
    static final String ACTION_DAB_QUICKSTART_WAKE =
            "de.ronny.pololauncher.action.DAB_QUICKSTART_WAKE";
    private static final DabStartupGate dabStartupGate = new DabStartupGate();
    private boolean dabWaitingLogged;
    private boolean dabScreenReceiverRegistered;
    private static volatile boolean dabScreenOff;
    static void dabScreenChanged(boolean off) {
        dabScreenOff = off;
        if (off) dabStartupGate.screenOff();
    }

    /** Fallback for head units that freeze Android for quick-start without SCREEN_OFF. */
    static void dabQuickStartWakeDetected() {
        dabScreenOff = false;
        dabStartupGate.screenOff();
    }
    private final BroadcastReceiver dabScreenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                dabScreenChanged(true);
                if (germanyMap != null) germanyMap.saveState();
                dabWaitingLogged = false;
                dabReturnPending = false;
                handler.removeCallbacks(startDabAutomatically);
                dabReturnGeneration++;
                handler.removeCallbacks(dabReturnCheck);
            } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                dabScreenChanged(false);
                onStandbyWake("Bildschirm an");
                if (activityVisible) {
                    handler.removeCallbacks(startDabAutomatically);
                    handler.postDelayed(startDabAutomatically, 800L);
                }
            } else if (ACTION_DAB_QUICKSTART_WAKE.equals(intent.getAction())) {
                dabWaitingLogged = false;
                onStandbyWake("Quick-Start");
                if (activityVisible) {
                    handler.removeCallbacks(startDabAutomatically);
                    handler.postDelayed(startDabAutomatically, 800L);
                }
            }
        }
    };
    // After head-unit standby the MapLibre GL surfaces can stay blank (blue) until the process is
    // restarted. A wake therefore rebuilds the Activity (and with it all map renderers) once.
    private static long lastWakeMapRebuildMs;
    private boolean wakeMapRebuildPending;
    private final Runnable rebuildMapAfterWake = () -> {
        if (!this.wakeMapRebuildPending || isFinishing() || isDestroyed() || !this.activityVisible) return;
        // Never rebuild while DABdream+ is starting: the return watch would be lost and
        // DABdream+ would stay in front. onResume re-arms the rebuild after the return.
        if (dabReturnPending) return;
        long now = android.os.SystemClock.elapsedRealtime();
        // Static cooldown: SCREEN_ON and the Quick-Start broadcast belong to the same wake.
        if (lastWakeMapRebuildMs != 0L && now - lastWakeMapRebuildMs < 15_000L) {
            this.wakeMapRebuildPending = false;
            return;
        }
        this.wakeMapRebuildPending = false;
        lastWakeMapRebuildMs = now;
        DiagLog.add("Hauptseite neu: Karte nach Standby neu aufgebaut");
        recreate();
    };

    private void onStandbyWake(String reason) {
        wakeMapRebuildPending = true;
        DiagLog.add("Standby-Aufwachen erkannt (" + reason + ")");
        handler.removeCallbacks(rebuildMapAfterWake);
        if (activityVisible) handler.postDelayed(rebuildMapAfterWake, 2_000L);
    }

    private final Runnable startDabAutomatically = () -> {
        boolean enabled = getSharedPreferences("cockpit_media", MODE_PRIVATE)
                .getBoolean("dab_start_and_return", false);
        if (!this.activityVisible || dabScreenOff || isFinishing() || !dabStartupGate.pending(enabled)) return;
        boolean internetReady = dabInternetAvailable();
        if (!internetReady) {
            if (!this.dabWaitingLogged) {
                DiagLog.add("DAB-Autostart: wartet auf bestätigten Internetzugang");
                this.dabWaitingLogged = true;
            }
            handler.postDelayed(this.startDabAutomatically, 2000L);
            return;
        }
        if (!dabStartupGate.claim(enabled, internetReady)) return;
        DiagLog.add("DAB-Autostart: Internet bestätigt");
        if (AppLauncher.launchFirst(this, "DABdream+", DabNotificationListener.DAB_PACKAGE)) {
            DiagLog.add("DAB-Autostart: geöffnet, warte auf Vordergrund und laufenden Sender");
            dabReturnGate.start(android.os.SystemClock.elapsedRealtime());
            dabReturnPending = true;
            this.dabReturnGeneration++;
            handler.removeCallbacks(this.dabReturnCheck);
            handler.postDelayed(this.dabReturnCheck, 1000L);
        } else DiagLog.add("DAB-Autostart: App nicht startbar");
    };

    /**
     * Play button while greyed out and DABdream+ is really not playing: start DABdream+ and come back
     * to the launcher once the station runs (same watch as the automatic start).
     * @return true if the click was handled here
     */
    private boolean startDabFromGrayedPlayButton() {
        DabControls.Status status = DabControls.status(this);
        if (status.toggle || status.playing) return false;
        if (dabReturnPending) return true;
        if (!AppLauncher.launchFirst(this, "DABdream+", DabNotificationListener.DAB_PACKAGE)) return false;
        DiagLog.add("DAB-Playtaste: DABdream+ läuft nicht, wird gestartet");
        dabReturnForced = true;
        dabReturnGate.start(android.os.SystemClock.elapsedRealtime());
        dabReturnPending = true;
        dabReturnGeneration++;
        handler.removeCallbacks(dabReturnCheck);
        handler.postDelayed(dabReturnCheck, 1000L);
        return true;
    }

    private boolean dabInternetAvailable() {
        try {
            ConnectivityManager manager = getSystemService(ConnectivityManager.class);
            NetworkCapabilities caps = manager == null ? null
                    : manager.getNetworkCapabilities(manager.getActiveNetwork());
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (RuntimeException error) { return false; }
    }

    // ---- Automatic weekly map-update check with a popup (downloads only after confirmation) ----
    private static long lastMapUpdateAttemptElapsed;
    private long mapUpdateResumedAt;
    private android.app.AlertDialog mapUpdateDialog;

    private final Runnable mapUpdateWatch = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed() || !activityVisible) return;
            try { checkMapUpdateStep(); }
            catch (RuntimeException error) { DiagLog.add("Karten-Update-Automatik: " + error.getClass().getSimpleName()); }
            handler.postDelayed(this, 15_000L);
        }
    };

    /** The launcher counts as fully started when it has been visible for a while and nothing else is pending. */
    private boolean launcherSettled() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - mapUpdateResumedAt < MapUpdateSchedule.SETTLE_MS) return false;
        if (lastWakeMapRebuildMs != 0L && now - lastWakeMapRebuildMs < MapUpdateSchedule.SETTLE_MS) return false;
        if (wakeMapRebuildPending || dabScreenOff) return false;
        boolean dabEnabled = getSharedPreferences("cockpit_media", MODE_PRIVATE)
                .getBoolean("dab_start_and_return", false);
        if (dabStartupGate.pending(dabEnabled)) return false;
        return dabInternetAvailable();
    }

    private void checkMapUpdateStep() {
        if (mapUpdateDialog != null && mapUpdateDialog.isShowing()) return;
        if (!GermanyOfflineStore.ready(this) || GermanyOfflineStore.active(this)
                || GermanyOfflineStore.runPending(this)) return;
        if (!launcherSettled()) return;
        // Updates already known from an earlier check: ask now unless "Später" is still in force.
        if (GermanyOfflineStore.updatePromptDue(this)) {
            showMapUpdateDialog(GermanyOfflineStore.updateStatus(this).detail);
            return;
        }
        if (!GermanyOfflineStore.updateCheckDue(this)) return;
        if (GermanyOfflineUpdateChecker.running()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (lastMapUpdateAttemptElapsed != 0L && now - lastMapUpdateAttemptElapsed < MapUpdateSchedule.RETRY_MS) return;
        lastMapUpdateAttemptElapsed = now;
        DiagLog.add("Karten-Update-Automatik: wöchentliche Prüfung gestartet");
        GermanyOfflineUpdateChecker.checkAsync(this, (owner, result) -> {
            if (result.busy) return;
            if (!result.complete()) {
                DiagLog.add("Karten-Update-Automatik: Prüfung unvollständig, später erneut");
                return;
            }
            DiagLog.add("Karten-Update-Automatik: " + result.summary());
            if (result.hasUpdates() && owner instanceof MainActivity)
                ((MainActivity) owner).showMapUpdateDialog(result.detail());
        });
    }

    private void showMapUpdateDialog(String detail) {
        if (isFinishing() || isDestroyed() || !activityVisible) return;
        if (mapUpdateDialog != null && mapUpdateDialog.isShowing()) return;
        String regions = detail == null ? "" : detail;
        mapUpdateDialog = GlassSkin.dialog(this)
                .setTitle("Neue Karten verfügbar")
                .setMessage(regions + "\n\nGeladen werden nur geänderte Regionen, die du installiert hast (auch über das Handynetz). "
                        + "Bis alles fertig ist, bleibt die alte Karte aktiv. Jetzt aktualisieren?")
                .setNegativeButton("Später", (dialog, which) -> {
                    GermanyOfflineStore.postponeUpdatePrompt(this);
                    DiagLog.add("Karten-Update-Automatik: Später gewählt, Erinnerung in 24 h");
                })
                .setPositiveButton("Aktualisieren", (dialog, which) -> {
                    GermanyOfflineStore.startUpdate(this);
                    DiagLog.add("Karten-Update-Automatik: Aktualisierung bestätigt");
                    android.widget.Toast.makeText(this, "Karten-Aktualisierung gestartet",
                            android.widget.Toast.LENGTH_LONG).show();
                })
                .create();
        mapUpdateDialog.show();
        DiagLog.add("Karten-Update-Automatik: Hinweis angezeigt");
    }

    private void stopMapUpdateWatch() {
        handler.removeCallbacks(mapUpdateWatch);
        if (mapUpdateDialog != null) {
            try { mapUpdateDialog.dismiss(); } catch (RuntimeException ignored) {}
            mapUpdateDialog = null;
        }
    }

    // Static: the return watch must survive recreate() (map rebuild after standby wake).
    private static final DabReturnGate dabReturnGate = new DabReturnGate();
    private static volatile boolean dabReturnPending;
    /** Return to the launcher was requested by the play button (works without the "start and return" setting). */
    private static volatile boolean dabReturnForced;
    private int dabReturnGeneration;
    private final java.util.concurrent.ExecutorService dabReturnExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "dab-return-check");
                t.setDaemon(true);
                return t;
            });
    private String lastDabReturnLog = "";

    /** Prüft jede Sekunde, ob DABdream+ vorn ist und der Sender läuft; erst dann geht es zurück. */
    private final Runnable dabReturnCheck = () -> {
        if (dabScreenOff || isFinishing() || isDestroyed()
                || !(dabReturnForced || getSharedPreferences("cockpit_media", MODE_PRIVATE)
                .getBoolean("dab_start_and_return", false))) return;
        final int generation = dabReturnGeneration;
        final Context app = getApplicationContext();
        try {
            dabReturnExecutor.execute(() -> {
                boolean foregroundKnown = CarPlayAutoReturn.hasUsageAccess(app);
                String foreground = foregroundKnown ? ForegroundAppDetector.currentPackage(app) : null;
                boolean dabForeground = foreground != null
                        && DabNotificationListener.isDabPackage(app, foreground);
                if (foregroundKnown && foreground == null) foregroundKnown = false;
                boolean playing = DabControls.status(app).playing;
                final boolean known = foregroundKnown;
                handler.post(() -> {
                    if (generation != dabReturnGeneration || isDestroyed()) return;
                    DabReturnGate.Result result = dabReturnGate.update(
                            android.os.SystemClock.elapsedRealtime(), known, dabForeground, playing);
                    String state = "DABdream+ vorn=" + (known ? (dabForeground ? "ja" : "nein") : "?")
                            + ", Sender läuft=" + (playing ? "ja" : "nein");
                    if (!state.equals(lastDabReturnLog)) {
                        lastDabReturnLog = state;
                        DiagLog.add("DAB-Autostart: " + state);
                    }
                    if (result == DabReturnGate.Result.WAIT) {
                        handler.postDelayed(this.dabReturnCheck, 1000L);
                    } else if (result == DabReturnGate.Result.RETURN) {
                        if (dabReturnGate.timedOut())
                            DiagLog.add("DAB-Autostart: Sender nicht erkannt, Rückkehr nach Zeitlimit");
                        dabReturnPending = false;
                        returnAfterDabStartup();
                        dabReturnForced = false;
                    } else {
                        dabReturnPending = false;
                        dabReturnForced = false;
                        DiagLog.add("DAB-Autostart: DABdream+ wurde verlassen, keine automatische Rückkehr");
                    }
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException shuttingDown) {
            // activity is going away
        }
    };

    private void returnAfterDabStartup() {
        if (dabScreenOff || isFinishing() || isDestroyed()
                || !(dabReturnForced || getSharedPreferences("cockpit_media", MODE_PRIVATE)
                .getBoolean("dab_start_and_return", false))) return;
        try {
            startActivity(new Intent(this, MainActivity.class).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            DiagLog.add("DAB-Autostart: Launcher-Rückkehr angefordert");
        } catch (RuntimeException error) {
            DiagLog.add("DAB-Autostart: Launcher-Rückkehr fehlgeschlagen: " + error);
        }
    }
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.GERMANY);
    private final SimpleDateFormat sidebarDateFormat = new SimpleDateFormat("d.M.yy", Locale.GERMANY);
    private final SimpleDateFormat sidebarWeekdayFormat = new SimpleDateFormat("EEEE", Locale.GERMANY);

    private TextView sidebarClock;
    private TextView sidebarDate;
    private TextView sidebarWeekday;
    private TextView sidebarNetwork;
    private TextView sidebarSignal;
    private TextView sidebarGps;
    private TextView fuel;
    private TextView estimatedRange;
    private TextView speed;
    private TextView rpm;
    private TextView voltage;
    private TextView outside;
    private TextView weatherLocationName;
    private ImageView weatherCurrentIcon;
    private TextView weatherCurrentTemperature;
    private TextView weatherCurrentDescription;
    private TextView weatherHighLow;
    private TextView weatherSunrise;
    private TextView weatherSunset;
    private final TextView[] weatherDayName = new TextView[WeatherForecast.FORECAST_DAYS];
    private final ImageView[] weatherDayIcon = new ImageView[WeatherForecast.FORECAST_DAYS];
    private final TextView[] weatherDayDescription = new TextView[WeatherForecast.FORECAST_DAYS];
    private final TextView[] weatherDayTemperature = new TextView[WeatherForecast.FORECAST_DAYS];
    private TextView waterWarning;
    private TextView closureWarning;
    private CompassView compass;
    private long washerLowSinceMs;
    private final TextView[] fuelValue = new TextView[FuelPriceLogic.LABELS.length];
    private final FuelPriceClient fuelClient = new FuelPriceClient();
    private boolean fuelRequestInFlight;
    private long lastFuelAttemptElapsed;
    private long fuelRetryAfterMs = -1L; // -1: last attempt ok, use the configured interval
    private final ExecutorService fuelLoader = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "launcher-fuel");
        thread.setDaemon(true);
        return thread;
    });
    private static final long FUEL_RETRY_MS = 2L * 60L * 1_000L;
    private static final long FUEL_KEY_RETRY_MS = 30L * 60L * 1_000L;
    private TextView consumption;
    private TextView avgConsumptionView;
    private RangeBarView rangeBar;
    private TextView dabStation;
    private TextView dabTitle;
    private TextView dabArtist;
    private ImageView dabArtwork;
    private Bitmap lastDabArtwork;
    private TextView dabPrevious;
    private TextView dabPlayPause;
    private TextView dabNext;
    private TextView warning;
    private TextView seatbeltWarning;
    private android.animation.ObjectAnimator seatbeltBlink;
    private final SeatbeltAlert seatbeltAlert = new SeatbeltAlert();
    private PagedLauncherLayout pager;
    private LauncherApps launcherApps;
    private boolean appCallbackRegistered;
    private boolean activityVisible;
    private boolean appCatalogDirty;
    private String appCatalogSignature = "";
    private boolean runtimeActive;
    private GermanyOfflinePanel germanyMap;
    /** New road-closure data (worker thread): hand them to the running map. */
    private final RoadClosureStore.Listener closuresChanged = () -> {
        GermanyOfflinePanel panel = germanyMap;
        if (panel != null) panel.updateClosures();
    };
    private GermanyRoadPositionMatcher germanyRoadMatcher;
    private FallbackLocationFeed fallbackGps;
    private TextView mapMode;
    private long mapCreditShownAt;
    private String mapCreditText = "";
    private String loadedGermanySignature = "";
    private FrameLayout mapSurface;
    private SpeedLimitSignView speedLimitSign;
    private SpeedCameraAlertView speedCameraAlert;
    private boolean mapActivityStarted;
    private boolean mapActivityResumed;
    private boolean mapConnectionOnline;
    private long lastMapNetworkMs;
    private Boolean appliedMapNightMode;
    private static final long MAP_THEME_REFRESH_MS = 60_000L;
    private static final long NETWORK_REFRESH_MS = 3_000L;
    private static final long WEATHER_REFRESH_MS = 3L * 60L * 1_000L;
    private static final long WEATHER_RETRY_MS = 2L * 60L * 1_000L;
    private static final long LOCALITY_LOOKUP_MIN_INTERVAL_MS = 30_000L;
    // Was 500 m. Kept smaller so that near einer Ortsgrenze schneller erneut geprüft wird
    // (siehe pendingLocality-Bestätigung unten, die dadurch nicht ewig auf Bewegung wartet).
    private static final float LOCALITY_LOOKUP_DISTANCE_METERS = 250f;
    private WeatherForecast displayedWeather;
    private String weatherStatusNote = "";
    private boolean weatherRequestInFlight;
    private long lastSidebarNetworkUpdateElapsed;
    private NetworkStatus cachedSidebarNetwork = new NetworkStatus("OFFLINE", "");
    private long lastWeatherAttemptElapsed;
    private Locality displayedLocality;
    // Ein vom aktuell angezeigten Ort abweichendes Ergebnis wird nicht sofort übernommen,
    // sondern erst, wenn eine zweite Abfrage denselben abweichenden Namen bestätigt. Das
    // filtert einzelne Ausreißer nahe einer Ortsgrenze (z.B. wenn Nominatim dort je nach
    // exakter Position mal den einen, mal den anderen Ortsnamen liefert) heraus, ohne einen
    // echten Ortswechsel merklich zu verzögern.
    private Locality pendingLocality;
    private boolean localityRequestInFlight;
    private long lastLocalityAttemptElapsed;
    private boolean weatherRefreshForNewLocality;
    private DabSessionWatcher dabWatcher;
    private DabControls.Status dabControlsStatus;
    /** User setting: the front-left door contact is defective, so its bit is ignored. */
    private boolean doorFlFault = true;
    /** App icons load off the UI thread so the dashboard is usable before the app pages are filled. */
    private final ExecutorService iconLoader = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "launcher-icons");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService weatherLoader = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "launcher-weather");
        thread.setDaemon(true);
        return thread;
    });

    private final Runnable refreshMapTheme = new Runnable() {
        @Override public void run() {
            if (!mapActivityStarted || isFinishing() || isDestroyed()) return;
            applyMapNightMode();
            handler.postDelayed(this, MAP_THEME_REFRESH_MS);
        }
    };

    /** Network, map fallback and weather checks do not belong in the 500 ms vehicle UI loop. */
    private final Runnable refreshNetworkState = new Runnable() {
        @Override public void run() {
            if (!mapActivityStarted || isFinishing() || isDestroyed()) return;
            updateMapConnection();
            maybeRefreshLocality();
            maybeRefreshWeather();
            maybeRefreshFuel();
            RoadClosureStore.tick(MainActivity.this, closuresChanged);
            if (germanyMap != null) germanyMap.syncClosures();
            String germanySignature = GermanyOfflineStore.signature(MainActivity.this);
            if (!loadedGermanySignature.equals(germanySignature) && !isFinishing()) {
                DiagLog.add("Hauptseite neu: Deutschland-Offlinepaket geändert");
                recreate();
                return;
            }
            // Never run GermanyOfflineStore.ready() here: it validates all 14 maps/glyph sets
            // and opens every traffic SQLite DB. This loop runs every 3 seconds on the UI thread.
            handler.postDelayed(this, NETWORK_REFRESH_MS);
        }
    };

    private final Runnable refreshAppPages = new Runnable() {
        @Override public void run() {
            if (!activityVisible || isFinishing() || isDestroyed()) return;
            appCatalogDirty = false;
            if (pager == null) return;
            List<AppEntry> apps = loadLaunchableApps();
            String signature = appSignature(apps);
            // Repeated OEM package-change events must not rebuild the live dashboard.
            if (appCatalogSignature.equals(signature)) return;
            int previousPage = pager.getCurrentPage();
            int pageCount = rebuildAppPages(filterApps(apps));
            appCatalogSignature = signature;
            pager.setCurrentPage(Math.min(previousPage, pageCount), false);
            DiagLog.add("App-Seiten ohne Neustart aktualisiert: " + apps.size() + " Apps");
        }
    };

    private final LauncherApps.Callback appChanges = new LauncherApps.Callback() {
        @Override public void onPackageRemoved(String packageName, UserHandle user) { scheduleAppRefresh(); }
        @Override public void onPackageAdded(String packageName, UserHandle user) { scheduleAppRefresh(); }
        @Override public void onPackageChanged(String packageName, UserHandle user) { scheduleAppRefresh(); }
        @Override public void onPackagesAvailable(String[] packageNames, UserHandle user, boolean replacing) { scheduleAppRefresh(); }
        @Override public void onPackagesUnavailable(String[] packageNames, UserHandle user, boolean replacing) { scheduleAppRefresh(); }
    };

    @Override protected void onCreate(Bundle state) {
        MapFollowDiagnostics.event("Hauptseite onCreate");
        super.onCreate(state);
        IntentFilter dabScreenFilter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        dabScreenFilter.addAction(Intent.ACTION_SCREEN_ON);
        dabScreenFilter.addAction(ACTION_DAB_QUICKSTART_WAKE);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33)
                registerReceiver(dabScreenReceiver, dabScreenFilter, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(dabScreenReceiver, dabScreenFilter);
            dabScreenReceiverRegistered = true;
        } catch (RuntimeException error) { DiagLog.add("DAB-Standby-Empfänger: " + error); }
        DiagLog.add("Hauptseite Activity neu erstellt");
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();
        MediaInfo.restore(this);
        dabWatcher = new DabSessionWatcher(this);
        doorFlFault = VehiclePreferences.doorFlFault(this);
        buildUi();
        registerAppChangeListener();
    }

    // ===== Hauptbildschirm (MBUX-Stil, das einzige Layout) =====
    // Layout nach dem Konzeptbild. Werte ohne Platz im Bild liegen im Fahrzeug-Blatt
    // (Tipp auf die Fussleiste).

    private LightProbe lightProbe;
    private TextView mbuxTopLocation;
    private TextView mbuxObd;
    private TextView dabLive;
    private FrameLayout mbuxSheet;
    private LinearLayout mbuxSheetCard;
    private View mbuxSheetSource;
    private boolean mbuxSheetClosing;

    private void buildUi() {
        FrameLayout host = new FrameLayout(this);
        host.setBackground(MbuxTheme.background(this));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(10), dp(6), dp(10), dp(16));
        column.addView(buildMbuxTopBar(), lp(-1, dp(38), 0));

        LinearLayout middle = row();
        LinearLayout.LayoutParams middleLp = lp(-1, 0, 1f);
        middleLp.topMargin = dp(10);
        column.addView(middle, middleLp);

        LinearLayout dock = buildMbuxDock();
        LinearLayout.LayoutParams dockLp = lp(dp(31), -1, 0);
        dockLp.rightMargin = dp(10);
        middle.addView(dock, dockLp);

        LinearLayout dashboard = row();
        FrameLayout mapFrame = buildMapFrame();
        LinearLayout.LayoutParams mapLp = lp(0, -1, 0.71f);
        mapLp.rightMargin = dp(10);
        dashboard.addView(mapFrame, mapLp);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.addView(buildMbuxDabCard(), lp(-1, 0, 0.74f));
        LinearLayout.LayoutParams weatherLp = lp(-1, 0, 0.26f);
        weatherLp.topMargin = dp(10);
        right.addView(buildMbuxWeatherCard(), weatherLp);
        dashboard.addView(right, lp(0, -1, 0.29f));

        List<AppEntry> allApps = loadLaunchableApps();
        appCatalogSignature = appSignature(allApps);
        List<AppEntry> launchableApps = filterApps(allApps);
        final int appsPerPage = 18;
        int appPageCount = Math.max(1, (launchableApps.size() + appsPerPage - 1) / appsPerPage);
        pager = new PagedLauncherLayout(this);
        pager.setPageGestureListener(new PagedLauncherLayout.PageGestureListener() {
            @Override public void onGestureStart() {
            }
            @Override public void onPageSwipe() {
                if (germanyMap != null) germanyMap.restorePageGesture();
            }
        });
        pager.addView(dashboard);
        for (int page = 0; page < appPageCount; page++) {
            int from = page * appsPerPage;
            int to = Math.min(launchableApps.size(), from + appsPerPage);
            pager.addView(buildAppsPage(new ArrayList<>(launchableApps.subList(from, to)), page));
        }
        middle.addView(pager, lp(0, -1, 1f));

        LinearLayout.LayoutParams bottomLp = lp(-1, dp(40), 0);
        bottomLp.topMargin = dp(10);
        column.addView(buildMbuxBottomBar(), bottomLp);
        host.addView(column, new FrameLayout.LayoutParams(-1, -1));

        mbuxSheet = buildMbuxSheet();
        host.addView(mbuxSheet, new FrameLayout.LayoutParams(-1, -1));

        // Felder, die Aktualisierungen beschreiben, im Bild aber keinen Platz haben.
        FrameLayout hidden = new FrameLayout(this);
        hidden.setVisibility(View.GONE);
        hidden.addView(weatherSunrise = label("--:-- Uhr", 10, MbuxTheme.MUTED, Typeface.NORMAL));
        hidden.addView(weatherSunset = label("--:-- Uhr", 10, MbuxTheme.MUTED, Typeface.NORMAL));
        for (int i = 0; i < weatherDayDescription.length; i++) {
            weatherDayDescription[i] = label("", 8, MbuxTheme.MUTED, Typeface.NORMAL);
            hidden.addView(weatherDayDescription[i]);
        }
        host.addView(hidden, new FrameLayout.LayoutParams(1, 1));
        eveningDimView = new View(this);
        eveningDimView.setClickable(false);
        host.addView(eveningDimView, new FrameLayout.LayoutParams(-1, -1));
        updateEveningDim();
        setContentView(host);

        displayedWeather = WeatherStore.load(this);
        if (displayedWeather != null) updateWeatherPanel(displayedWeather);
        displayedLocality = LocalityStore.load(this);
        updateLocalityName(displayedLocality);
    }

    private TextView mbuxChipText(String text, int color) {
        TextView v = label(text, 11, color, Typeface.BOLD);
        v.setGravity(Gravity.CENTER);
        v.setMaxLines(1);
        return v;
    }

    private LinearLayout mbuxPill(View... parts) {
        LinearLayout pill = row();
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(9), 0, dp(9), 0);
        pill.setBackground(MbuxTheme.pill(this));
        for (View part : parts) pill.addView(part, lp(-2, -2, 0));
        return pill;
    }

    private LinearLayout buildMbuxTopBar() {
        LinearLayout bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), 0, dp(10), 0);

        sidebarClock = label("--:--", 22, MbuxTheme.TEXT, Typeface.BOLD);
        sidebarClock.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(sidebarClock, lp(-2, -1, 0));
        sidebarWeekday = label("", 13, MbuxTheme.MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams weekdayLp = lp(-2, -1, 0);
        weekdayLp.leftMargin = dp(14);
        bar.addView(sidebarWeekday, weekdayLp);
        sidebarDate = label("", 13, MbuxTheme.MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams dateLp = lp(-2, -1, 0);
        dateLp.leftMargin = dp(8);
        bar.addView(sidebarDate, dateLp);
        // Außentemperatur direkt neben dem Datum, gleiche Schriftart und -größe.
        outside = metricValue("-- °C", MbuxTheme.MUTED, 1);
        outside.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
        outside.setTextSize(13);
        outside.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        outside.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams outsideLp = lp(-2, -1, 0);
        outsideLp.leftMargin = dp(14);
        bar.addView(outside, outsideLp);

        bar.addView(new View(this), lp(0, 1, 1f));
        mbuxTopLocation = label("GPS", 15, MbuxTheme.TEXT, Typeface.BOLD);
        mbuxTopLocation.setMaxLines(1);
        mbuxTopLocation.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout place = row();
        place.setGravity(Gravity.CENTER_VERTICAL);
        final float density = getResources().getDisplayMetrics().density;
        View pin = new View(this) {
            private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Path path = new android.graphics.Path();
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                float w = getWidth(), h = getHeight();
                float cx = w / 2f, r = w * 0.42f, cy = r + density;
                path.reset();
                path.moveTo(cx - r * 0.86f, cy + r * 0.5f);
                path.lineTo(cx, h);
                path.lineTo(cx + r * 0.86f, cy + r * 0.5f);
                path.close();
                paint.setColor(0xffff5a4f);
                paint.setStyle(android.graphics.Paint.Style.FILL);
                // Kreis und Spitze getrennt zeichnen: gegenläufige Pfade ließen sonst ein Loch (dunkle Stelle) entstehen.
                canvas.drawCircle(cx, cy, r, paint);
                canvas.drawPath(path, paint);
                paint.setColor(0xffffffff);
                canvas.drawCircle(cx, cy, r * 0.4f, paint);
            }
        };
        pin.setContentDescription("Standort");
        LinearLayout.LayoutParams pinLp = lp(dp(10), dp(14), 0);
        pinLp.rightMargin = dp(5);
        place.addView(pin, pinLp);
        place.addView(mbuxTopLocation, lp(-2, -1, 0));
        bar.addView(place, lp(-2, -1, 0));
        bar.addView(new View(this), lp(0, 1, 1f));

        sidebarGps = mbuxChipText("GPS ○", GlassSkin.MUTED);
        mbuxObd = mbuxChipText("OBD ○", GlassSkin.MUTED);
        sidebarNetwork = mbuxChipText("Netz", MbuxTheme.TEXT);
        sidebarSignal = mbuxChipText("", GlassSkin.MUTED);
        sidebarSignal.setTextSize(9);
        LinearLayout.LayoutParams chipLp = lp(-2, dp(26), 0);
        chipLp.leftMargin = dp(6);
        bar.addView(mbuxPill(sidebarGps), chipLp);
        bar.addView(mbuxPill(mbuxObd), chipLp);
        LinearLayout net = mbuxPill(sidebarNetwork, sidebarSignal);
        sidebarSignal.setPadding(dp(6), 0, 0, 0);
        bar.addView(net, chipLp);

        // Einstellungen: rechts oben neben der Mobilfunk-Anzeige.
        FrameLayout settings = new FrameLayout(this);
        settings.setContentDescription("Launcher-Einstellungen");
        addOriginalAppIcon(settings, DockIconView.SETTINGS, null, dp(26));
        settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        Fx.press(settings);
        LinearLayout.LayoutParams settingsLp = lp(dp(36), dp(36), 0);
        settingsLp.leftMargin = dp(8);
        bar.addView(settings, settingsLp);
        return bar;
    }

    private LinearLayout buildMbuxDock() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(0, dp(6), 0, dp(6));
        // Freistehende Symbole: weder Leisten-Kachel noch Kacheln hinter den einzelnen Plätzen.
        // Webradio: fester Platz ganz oben, nicht änderbar.
        FrameLayout webRadioButton = new FrameLayout(this);
        webRadioButton.setBackgroundColor(Color.TRANSPARENT);
        webRadioButton.setContentDescription("Webradio");
        webRadioButton.addView(new RadioIconView(this, RadioIconView.RADIO),
                new FrameLayout.LayoutParams(dp(31), dp(31), Gravity.CENTER));
        webRadioButton.setOnClickListener(v -> startActivity(new Intent(this, WebRadioActivity.class)));
        Fx.press(webRadioButton);
        bar.addView(webRadioButton, lp(dp(45), dp(45), 0));
        addDockSlot(bar, 0, DockIconView.MAPS, "Google Maps", "com.google.android.apps.maps",
                () -> AppLauncher.launchMaps(this));
        addDockSlot(bar, 1, DockIconView.DAB, "DABdream+", AppLauncher.findDabPackage(this),
                () -> AppLauncher.launchDab(this));
        addDockSlot(bar, 2, DockIconView.CARPLAY, "CarPlay", AppLauncher.findCarPlayPackage(this),
                () -> AppLauncher.launchCarPlay(this));
        addDockSlot(bar, 3, DockIconView.YOUTUBE, "YouTube", "com.google.android.youtube",
                () -> AppLauncher.launchFirst(this, "YouTube", "com.google.android.youtube"));
        addDockSlot(bar, 5, DockIconView.PLUS, "Freier App-Platz", null, null);
        for (int i = 0; i < bar.getChildCount(); i++) {
            View slot = bar.getChildAt(i);
            LinearLayout.LayoutParams p = lp(dp(31), dp(48), 0);
            // Abstand nur zwischen den Plätzen, damit die Reihe mittig neben der Karte sitzt.
            p.topMargin = i == 0 ? 0 : dp(6);
            slot.setLayoutParams(p);
        }
        return bar;
    }

    private TextView mbuxRoundButton(TextView button, int sizeDp, int fill, LinearLayout controls, int leftDp) {
        button.setBackground(MbuxTheme.circle(fill));
        button.setElevation(dp(fill == MbuxTheme.ACCENT ? 8 : 0));
        LinearLayout.LayoutParams p = lp(dp(sizeDp), dp(sizeDp), 0);
        p.leftMargin = dp(leftDp);
        controls.addView(button, p);
        return button;
    }

    private boolean dabCoverBuilt;
    private FrameLayout dabCoverCard;
    private android.graphics.drawable.Drawable dabBgCurrent;
    private int dabTintColor = Integer.MIN_VALUE;
    private FxLightView dabLight;
    private DabLevelView dabLevel;
    private WeatherBackgroundView weatherBackground;
    private MapWeatherOverlayView mapWeatherOverlay;
    private FxFlashView mapAlertGlow;
    private int appTab = AppCategory.ALL;
    private View eveningDimView;
    private long eveningDimUpdatedAt;
    private LinearLayout tripCard;
    private int lastCameraDistance = -1;
    private final Runnable hideTripCard = () -> { if (tripCard != null) tripCard.setVisibility(View.GONE); };
    private android.animation.ValueAnimator dabPulse;

    private android.view.ViewGroup buildMbuxDabCard() {
        dabCoverBuilt = MbuxTheme.dabCoverStyle(this);
        if (dabCoverBuilt) return buildMbuxDabCardCover();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(10), dp(14), dp(8));
        card.setBackground(MbuxTheme.card(this, 28));
        card.setElevation(dp(10));
        card.setOnClickListener(v -> openRadioSource(v));

        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        dabStation = label("DABdream+", 12, MbuxTheme.MUTED, Typeface.BOLD);
        dabStation.setMaxLines(1);
        dabStation.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(dabStation, lp(0, -2, 1f));
        dabLive = label("LIVE", 9, MbuxTheme.ON_ACCENT, Typeface.BOLD);
        dabLive.setGravity(Gravity.CENTER);
        dabLive.setPadding(dp(8), dp(1), dp(8), dp(1));
        android.graphics.drawable.GradientDrawable livePill = new android.graphics.drawable.GradientDrawable();
        livePill.setColor(MbuxTheme.ACCENT);
        livePill.setCornerRadius(dp(999));
        dabLive.setBackground(livePill);
        dabLive.setVisibility(View.INVISIBLE);
        head.addView(dabLive, lp(-2, -2, 0));
        card.addView(head, lp(-1, dp(20), 0));

        LinearLayout mid = row();
        mid.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout coverFrame = new FrameLayout(this);
        coverFrame.setBackground(MbuxTheme.coverBackground(this, 14));
        dabArtwork = new RoundedArtworkView(this, dp(14));
        dabArtwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        dabArtwork.setVisibility(View.INVISIBLE);
        coverFrame.addView(dabArtwork, new FrameLayout.LayoutParams(-1, -1));
        coverFrame.setOnLongClickListener(v -> saveShownArtworkAsLogo());
        LinearLayout.LayoutParams coverLp = lp(dp(72), dp(72), 0);
        coverLp.rightMargin = dp(12);
        mid.addView(coverFrame, coverLp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER_VERTICAL);
        dabTitle = label("Noch keine Titeldaten", 17, MbuxTheme.TEXT, Typeface.BOLD);
        dabTitle.setMaxLines(3);
        dabTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        dabTitle.setAutoSizeTextTypeUniformWithConfiguration(11, 17, 1, TypedValue.COMPLEX_UNIT_SP);
        texts.addView(dabTitle, lp(-1, dp(66), 0));
        dabArtist = label("Interpret nicht verfügbar", 13, MbuxTheme.MUTED, Typeface.NORMAL);
        dabArtist.setMaxLines(1);
        dabArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        dabArtist.setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, TypedValue.COMPLEX_UNIT_SP);
        texts.addView(dabArtist, lp(-1, dp(20), 0));
        mid.addView(texts, lp(0, -2, 1f));
        card.addView(mid, lp(-1, 0, 1f));

        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER);
        dabPrevious = dabButton("", "Vorheriger DAB-Sender", DabControls.PREVIOUS);
        dabPlayPause = dabButton("▶", "DAB abspielen oder pausieren", DabControls.TOGGLE);
        dabNext = dabButton("", "Nächster DAB-Sender", DabControls.NEXT);
        if (dabPrevious instanceof DabSkipButtonView) ((DabSkipButtonView) dabPrevious).setIconScale(0.62f);
        if (dabNext instanceof DabSkipButtonView) ((DabSkipButtonView) dabNext).setIconScale(0.62f);
        dabPlayPause.setTextColor(MbuxTheme.ON_ACCENT);
        dabPlayPause.setTextSize(16);
        mbuxRoundButton(dabPrevious, 32, 0x1affffff, controls, 0);
        mbuxRoundButton(dabPlayPause, 42, MbuxTheme.ACCENT, controls, 22);
        mbuxRoundButton(dabNext, 32, 0x1affffff, controls, 22);
        Fx.press(dabPrevious);
        Fx.press(dabPlayPause);
        Fx.press(dabNext);
        card.addView(controls, lp(-1, dp(46), 0));
        return card;
    }

    /**
     * DAB-Kachel im Cover-Stil: Farbe vom Cover, oben links das Cover mit dem Sendernamen daneben,
     * dazwischen mittig Titel und Interpret, unten mittig die Tasten (Pause zwischen Zurück und Weiter).
     */
    private FrameLayout buildMbuxDabCardCover() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        // Rahmen mit Hintergrund, Licht darunter, Inhalt darüber.
        FrameLayout frame = new FrameLayout(this);
        dabBgCurrent = MbuxTheme.card(this, 28);
        frame.setBackground(dabBgCurrent);
        frame.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        frame.setClipToOutline(true);
        frame.setElevation(dp(10));
        frame.setOnClickListener(v -> openRadioSource(v));
        dabCoverCard = frame;
        dabLight = new FxLightView(this);
        dabLight.setVisibility(View.INVISIBLE);
        frame.addView(dabLight, new FrameLayout.LayoutParams(-1, -1));
        dabLevel = new DabLevelView(this);
        frame.addView(dabLevel, new FrameLayout.LayoutParams(-1, -1));
        frame.addView(card, new FrameLayout.LayoutParams(-1, -1));
        dabLive = null;

        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout coverFrame = new FrameLayout(this);
        // Logo ganz zeigen (nicht beschneiden), auch wenn es breiter als hoch ist; Rundung nur am Bild selbst.
        dabArtwork = new RoundedArtworkView(this, dp(14));
        dabArtwork.setScaleType(ImageView.ScaleType.FIT_CENTER);
        dabArtwork.setVisibility(View.INVISIBLE);
        coverFrame.addView(dabArtwork, new FrameLayout.LayoutParams(-1, -1));
        coverFrame.setOnLongClickListener(v -> saveShownArtworkAsLogo());
        head.addView(coverFrame, lp(dp(64), dp(64), 0));
        dabStation = label("DABdream+", 13, MbuxTheme.TEXT, Typeface.BOLD);
        dabStation.setMaxLines(3);
        dabStation.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams stationLp = lp(0, -2, 1f);
        stationLp.leftMargin = dp(12);
        head.addView(dabStation, stationLp);
        card.addView(head, lp(-1, dp(64), 0));

        // Titel und Interpret stehen mittig (waagerecht und senkrecht) zwischen Cover und Tasten.
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER);
        dabTitle = label("Noch keine Titeldaten", 24, MbuxTheme.TEXT, Typeface.BOLD);
        dabTitle.setGravity(Gravity.CENTER_HORIZONTAL);
        dabTitle.setMaxLines(3);
        dabTitle.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        dabTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = lp(-1, -2, 0);
        texts.addView(dabTitle, titleLp);
        dabArtist = label("Interpret nicht verfügbar", 15, 0xffdde6f5, Typeface.NORMAL);
        dabArtist.setGravity(Gravity.CENTER_HORIZONTAL);
        dabArtist.setMaxLines(2);
        dabArtist.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        dabArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams artistLp = lp(-1, -2, 0);
        artistLp.topMargin = dp(6);
        texts.addView(dabArtist, artistLp);
        dabTextsBox = texts;
        card.addView(texts, lp(-1, 0, 1f));

        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER);
        dabPrevious = dabButton("", "Vorheriger DAB-Sender", DabControls.PREVIOUS);
        dabPlayPause = dabButton("▶", "DAB abspielen oder pausieren", DabControls.TOGGLE);
        dabNext = dabButton("", "Nächster DAB-Sender", DabControls.NEXT);
        if (dabPrevious instanceof DabSkipButtonView) ((DabSkipButtonView) dabPrevious).setIconScale(0.62f);
        if (dabNext instanceof DabSkipButtonView) ((DabSkipButtonView) dabNext).setIconScale(0.62f);
        dabPlayPause.setTextColor(MbuxTheme.ON_ACCENT);
        dabPlayPause.setTextSize(16);
        mbuxRoundButton(dabPrevious, 36, 0x33ffffff, controls, 0);
        mbuxRoundButton(dabPlayPause, 46, 0x99eaf1ff, controls, 12);
        mbuxRoundButton(dabNext, 36, 0x33ffffff, controls, 12);
        LinearLayout.LayoutParams controlsLp = lp(-1, dp(46), 0);
        controlsLp.topMargin = dp(6);
        card.addView(controls, controlsLp);
        Fx.press(dabPrevious);
        Fx.press(dabPlayPause);
        Fx.press(dabNext);
        if (dabLevel != null) dabLevel.setCutouts(dabPrevious, dabPlayPause, dabNext);
        return frame;
    }

    /** Hintergrundfarbe der Cover-Kachel aus der vorherrschenden Farbe des aktuellen Covers. */
    private void applyDabCoverTint(Bitmap artwork) {
        if (dabCoverCard == null) return;
        int color = 0;
        if (artwork != null && !artwork.isRecycled()) {
            try {
                color = MbuxTheme.dominantColor(artwork);
            } catch (RuntimeException ignored) {
                color = 0;
            }
        }
        if (color == dabTintColor && dabBgCurrent != null) return;
        dabTintColor = color;
        android.graphics.drawable.Drawable next = color == 0
                ? MbuxTheme.card(this, 28) : MbuxTheme.coverTint(this, color, 28);
        android.graphics.drawable.Drawable previous = dabBgCurrent;
        dabBgCurrent = next;
        if (previous != null) {
            // Weicher Farbwechsel: nur zwischen dem letzten und dem neuen Hintergrund, nie verschachtelt.
            android.graphics.drawable.TransitionDrawable fade =
                    new android.graphics.drawable.TransitionDrawable(new android.graphics.drawable.Drawable[]{previous, next});
            dabCoverCard.setBackground(fade);
            fade.startTransition(900);
        } else {
            dabCoverCard.setBackground(next);
        }
    }

    private static boolean noTrackText(String title) {
        String t = title == null ? "" : title.trim();
        return t.isEmpty() || t.equalsIgnoreCase("DABdream+") || t.equalsIgnoreCase("DABdream")
                || t.equals("Noch keine Titeldaten");
    }

    private static String plain(String value) {
        return value == null ? "" : value.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    /**
     * Manche Sender liefern keine Titeldaten: Dann steht der Sendername im Interpret-Feld und die
     * gemerkte Station ist noch die vom vorherigen Sender. Für den Cover-Stil wird das so geordnet:
     * Sendername oben neben dem Cover, in der Mitte der Titel (oder "Keine Titeldaten").
     * Rückgabe: {Sender, Titel, Interpret}.
     */
    private static String[] dabDisplayTexts() {
        if (WebRadioState.active() && WebRadioState.station() != null) {
            String[] parts = IcyMetadata.splitArtistTitle(WebRadioState.title());
            return new String[]{WebRadioState.station().name, parts[1].isEmpty() ? (WebRadioState.dab() ? "DAB+" : "Webradio") : parts[1], parts[0]};
        }
        String station = MediaInfo.station();
        String title = MediaInfo.title();
        String artist = MediaInfo.artist();
        boolean artistKnown = artist != null && !artist.trim().isEmpty()
                && !artist.equals("Interpret nicht verfügbar");
        if (artistKnown && noTrackText(title)) {
            return new String[]{artist, "Keine Titeldaten", ""};
        }
        if (artistKnown && !plain(title).equals(plain(artist)) && plain(title).contains(plain(artist))) {
            return new String[]{artist, title, ""};
        }
        return new String[]{station, title, artist};
    }

    private LinearLayout dabTextsBox;
    private String dabFitKey = "";

    /**
     * Titel und Interpret so groß wie möglich: Titel bis 34 sp (höchstens 3 Zeilen, kein Umbruch
     * mitten im Wort), Interpret etwa 60 % davon (10 bis 22 sp). Kurze Texte werden groß, lange
     * schrumpfen, bis alles in den Platz zwischen Cover und Tasten passt.
     */
    private void fitDabTexts() {
        LinearLayout box = dabTextsBox;
        if (box == null || dabTitle == null || dabArtist == null) return;
        int width = box.getWidth();
        int height = box.getHeight();
        if (width <= 0 || height <= 0) return;
        String title = dabTitle.getText().toString();
        String artist = dabArtist.getText().toString();
        String key = title + "|" + artist + "|" + width + "x" + height;
        if (key.equals(dabFitKey)) return;
        dabFitKey = key;
        boolean hasArtist = !artist.isEmpty();
        dabArtist.setVisibility(hasArtist ? View.VISIBLE : View.GONE);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        float gap = dp(6);
        float titleSp = 13f;
        float artistSp = 10f;
        for (float sp = 34f; sp >= 13f; sp -= 1f) {
            float asp = Math.max(10f, Math.min(22f, sp * 0.62f));
            android.text.TextPaint paint = new android.text.TextPaint(dabTitle.getPaint());
            paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, dm));
            boolean wordFits = true;
            for (String word : title.split("\\s+")) {
                if (paint.measureText(word) > width) { wordFits = false; break; }
            }
            if (!wordFits && sp > 13f) continue;
            android.text.StaticLayout layout = android.text.StaticLayout.Builder
                    .obtain(title, 0, title.length(), paint, width)
                    .setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE).build();
            boolean cut = layout.getLineCount() > 3;
            float artistHeight = 0f;
            boolean artistCut = false;
            if (hasArtist) {
                android.text.TextPaint artistPaint = new android.text.TextPaint(dabArtist.getPaint());
                artistPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, asp, dm));
                for (String word : artist.split("\\s+")) {
                    if (artistPaint.measureText(word) > width) { artistCut = true; break; }
                }
                android.text.StaticLayout artistLayout = android.text.StaticLayout.Builder
                        .obtain(artist, 0, artist.length(), artistPaint, width)
                        .setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE).build();
                if (artistLayout.getLineCount() > 2) artistCut = true;
                artistHeight = gap + artistLayout.getHeight();
            }
            if (((!cut && !artistCut) && layout.getHeight() + artistHeight <= height) || sp <= 13f) {
                titleSp = sp;
                artistSp = asp;
                break;
            }
        }
        dabTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, titleSp);
        dabArtist.setTextSize(TypedValue.COMPLEX_UNIT_SP, artistSp);
    }

    /** Alle 30 s die Abend-Dimmung neu berechnen (die Sonne bewegt sich langsam). */
    private void updateEveningDimIfDue() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - eveningDimUpdatedAt < 30_000L) return;
        updateEveningDim();
    }

    private void updateEveningDim() {
        if (eveningDimView == null) return;
        eveningDimUpdatedAt = android.os.SystemClock.elapsedRealtime();
        int color = 0;
        if (MbuxTheme.eveningDim(this)) {
            Location location = latestMapLocation();
            double latitude = location == null ? 51.2d : location.getLatitude();
            double longitude = location == null ? 13.6d : location.getLongitude();
            double elevation = SolarDaylight.elevationDegrees(new Date().getTime(), latitude, longitude);
            // Licht an (Radio meldet Nacht): mindestens so dunkel wie nachts, auch bei Tag.
            if (MapPreferences.radioNight(this)) elevation = Math.min(elevation, -30d);
            color = EveningDim.colorFor(elevation);
        }
        eveningDimView.setBackgroundColor(color);
        eveningDimView.setVisibility(color == 0 ? View.GONE : View.VISIBLE);
    }

    private LinearLayout buildTripCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(18), dp(10), dp(18), dp(12));
        card.setBackground(MbuxTheme.card(this, 22));
        card.setElevation(dp(12));
        card.setVisibility(View.GONE);
        card.setOnClickListener(v -> { handler.removeCallbacks(hideTripCard); card.setVisibility(View.GONE); });
        return card;
    }

    /** Zeigt eine fertige Fahrt für eine Minute (nur wenn der Schalter an ist und die Fahrt frisch ist). */
    private void showTripSummaryIfPending() {
        if (tripCard == null || tripCard.getVisibility() == View.VISIBLE || !mapActivityResumed) return;
        if (!TripStore.enabled(this)) return;
        TripSummary.Result trip = TripStore.pending(this, WeatherStore.wallTimeMs());
        if (trip == null) return;
        TripStore.markShown(this);
        tripCard.removeAllViews();
        TextView title = label("Fahrt beendet", 13, MbuxTheme.ACCENT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        tripCard.addView(title, lp(-2, -2, 0));
        LinearLayout values = row();
        values.setGravity(Gravity.CENTER);
        long minutes = Math.max(1L, Math.round(trip.durationMs / 60_000d));
        String duration = minutes >= 60 ? (minutes / 60) + " Std " + (minutes % 60) + " Min" : minutes + " Min";
        addTripValue(values, "Strecke", String.format(Locale.GERMANY, "%.1f km", trip.distanceKm));
        addTripValue(values, "Dauer", duration);
        addTripValue(values, "Ø Verbrauch", Double.isNaN(trip.averageConsumption) ? "--"
                : String.format(Locale.GERMANY, "%.1f l", trip.averageConsumption));
        addTripValue(values, "Ø Tempo", String.format(Locale.GERMANY, "%.0f km/h", trip.averageSpeedKmh));
        LinearLayout.LayoutParams valuesLp = lp(-2, -2, 0);
        valuesLp.topMargin = dp(4);
        tripCard.addView(values, valuesLp);
        tripCard.setVisibility(View.VISIBLE);
        Fx.fadeIn(tripCard, dp(8));
        handler.removeCallbacks(hideTripCard);
        handler.postDelayed(hideTripCard, 60_000L);
    }

    private void addTripValue(LinearLayout row, String caption, String value) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        TextView name = label(caption, 10, MbuxTheme.MUTED, Typeface.NORMAL);
        name.setGravity(Gravity.CENTER);
        TextView text = label(value, 17, MbuxTheme.TEXT, Typeface.BOLD);
        text.setGravity(Gravity.CENTER);
        cell.addView(name, lp(-2, -2, 0));
        cell.addView(text, lp(-2, -2, 0));
        LinearLayout.LayoutParams cellLp = lp(-2, -2, 0);
        cellLp.leftMargin = row.getChildCount() == 0 ? 0 : dp(18);
        row.addView(cell, cellLp);
    }

    /** Text ändern; im Cover-Stil mit Effekten blendet geänderter Text weich ein. */
    private void setTextFx(TextView view, String text) {
        if (view == null || text == null) return;
        CharSequence current = view.getText();
        if (current != null && current.toString().equals(text)) return;
        boolean animate = current != null && current.length() > 0;
        view.setText(text);
        if (animate) Fx.fadeIn(view, dp(8));
    }

    /** Startet oder stoppt Licht, Puls und Kartenrand je nach Einstellung, Sichtbarkeit und Wiedergabe. */
    private void applyFxState() {
        boolean on = mapActivityResumed;
        if (dabLight != null) dabLight.setRunning(on);
        if (dabLevel != null) dabLevel.setMode(MbuxTheme.levelMode(this));
        if (dabLevel != null) dabLevel.setGain(LevelMeter.gainForStep(MbuxTheme.levelStep(this)));
        if (dabLevel != null) dabLevel.setRunning(on && dabCoverBuilt && MbuxTheme.levelMode(this) != LevelMeter.MODE_OFF && radioPlaying());
        if (weatherBackground != null) weatherBackground.setRunning(on);
        if (mapWeatherOverlay != null) mapWeatherOverlay.setRunning(on);
        boolean pulse = on && dabCoverBuilt && dabPlayPause != null && radioPlaying();
        if (pulse && dabPulse == null) {
            dabPulse = Fx.pulse(dabPlayPause, dp(2), dp(12));
            dabPulse.start();
        } else if (!pulse && dabPulse != null) {
            dabPulse.cancel();
            dabPulse = null;
            if (dabPlayPause != null) dabPlayPause.setElevation(dp(0));
        }
    }

    private float dabStationSp = 13f;

    /** Sendername verkleinern, bis das längste Wort in die Zeile passt (kein Abschneiden mitten im Wort). */
    private void fitDabStationName() {
        TextView v = dabStation;
        CharSequence text = v == null ? null : v.getText();
        if (text == null || text.length() == 0) return;
        int width = v.getWidth() - v.getPaddingLeft() - v.getPaddingRight();
        if (width <= 0) return;
        String longest = "";
        for (String word : text.toString().split("[\\s]+")) if (word.length() > longest.length()) longest = word;
        android.graphics.Paint paint = new android.graphics.Paint(v.getPaint());
        float sp = 13f;
        while (sp > 8f) {
            paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics()));
            if (paint.measureText(longest) <= width) break;
            sp -= 0.5f;
        }
        if (sp != dabStationSp) {
            dabStationSp = sp;
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        }
    }

    private FrameLayout buildMbuxWeatherCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(8), dp(14), dp(8));
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(MbuxTheme.card(this, 28));
        frame.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        frame.setClipToOutline(true);
        frame.setElevation(dp(10));
        weatherBackground = new WeatherBackgroundView(this);
        frame.addView(weatherBackground, new FrameLayout.LayoutParams(-1, -1));
        frame.addView(card, new FrameLayout.LayoutParams(-1, -1));
        View weatherBorder = new View(this);
        weatherBorder.setBackground(MbuxTheme.border(this, 28));
        frame.addView(weatherBorder, new FrameLayout.LayoutParams(-1, -1));
        frame.setOnClickListener(v -> {
            if (displayedWeather != null && displayedWeather.usable())
                WeatherDialog.show(this, displayedWeather,
                        mbuxTopLocation != null ? mbuxTopLocation.getText().toString() : "", v);
        });

        // Keine Überschrift; der Ortsname steht oben in der Statuszeile. Das Feld bleibt nur für den
        // Updater ungenutzt (nicht eingebaut).
        weatherLocationName = label("GPS", 11, MbuxTheme.MUTED, Typeface.BOLD);

        LinearLayout now = row();
        now.setGravity(Gravity.CENTER_VERTICAL);
        weatherCurrentIcon = weatherIcon(1);
        now.addView(weatherCurrentIcon, lp(dp(30), dp(30), 0));
        weatherCurrentTemperature = label("-- °C", 28, MbuxTheme.TEXT, Typeface.BOLD);
        weatherCurrentTemperature.setMaxLines(1);
        weatherCurrentTemperature.setAutoSizeTextTypeUniformWithConfiguration(16, 28, 1, TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams tempLp = lp(-2, -1, 0);
        tempLp.leftMargin = dp(8);
        now.addView(weatherCurrentTemperature, tempLp);
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER_VERTICAL);
        weatherCurrentDescription = label("Wetter wird geladen", 11, 0xfff2f6ff, Typeface.NORMAL);
        weatherCurrentDescription.setMaxLines(1);
        weatherCurrentDescription.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // Passt der Text nicht, wird er kleiner statt mit "..." abgeschnitten.
        weatherCurrentDescription.setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, TypedValue.COMPLEX_UNIT_SP);
        side.addView(weatherCurrentDescription, lp(-1, -2, 0));
        weatherHighLow = label("↑ --°   ↓ --°", 11, 0xffe6eefc, Typeface.NORMAL);
        weatherHighLow.setMaxLines(1);
        side.addView(weatherHighLow, lp(-1, -2, 0));
        LinearLayout.LayoutParams sideLp = lp(0, -1, 1f);
        sideLp.leftMargin = dp(10);
        now.addView(side, sideLp);
        card.addView(now, lp(-1, 0, 1f));

        LinearLayout days = row();
        for (int i = 0; i < WeatherForecast.FORECAST_DAYS; i++) {
            if (i > 0) {
                // Konzept C: nur dünne Trennlinien zwischen den Tagen, kein Rahmen.
                View separator = new View(this);
                separator.setBackgroundColor(0x59ffffff);
                LinearLayout.LayoutParams separatorLp = lp(Math.max(1, dp(1) / 2), -1, 0);
                separatorLp.topMargin = dp(5);
                separatorLp.bottomMargin = dp(5);
                days.addView(separator, separatorLp);
            }
            LinearLayout day = row();
            day.setGravity(Gravity.CENTER);
            weatherDayIcon[i] = weatherIcon(1);
            day.addView(weatherDayIcon[i], lp(dp(22), dp(22), 0));
            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            words.setGravity(Gravity.CENTER_VERTICAL);
            weatherDayName[i] = label("--", 10, 0xffe6eefc, Typeface.NORMAL);
            weatherDayName[i].setMaxLines(1);
            words.addView(weatherDayName[i], lp(-2, -2, 0));
            weatherDayTemperature[i] = label("↑ --° ↓ --°", 10, MbuxTheme.TEXT, Typeface.BOLD);
            weatherDayTemperature[i].setMaxLines(1);
            weatherDayTemperature[i].setAutoSizeTextTypeUniformWithConfiguration(7, 10, 1, TypedValue.COMPLEX_UNIT_SP);
            words.addView(weatherDayTemperature[i], lp(-2, -2, 0));
            LinearLayout.LayoutParams wordsLp = lp(0, -2, 1f);
            wordsLp.leftMargin = dp(3);
            day.addView(words, wordsLp);
            days.addView(day, lp(0, -1, 1f));
        }
        card.addView(days, lp(-1, dp(30), 0));
        for (TextView shadowed : new TextView[]{weatherCurrentTemperature, weatherCurrentDescription, weatherHighLow,
                weatherDayName[0], weatherDayName[1], weatherDayName[2],
                weatherDayTemperature[0], weatherDayTemperature[1], weatherDayTemperature[2]}) {
            shadowed.setShadowLayer(dp(2), 0f, dp(1), 0x73000000);
        }
        return frame;
    }

    private static final int MBUX_BAR_VALUE_SP = 15;

    /** Tank-Feld: Überschrift „Tank / Reichweite“, darunter „33 L / ca. 470 km“ in einer Zeile. */
    private LinearLayout mbuxTankCell() {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        TextView name = label("Tank / Reichweite", 10, MbuxTheme.MUTED, Typeface.NORMAL);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(1);
        cell.addView(name, lp(-1, dp(14), 0));
        LinearLayout values = row();
        values.setGravity(Gravity.CENTER);
        TextView slash = label("/", MBUX_BAR_VALUE_SP, MbuxTheme.MUTED, Typeface.NORMAL);
        slash.setPadding(dp(6), 0, dp(6), 0);
        for (TextView v : new TextView[]{fuel, estimatedRange}) {
            v.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
            v.setTextSize(MBUX_BAR_VALUE_SP);
            v.setMaxLines(1);
            v.setGravity(Gravity.CENTER);
        }
        values.addView(fuel, lp(-2, -1, 0));
        values.addView(slash, lp(-2, -1, 0));
        values.addView(estimatedRange, lp(-2, -1, 0));
        cell.addView(values, lp(-1, dp(20), 0));
        cell.setOnClickListener(v -> showMbuxSheet(true, v));
        return cell;
    }

    private LinearLayout mbuxCell(String caption, TextView value, TextView extra, int valueSp) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER);
        TextView name = label(caption, 10, MbuxTheme.MUTED, Typeface.NORMAL);
        name.setMaxLines(1);
        head.addView(name, lp(-2, -2, 0));
        if (extra != null) {
            extra.setTextSize(10);
            extra.setTextColor(MbuxTheme.MUTED);
            extra.setMaxLines(1);
            extra.setPadding(dp(6), 0, 0, 0);
            head.addView(extra, lp(-2, -2, 0));
        }
        cell.addView(head, lp(-1, dp(14), 0));
        value.setGravity(Gravity.CENTER);
        // Alle Werte der Fußleiste in genau einer Größe (keine Auto-Anpassung).
        value.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
        value.setTextSize(valueSp);
        value.setMaxLines(1);
        cell.addView(value, lp(-1, dp(20), 0));
        cell.setOnClickListener(v -> showMbuxSheet(true, v));
        return cell;
    }

    private void addMbuxDivider(LinearLayout bar) {
        View line = new View(this);
        line.setBackground(MbuxTheme.divider());
        bar.addView(line, lp(dp(1), dp(22), 0));
    }

    private LinearLayout buildMbuxBottomBar() {
        LinearLayout bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(MbuxTheme.card(this, 24));
        bar.setElevation(dp(10));
        fuel = metricValue("-- L", MbuxTheme.TEXT, 1);
        estimatedRange = metricValue("ca. -- km", MbuxTheme.MUTED, 1);
        avgConsumptionView = bigValue("-- l", 9, 16, 0.6f);
        consumption = bigValue("-- l", 9, 16, 0.6f);
        // Bordnetz liegt im Fahrzeug-Blatt (Tipp auf die Leiste), die Außentemperatur oben neben dem Datum.
        voltage = metricValue("-- V", MbuxTheme.TEXT, 1);
        for (int i = 0; i < fuelValue.length; i++) {
            fuelValue[i] = metricValue("--", GlassSkin.MUTED, 1);
            LinearLayout fuelCell = mbuxCell(FuelPriceLogic.LABELS[i], fuelValue[i], null, MBUX_BAR_VALUE_SP);
            fuelCell.setOnClickListener(v -> FuelStationsDialog.show(this, v));
            bar.addView(fuelCell, lp(0, -1, 1f));
            addMbuxDivider(bar);
        }
        // Erster Zugriff auf die Spritpreis-Einstellungen liest die Datei: nicht im Start der Oberfläche warten.
        final android.content.Context appContext = getApplicationContext();
        new Thread(() -> {
            FuelPriceStore.apiKey(appContext);
            handler.post(() -> { if (!isFinishing() && !isDestroyed()) showFuelPrices(); });
        }, "fuel-prefs").start();
        bar.addView(mbuxTankCell(), lp(0, -1, 1f));
        addMbuxDivider(bar);
        bar.addView(mbuxCell("Ø letzte 100 km", avgConsumptionView, null, MBUX_BAR_VALUE_SP), lp(0, -1, 1f));
        addMbuxDivider(bar);
        bar.addView(mbuxCell("Momentan", consumption, null, MBUX_BAR_VALUE_SP), lp(0, -1, 1f));
        return bar;
    }

    private void showMbuxSheet(boolean show, View source) {
        if (mbuxSheet == null || mbuxSheetCard == null) return;
        final android.graphics.drawable.Drawable scrimBackground = mbuxSheet.getBackground().mutate();
        java.util.function.Consumer<Float> dim = p -> scrimBackground.setAlpha(Math.round(255f * p));
        if (show) {
            mbuxSheetSource = source;
            mbuxSheetClosing = false;
            mbuxSheetCard.setAlpha(0f);
            scrimBackground.setAlpha(0);
            mbuxSheet.setVisibility(View.VISIBLE);
            mbuxSheet.post(() -> PopupAnim.play(mbuxSheetCard, mbuxSheetSource, true, dim, null));
        } else {
            if (mbuxSheetClosing || mbuxSheet.getVisibility() != View.VISIBLE) return;
            mbuxSheetClosing = true;
            PopupAnim.play(mbuxSheetCard, mbuxSheetSource, false, dim, () -> {
                mbuxSheet.setVisibility(View.GONE);
                scrimBackground.setAlpha(255);
                mbuxSheetCard.setAlpha(1f);
                mbuxSheetClosing = false;
            });
        }
    }

    private FrameLayout buildMbuxSheet() {
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0xaa000000);
        scrim.setVisibility(View.GONE);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> showMbuxSheet(false, null));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(16), dp(22), dp(18));
        card.setBackground(MbuxTheme.card(this, 28));
        card.setOnClickListener(v -> showMbuxSheet(false, null)); // Tipp irgendwo schließt (außer „Polo CAN öffnen“)

        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label("Fahrzeug", 20, MbuxTheme.TEXT, Typeface.BOLD), lp(0, -2, 1f));
        card.addView(head, lp(-1, dp(44), 0));

        speed = bigValue("-- km/h", 12, 34, 0.45f);
        rpm = bigValue("-- U/min", 12, 34, 0.45f);
        LinearLayout tiles = row();
        addMbuxTile(tiles, "TEMPO", speed);
        addMbuxTile(tiles, "DREHZAHL", rpm);
        card.addView(tiles, lp(-1, dp(92), 0));

        LinearLayout range = row();
        range.setGravity(Gravity.CENTER_VERTICAL);
        range.addView(label("Tankinhalt", 13, MbuxTheme.MUTED, Typeface.NORMAL), lp(-2, -1, 0));
        rangeBar = new RangeBarView(this);
        LinearLayout.LayoutParams barLp = lp(0, dp(12), 1f);
        barLp.leftMargin = dp(12);
        range.addView(rangeBar, barLp);
        LinearLayout.LayoutParams rangeLp = lp(-1, dp(36), 0);
        rangeLp.topMargin = dp(8);
        card.addView(range, rangeLp);

        LinearLayout extra = row();
        addMbuxTile(extra, "BORDNETZ", voltage);
        LinearLayout.LayoutParams extraLp = lp(-1, dp(70), 0);
        extraLp.topMargin = dp(8);
        card.addView(extra, extraLp);

        TextView can = label("Polo CAN öffnen", 14, MbuxTheme.ON_ACCENT, Typeface.BOLD);
        can.setGravity(Gravity.CENTER);
        can.setBackground(MbuxTheme.circle(MbuxTheme.ACCENT));
        ((android.graphics.drawable.GradientDrawable) can.getBackground()).setShape(
                android.graphics.drawable.GradientDrawable.RECTANGLE);
        ((android.graphics.drawable.GradientDrawable) can.getBackground()).setCornerRadius(dp(22));
        can.setOnClickListener(v -> AppLauncher.launchFirst(this, "Polo CAN", "de.ronny.polocan", "de.ronny.polocan.debug"));
        LinearLayout.LayoutParams canLp = lp(-1, dp(44), 0);
        canLp.topMargin = dp(12);
        card.addView(can, canLp);

        scrim.addView(card, new FrameLayout.LayoutParams(dp(520), -2, Gravity.CENTER));
        mbuxSheetCard = card;
        return scrim;
    }

    private void addMbuxTile(LinearLayout row, String caption, TextView value) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(8), dp(4), dp(8), dp(4));
        tile.setBackground(MbuxTheme.tile(this, 18));
        TextView heading = label(caption, 11, MbuxTheme.ACCENT, Typeface.BOLD);
        heading.setGravity(Gravity.CENTER);
        value.setGravity(Gravity.CENTER);
        tile.addView(heading, lp(-1, dp(16), 0));
        tile.addView(value, lp(-1, 0, 1f));
        LinearLayout.LayoutParams p = lp(0, -1, 1f);
        p.setMargins(dp(3), dp(3), dp(3), dp(3));
        row.addView(tile, p);
    }

    /** Karten-Rahmen samt Bannern, Kompass, Tempolimit und Blitzer. */
    private FrameLayout buildMapFrame() {
        FrameLayout mapFrame = new FrameLayout(this);
        mapFrame.setBackground(MbuxTheme.card(this, 28));
        mapFrame.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        mapFrame.setClipToOutline(true);
        mapFrame.setElevation(dp(10));

        mapSurface = new FrameLayout(this);
        mapSurface.setClipToOutline(true);
        mapSurface.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(28));
            }
        });
        mapFrame.addView(mapSurface, new FrameLayout.LayoutParams(-1, -1));
        loadedGermanySignature = GermanyOfflineStore.signature(this);
        boolean initialNightMode = resolveMapNightMode(null);
        appliedMapNightMode = initialNightMode;
        // Startup must stay fluid: only the cheap READY flag is read here. The full validation of
        // maps, glyphs and 14 traffic DBs runs on a background thread (see warmUpAsync).
        GermanyOfflineStore.warmUpAsync(this, () -> {
            if (!isFinishing() && !isDestroyed()) {
                DiagLog.add("Hauptseite neu: Deutschland-Paket war unvollständig");
                recreate();
            }
        });
        if (GermanyOfflineStore.markedReady(this)) {
            try {
                germanyMap = new GermanyOfflinePanel(this, mapSurface, this::updateMapConnection, initialNightMode);
                germanyMap.setVisible(true);
                DiagLog.add("Offline-Karte: Deutschland MapLibre wird geprüft (Startansicht offline)");
            } catch (Throwable t) {
                DiagLog.add("Deutschland-Offlinekarte fehlerhaft: " + t.getClass().getSimpleName() + " " + t.getMessage());
                germanyMap = null;
            }
        } else {
            DiagLog.add("Offline-Karte Deutschland noch nicht bereit – keine Karte, bis sie installiert ist");
        }
        try { fallbackGps = new FallbackLocationFeed(this); }
        catch (Throwable t) {
            DiagLog.add("GPS-Fallback nicht verfügbar: " + t.getClass().getSimpleName());
            fallbackGps = null;
        }
        if (germanyMap != null) {
            try {
                germanyRoadMatcher = new GermanyRoadPositionMatcher(this, mapSurface,
                        (source, display, snapped) -> {
                            MapFollowDiagnostics.matcherResult(snapped);
                            deliverGermanyCameraPosition(display);
                        });
                germanyRoadMatcher.warmUp(MapPreferences.lastKnown(this));
                DiagLog.add("Deutschland Straßenkorrektur: "
                        + (germanyRoadMatcher.available() ? "bereit (Kartenkacheln " + germanyRoadMatcher.tileRegion() + ")" : "keine Straßendaten"));
            } catch (Throwable t) {
                germanyRoadMatcher = null;
                DiagLog.add("Deutschland Straßenkorrektur nicht verfügbar: "
                        + t.getClass().getSimpleName());
            }
        }
        if (germanyMap == null) {
            LinearLayout noMap = new LinearLayout(this);
            noMap.setOrientation(LinearLayout.VERTICAL);
            noMap.setGravity(Gravity.CENTER);
            noMap.setPadding(dp(20), dp(20), dp(20), dp(20));
            noMap.setBackground(GlassSkin.panel(this, true));
            TextView pin = label("⌖", 56, GlassSkin.ACCENT, Typeface.NORMAL);
            pin.setGravity(Gravity.CENTER);
            TextView title = label("KARTE", 22, GlassSkin.TEXT, Typeface.BOLD);
            title.setGravity(Gravity.CENTER);
            TextView hint = label(GermanyOfflineStore.selectedKeys(this).isEmpty()
                    ? "Noch keine Offline-Karte gewählt\nTippen, um Regionen auszuwählen"
                    : "Offline-Karte noch nicht bereit oder nicht geöffnet\nTippen für die Offline-Karten, sonst Diagnose prüfen",
                    14, GlassSkin.MUTED, Typeface.NORMAL);
            hint.setGravity(Gravity.CENTER);
            noMap.addView(pin);
            noMap.addView(title);
            noMap.addView(hint);
            noMap.setOnClickListener(v -> startActivity(new Intent(this, OfflineMapsActivity.class)));
            mapSurface.addView(noMap, new FrameLayout.LayoutParams(-1, -1));
        }

        mapWeatherOverlay = new MapWeatherOverlayView(this);
        mapWeatherOverlay.setVisibility(View.INVISIBLE);
        mapFrame.addView(mapWeatherOverlay, new FrameLayout.LayoutParams(-1, -1));

        View mapBorder = new View(this);
        mapBorder.setBackground(MbuxTheme.border(this, 28));
        mapFrame.addView(mapBorder, new FrameLayout.LayoutParams(-1, -1));

        mapAlertGlow = new FxFlashView(this, 28, 0xffff2a2a);
        mapFrame.addView(mapAlertGlow, new FrameLayout.LayoutParams(-1, -1));

        tripCard = buildTripCard();
        FrameLayout.LayoutParams tripLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tripLp.bottomMargin = dp(16);
        mapFrame.addView(tripCard, tripLp);

        speedLimitSign = new SpeedLimitSignView(this);
        FrameLayout.LayoutParams speedLp =
                new FrameLayout.LayoutParams(dp(60), dp(60), Gravity.TOP | Gravity.RIGHT);
        speedLp.setMargins(0, dp(12), dp(12), 0);
        mapFrame.addView(speedLimitSign, speedLp);

        // Kompass oben links (Warnbanner liegen bei Bedarf darüber).
        compass = new CompassView(this);
        FrameLayout.LayoutParams compassLp = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP | Gravity.LEFT);
        compassLp.setMargins(dp(10), dp(10), 0, 0);
        mapFrame.addView(compass, compassLp);

        speedCameraAlert = new SpeedCameraAlertView(this);
        FrameLayout.LayoutParams cameraLp =
                new FrameLayout.LayoutParams(dp(86), dp(70), Gravity.TOP | Gravity.RIGHT);
        // directly below the speed limit sign (60 dp at 12 dp from the top/right), centred under it
        cameraLp.setMargins(0, dp(12 + 60 + 6), dp(12 - 13), 0);
        mapFrame.addView(speedCameraAlert, cameraLp);

        if (germanyMap != null) {
            germanyMap.setSpeedLimitConsumer(this::updateSpeedLimitSign);
            germanyMap.setSpeedCameraConsumer(this::updateSpeedCameraAlert);
            germanyMap.setClosureWarningConsumer(b -> runOnUiThread(() -> showClosureWarning(b)));
            germanyMap.setHeadingConsumer(h -> runOnUiThread(() -> compass.setHeading(h)));
        }

        warning = label("", 14, Color.WHITE, Typeface.BOLD);
        warning.setGravity(Gravity.CENTER);
        warning.setMaxLines(1);
        warning.setEllipsize(android.text.TextUtils.TruncateAt.END);
        warning.setAutoSizeTextTypeUniformWithConfiguration(
                10, 14, 1, TypedValue.COMPLEX_UNIT_SP);
        warning.setVisibility(View.GONE);
        warning.setBackground(rounded(Color.argb(235, 190, 42, 42), dp(12), Color.TRANSPARENT, 0));
        FrameLayout.LayoutParams warnLp = new FrameLayout.LayoutParams(-1, dp(42), Gravity.TOP);
        warnLp.setMargins(dp(10), dp(10), dp(10), 0);
        mapFrame.addView(warning, warnLp);

        // Gurt-Warnung: orange, blinkend, nur bei Fahrt mit offenem Gurt; steht unter der Türwarnung.
        seatbeltWarning = label("⚠  Gurt nicht angelegt!", 14, Color.WHITE, Typeface.BOLD);
        seatbeltWarning.setGravity(Gravity.CENTER);
        seatbeltWarning.setMaxLines(1);
        seatbeltWarning.setEllipsize(android.text.TextUtils.TruncateAt.END);
        seatbeltWarning.setAutoSizeTextTypeUniformWithConfiguration(
                10, 14, 1, TypedValue.COMPLEX_UNIT_SP);
        seatbeltWarning.setVisibility(View.GONE);
        seatbeltWarning.setBackground(rounded(Color.argb(240, 245, 124, 0), dp(12), Color.TRANSPARENT, 0));
        FrameLayout.LayoutParams beltLp = new FrameLayout.LayoutParams(-1, dp(42), Gravity.TOP);
        beltLp.setMargins(dp(10), dp(10), dp(10), 0);
        mapFrame.addView(seatbeltWarning, beltLp);

        // Waschwasser-Warnung: erscheint solange der Behälter als niedrig/leer gemeldet wird.
        waterWarning = label("⚠  Waschwasser leer", 14, Color.WHITE, Typeface.BOLD);
        waterWarning.setGravity(Gravity.CENTER);
        waterWarning.setMaxLines(1);
        waterWarning.setEllipsize(android.text.TextUtils.TruncateAt.END);
        waterWarning.setAutoSizeTextTypeUniformWithConfiguration(
                10, 14, 1, TypedValue.COMPLEX_UNIT_SP);
        waterWarning.setVisibility(View.GONE);
        waterWarning.setBackground(rounded(Color.argb(240, 21, 101, 192), dp(12), Color.TRANSPARENT, 0));
        FrameLayout.LayoutParams waterLp = new FrameLayout.LayoutParams(-1, dp(42), Gravity.TOP);
        waterLp.setMargins(dp(10), dp(10), dp(10), 0);
        mapFrame.addView(waterWarning, waterLp);

        // Sperrung voraus: steht als letztes Banner unter Tür, Gurt und Waschwasser.
        closureWarning = label("", 14, Color.WHITE, Typeface.BOLD);
        closureWarning.setGravity(Gravity.CENTER);
        closureWarning.setMaxLines(2);
        closureWarning.setEllipsize(android.text.TextUtils.TruncateAt.END);
        closureWarning.setVisibility(View.GONE);
        FrameLayout.LayoutParams closureLp = new FrameLayout.LayoutParams(-1, dp(42), Gravity.TOP);
        closureLp.setMargins(dp(10), dp(10), dp(10), 0);
        mapFrame.addView(closureWarning, closureLp);

        mapMode = label("", 10, GlassSkin.TEXT, Typeface.BOLD);
        mapMode.setMaxLines(1);
        mapMode.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mapMode.setAutoSizeTextTypeUniformWithConfiguration(
                7, 10, 1, TypedValue.COMPLEX_UNIT_SP);
        mapMode.setBackground(GlassSkin.chip(this));
        mapMode.setPadding(dp(8), 0, dp(8), 0);
        mapMode.setOnClickListener(v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))); }
            catch (Exception e) { DiagLog.add("OSM-Lizenzseite: " + e.getClass().getSimpleName()); }
        });
        FrameLayout.LayoutParams modeLp = new FrameLayout.LayoutParams(-2, dp(25), Gravity.BOTTOM | Gravity.LEFT);
        modeLp.setMargins(dp(12), 0, 0, dp(43));
        mapFrame.addView(mapMode, modeLp);

        TextView mapInfo = label("ⓘ", 20, GlassSkin.TEXT, Typeface.BOLD);
        mapInfo.setGravity(Gravity.CENTER);
        mapInfo.setContentDescription("Kartenquellen und Lizenzen");
        // No filled chip: transparent, with a soft shadow so the glyph stays readable on the map.
        mapInfo.setBackground(null);
        mapInfo.setShadowLayer(dp(3), 0f, 0f, 0xCC000000);
        mapInfo.setOnClickListener(v -> showMapCredits());
        FrameLayout.LayoutParams infoLp = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.BOTTOM | Gravity.LEFT);
        infoLp.setMargins(dp(6), 0, 0, dp(6));
        mapFrame.addView(mapInfo, infoLp);
        updateMapConnection();
        return mapFrame;
    }

    /**
     * One of six dock slots. Without a choice it behaves as before (slots 1-4: Maps, DAB, CarPlay, YouTube; slots 5 and 6:
     * "+"). A long press lets the user pick any app for the slot; a tap then starts that app.
     */
    private void addDockSlot(LinearLayout bar, int index, int fallbackIcon, String description, String defaultPackage,
                             Runnable defaultAction) {
        FrameLayout button = new FrameLayout(this);
        button.setBackgroundColor(Color.TRANSPARENT);
        button.setElevation(0f);
        renderDockSlot(button, index, fallbackIcon, description, defaultPackage);
        button.setOnClickListener(v -> {
            ComponentName saved = DockSlot.get(this, index);
            if (saved != null) {
                try {
                    startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(saved)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
                } catch (Throwable error) {
                    android.widget.Toast.makeText(this, "App nicht gefunden – lange drücken zum Ändern",
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            } else if (DockSlot.isRemoved(this, index)) showDockPicker(button, index, fallbackIcon, description, defaultPackage);
            else if (defaultAction != null) defaultAction.run();
            else showDockPicker(button, index, fallbackIcon, description, defaultPackage);
        });
        button.setOnLongClickListener(v -> {
            showDockPicker(button, index, fallbackIcon, description, defaultPackage);
            return true;
        });
        Fx.press(button);
        LinearLayout.LayoutParams p = lp(dp(45), dp(45), 0);
        p.topMargin = dp(5);
        bar.addView(button, p);
    }

    private void renderDockSlot(FrameLayout holder, int index, int fallbackIcon, String description, String defaultPackage) {
        holder.removeAllViews();
        ComponentName saved = DockSlot.get(this, index);
        int size = dp(31);
        if (saved == null) {
            boolean removed = DockSlot.isRemoved(this, index);
            holder.setContentDescription(removed ? "Freier App-Platz" : description);
            if (removed || defaultPackage == null) holder.addView(new DockIconView(this, fallbackIcon), new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
            else addOriginalAppIcon(holder, fallbackIcon, defaultPackage, size);
            return;
        }
        holder.setContentDescription("Eigene App");
        if (isWebRadioComponent(saved)) {
            holder.setContentDescription("Webradio");
            holder.addView(new RadioIconView(this, RadioIconView.RADIO), new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
            return;
        }
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setPadding(dp(1), dp(1), dp(1), dp(1));
        holder.addView(image, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        try {
            iconLoader.execute(() -> {
                Drawable drawable;
                try { drawable = getPackageManager().getActivityIcon(saved); }
                catch (Throwable missing) { drawable = null; }
                final Drawable result = drawable;
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (result != null) image.setImageDrawable(result);
                    else {
                        holder.removeAllViews();
                        holder.addView(new DockIconView(this, DockIconView.PLUS), new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
                    }
                });
            });
        } catch (RejectedExecutionException stopped) {
            holder.removeAllViews();
            holder.addView(new DockIconView(this, DockIconView.PLUS), new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        }
    }

    private void addDockAction(LinearLayout actions, String text, android.app.AlertDialog dialog, Runnable action) {
        TextView button = label(text, 13, GlassSkin.TEXT, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(18), dp(9), dp(18), dp(9));
        button.setBackground(GlassSkin.chip(this));
        button.setOnClickListener(v -> { action.run(); dialog.dismiss(); });
        LinearLayout.LayoutParams p = lp(-2, dp(40), 0);
        p.rightMargin = dp(10);
        actions.addView(button, p);
    }

    /** List of all startable apps; the choice is stored and shown in the dock slot. */
    private void showDockPicker(FrameLayout slot, int index, int fallbackIcon, String description, String defaultPackage) {
        final List<AppEntry> apps = loadLaunchableApps();
        final android.app.AlertDialog dialog = GlassSkin.dialog(this).create();
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(dp(18), dp(16), dp(18), dp(16));
        shell.setBackground(GlassSkin.panel(this, false));
        TextView title = label(index < 4 ? "App für diesen Platz wählen (" + description + ")" : "App für diesen Platz wählen", 19, GlassSkin.TEXT, Typeface.BOLD);
        title.setPadding(dp(4), dp(2), dp(4), dp(10));
        shell.addView(title, lp(-1, -2, 0));

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new FrameLayout.LayoutParams(-1, -2));
        ComponentName current = DockSlot.get(this, index);
        for (AppEntry app : apps) {
            LinearLayout rowView = row();
            rowView.setGravity(Gravity.CENTER_VERTICAL);
            rowView.setPadding(dp(8), dp(6), dp(8), dp(6));
            ComponentName component = app.webRadio ? new ComponentName(this, WebRadioActivity.class)
                    : new ComponentName(app.info.activityInfo.packageName, app.info.activityInfo.name);
            boolean selected = component.equals(current);
            if (selected) rowView.setBackground(GlassSkin.chip(this));
            ImageView icon = new ImageView(this);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            rowView.addView(icon, lp(dp(36), dp(36), 0));
            TextView name = label(selected ? app.label + "  ✓" : app.label, 16, GlassSkin.TEXT, Typeface.NORMAL);
            name.setPadding(dp(14), 0, 0, 0);
            rowView.addView(name, lp(0, -2, 1f));
            rowView.setOnClickListener(v -> {
                DockSlot.set(this, index, component);
                renderDockSlot(slot, index, fallbackIcon, description, defaultPackage);
                dialog.dismiss();
            });
            list.addView(rowView, lp(-1, dp(48), 0));
            if (app.webRadio) { icon.setImageDrawable(radioIconDrawable(dp(36))); continue; }
            try {
                iconLoader.execute(() -> {
                    Drawable drawable;
                    try { drawable = app.info.loadIcon(getPackageManager()); } catch (Throwable ignored) { drawable = null; }
                    final Drawable result = drawable;
                    handler.post(() -> { if (!isFinishing() && !isDestroyed() && result != null) icon.setImageDrawable(result); });
                });
            } catch (RejectedExecutionException stopped) { /* icons stay empty */ }
        }
        LinearLayout.LayoutParams scrollLp = lp(-1, 0, 1f);
        scrollLp.bottomMargin = dp(12);
        shell.addView(scroll, scrollLp);

        LinearLayout actions = row();
        actions.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        boolean removedNow = DockSlot.isRemoved(this, index);
        boolean hasDefault = index < 4;
        if (current != null || (hasDefault && !removedNow)) addDockAction(actions, "ENTFERNEN", dialog, () -> {
            if (hasDefault) DockSlot.remove(this, index); else DockSlot.set(this, index, null);
            renderDockSlot(slot, index, fallbackIcon, description, defaultPackage);
        });
        TextView cancel = label("ABBRECHEN", 13, GlassSkin.TEXT, Typeface.BOLD);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(18), dp(9), dp(18), dp(9));
        cancel.setBackground(GlassSkin.chip(this));
        cancel.setOnClickListener(v -> dialog.dismiss());
        actions.addView(cancel, lp(-2, dp(40), 0));
        shell.addView(actions, lp(-1, -2, 0));

        dialog.setView(shell);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            window.setLayout(dp(520), Math.min(dp(520), getResources().getDisplayMetrics().heightPixels - dp(40)));
        }
    }

    private void addOriginalAppIcon(FrameLayout holder, int fallbackIcon, String packageName, int size) {
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setAdjustViewBounds(true);
        image.setPadding(dp(1), dp(1), dp(1), dp(1));
        holder.addView(image, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        if (packageName == null || packageName.trim().isEmpty()) {
            holder.removeView(image);
            DockIconView graphic = new DockIconView(this, fallbackIcon);
            holder.addView(graphic, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
            return;
        }
        try {
            iconLoader.execute(() -> {
                Drawable drawable;
                try { drawable = AppLauncher.loadLauncherIcon(MainActivity.this, packageName); }
                catch (Throwable missing) { drawable = null; }
                final Drawable result = drawable;
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (result != null) image.setImageDrawable(result);
                    else {
                        holder.removeView(image);
                        DockIconView graphic = new DockIconView(this, fallbackIcon);
                        holder.addView(graphic, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
                    }
                });
            });
        } catch (RejectedExecutionException stopped) {
            holder.removeView(image);
            DockIconView graphic = new DockIconView(this, fallbackIcon);
            holder.addView(graphic, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        }
    }

    /** Eigene Glaskachel unter der Fahrzeugkachel: E10 der beiden Tankstellen (Gurt/Wasser warnen auf der Karte). */

    private TextView bigValue(String text, int minSp, int maxSp, float unitScale) {
        UnitValueView v = new UnitValueView(this, unitScale);
        v.setText(text);
        v.setTextColor(GlassSkin.TEXT);
        v.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setMaxLines(1);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setTextSize(maxSp);
        v.setAutoSizeTextTypeUniformWithConfiguration(minSp, maxSp, 1, TypedValue.COMPLEX_UNIT_SP);
        return v;
    }

    private void registerAppChangeListener() {
        try {
            launcherApps = (LauncherApps) getSystemService(LAUNCHER_APPS_SERVICE);
            if (launcherApps != null) {
                launcherApps.registerCallback(appChanges, handler);
                appCallbackRegistered = true;
            }
        } catch (Throwable t) {
            DiagLog.add("LauncherApps Callback nicht verfügbar: " + t.getClass().getSimpleName());
        }
    }

    private void scheduleAppRefresh() {
        appCatalogDirty = true;
        if (!activityVisible) return;
        handler.removeCallbacks(refreshAppPages);
        handler.postDelayed(refreshAppPages, 500L);
    }

    private void updateMapConnection() {
        if (mapMode == null) return;
        boolean connected = false;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkCapabilities caps = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
            // Some Android head units report cellular Internet without VALIDATED despite working SIM data.
            connected = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR));
        } catch (RuntimeException e) { DiagLog.add("Karten-Netzstatus: " + e.getClass().getSimpleName()); }
        long now = android.os.SystemClock.elapsedRealtime();
        if (connected) lastMapNetworkMs = now;
        else if (mapConnectionOnline && now - lastMapNetworkMs < 4000L) connected = true;
        if (mapConnectionOnline != connected) {
            mapConnectionOnline = connected;
            DiagLog.add("Kartenverbindung: " + (connected ? "online" : "offline"));
        }
        if (germanyMap != null) {
            updateGermanyMapConnection();
            return;
        }
        // Without the installed Germany package there is no map (the online map has been removed).
        if (fallbackGps != null) {
            fallbackGps.setRawConsumer(null);
            fallbackGps.setConsumer(null);
            fallbackGps.stop();
        }
        showMapCreditBriefly("  KEINE OFFLINE-KARTE · bitte im Menü unter Karte laden  ");
    }

    private void updateGermanyMapConnection() {
        if (germanyMap == null) return;
        germanyMap.setVisible(true);
        if (germanyMap.failed()) {
            // Show the failure in the map area instead of a black rectangle; details are in the diagnosis log.
            showMapCreditBriefly("  OFFLINE-KARTE FEHLERHAFT – siehe Diagnose  ");
            return;
        }
        if (fallbackGps != null) {
            // Raw GPS remains authoritative for speed limits, cameras and settlement zoom.
            // Only the already camera-filtered fix may optionally pass through the conservative
            // road matcher. Its 350 ms fallback guarantees that map follow can never be starved.
            fallbackGps.setRawConsumer(germanyMap::acceptAnalysisLocation);
            fallbackGps.setConsumer(this::acceptGermanyCameraPosition);
            if (mapActivityStarted) fallbackGps.start();
        }
        if (mapActivityStarted) {
            germanyMap.start();
            if (mapActivityResumed) germanyMap.resume();
        }
        showMapCreditBriefly("  OFFLINE DEUTSCHLAND · © OpenStreetMap-Mitwirkende  ");
    }

    private void acceptGermanyCameraPosition(Location location) {
        if (location == null) return;
        GermanyRoadPositionMatcher matcher = germanyRoadMatcher;
        if (matcher != null && matcher.available()) {
            MapFollowDiagnostics.matcherQueued();
            matcher.accept(location);
            return;
        }
        deliverGermanyCameraPosition(location);
    }

    private void deliverGermanyCameraPosition(Location location) {
        if (location == null) return;
        if (germanyMap != null && !germanyMap.failed()) {
            MapFollowDiagnostics.routedGermany();
            germanyMap.acceptLocation(location);
        } else MapFollowDiagnostics.routedNobody();
    }

    private void updateSpeedLimitSign(Integer value) {
        if (speedLimitSign == null) return;
        speedLimitSign.setLimit(value == null ? SpeedLimitValue.UNKNOWN : value);
    }

    private void updateSpeedCameraAlert(Integer distanceMetres) {
        if (speedCameraAlert == null) return;
        int distance = distanceMetres == null ? -1 : distanceMetres;
        speedCameraAlert.setDistance(distance);
        // Rahmen leuchtet kurz rot: beim ersten Auftauchen des Blitzers und noch einmal unter 300 m.
        if (mapAlertGlow != null && distance >= 0
                && (lastCameraDistance < 0 || (distance < 300 && lastCameraDistance >= 300))) {
            mapAlertGlow.flash();
        }
        lastCameraDistance = distance;
    }

    private void showMapCreditBriefly(String text) {
        long now = android.os.SystemClock.uptimeMillis();
        if (!text.equals(mapCreditText)) {
            mapCreditText = text;
            mapCreditShownAt = now;
            setTextIfChanged(mapMode, text);
        }
        mapMode.setVisibility(now - mapCreditShownAt < 5000L ? View.VISIBLE : View.GONE);
    }

    private void showMapCredits() {
        android.app.AlertDialog dialog = GlassSkin.dialog(this).create();

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(dp(18), dp(16), dp(18), dp(16));
        shell.setBackground(GlassSkin.panel(this, false));

        TextView title = label("Kartenquellen und Lizenzen", 19, GlassSkin.TEXT, Typeface.BOLD);
        title.setPadding(dp(4), dp(2), dp(4), dp(10));
        shell.addView(title, lp(-1, -2, 0));

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        TextView credits = label("", 15, GlassSkin.TEXT, Typeface.NORMAL);
        credits.setLineSpacing(0f, 1.05f);
        credits.setPadding(dp(4), dp(2), dp(4), dp(6));
        credits.setText(android.text.Html.fromHtml(
                "Kartendaten: © <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap-Mitwirkende</a> (ODbL)<br><br>"
                + "Karte: Geofabrik Shortbread-Kacheln, Stil <a href=\"https://github.com/versatiles-org/versatiles-style\">VersaTiles</a> (MIT), Symbole Maki/Temaki (CC0), Darstellung MapLibre<br><br>"
                + "Wetter: <a href=\"https://open-meteo.com/\">Open-Meteo</a><br>"
                + "Ortsnamen: <a href=\"https://nominatim.openstreetmap.org/\">Nominatim</a> / OpenStreetMap",
                android.text.Html.FROM_HTML_MODE_LEGACY));
        credits.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        credits.setLinkTextColor(GlassSkin.ACCENT);
        scroll.addView(credits, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollLp = lp(-1, 0, 1f);
        scrollLp.bottomMargin = dp(12);
        shell.addView(scroll, scrollLp);

        LinearLayout actions = row();
        actions.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        TextView close = label("SCHLIESSEN", 13, GlassSkin.TEXT, Typeface.BOLD);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(18), dp(9), dp(18), dp(9));
        close.setBackground(GlassSkin.chip(this));
        close.setOnClickListener(v -> dialog.dismiss());
        actions.addView(close, lp(-2, dp(40), 0));
        shell.addView(actions, lp(-1, -2, 0));

        dialog.setView(shell);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            window.setLayout(dp(640), Math.min(dp(500), getResources().getDisplayMetrics().heightPixels - dp(40)));
        }
    }

    /** A launchable app with its label, resolved exactly once (label lookups are costly Binder/resource work). */
    private static final class AppEntry {
        final ResolveInfo info;
        final String label;
        /** Own "Webradio" page (no ResolveInfo). */
        final boolean webRadio;
        AppEntry(ResolveInfo info, String label) {
            this.info = info;
            this.label = label;
            this.webRadio = false;
        }
        private AppEntry() {
            this.info = null;
            this.label = "Webradio";
            this.webRadio = true;
        }
        static AppEntry webRadioEntry() { return new AppEntry(); }
    }

    /** Draws the web radio symbol into a bitmap drawable (app tile, dock picker). */
    private Drawable radioIconDrawable(int sizePx) {
        RadioIconView view = new RadioIconView(this, RadioIconView.RADIO);
        view.measure(View.MeasureSpec.makeMeasureSpec(sizePx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(sizePx, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, sizePx, sizePx);
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888);
        view.draw(new android.graphics.Canvas(bitmap));
        return new android.graphics.drawable.BitmapDrawable(getResources(), bitmap);
    }

    private static boolean isWebRadioComponent(ComponentName component) {
        return component != null && WebRadioActivity.class.getName().equals(component.getClassName());
    }

    private List<AppEntry> loadLaunchableApps() {
        PackageManager pm = getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> raw;
        try { raw = pm.queryIntentActivities(query, PackageManager.MATCH_ALL); }
        catch (Throwable t) { raw = new ArrayList<>(); }

        List<AppEntry> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo info : raw) {
            if (info == null || info.activityInfo == null || !info.activityInfo.enabled
                    || !info.activityInfo.exported || info.activityInfo.applicationInfo == null
                    || !info.activityInfo.applicationInfo.enabled) continue;
            String pkg = info.activityInfo.packageName;
            if (pkg == null || pkg.equals(getPackageName())) continue;
            String component = pkg + "/" + info.activityInfo.name;
            if (seen.add(component)) result.add(new AppEntry(info, safeAppLabel(info, pm)));
        }
        Collator collator = Collator.getInstance(Locale.GERMANY);
        result.sort((a, b) -> collator.compare(a.label, b.label));
        result.add(0, AppEntry.webRadioEntry());
        return result;
    }

    private String appSignature(List<AppEntry> apps) {
        StringBuilder signature = new StringBuilder(apps.size() * 64);
        for (AppEntry app : apps) {
            if (app.info == null) { signature.append("webradio\n"); continue; }
            signature.append(app.info.activityInfo.packageName).append('/')
                    .append(app.info.activityInfo.name).append(':')
                    .append(app.label).append('\n');
        }
        return signature.toString();
    }

    private List<AppEntry> filterApps(List<AppEntry> apps) {
        if (appTab == AppCategory.ALL) return apps;
        List<AppEntry> out = new ArrayList<>();
        for (AppEntry app : apps) {
            String pkg = app.info != null && app.info.activityInfo != null ? app.info.activityInfo.packageName : "";
            if (AppCategory.matches(appTab, app.label, pkg)) out.add(app);
        }
        return out;
    }

    /** Baut alle App-Seiten (hinter dem Dashboard) neu; Rückgabe: Anzahl der Seiten. */
    private int rebuildAppPages(List<AppEntry> apps) {
        for (int index = pager.getChildCount() - 1; index > 0; index--) pager.removeViewAt(index);
        final int appsPerPage = 18;
        int pageCount = Math.max(1, (apps.size() + appsPerPage - 1) / appsPerPage);
        for (int page = 0; page < pageCount; page++) {
            int from = page * appsPerPage;
            int to = Math.min(apps.size(), from + appsPerPage);
            pager.addView(buildAppsPage(new ArrayList<>(apps.subList(from, to)), page));
        }
        return pageCount;
    }

    private void selectAppTab(int tab) {
        if (tab == appTab || pager == null) return;
        appTab = tab;
        rebuildAppPages(filterApps(loadLaunchableApps()));
        pager.setCurrentPage(1, false);
    }

    private View appTabChips() {
        LinearLayout chips = row();
        chips.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < AppCategory.TAB_LABELS.length; i++) {
            final int tab = i;
            boolean on = tab == appTab;
            TextView chip = label(AppCategory.TAB_LABELS[i], 14, on ? MbuxTheme.ON_ACCENT : MbuxTheme.TEXT, Typeface.BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(16), 0, dp(16), 0);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(18));
            bg.setColor(on ? MbuxTheme.ACCENT : 0x1affffff);
            chip.setBackground(bg);
            chip.setOnClickListener(v -> selectAppTab(tab));
            Fx.press(chip);
            LinearLayout.LayoutParams chipLp = lp(-2, dp(36), 0);
            chipLp.leftMargin = i == 0 ? 0 : dp(8);
            chips.addView(chip, chipLp);
        }
        return chips;
    }

    private View buildAppsPage(List<AppEntry> apps, int page) {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setPadding(dp(18), dp(8), dp(18), dp(12));
        screen.setBackgroundColor(Color.TRANSPARENT);

        LinearLayout header = row();
        TextView title = label("ALLE APPS", 22, GlassSkin.TEXT, Typeface.BOLD);
        header.addView(title, lp(0, dp(48), 1f));
        header.addView(appTabChips(), lp(-2, dp(48), 0));
        screen.addView(header, lp(-1, dp(50), 0));

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(6);
        grid.setRowCount(3);
        grid.setUseDefaultMargins(false);
        for (int index = 0; index < 18; index++) {
            View tile = index < apps.size() ? buildAppTile(apps.get(index)) : new View(this);
            int row = index / 6;
            int column = index % 6;
            GridLayout.LayoutParams p = new GridLayout.LayoutParams(
                    GridLayout.spec(row, 1, 1f), GridLayout.spec(column, 1, 1f));
            p.width = 0;
            p.height = 0;
            p.setMargins(dp(5), dp(5), dp(5), dp(5));
            grid.addView(tile, p);
        }
        screen.addView(grid, lp(-1, 0, 1f));

        TextView hint = label(page == 0 ? "Nach rechts wischen: zurück zum Polo-Dashboard" : "Horizontal wischen: weitere Seiten", 12, GlassSkin.MUTED, Typeface.NORMAL);
        hint.setGravity(Gravity.CENTER);
        screen.addView(hint, lp(-1, dp(28), 0));
        return screen;
    }

    private View buildAppTile(AppEntry app) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(4), dp(5), dp(4), dp(4));
        tile.setBackgroundColor(Color.TRANSPARENT);
        tile.setElevation(0f);

        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        if (app.webRadio) icon.setImageDrawable(radioIconDrawable(dp(56)));
        else loadIconAsync(app.info, icon);
        tile.addView(icon, lp(dp(80), 0, 1f));

        TextView name = label(app.label, 12, GlassSkin.TEXT, Typeface.BOLD);
        name.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tile.addView(name, lp(-1, dp(38), 0));
        tile.setOnClickListener(v -> {
            if (app.webRadio) {
                if (pager != null) pager.setCurrentPage(0, false);
                startActivity(new Intent(this, WebRadioActivity.class));
            } else launchResolvedApp(app.info);
        });
        return tile;
    }

    private void loadIconAsync(ResolveInfo info, ImageView target) {
        PackageManager pm = getPackageManager();
        try {
            iconLoader.execute(() -> {
                Drawable drawable;
                try { drawable = info.loadIcon(pm); } catch (Throwable ignored) { return; }
                target.post(() -> target.setImageDrawable(drawable));
            });
        } catch (RejectedExecutionException ignored) { /* activity is being destroyed */ }
    }

    private static String safeAppLabel(ResolveInfo info, PackageManager pm) {
        try {
            CharSequence loaded = info.loadLabel(pm);
            if (loaded != null && !loaded.toString().trim().isEmpty()) return loaded.toString().trim();
        } catch (Throwable ignored) {}
        if (info != null && info.activityInfo != null && info.activityInfo.packageName != null)
            return info.activityInfo.packageName;
        return "Unbekannte App";
    }

    private void launchResolvedApp(ResolveInfo info) {
        try {
            if (info != null && info.activityInfo != null
                    && AppLauncher.isCarPlayPackage(this, info.activityInfo.packageName)) {
                CarPlayAutoReturn.markManualLaunch(this);
            }
            // Like Launcher3, close the all-apps pages before handing off to an app.
            // Pressing Back or Home afterwards must reveal the dashboard, not the drawer.
            if (pager != null) pager.setCurrentPage(0, false);
            Intent launch = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(new ComponentName(info.activityInfo.packageName, info.activityInfo.name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(launch);
        } catch (Throwable t) {
            android.widget.Toast.makeText(this, "App konnte nicht gestartet werden", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && Intent.ACTION_MAIN.equals(intent.getAction()) && pager != null) {
            pager.setCurrentPage(0, true);
        }
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (pager != null && pager.getCurrentPage() != 0) {
            pager.setCurrentPage(0, true);
        }
        // On the dashboard a launcher stays open; it must not reveal the previous app.
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Date now = new Date();
            if (sidebarClock != null) setTextIfChanged(sidebarClock, timeFormat.format(now));
            if (sidebarDate != null) setTextIfChanged(sidebarDate, sidebarDateFormat.format(now));
            if (sidebarWeekday != null) {
                setTextIfChanged(sidebarWeekday, sidebarWeekdayFormat.format(now));
            }

            VehicleState s = VehicleRepository.snapshot();
            double shownTank = valid(s.fuelLiters) ? s.fuelLiters : RangeDisplayStore.tankLitres(MainActivity.this);
            boolean liveTank = valid(s.fuelLiters);
            setMetricState(fuel, valid(shownTank)
                    ? String.format(Locale.GERMANY, "%.0f L", shownTank)
                    : "-- L", liveTank, s.fuelUpdatedAtMs > 0L || valid(shownTank));
            int remaining = RangeTrackingService.remainingKm(MainActivity.this);
            setTextIfChanged(estimatedRange, remaining >= 0 ? "ca. " + remaining + " km" : "ca. -- km");
            if (rangeBar != null) rangeBar.setFraction(valid(shownTank) ? shownTank / POLO_TANK_CAPACITY_L : 0d);
            updateConsumption(s);
            setMetricState(speed, valid(s.speedKmh)
                    ? String.format(Locale.GERMANY, "%.0f km/h", s.speedKmh) : "-- km/h ALT",
                    valid(s.speedKmh), s.speedUpdatedAtMs > 0L);
            setMetricState(rpm, s.rpm >= 0 ? s.rpm + " U/min" : "-- U/min ALT",
                    s.rpm >= 0, s.rpmUpdatedAtMs > 0L);
            setMetricState(voltage, valid(s.voltage)
                    ? String.format(Locale.GERMANY, "%.1f V", s.voltage) : "-- V ALT",
                    valid(s.voltage), s.voltageUpdatedAtMs > 0L);
            setMetricState(outside, valid(s.outsideC)
                    ? WeatherForecast.halfDegrees(s.outsideC) + " °C" : "-- °C ALT",
                    valid(s.outsideC), s.outsideUpdatedAtMs > 0L);
            updateSidebarStatus();

            showDoorWarning(s);
            showSeatbeltWarning(s);
            showWaterWarning(s);
            restackBanners();
            // Event-driven: the watcher only retries registration here (cheap), no Binder call per tick.
            dabWatcher.poll();
            dabControlsStatus = radioStatus();
            updateDabButtons();
            if (dabCoverBuilt) {
                String[] texts = dabDisplayTexts();
                setTextFx(dabStation, texts[0]);
                setTextFx(dabTitle, texts[1]);
                setTextFx(dabArtist, texts[2]);
                fitDabStationName();
                fitDabTexts();
            } else {
                setTextIfChanged(dabStation, MediaInfo.station());
                setTextIfChanged(dabTitle, MediaInfo.title());
                setTextIfChanged(dabArtist, MediaInfo.artist());
            }
            applyFxState();
            updateEveningDimIfDue();
            showTripSummaryIfPending();
            Bitmap artwork = radioArtwork();
            if (lastDabArtwork != artwork) {
                Bitmap previousArtwork = lastDabArtwork;
                boolean firstArtwork = previousArtwork == null;
                // Gleiches Bild als neues Objekt (Sender liefert dasselbe Logo erneut): kein Ausblenden.
                boolean sameImage = previousArtwork != null && artwork != null
                        && !previousArtwork.isRecycled() && !artwork.isRecycled()
                        && previousArtwork.getWidth() == artwork.getWidth()
                        && previousArtwork.getHeight() == artwork.getHeight()
                        && previousArtwork.sameAs(artwork);
                lastDabArtwork = artwork;
                dabArtwork.setImageBitmap(artwork);
                if (dabCoverBuilt && !firstArtwork && !sameImage && artwork != null) {
                    Fx.fadeIn(dabArtwork, dp(4));
                }
                dabArtwork.setVisibility(artwork == null ? View.INVISIBLE : View.VISIBLE);
                applyDabCoverTint(artwork);
            }
            if (activityVisible) handler.postDelayed(this, 500L);
        }
    };

    private static final class NetworkStatus {
        final String carrier;
        final String signal;
        NetworkStatus(String carrier, String signal) {
            this.carrier = carrier == null ? "" : carrier;
            this.signal = signal == null ? "" : signal;
        }
        boolean offline() { return "OFFLINE".equals(carrier); }
    }

    private void updateSidebarStatus() {
        if (sidebarNetwork != null) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (lastSidebarNetworkUpdateElapsed == 0L || now - lastSidebarNetworkUpdateElapsed >= 2_000L) {
                lastSidebarNetworkUpdateElapsed = now;
                cachedSidebarNetwork = sidebarNetworkStatus();
            }
            setTextIfChanged(sidebarNetwork, cachedSidebarNetwork.carrier);
            if (sidebarSignal != null) {
                if (mbuxObd != null) applyMbuxSignal(cachedSidebarNetwork.signal);
                else setTextIfChanged(sidebarSignal, cachedSidebarNetwork.signal);
            }
            setColorIfChanged(sidebarNetwork, cachedSidebarNetwork.offline()
                    ? GlassSkin.WARNING : GlassSkin.TEXT);
            if (sidebarSignal != null) setColorIfChanged(sidebarSignal, cachedSidebarNetwork.offline()
                    ? GlassSkin.WARNING : GlassSkin.MUTED);
        }
        if (sidebarGps != null) {
            Location location = latestMapLocation();
            boolean fresh = false;
            if (location != null) {
                long age = location.getTime() <= 0L ? 0L : WeatherStore.wallTimeMs() - location.getTime();
                fresh = age >= -1000L && age <= 15000L;
            }
            setTextIfChanged(sidebarGps, fresh ? "GPS ●" : "GPS ○");
            setColorIfChanged(sidebarGps, fresh ? GlassSkin.GREEN : GlassSkin.MUTED);
        }
        if (mbuxObd != null) {
            boolean obdOn = Obd2Runtime.isConnected();
            setTextIfChanged(mbuxObd, obdOn ? "OBD ●" : "OBD ○");
            setColorIfChanged(mbuxObd, obdOn ? GlassSkin.GREEN : GlassSkin.MUTED);
        }
    }

    private String mbuxSignalShown = "";

    /** Empfangsbalken im MBUX-Stil einfärben: von Rot (links) nach Grün (rechts), leere Balken grau. */
    private void applyMbuxSignal(String signal) {
        if (signal == null || signal.equals(mbuxSignalShown)) return;
        mbuxSignalShown = signal;
        final int[] ramp = {0xffff5252, 0xffff9f40, 0xffd4e157, 0xff4ade80};
        android.text.SpannableString text = new android.text.SpannableString(signal);
        int bar = 0;
        for (int i = 0; i < signal.length(); i++) {
            char ch = signal.charAt(i);
            if ("▁▂▄▆█".indexOf(ch) < 0) continue;
            int color = ch == '▁' ? 0x55ffffff : ramp[Math.min(bar, ramp.length - 1)];
            text.setSpan(new android.text.style.ForegroundColorSpan(color), i, i + 1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            bar++;
        }
        sidebarSignal.setText(text);
    }

    private NetworkStatus sidebarNetworkStatus() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkCapabilities caps = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
                return new NetworkStatus("OFFLINE", "");
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
                return new NetworkStatus("WLAN", "● ONLINE");
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
                return new NetworkStatus("NETZ", "● ONLINE");

            TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
            String carrier = tm == null ? "" : tm.getNetworkOperatorName();
            if (carrier == null || carrier.trim().isEmpty()) carrier = "SIM";
            String type = "";
            int level = -1;
            if (tm != null) {
                try { type = mobileNetworkType(tm.getDataNetworkType()); }
                catch (SecurityException ignored) {}
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    try {
                        SignalStrength strength = tm.getSignalStrength();
                        if (strength != null) level = strength.getLevel();
                    } catch (SecurityException ignored) {}
                }
            }
            String lower = signalBars(level);
            if (!type.isEmpty()) lower += "  " + type;
            return new NetworkStatus(carrier.trim(), lower.trim());
        } catch (RuntimeException ignored) { return new NetworkStatus("OFFLINE", ""); }
    }

    private static String signalBars(int level) {
        if (level < 0) return "▁ ▁ ▁ ▁";
        int count = Math.max(0, Math.min(4, level));
        switch (count) {
            case 0: return "▁ ▁ ▁ ▁";
            case 1: return "▂ ▁ ▁ ▁";
            case 2: return "▂ ▄ ▁ ▁";
            case 3: return "▂ ▄ ▆ ▁";
            default: return "▂ ▄ ▆ █";
        }
    }

    private static String mobileNetworkType(int type) {
        switch (type) {
            case TelephonyManager.NETWORK_TYPE_NR: return "5G";
            case TelephonyManager.NETWORK_TYPE_LTE: return "4G";
            case TelephonyManager.NETWORK_TYPE_HSPAP:
            case TelephonyManager.NETWORK_TYPE_HSPA:
            case TelephonyManager.NETWORK_TYPE_HSUPA:
            case TelephonyManager.NETWORK_TYPE_HSDPA: return "H+";
            case TelephonyManager.NETWORK_TYPE_UMTS: return "3G";
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_GPRS: return "2G";
            default: return "";
        }
    }

    private TextView dabButton(String symbol, String description, int command) {
        TextView button;
        if (command == DabControls.PREVIOUS) {
            button = new DabSkipButtonView(this, DabSkipButtonView.PREVIOUS);
        } else if (command == DabControls.NEXT) {
            button = new DabSkipButtonView(this, DabSkipButtonView.NEXT);
        } else {
            button = label(symbol, 18, GlassSkin.TEXT, Typeface.BOLD);
            button.setGravity(Gravity.CENTER);
            button.setIncludeFontPadding(false);
        }
        button.setContentDescription(description);
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setBackground(GlassSkin.touch(this, command == DabControls.TOGGLE));
        button.setElevation(dp(4));
        button.setOnClickListener(v -> {
            if (WebRadioState.active()) {
                if (command == DabControls.TOGGLE) WebRadioService.toggle(this);
                else if (!WebRadioService.skip(this, command == DabControls.NEXT ? 1 : -1))
                    android.widget.Toast.makeText(this, "Noch keine Webradio-Favoriten", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            if (NativeDab.active(this) && !MediaInfo.playing()) {
                // eigener DAB+-Empfang: Wiedergabe/Wechsel über die Favoriten, ohne DABdream+
                boolean any = !WebRadioStore.favorites(this).isEmpty() || WebRadioStore.last(this) != null;
                if (!any) startActivity(new Intent(this, WebRadioActivity.class).putExtra("dab", true));
                else if (command == DabControls.TOGGLE) WebRadioService.toggle(this);
                else WebRadioService.skip(this, command == DabControls.NEXT ? 1 : -1);
                return;
            }
            if (command == DabControls.TOGGLE && startDabFromGrayedPlayButton()) return;
            if (!DabControls.send(this, command)) {
                android.widget.Toast.makeText(this, "DABdream+ bietet diesen Befehl gerade nicht an – Diagnose prüfen", android.widget.Toast.LENGTH_SHORT).show();
            }
            dabWatcher.refreshNow();
            dabControlsStatus = dabWatcher.status();
            updateDabButtons();
        });
        return button;
    }

    /** True while DAB+ or the web radio is audibly playing (level meter, pulsing play button). */
    private static boolean radioPlaying() {
        return WebRadioState.active() ? WebRadioState.playing() : MediaInfo.playing();
    }

    /** Button state of the radio tile: web radio while it is active, otherwise DABdream+. */
    private DabControls.Status radioStatus() {
        if (WebRadioState.active())
            return DabControls.webStatus(WebRadioState.playing(), !WebRadioStore.favorites(this).isEmpty());
        if (NativeDab.active(this) && !MediaInfo.playing()) return DabControls.webStatus(false, true);
        return dabWatcher.status();
    }

    private byte[] artworkSlideBytes;
    private Bitmap artworkSlide;

    /** Station logo of the web radio (loaded in the background), otherwise the DAB artwork. */
    /** Long press on the cover: the shown picture becomes the logo of the playing station. */
    private boolean saveShownArtworkAsLogo() {
        final WebStation web = WebRadioState.active() ? WebRadioState.station() : null;
        final Bitmap shown = lastDabArtwork;
        if (web == null || shown == null || shown.isRecycled()) return false;
        final Context app = getApplicationContext();
        new Thread(() -> {
            boolean ok = LogoCache.setCustomBitmap(app, web, shown);
            runOnUiThread(() -> android.widget.Toast.makeText(app, ok ? "Logo gespeichert" : "Logo nicht gespeichert",
                    android.widget.Toast.LENGTH_SHORT).show());
        }, "logo-save").start();
        return true;
    }

    private Bitmap radioArtwork() {
        WebStation web = WebRadioState.active() ? WebRadioState.station() : null;
        if (web == null) return MediaInfo.artwork();
        byte[] slide = web.isDab() ? DabState.slide() : null;
        if (slide != null) {
            if (slide != artworkSlideBytes) {
                artworkSlideBytes = slide;
                artworkSlide = android.graphics.BitmapFactory.decodeByteArray(slide, 0, slide.length);
            }
            if (artworkSlide != null) return artworkSlide;
        }
        Bitmap logo = LogoCache.peek(web);
        if (logo == null) LogoCache.load(this, web, bitmap -> { });
        return logo;
    }

    /** Tap on the radio tile: favourites popup while the web radio is the source, otherwise DABdream+. */
    private void openRadioSource(View source) {
        if (WebRadioState.active()) RadioFavoritesDialog.show(this, source);
        else if (NativeDab.active(this) && !MediaInfo.playing()) startActivity(new Intent(this, WebRadioActivity.class).putExtra("dab", true));
        else AppLauncher.launchDab(this);
    }

    private void updateDabButtons() {
        if (dabControlsStatus == null || dabPrevious == null) return;
        dabPrevious.setAlpha(dabControlsStatus.previous ? 1f : 0.45f);
        dabPlayPause.setAlpha(dabControlsStatus.toggle ? 1f : 0.45f);
        dabNext.setAlpha(dabControlsStatus.next ? 1f : 0.45f);
        setTextIfChanged(dabPlayPause, dabControlsStatus.playing ? "Ⅱ" : "▶");
        if (dabLive != null) dabLive.setVisibility(dabControlsStatus.playing ? View.VISIBLE : View.INVISIBLE);
        dabPlayPause.setContentDescription(dabControlsStatus.playing ? "DAB pausieren" : "DAB abspielen");
    }

    private void showDoorWarning(VehicleState s) {
        String text = "";
        if (s.doorFL && !doorFlFault) text += "Tür vorn links  ";
        if (s.doorFR) text += "Tür vorn rechts  ";
        if (s.doorRL) text += "Tür hinten links  ";
        if (s.doorRR) text += "Tür hinten rechts  ";
        if (s.trunk) text += "Kofferraum  ";
        if (text.isEmpty()) warning.setVisibility(View.GONE);
        else {
            setTextIfChanged(warning, "⚠  " + text.trim() + " offen");
            warning.setVisibility(View.VISIBLE);
        }
    }

    private void showSeatbeltWarning(VehicleState s) {
        if (seatbeltWarning == null) return;
        boolean show = seatbeltAlert.update(s, VehicleRepository.now());
        if (show) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) seatbeltWarning.getLayoutParams();
            int top = bannerTop(warning);
            if (lp.topMargin != top) {
                lp.topMargin = top;
                seatbeltWarning.setLayoutParams(lp);
            }
            if (seatbeltWarning.getVisibility() != View.VISIBLE) {
                seatbeltWarning.setVisibility(View.VISIBLE);
                seatbeltBlink = android.animation.ObjectAnimator.ofFloat(seatbeltWarning, View.ALPHA, 1f, 0.3f);
                seatbeltBlink.setDuration(550);
                seatbeltBlink.setRepeatMode(android.animation.ValueAnimator.REVERSE);
                seatbeltBlink.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                seatbeltBlink.start();
            }
        } else if (seatbeltWarning.getVisibility() != View.GONE) {
            if (seatbeltBlink != null) seatbeltBlink.cancel();
            seatbeltBlink = null;
            seatbeltWarning.setAlpha(1f);
            seatbeltWarning.setVisibility(View.GONE);
        }
    }

    /** Stacks the map banners: door, belt, water. Each visible banner above pushes this one down by 48 dp. */
    private int bannerTop(View... above) {
        int top = dp(10);
        for (View v : above) if (v != null && v.getVisibility() == View.VISIBLE) top += dp(48);
        return top;
    }

    /** Sperrung voraus (null = ausblenden). Rot bei Vollsperrung, sonst orange. */
    private final Runnable hideClosureWarning = () -> showClosureWarning(null);

    private void showClosureWarning(ClosureAhead.Banner b) {
        if (closureWarning == null) return;
        handler.removeCallbacks(hideClosureWarning);
        // GPS fixes come about once a second; without a fix (tunnel, GPS lost) the banner must not stay forever
        if (b != null) handler.postDelayed(hideClosureWarning, 6000L);
        if (b == null) {
            closureWarning.setVisibility(View.GONE);
        } else {
            setTextIfChanged(closureWarning, "⚠  " + b.text);
            fitClosureWarning("⚠  " + b.text);
            closureWarning.setBackground(rounded(b.full ? Color.argb(240, 198, 40, 40) : Color.argb(240, 245, 124, 0),
                    dp(12), Color.TRANSPARENT, 0));
            closureWarning.setVisibility(View.VISIBLE);
        }
        restackBanners();
    }

    /** Passt der Text nicht in eine Zeile, wird das Banner zweizeilig (statt die Schrift zu verkleinern). */
    private void fitClosureWarning(String text) {
        android.graphics.Paint measure = new android.graphics.Paint(closureWarning.getPaint());
        measure.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, getResources().getDisplayMetrics()));
        float available = closureWarning.getWidth() - closureWarning.getPaddingLeft() - closureWarning.getPaddingRight();
        boolean twoLines = available > 0f && measure.measureText(text) > available;
        closureWarning.setTextSize(TypedValue.COMPLEX_UNIT_SP, twoLines ? 13f : 14f);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) closureWarning.getLayoutParams();
        int height = dp(twoLines ? 60 : 42);
        if (params.height != height) {
            params.height = height;
            closureWarning.setLayoutParams(params);
        }
    }

    /** Alle sichtbaren Banner untereinander: Tür, Gurt, Waschwasser, Sperrung. */
    private void restackBanners() {
        int top = dp(10);
        for (TextView v : new TextView[]{warning, seatbeltWarning, waterWarning, closureWarning}) {
            if (v == null || v.getVisibility() != View.VISIBLE) continue;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            if (lp.topMargin != top) { lp.topMargin = top; v.setLayoutParams(lp); }
            top += v == closureWarning ? lp.height + dp(6) : dp(48);
        }
        // Kompass, Tempolimit und Blitzer-Warnung rutschen unter die Banner und danach wieder hoch.
        float shift = top - dp(10);
        shiftBelowBanners(compass, shift);
        shiftBelowBanners(speedLimitSign, shift);
        shiftBelowBanners(speedCameraAlert, shift);
    }

    private void shiftBelowBanners(View v, float shift) {
        if (v == null) return;
        Object target = v.getTag();
        if (target instanceof Float && (Float) target == shift) return; // Ziel unveraendert: Animation nicht neu starten
        v.setTag(shift);
        if (v.getWindowToken() == null) { v.setTranslationY(shift); return; }
        v.animate().cancel();
        v.animate().translationY(shift).setDuration(180).start();
    }

    /** Washer fluid low (CAN warning bit): orange-blue banner on the map, debounced 3 s against flicker. */
    private void showWaterWarning(VehicleState s) {
        if (waterWarning == null) return;
        long now = VehicleRepository.now();
        long age = now - s.washerUpdatedAtMs;
        boolean low = s.washerKnown && age >= 0 && age <= 15000L && s.washerLow;
        if (!low) washerLowSinceMs = 0L;
        else if (washerLowSinceMs == 0L) washerLowSinceMs = now;
        boolean show = low && now - washerLowSinceMs >= 3000L;
        if (show) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) waterWarning.getLayoutParams();
            int top = bannerTop(warning, seatbeltWarning);
            if (lp.topMargin != top) {
                lp.topMargin = top;
                waterWarning.setLayoutParams(lp);
            }
            waterWarning.setVisibility(View.VISIBLE);
        } else if (waterWarning.getVisibility() != View.GONE) {
            waterWarning.setVisibility(View.GONE);
        }
    }

    private void maybeRefreshFuel() {
        if (fuelRequestInFlight) return;
        String key = FuelPriceStore.apiKey(this);
        if (key.isEmpty()) { showFuelPrices(); return; }
        long nowElapsed = android.os.SystemClock.elapsedRealtime();
        long need = fuelRetryAfterMs < 0L ? FuelPriceStore.intervalMs(this) : fuelRetryAfterMs;
        if (lastFuelAttemptElapsed != 0L && nowElapsed - lastFuelAttemptElapsed < need) return;
        lastFuelAttemptElapsed = nowElapsed;
        fuelRequestInFlight = true;
        fuelLoader.execute(() -> {
            long next = -1L;
            try {
                String[] ids = new String[FuelPriceLogic.ALL_NAMES.length];
                boolean missing = false;
                for (int i = 0; i < ids.length; i++) {
                    ids[i] = FuelPriceStore.stationId(this, i);
                    if (ids[i].isEmpty()) missing = true;
                }
                if (missing) {
                    String[] found = fuelClient.resolveStations(key);
                    for (int i = 0; i < ids.length && i < found.length; i++) {
                        if (ids[i].isEmpty() && !found[i].isEmpty()) {
                            ids[i] = found[i];
                            FuelPriceStore.setStationId(this, i, found[i]);
                        }
                    }
                }
                FuelPriceClient.Result[] result = fuelClient.prices(key, ids);
                for (int i = 0; i < result.length; i++)
                    if (result[i] != null) FuelPriceStore.savePrice(this, i, result[i].e10, result[i].open);
                FuelPriceStore.setNote(this, "");
                for (String id : ids) if (id.isEmpty()) { next = FUEL_RETRY_MS * 5L; break; }
            } catch (FuelPriceClient.KeyRejected e) {
                FuelPriceStore.setNote(this, "Key ungültig");
                DiagLog.add("Tankstellen: " + e.getMessage());
                next = FUEL_KEY_RETRY_MS;
            } catch (Throwable e) {
                FuelPriceStore.setNote(this, "offline");
                DiagLog.add("Tankstellen: Abruf fehlgeschlagen – " + e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : " " + e.getMessage()));
                next = FUEL_RETRY_MS;
            }
            final long wait = next;
            handler.post(() -> {
                fuelRequestInFlight = false;
                fuelRetryAfterMs = wait;
                showFuelPrices();
            });
        });
    }

    private void showFuelPrices() {
        boolean noKey = FuelPriceStore.apiKey(this).isEmpty();
        double[] prices = new double[fuelValue.length];
        for (int i = 0; i < fuelValue.length; i++) prices[i] = FuelPriceStore.price(this, i);
        int cheaper = fuelValue.length == 2 ? FuelPriceLogic.cheaper(prices[0], prices[1]) : -1;
        for (int i = 0; i < fuelValue.length; i++) {
            if (fuelValue[i] == null) continue;
            String text;
            int color = GlassSkin.TEXT;
            long age = WeatherStore.wallTimeMs() - FuelPriceStore.fetchedAt(this, i);
            if (noKey) { text = "Key fehlt"; color = GlassSkin.MUTED; }
            else if (!FuelPriceLogic.hasPrice(prices[i])) {
                text = FuelPriceLogic.noPriceText(!FuelPriceStore.stationId(this, i).isEmpty(),
                        FuelPriceStore.fetchedAt(this, i), FuelPriceStore.note(this));
                color = GlassSkin.MUTED;
            } else if (!FuelPriceStore.open(this, i)) { text = "geschlossen"; color = GlassSkin.MUTED; }
            else {
                text = "E10 " + FuelPriceLogic.price(prices[i]);
                if (age < 0 || age > FuelPriceLogic.PRICE_STALE_MS) color = GlassSkin.MUTED;
                else if (cheaper == i) color = GlassSkin.GREEN;
            }
            setTextIfChanged(fuelValue[i], text);
            setColorIfChanged(fuelValue[i], color);
            fuelValue[i].setContentDescription(FuelPriceLogic.LABELS[i] + ": " + text);
        }
    }

    private final AverageDisplayFilter averageDisplayFilter = new AverageDisplayFilter();

    private void updateConsumption(VehicleState s) {
        if (consumption == null) return;
        // The shown average is the gliding mean of the last 100 km (distance-weighted rolling window).
        // The 15-second filter smooths only the visible figure, never the accumulated fuel or distance.
        double average = averageDisplayFilter.update(Obd2Runtime.rangeAverage(this),
                android.os.SystemClock.elapsedRealtime());
        setTextIfChanged(consumption, ConsumptionDisplay.instantaneous(s));
        setTextIfChanged(avgConsumptionView, valid(average)
                ? String.format(Locale.GERMANY, "%.1f l", average) : "-- l");
    }

    private TextView metricValue(String text, int color, int lines) {
        TextView value = label(text, 18, color, Typeface.BOLD);
        value.setMaxLines(lines);
        value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        value.setAutoSizeTextTypeUniformWithConfiguration(8, 18, 1, TypedValue.COMPLEX_UNIT_SP);
        return value;
    }

    // Each heading and value belongs to the same equally weighted column.
    // There is deliberately no column background, border or divider.

    private void updateLocalityName(Locality locality) {
        if (weatherLocationName == null) return;
        setTextIfChanged(weatherLocationName, locality != null && locality.usable()
                ? locality.name.toUpperCase(Locale.GERMAN) : "GPS");
        if (mbuxTopLocation != null) setTextIfChanged(mbuxTopLocation,
                locality != null && locality.usable() ? locality.name : "GPS");
        weatherLocationName.setContentDescription(locality != null && locality.usable()
                ? "Aktuelles Wetter für " + locality.name : "Aktuelles Wetter am GPS-Standort");
    }

    private void updateWeatherPanel(WeatherForecast forecast) {
        if (forecast == null || !forecast.usable() || weatherCurrentIcon == null) return;
        weatherCurrentIcon.setImageResource(
                weatherDrawable(WeatherForecast.iconKind(forecast.currentCode, forecast.daylight)));
        if (weatherBackground != null) {
            weatherBackground.setKind(WeatherForecast.iconKind(forecast.currentCode, forecast.daylight), forecast.daylight);
        }
        if (mapWeatherOverlay != null) {
            mapWeatherOverlay.setKind(WeatherForecast.iconKind(forecast.currentCode, forecast.daylight));
        }
        setTextIfChanged(weatherCurrentTemperature,
                WeatherForecast.degrees(forecast.currentC, 0) + " °C");
        if (forecast.hasTodayDetails()) {
            setTextIfChanged(weatherHighLow, "↑ " + WeatherForecast.degrees(forecast.todayMaximumC, 0)
                    + "°   ↓ " + WeatherForecast.degrees(forecast.todayMinimumC, 0) + "°");
        } else setTextIfChanged(weatherHighLow, "↑ --°   ↓ --°");

        // Die Einträge sind morgen, übermorgen und der dritte Folgetag
        // (WeatherClient überspringt bewusst Index 0 = heute).
        for (int i = 0; i < 3 && i < forecast.days.length; i++) {
            WeatherForecast.Day day = forecast.days[i];
            if (weatherDayName[i] == null || weatherDayIcon[i] == null) continue;
            setTextIfChanged(weatherDayName[i], WeatherForecast.dayLabel(day.date));
            weatherDayIcon[i].setImageResource(weatherDrawable(WeatherForecast.iconKind(day.weatherCode, true)));
            setTextIfChanged(weatherDayDescription[i], WeatherForecast.description(day.weatherCode));
            setTextIfChanged(weatherDayTemperature[i], "↑ " + WeatherForecast.degrees(day.maximumC, 0)
                    + "°  ↓ " + WeatherForecast.degrees(day.minimumC, 0) + "°");
            weatherDayIcon[i].setContentDescription("Wetter " + WeatherForecast.dayLabel(day.date)
                    + ": " + WeatherForecast.description(day.weatherCode));
        }

        setTextIfChanged(weatherSunrise, (forecast.sunrise.isEmpty() ? "--:--" : forecast.sunrise) + " Uhr");
        setTextIfChanged(weatherSunset, (forecast.sunset.isEmpty() ? "--:--" : forecast.sunset) + " Uhr");
        updateWeatherDescription();
        weatherCurrentIcon.setContentDescription("Aktuelles Wetter: "
                + WeatherForecast.description(forecast.currentCode));
    }

    /** Shows current condition and today's rain chance without a duplicate refresh clock. */
    private void updateWeatherDescription() {
        if (weatherCurrentDescription == null || displayedWeather == null) return;
        String rain = displayedWeather.todayPrecipitationProbability >= 0
                ? "☂ " + displayedWeather.todayPrecipitationProbability + " %"
                : "☂ -- %";
        setTextIfChanged(weatherCurrentDescription,
                WeatherForecast.description(displayedWeather.currentCode) + "  ·  " + rain);
        setColorIfChanged(weatherCurrentDescription, WeatherBackgroundView.descriptionColor(
                WeatherForecast.iconKind(displayedWeather.currentCode, displayedWeather.daylight),
                displayedWeather.daylight, GlassSkin.MUTED));
        if (!weatherStatusNote.isEmpty()) {
            weatherCurrentDescription.setContentDescription("Wetterdaten: " + weatherStatusNote);
        } else {
            weatherCurrentDescription.setContentDescription("Aktuelles Wetter und Niederschlagswahrscheinlichkeit");
        }
    }

    /** Which drawable resource renders a given weather pictogram kind, see {@link #weatherIcon}. */
    static int weatherDrawable(WeatherForecast.IconKind kind) {
        switch (kind) {
            case SUN: return R.drawable.ic_weather_sun;
            case MOON: return R.drawable.ic_weather_moon;
            case SUN_CLOUD: return R.drawable.ic_weather_partly_cloudy_day;
            case MOON_CLOUD: return R.drawable.ic_weather_partly_cloudy_night;
            case CLOUD: return R.drawable.ic_weather_cloud;
            case FOG: return R.drawable.ic_weather_fog;
            case RAIN: return R.drawable.ic_weather_rain;
            case SNOW: return R.drawable.ic_weather_snow;
            case THUNDER: return R.drawable.ic_weather_thunder;
            default: return R.drawable.ic_weather_unknown;
        }
    }

    private void maybeRefreshWeather() {
        if (!activityVisible || weatherRequestInFlight) return;
        if (!mapConnectionOnline) {
            weatherStatusNote = "OFFLINE";
            if (displayedWeather != null) updateWeatherDescription();
            else if (weatherCurrentDescription != null)
                setTextIfChanged(weatherCurrentDescription, "Wartet auf Internet");
            return;
        }
        if ("OFFLINE".equals(weatherStatusNote)) {
            weatherStatusNote = "";
            updateWeatherDescription();
        }
        Location location = currentWeatherLocation();
        if (location == null) {
            if (displayedWeather == null && weatherCurrentDescription != null)
                setTextIfChanged(weatherCurrentDescription, "Wartet auf GPS");
            return;
        }
        long wallNow = WeatherStore.wallTimeMs();
        long elapsedNow = android.os.SystemClock.elapsedRealtime();
        long age = displayedWeather == null ? Long.MAX_VALUE : wallNow - displayedWeather.fetchedAtMs;
        boolean forcedByNewLocality = weatherRefreshForNewLocality;
        boolean refreshDue = forcedByNewLocality || displayedWeather == null
                || age < 0L || age >= WEATHER_REFRESH_MS
                || displayedWeather.week.length < 7; // Cache aus älterer Version: Woche nachladen
        if (!refreshDue || (!forcedByNewLocality && lastWeatherAttemptElapsed > 0L
                && elapsedNow - lastWeatherAttemptElapsed < WEATHER_RETRY_MS)) return;
        weatherRefreshForNewLocality = false;
        lastWeatherAttemptElapsed = elapsedNow;
        weatherRequestInFlight = true;
        if (displayedWeather == null && weatherCurrentDescription != null)
            setTextIfChanged(weatherCurrentDescription, "Wetter wird geladen");
        final double latitude = location.getLatitude();
        final double longitude = location.getLongitude();
        try {
            weatherLoader.execute(() -> {
                WeatherForecast forecast = null;
                String failure = null;
                try {
                    forecast = new WeatherClient().fetch(latitude, longitude);
                    WeatherStore.save(getApplicationContext(), forecast);
                } catch (Exception error) {
                    failure = error.getClass().getSimpleName() + ": " + error.getMessage();
                }
                final WeatherForecast loaded = forecast;
                final String errorText = failure;
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    weatherRequestInFlight = false;
                    if (loaded != null) {
                        weatherStatusNote = "";
                        displayedWeather = loaded;
                        if (!isFinishing() && !isDestroyed()) updateWeatherPanel(loaded);
                        DiagLog.add("Wetter: GPS-Vorhersage aktualisiert");
                    } else if (errorText != null) {
                        weatherStatusNote = "FEHLER";
                        if (displayedWeather != null) updateWeatherDescription();
                        else if (weatherCurrentDescription != null)
                            setTextIfChanged(weatherCurrentDescription, "Wetter nicht verfügbar");
                        DiagLog.add("Wetter: Abruf fehlgeschlagen (" + errorText + ")");
                    }
                });
            });
        } catch (RejectedExecutionException stopped) { weatherRequestInFlight = false; }
    }

    private void maybeRefreshLocality() {
        if (!activityVisible || !mapConnectionOnline || localityRequestInFlight) return;
        Location location = currentWeatherLocation();
        if (location == null) return;
        boolean movedEnough = displayedLocality == null || distanceMeters(location.getLatitude(),
                location.getLongitude(), displayedLocality.latitude, displayedLocality.longitude)
                >= LOCALITY_LOOKUP_DISTANCE_METERS;
        if (!movedEnough) return;
        long elapsedNow = android.os.SystemClock.elapsedRealtime();
        if (lastLocalityAttemptElapsed > 0L
                && elapsedNow - lastLocalityAttemptElapsed < LOCALITY_LOOKUP_MIN_INTERVAL_MS) return;
        lastLocalityAttemptElapsed = elapsedNow;
        localityRequestInFlight = true;
        final double latitude = location.getLatitude();
        final double longitude = location.getLongitude();
        try {
            weatherLoader.execute(() -> {
                Locality locality = null;
                String failure = null;
                try {
                    locality = new LocalityClient().fetch(latitude, longitude);
                } catch (Exception error) {
                    failure = error.getClass().getSimpleName() + ": " + error.getMessage();
                }
                final Locality loaded = locality;
                final String errorText = failure;
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    localityRequestInFlight = false;
                    if (loaded != null) {
                        applyLocalityResult(loaded);
                    } else if (errorText != null) {
                        DiagLog.add("Wetter-Ort: Abfrage fehlgeschlagen (" + errorText + ")");
                    }
                });
            });
        } catch (RejectedExecutionException stopped) { localityRequestInFlight = false; }
    }

    /**
     * Übernimmt ein Nominatim-Ergebnis nur, wenn es entweder mit dem aktuell angezeigten Ort
     * übereinstimmt (dann wird nur der Anker-Punkt/Zeitstempel aufgefrischt) oder wenn derselbe
     * abweichende Name zweimal hintereinander gemeldet wurde (dann gilt der Wechsel als
     * bestätigt). Ein einzelner abweichender Treffer merkt sich nur den Kandidaten, ohne
     * displayedLocality (den Anker für die 250-m-Schwelle) zu verändern – dadurch wird nahe
     * einer Ortsgrenze weiterhin regelmäßig neu geprüft, bis sich das Ergebnis bestätigt.
     */
    private void applyLocalityResult(Locality loaded) {
        if (displayedLocality == null || Locality.sameName(displayedLocality, loaded)) {
            boolean changed = displayedLocality == null;
            displayedLocality = loaded;
            pendingLocality = null;
            LocalityStore.save(getApplicationContext(), loaded);
            if (!isFinishing() && !isDestroyed()) updateLocalityName(loaded);
            DiagLog.add("Wetter-Ort: " + loaded.name + (changed ? " (neu)" : " (bestätigt)"));
            if (changed) {
                weatherRefreshForNewLocality = true;
                maybeRefreshWeather();
            }
            return;
        }
        if (pendingLocality != null && Locality.sameName(pendingLocality, loaded)) {
            DiagLog.add("Wetter-Ort: " + loaded.name + " (bestätigt nach 2. Abfrage, vorher "
                    + displayedLocality.name + ")");
            displayedLocality = loaded;
            pendingLocality = null;
            LocalityStore.save(getApplicationContext(), loaded);
            if (!isFinishing() && !isDestroyed()) updateLocalityName(loaded);
            weatherRefreshForNewLocality = true;
            maybeRefreshWeather();
            return;
        }
        pendingLocality = loaded;
        DiagLog.add("Wetter-Ort: " + loaded.name + " abweichend von " + displayedLocality.name
                + " – warte auf Bestätigung");
    }

    private Location currentWeatherLocation() {
        Location map = germanyMap != null ? germanyMap.currentLocation() : null;
        Location fallback = fallbackGps == null ? null : fallbackGps.currentLocation();
        Location newest = newerLocation(map, fallback);
        if (newest == null) return null;
        long age = newest.getTime() <= 0L ? 0L : WeatherStore.wallTimeMs() - newest.getTime();
        return age >= -1_000L && age <= 5L * 60L * 1_000L ? newest : null;
    }

    private static Location newerLocation(Location first, Location second) {
        if (first == null) return second;
        if (second == null) return first;
        long firstElapsed = first.getElapsedRealtimeNanos();
        long secondElapsed = second.getElapsedRealtimeNanos();
        if (firstElapsed > 0L && secondElapsed > 0L) return secondElapsed > firstElapsed ? second : first;
        return second.getTime() > first.getTime() ? second : first;
    }

    private static float distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        float[] result = new float[1];
        Location.distanceBetween(lat1, lon1, lat2, lon2, result);
        return result[0];
    }

    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); return l; }
    private TextView label(String text, float size, int color, int style) {
        TextView v = new TextView(this); v.setText(text); v.setTextSize(size); v.setTextColor(color); v.setTypeface(Typeface.create("sans-serif", style)); v.setGravity(Gravity.CENTER_VERTICAL); return v;
    }
    /**
     * A weather pictogram (vector drawable) that scales itself to whatever box it ends up
     * in - FIT_CENTER keeps its aspect ratio and shrinks/grows the image, never the
     * surrounding text, and never clips. That replaces the old emoji-glyph TextViews, whose
     * fixed font size didn't always fit the weather panel's height once that height became
     * variable - the sun symbol in particular got cut
     * off at the bottom on some screens. The actual drawable is set later via setImageResource
     * in updateWeatherPanel()/updateLocalityName(), once real weather data is known.
     */
    private ImageView weatherIcon(int paddingDp) {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setAdjustViewBounds(true);
        v.setCropToPadding(false);
        // Multi-colour vector drawables must keep their own natural weather colours;
        // a global tint would turn sun, clouds and precipitation into one flat colour.
        v.setImageTintList(null);
        v.clearColorFilter();
        if (paddingDp > 0) v.setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp));
        return v;
    }

    private void setMetricState(TextView view, String text, boolean fresh, boolean hadData) {
        setTextIfChanged(view, hadData ? text : text.replace(" ALT", ""));
        setColorIfChanged(view, fresh ? GlassSkin.TEXT
                : hadData ? GlassSkin.WARNING : GlassSkin.MUTED);
        view.setContentDescription((fresh ? "Aktuell: " : hadData ? "Veraltet: " : "Keine Daten: ")
                + view.getText());
    }
    private LinearLayout.LayoutParams lp(int width, int height, float weight) { return new LinearLayout.LayoutParams(width, height, weight); }
    private GradientDrawable rounded(int fill, int radius, int stroke, int strokeWidth) {
        GradientDrawable d = new GradientDrawable(); d.setColor(fill); d.setCornerRadius(radius); if (strokeWidth > 0) d.setStroke(strokeWidth, stroke); return d;
    }
    /** Das Radio schaltet den Android-Nachtmodus mit dem Licht um; die Karte folgt sofort (Modus "Wie Radio"). */
    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (mapActivityStarted && !MapPreferences.COLOR_DAY.equals(MapPreferences.colorMode(this))
                && !MapPreferences.COLOR_NIGHT.equals(MapPreferences.colorMode(this))) {
            applyMapNightMode();
        }
    }

    private void applyMapNightMode() {
        Location location = latestMapLocation();
        boolean night = resolveMapNightMode(location);
        boolean changed = appliedMapNightMode == null || appliedMapNightMode != night;
        appliedMapNightMode = night;
        if (germanyMap != null) germanyMap.setNightMode(night);
        if (mapWeatherOverlay != null) mapWeatherOverlay.setNight(night);
        if (changed) {
            String configured = MapPreferences.colorMode(this);
            String source = MapPreferences.COLOR_AUTO.equals(configured)
                    ? (location == null ? "Sachsen-Fallback/Licht" : "GPS/Licht")
                    : MapPreferences.COLOR_RADIO.equals(configured) ? "Radio/Licht" : "Vorgabe";
            DiagLog.add("Kartenmodus: " + (night ? "Nacht" : "Tag") + " (" + source + ")");
        }
    }

    private boolean resolveMapNightMode(Location location) {
        String mode = MapPreferences.colorMode(this);
        if (MapPreferences.COLOR_DAY.equals(mode)) return false;
        if (MapPreferences.COLOR_NIGHT.equals(mode)) return true;
        if (MapPreferences.COLOR_RADIO.equals(mode)) return MapPreferences.radioNight(this);
        // Until the first GPS fix, a point in Saxony gives a sensible startup result.
        double latitude = location == null ? 51.2d : location.getLatitude();
        double longitude = location == null ? 13.6d : location.getLongitude();
        // Automatik: Nacht nach Sonnenstand ODER sobald das Radio-Licht an ist (Handschaltung bei dunklem Wetter).
        return SolarDaylight.isNight(new Date().getTime(), latitude, longitude)
                || MapPreferences.radioNight(this);
    }

    private Location latestMapLocation() {
        Location location = germanyMap != null ? germanyMap.currentLocation() : null;
        Location fallback = fallbackGps == null ? null : fallbackGps.currentLocation();
        if (newer(fallback, location)) location = fallback;
        if (location != null) return location;
        if (!LocationAccess.any(this)) return null;
        LocationManager manager = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (manager == null) return null;
        Location gps = LocationAccess.lastKnownGps(this, manager);
        Location network = LocationAccess.lastKnownNetwork(this, manager);
        return newer(gps, network) ? gps : network;
    }

    private static boolean newer(Location candidate, Location current) {
        if (candidate == null) return false;
        if (current == null) return true;
        long candidateElapsed = candidate.getElapsedRealtimeNanos();
        long currentElapsed = current.getElapsedRealtimeNanos();
        if (candidateElapsed > 0L && currentElapsed > 0L) return candidateElapsed > currentElapsed;
        return candidate.getTime() > current.getTime();
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private static boolean valid(double d) { return !Double.isNaN(d) && !Double.isInfinite(d); }
    private static void setTextIfChanged(TextView view, CharSequence value) {
        if (!android.text.TextUtils.equals(view.getText(), value)) view.setText(value);
    }
    private static void setColorIfChanged(TextView view, int color) {
        if (view.getCurrentTextColor() != color) view.setTextColor(color);
    }
    private void hideSystemUi() {
        View d = getWindow().getDecorView();
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = d.getWindowInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        DabUsb.requestIfNeeded(this);
        // Foreground fallback for head units that suppress automatic background service recreation.
        GermanyOfflineStore.autoResumePending(this);
        if (MbuxTheme.dabCoverStyle(this) != dabCoverBuilt && !isFinishing()) {
            DiagLog.add("Hauptseite neu: DAB-Kachel-Stil geändert");
            recreate();
            return;
        }
        hideSystemUi();
        if (wakeMapRebuildPending) {
            handler.removeCallbacks(rebuildMapAfterWake);
            handler.postDelayed(rebuildMapAfterWake, 2_000L);
        }
        doorFlFault = VehiclePreferences.doorFlFault(this);
        // Full Germany validation already happened when this Activity created its renderer.
        // onResume must stay cheap so returning from another app cannot stall the map UI.
        String germanySignature = GermanyOfflineStore.signature(this);
        if (!loadedGermanySignature.equals(germanySignature) && !isFinishing()) {
            DiagLog.add("Hauptseite neu: Deutschland-Offlinepaket geändert"); recreate(); return;
        }
        if (lightProbe == null) lightProbe = new LightProbe(this);
        lightProbe.start();
        mapActivityResumed = true;
        updateEveningDim();
        applyMapNightMode();
        updateMapConnection();
        if (germanyMap != null) germanyMap.applySavedZoom();
        if (germanyMap != null) germanyMap.applyHeadingMode();
        if (germanyMap != null) germanyMap.applyViewSettings();
        handler.removeCallbacks(startDabAutomatically);
        handler.postDelayed(startDabAutomatically, 800L);
        if (dabReturnPending && !dabScreenOff) {
            // A recreated Activity continues the DAB return watch of its predecessor.
            dabReturnGeneration++;
            handler.removeCallbacks(dabReturnCheck);
            handler.postDelayed(dabReturnCheck, 1000L);
        }
        mapUpdateResumedAt = android.os.SystemClock.elapsedRealtime();
        handler.removeCallbacks(mapUpdateWatch);
        handler.postDelayed(mapUpdateWatch, MapUpdateSchedule.SETTLE_MS);
    }
    @Override protected void onPause() {
        mapActivityResumed = false;
        applyFxState();
        if (lightProbe != null) lightProbe.stop();
        stopMapUpdateWatch();
        handler.removeCallbacks(startDabAutomatically);
        mapActivityResumed = false;
        if (germanyMap != null) germanyMap.pause();
        super.onPause();
    }

    private static boolean webRadioResumeChecked;

    @Override protected void onStart() {
        if (!webRadioResumeChecked) { webRadioResumeChecked = true; WebRadioService.resumeIfWanted(this); }
        super.onStart();
        MapFollowDiagnostics.event("Hauptseite onStart");
        mapActivityStarted = true;
        activityVisible = true;
        RangeTrackingService.ensureStarted(this);
        DabNotificationListener.requestReconnect(this);
        dabWatcher.start();
        if (!runtimeActive) {
            VendorRuntime.acquire(getApplicationContext());
            runtimeActive = true;
        }
        handler.removeCallbacks(tick);
        handler.post(tick);
        handler.removeCallbacks(refreshMapTheme);
        handler.post(refreshMapTheme);
        handler.removeCallbacks(refreshNetworkState);
        handler.post(refreshNetworkState);
        if (appCatalogDirty) scheduleAppRefresh();
        if (germanyMap != null) germanyMap.start();
        // GPS is stopped in onStop(). Re-attach the camera consumer and restart it right here
        // instead of waiting for the next periodic map-connection pass.
        if (fallbackGps != null && germanyMap != null) {
            fallbackGps.setRawConsumer(germanyMap::acceptAnalysisLocation);
            fallbackGps.setConsumer(this::acceptGermanyCameraPosition);
            fallbackGps.start();
        }
    }
    @Override protected void onStop() {
        MapFollowDiagnostics.event("Hauptseite onStop");
        mapActivityStarted = false;
        activityVisible = false;
        handler.removeCallbacks(tick);
        handler.removeCallbacks(refreshMapTheme);
        handler.removeCallbacks(refreshNetworkState);
        handler.removeCallbacks(refreshAppPages);
        dabWatcher.stop();
        if (runtimeActive) {
            VendorRuntime.release(getApplicationContext());
            runtimeActive = false;
        }
        if (germanyMap != null) germanyMap.stop();
        if (fallbackGps != null) fallbackGps.stop();
        super.onStop();
    }
    @Override public void onLowMemory() {
        super.onLowMemory();
        if (germanyMap != null) germanyMap.lowMemory();
    }
    @Override protected void onDestroy() {
        stopMapUpdateWatch();
        dabReturnGeneration++;
        handler.removeCallbacks(dabReturnCheck);
        dabReturnExecutor.shutdownNow();
        if (seatbeltBlink != null) seatbeltBlink.cancel();
        MapFollowDiagnostics.event("Hauptseite onDestroy");
        iconLoader.shutdownNow();
        weatherLoader.shutdownNow();
        fuelLoader.shutdownNow();
        if (dabWatcher != null) dabWatcher.stop();
        if (dabScreenReceiverRegistered) {
            unregisterReceiver(dabScreenReceiver);
            dabScreenReceiverRegistered = false;
        }
        if (germanyMap != null) {
            germanyMap.setLocationConsumer(null);
            germanyMap.setSpeedLimitConsumer(null);
            germanyMap.setSpeedCameraConsumer(null);
            germanyMap.setClosureWarningConsumer(null);
            germanyMap.setHeadingConsumer(null);
        }
        if (fallbackGps != null) fallbackGps.setConsumer(null);
        if (fallbackGps != null) fallbackGps.setRawConsumer(null);
        if (germanyRoadMatcher != null) germanyRoadMatcher.close();
        if (germanyMap != null) germanyMap.destroy();
        if (fallbackGps != null) fallbackGps.destroy();
        handler.removeCallbacksAndMessages(null);
        if (appCallbackRegistered && launcherApps != null) {
            try { launcherApps.unregisterCallback(appChanges); } catch (Throwable ignored) {}
        }
        appCallbackRegistered = false;
        if (runtimeActive) {
            VendorRuntime.release(getApplicationContext());
            runtimeActive = false;
        }
        super.onDestroy();
    }
}
