package de.ronny.pololauncher;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Road closures for Saxony (Baustelleninformationssystem Sachsen, CC BY 4.0): download, cache on disk and the
 * state the map reads. The ZIP is fetched at most every few hours; a failed fetch keeps the last good data and
 * writes the reason to the diagnostic log. Network work runs on its own thread, never on the UI thread.
 */
final class RoadClosureStore {
    static final String ZIP_URL = "https://www.list.smwa.sachsen.de/gdi/download/baustelleninfo/Baustelleninfo_Sachsen_geojson.zip";
    private static final String PREFS = "road_closures";
    private static final String FILE = "road_closures.geojson";
    private static final long REFRESH_OK_MS = 3L * 60L * 60L * 1000L;
    private static final long REFRESH_FAILED_MS = 20L * 60L * 1000L;
    private static final int MAX_ZIP_BYTES = 12 * 1024 * 1024;
    private static final int MAX_JSON_BYTES = 24 * 1024 * 1024;

    private static final String EMPTY = "{\"type\":\"FeatureCollection\",\"features\":[]}";
    private static final long REBUILD_MS = 60L * 60L * 1000L;

    // Everything below is written only by the worker thread and read by any thread.
    private static volatile List<RoadClosures.Item> items = Collections.emptyList();
    private static volatile String activeJson = EMPTY;
    private static volatile long activeJsonAtMs;
    private static volatile boolean loaded;
    private static volatile boolean busy;
    private static volatile long lastAttemptElapsed;
    private static volatile long retryAfterMs = REFRESH_OK_MS;
    private static volatile String lastError = "";
    /** Listener of the newest tick caller: the page may be rebuilt while a worker runs, the result must reach the new page. */
    private static volatile Listener currentListener;
    /** What the map reported last (style carries the overlay, bytes of GeoJSON in the map), for the diagnosis. */
    private static volatile String mapState = "Karte hat noch nichts gemeldet";

    interface Listener { void onClosuresChanged(); }

    private RoadClosureStore() {}

    static void reportMap(boolean overlayInStyle, int jsonChars) {
        mapState = overlayInStyle ? "in der Karte " + jsonChars / 1024 + " kB Sperrdaten" : "Karte ohne Sperrungs-Ebene";
    }

    /** Lines for the diagnosis page. */
    static String diagnosticLine(Context c) {
        SharedPreferences p = prefs(c);
        long fetched = p.getLong("fetched_at", 0L);
        String fetchedText = fetched <= 0L ? "nie" : "vor " + Math.max(0L, (WeatherStore.wallTimeMs() - fetched) / 60_000L) + " min";
        return "Sperrungen: " + (MapPreferences.closuresEnabled(c) ? "AN" : "AUS") + " | im Speicher " + items.size()
                + " | aktiv " + RoadClosures.countActive(items, WeatherStore.wallTimeMs(), true) + " | " + mapState
                + " | Abruf zuletzt " + fetchedText + (lastError.isEmpty() ? "" : " | Fehler: " + lastError);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static File file(Context c) { return new File(c.getApplicationContext().getFilesDir(), FILE); }

    /** Closures currently in memory (empty until the worker has read the cache). Never blocks. */
    static List<RoadClosures.Item> items() { return items; }

    /** GeoJSON of the closures in force (full and restrictions together, tagged by "k"). Never blocks. */
    static String featureCollection() { return activeJson; }

    static boolean hasData() { return !items.isEmpty(); }

    /** Closest closure in force at the point, or null. Full closures only when restrictions are off. */
    static RoadClosures.Item nearest(Context c, double lat, double lon, double maxMeters) {
        return RoadClosures.nearest(items, WeatherStore.wallTimeMs(), MapPreferences.closureRestrictions(c), lat, lon, maxMeters);
    }

    /** One line for the map menu: counts, data date and whether the last download failed. */
    static String statusText(Context c) {
        List<RoadClosures.Item> all = items;
        if (all.isEmpty())
            return lastError.isEmpty() ? "Noch keine Daten geladen (Internet nötig)." : "Noch keine Daten: " + lastError;
        long now = WeatherStore.wallTimeMs();
        int full = RoadClosures.countActive(all, now, false);
        int total = RoadClosures.countActive(all, now, true);
        StringBuilder s = new StringBuilder(String.format(Locale.GERMANY, "%d Vollsperrungen, %d Einschränkungen aktuell", full, total - full));
        long stamp = prefs(c).getLong("data_stamp", 0L);
        if (stamp > 0L) s.append(" · Datenstand ").append(formatTime(stamp));
        if (!lastError.isEmpty()) s.append(" · letzter Abruf fehlgeschlagen");
        return s.toString();
    }

    private static String formatTime(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY);
        f.setTimeZone(java.util.TimeZone.getTimeZone("Europe/Berlin"));
        return f.format(new java.util.Date(ms));
    }

