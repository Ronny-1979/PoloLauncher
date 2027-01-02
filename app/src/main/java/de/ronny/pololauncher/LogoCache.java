package de.ronny.pololauncher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Station logos: memory + disk cache (128 px), download of the favicon in the background. */
final class LogoCache {
    interface Callback { void onLogo(Bitmap bitmap); }

    private static final int SIZE = 128;
    private static final int MAX_DOWNLOAD = 400 * 1024;
    private static final LruCache<String, Bitmap> MEMORY = new LruCache<>(80);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** A logo that could not be fetched is not asked for again right away (the tile asks every 500 ms); one request per station at a time. */
    private static final long FAIL_RETRY_MS = 5L * 60 * 1000;
    private static final java.util.Map<String, java.util.List<Callback>> PENDING = new java.util.HashMap<>();
    private static final java.util.Map<String, Long> FAILED_AT = new java.util.HashMap<>();

    private LogoCache() {}

    private static File customFile(Context context, WebStation station) {
        return new File(new File(context.getFilesDir(), "radio_logos_custom"), station.id.replaceAll("[^A-Za-z0-9_-]", "_") + ".png");
    }

    static boolean hasCustom(Context context, WebStation station) {
        return station != null && customFile(context, station).isFile();
    }

    /** Own logo chosen from the gallery: decoded, scaled to 128 px and stored permanently. Not for the UI thread. */
    static boolean setCustom(Context context, WebStation station, android.net.Uri uri) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, bounds); }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = Math.max(1, Math.max(bounds.outWidth, bounds.outHeight) / (SIZE * 2));
            Bitmap raw;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) { raw = BitmapFactory.decodeStream(in, null, options); }
            if (raw == null) return false;
            float scale = Math.min(1f, (float) SIZE / Math.max(raw.getWidth(), raw.getHeight()));
            Bitmap logo = scale >= 1f ? raw : Bitmap.createScaledBitmap(raw, Math.max(1, Math.round(raw.getWidth() * scale)),
                    Math.max(1, Math.round(raw.getHeight() * scale)), true);
            File file = customFile(context, station);
            file.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(file)) { logo.compress(Bitmap.CompressFormat.PNG, 95, out); }
            MEMORY.put(station.id, logo);
            synchronized (PENDING) { FAILED_AT.remove(station.id); }
            return true;
        } catch (Throwable error) {
            DiagLog.add("Webradio: eigenes Logo nicht übernommen (" + error.getClass().getSimpleName() + ")");
            return false;
        }
    }

    /** Picture that is currently shown (e.g. a DAB slideshow image) kept as the station's own logo. Not for the UI thread. */
    static boolean setCustomBitmap(Context context, WebStation station, Bitmap raw) {
        try {
            if (raw == null || raw.isRecycled() || raw.getWidth() <= 0 || raw.getHeight() <= 0) return false;
            float scale = Math.min(1f, (float) SIZE / Math.max(raw.getWidth(), raw.getHeight()));
            Bitmap logo = scale >= 1f ? raw : Bitmap.createScaledBitmap(raw, Math.max(1, Math.round(raw.getWidth() * scale)),
                    Math.max(1, Math.round(raw.getHeight() * scale)), true);
            File file = customFile(context, station);
            file.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(file)) { logo.compress(Bitmap.CompressFormat.PNG, 95, out); }
            MEMORY.put(station.id, logo);
            synchronized (PENDING) { FAILED_AT.remove(station.id); }
            return true;
        } catch (Throwable error) {
            DiagLog.add("Webradio: Logo nicht gespeichert (" + error.getClass().getSimpleName() + ")");
            return false;
        }
    }

    static void removeCustom(Context context, WebStation station) {
        customFile(context, station).delete();
        MEMORY.remove(station.id);
    }

    static Bitmap peek(WebStation station) {
        return station == null ? null : MEMORY.get(station.id);
    }

    /** Delivers the logo on the UI thread; never called if there is none. */
    static void load(Context context, WebStation station, Callback callback) {
        if (station == null) return;
        Bitmap cached = MEMORY.get(station.id);
        if (cached != null) { callback.onLogo(cached); return; }
        File dir = new File(context.getCacheDir(), "radio_logos");
        File file = new File(dir, station.id.replaceAll("[^A-Za-z0-9_-]", "_") + ".png");
        File kept = keptFile(context, station);
        synchronized (PENDING) {
            Long failed = FAILED_AT.get(station.id);
            if (failed != null && android.os.SystemClock.elapsedRealtime() - failed < FAIL_RETRY_MS && !hasCustom(context, station)) return;
            java.util.List<Callback> waiting = PENDING.get(station.id);
            if (waiting != null) { waiting.add(callback); return; }
            waiting = new java.util.ArrayList<>();
            waiting.add(callback);
            PENDING.put(station.id, waiting);
        }
        try {
            POOL.execute(() -> {
                Bitmap bitmap = null;
                final String[] from = {""};
                try {
                    File custom = customFile(context, station);
                    if (custom.isFile()) bitmap = BitmapFactory.decodeFile(custom.getAbsolutePath());
                    if (bitmap == null && !station.isDab() && kept.isFile()) bitmap = BitmapFactory.decodeFile(kept.getAbsolutePath());
                    if (bitmap == null && file.isFile()) bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
                    if (bitmap == null) {
                        if (station.isDab()) {
                            bitmap = dabLogo(dir, station);
                        } else if (!station.favicon.isEmpty()) {
                            try { bitmap = download(station.favicon); if (bitmap != null) from[0] = "Radio Browser"; }
                            catch (Throwable error) {
                                DiagLog.add("Webradio: Logo " + station.name + " nicht geladen (" + error.getClass().getSimpleName() + ": " + error.getMessage() + ")");
                            }
                        }
                        if (bitmap == null && !station.isDab()) { bitmap = atlasLogo(station); if (bitmap != null) from[0] = "Logo-Sammlung"; }
                        if (bitmap == null && !station.isDab()) { bitmap = fallbackIcon(station); if (bitmap != null) from[0] = "Webseiten-Icon"; }
                        if (!station.isDab()) {
                            DiagLog.add("Webradio: Logo " + station.name + ": " + (bitmap != null ? "Quelle " + from[0]
                                    : "keins gefunden (Radio Browser: " + (station.favicon.isEmpty() ? "kein Eintrag" : "nicht ladbar")
                                    + ", Sammlung: " + (LogoSources.hasAtlasEntry(station.id) ? "nicht vorhanden" : "keine ID") + ")"));
                        }
                        if (bitmap != null) {
                            File target = station.isDab() ? file : kept;
                            target.getParentFile().mkdirs();
                            try (FileOutputStream out = new FileOutputStream(target)) { bitmap.compress(Bitmap.CompressFormat.PNG, 90, out); }
                        }
                    }
                } catch (Throwable error) {
                    bitmap = null;
                    DiagLog.add("Webradio: Logo " + station.name + " nicht geladen (" + error.getClass().getSimpleName() + ": " + error.getMessage() + ")");
                }
                final Bitmap result = bitmap;
                final java.util.List<Callback> done;
                synchronized (PENDING) {
                    done = PENDING.remove(station.id);
                    if (result == null) FAILED_AT.put(station.id, android.os.SystemClock.elapsedRealtime());
                    else FAILED_AT.remove(station.id);
                }
                if (result == null) return;
                MEMORY.put(station.id, result);
                if (done != null) for (Callback c : done) MAIN.post(() -> c.onLogo(result));
            });
        } catch (Throwable stopped) {
            synchronized (PENDING) { PENDING.remove(station.id); }
            DiagLog.add("Webradio: Logo nicht geladen (" + stopped.getClass().getSimpleName() + ")");
        }
    }

    /** Logos found online are kept permanently (not in the cache folder the system may clear). */
    private static File keptFile(Context context, WebStation station) {
        return new File(new File(context.getFilesDir(), "radio_logos_auto"), station.id.replaceAll("[^A-Za-z0-9_-]", "_") + ".png");
    }

    /** Free logo collection (Broadcast Atlas) by Radio Browser id; tried when the directory has no usable logo. */
    private static Bitmap atlasLogo(WebStation station) {
        for (String address : LogoSources.atlasUrls(station.id)) {
            try {
                Bitmap logo = download(address);
                if (logo != null && Math.max(logo.getWidth(), logo.getHeight()) >= 24) return logo;
            } catch (Throwable notThere) {
                /* next extension / next source */
            }
        }
        return null;
    }

    private static final long NO_LOGO_RETRY_MS = 3L * 24 * 60 * 60 * 1000;

    /**
     * Logo of a DAB+ station: looks the name up in the web radio directory and takes the logo of the matching entry.
     * Without a match the lookup is not repeated for three days; without internet it is simply tried again later.
     */
    private static Bitmap dabLogo(File dir, WebStation station) {
        File none = new File(dir, station.id.replaceAll("[^A-Za-z0-9_-]", "_") + ".none");
        if (none.isFile() && System.currentTimeMillis() - none.lastModified() < NO_LOGO_RETRY_MS) return null;
        try {
            RadioBrowserClient client = new RadioBrowserClient();
            WebStation match = DabLogoMatch.best(station.name, client.search(station.name, true));
            if (match == null) match = DabLogoMatch.best(station.name, client.search(station.name, false));
            if (match != null) {
                try {
                    Bitmap logo = download(match.favicon);
                    if (logo != null) return logo;
                } catch (Throwable error) {
                    DiagLog.add("DAB: Logo " + station.name + " nicht geladen (" + error.getClass().getSimpleName() + ")");
                    return null;
                }
            }
            dir.mkdirs();
            try { none.createNewFile(); none.setLastModified(System.currentTimeMillis()); } catch (java.io.IOException ignored) { /* retry next time */ }
        } catch (java.io.IOException offline) {
            /* no internet right now */
        }
        return null;
    }

    /** Site icon of the stream's domain (e.g. sunshine-live.de) when the directory has no usable logo; tiny default icons are rejected. */
    private static Bitmap fallbackIcon(WebStation station) {
        try {
            String host = new URL(station.url).getHost();
            if (host == null || host.isEmpty() || host.matches("[0-9.:]+")) return null;
            String[] labels = host.split("\\.");
            String domain = labels.length > 2 ? labels[labels.length - 2] + "." + labels[labels.length - 1] : host;
            Bitmap icon = download("https://www.google.com/s2/favicons?domain=" + domain + "&sz=128");
            return icon != null && Math.max(icon.getWidth(), icon.getHeight()) >= 32 ? icon : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static HttpURLConnection open(String address) throws Exception {
        String current = address;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setConnectTimeout(6_000);
            c.setReadTimeout(8_000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) PoloLauncher/" + BuildConfig.VERSION_NAME);
            c.setRequestProperty("Accept", "image/*,*/*;q=0.5");
            int status = c.getResponseCode();
            if (status >= 300 && status < 400) {
                String location = c.getHeaderField("Location");
                c.disconnect();
                if (location == null) throw new java.io.IOException("Weiterleitung ohne Ziel");
                current = new URL(new URL(current), location).toString();
                continue;
            }
            if (status != HttpURLConnection.HTTP_OK) { c.disconnect(); throw new java.io.IOException("HTTP " + status); }
            return c;
        }
        throw new java.io.IOException("zu viele Weiterleitungen");
    }

    private static Bitmap download(String address) throws Exception {
        HttpURLConnection c = open(address);
        try {
            byte[] data;
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream(16_384)) {
                byte[] buffer = new byte[8_192];
                int total = 0;
                for (int n; (n = in.read(buffer)) >= 0;) {
                    total += n;
                    if (total > MAX_DOWNLOAD) throw new java.io.IOException("Bild zu groß");
                    out.write(buffer, 0, n);
                }
                data = out.toByteArray();
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new java.io.IOException("Bildformat nicht lesbar");
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = Math.max(1, Math.min(bounds.outWidth, bounds.outHeight) / (SIZE * 2));
            Bitmap raw = BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (raw == null) throw new java.io.IOException("Bildformat nicht lesbar");
            float scale = Math.min(1f, (float) SIZE / Math.max(raw.getWidth(), raw.getHeight()));
            if (scale >= 1f) return raw;
            return Bitmap.createScaledBitmap(raw, Math.max(1, Math.round(raw.getWidth() * scale)),
                    Math.max(1, Math.round(raw.getHeight() * scale)), true);
        } finally {
            c.disconnect();
        }
    }
}