    /**
     * Called regularly from the main page (cheap when nothing is due). A background thread then reads the
     * cache once, downloads new data when the old ones are a few hours old and refreshes the map GeoJSON
     * every hour (closures start and end). The listener runs on that thread after a change.
     */
    static void tick(Context context, Listener listener) {
        final Context c = context.getApplicationContext();
        if (listener != null) currentListener = listener;
        if (busy || !MapPreferences.closuresEnabled(c)) return;
        long nowWall = WeatherStore.wallTimeMs();
        long nowElapsed = android.os.SystemClock.elapsedRealtime();
        boolean downloadGate = lastAttemptElapsed == 0L || nowElapsed - lastAttemptElapsed >= retryAfterMs;
        boolean rebuildDue = loaded && !items.isEmpty() && Math.abs(nowWall - activeJsonAtMs) > REBUILD_MS;
        if (loaded && !downloadGate && !rebuildDue) return;
        busy = true;
        Thread t = new Thread(() -> {
            boolean changed = false;
            try {
                if (!loaded) changed |= loadCache(c);
                loaded = true;
                if (downloadGate) {
                    lastAttemptElapsed = android.os.SystemClock.elapsedRealtime();
                    long fetchedAt = prefs(c).getLong("fetched_at", 0L);
                    long age = WeatherStore.wallTimeMs() - fetchedAt;
                    if (!items.isEmpty() && fetchedAt > 0L && age >= 0L && age < REFRESH_OK_MS) {
                        retryAfterMs = Math.max(60_000L, REFRESH_OK_MS - age);   // fresh enough from an earlier session
                    } else {
                        try {
                            changed |= download(c);
                            lastError = "";
                            retryAfterMs = REFRESH_OK_MS;
                        } catch (Throwable e) {
                            lastError = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
                            retryAfterMs = REFRESH_FAILED_MS;
                            DiagLog.add("Sperrungen: Abruf fehlgeschlagen – " + lastError
                                    + (items.isEmpty() ? "" : " (alte Daten bleiben)"));
                        }
                    }
                }
                if (changed || (!items.isEmpty() && Math.abs(WeatherStore.wallTimeMs() - activeJsonAtMs) > REBUILD_MS)) {
                    rebuild();
                    changed = true;
                }
            } catch (Throwable e) {
                DiagLog.add("Sperrungen: Fehler " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " " + e.getMessage()));
            } finally {
                busy = false;
            }
            Listener target = currentListener;
            if (changed && target != null) target.onClosuresChanged();
        }, "road-closures");
        t.setDaemon(true);
        t.start();
    }

    private static void rebuild() {
        long now = WeatherStore.wallTimeMs();
        activeJson = RoadClosures.featureCollection(items, now, true);
        activeJsonAtMs = now;
    }

    private static boolean loadCache(Context c) {
        File f = file(c);
        if (!f.isFile()) return false;
        try {
            RoadClosures.Parsed parsed = RoadClosures.parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            items = parsed.items;
            DiagLog.add("Sperrungen: " + parsed.items.size() + " aus dem Zwischenspeicher gelesen");
            return !parsed.items.isEmpty();
        } catch (IOException | RuntimeException e) {
            DiagLog.add("Sperrungen: Zwischenspeicher unlesbar – " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " " + e.getMessage()));
            f.delete();
            return false;
        }
    }

    /** @return true when new data replaced the old ones. */
    private static boolean download(Context c) throws IOException {
        long t0 = android.os.SystemClock.elapsedRealtime();
        SharedPreferences p = prefs(c);
        HttpURLConnection connection = (HttpURLConnection) new URL(ZIP_URL).openConnection();
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(30_000);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "PoloLauncher/" + BuildConfig.VERSION_NAME);
        String lastModified = hasData() ? p.getString("last_modified", "") : "";
        if (!lastModified.isEmpty()) connection.setRequestProperty("If-Modified-Since", lastModified);
        try {
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_NOT_MODIFIED) {
                p.edit().putLong("fetched_at", WeatherStore.wallTimeMs()).apply();
                DiagLog.add("Sperrungen: Daten unverändert (HTTP 304)");
                return false;
            }
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("Server antwortet HTTP " + status);
            String newModified = connection.getHeaderField("Last-Modified");
            byte[] zip = readLimited(connection.getInputStream(), MAX_ZIP_BYTES, "ZIP zu groß");
            String json = closureJson(zip);
            RoadClosures.Parsed parsed = RoadClosures.parse(json);
            if (parsed.items.isEmpty()) throw new IOException("Datei enthält keine auswertbaren Sperrungen (" + parsed.features + " Einträge)");
            File target = file(c);
            File tmp = new File(target.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(json.getBytes(StandardCharsets.UTF_8)); }
            if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) throw new IOException("Datei nicht speicherbar"); }
            items = parsed.items;
            p.edit().putLong("fetched_at", WeatherStore.wallTimeMs()).putLong("data_stamp", parsed.stampMs)
                    .putString("last_modified", newModified == null ? "" : newModified).putInt("count", parsed.items.size()).apply();
            DiagLog.add("Sperrungen: " + parsed.items.size() + " geladen (" + parsed.features + " Einträge, "
                    + parsed.skipped + " übersprungen, ZIP " + zip.length / 1024 + " kB, Datenstand "
                    + (parsed.stampMs > 0L ? formatTime(parsed.stampMs) : "unbekannt") + ") in "
                    + (android.os.SystemClock.elapsedRealtime() - t0) + " ms");
            return true;
        } finally {
            connection.disconnect();
        }
    }

    /** Picks the closures file (name contains "Sperrungen", not the detours) out of the ZIP. */
    static String closureJson(byte[] zip) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null;) {
                String name = e.getName().toLowerCase(Locale.ROOT);
                if (e.isDirectory() || !name.endsWith(".geojson") || !name.contains("sperrung")) continue;
                return new String(readLimited(in, MAX_JSON_BYTES, "Sperrungsdatei zu groß"), StandardCharsets.UTF_8);
            }
        }
        throw new IOException("ZIP enthält keine Sperrungsdatei");
    }

    private static byte[] readLimited(InputStream in, int limit, String message) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(256 * 1024);
        byte[] buf = new byte[32 * 1024];
        int total = 0;
        for (int n; (n = in.read(buf)) > 0;) {
            total += n;
            if (total > limit) throw new IOException(message);
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
