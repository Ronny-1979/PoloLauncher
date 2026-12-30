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

    private LogoCache() {}

    static Bitmap peek(WebStation station) {
        return station == null ? null : MEMORY.get(station.id);
    }

    /** Delivers the logo on the UI thread; never called if there is none. */
    static void load(Context context, WebStation station, Callback callback) {
        if (station == null || station.favicon.isEmpty()) return;
        Bitmap cached = MEMORY.get(station.id);
        if (cached != null) { callback.onLogo(cached); return; }
        File dir = new File(context.getCacheDir(), "radio_logos");
        File file = new File(dir, station.id.replaceAll("[^A-Za-z0-9_-]", "_") + ".png");
        try {
            POOL.execute(() -> {
                Bitmap bitmap = null;
                try {
                    if (file.isFile()) bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
                    if (bitmap == null) {
                        bitmap = download(station.favicon);
                        if (bitmap != null) {
                            dir.mkdirs();
                            try (FileOutputStream out = new FileOutputStream(file)) { bitmap.compress(Bitmap.CompressFormat.PNG, 90, out); }
                        }
                    }
                } catch (Throwable ignored) { bitmap = null; }
                final Bitmap result = bitmap;
                if (result == null) return;
                MEMORY.put(station.id, result);
                MAIN.post(() -> callback.onLogo(result));
            });
        } catch (Throwable stopped) {
            DiagLog.add("Webradio: Logo nicht geladen (" + stopped.getClass().getSimpleName() + ")");
        }
    }

    private static Bitmap download(String address) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(6_000);
        c.setReadTimeout(8_000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "PoloLauncher/" + BuildConfig.VERSION_NAME);
        try {
            if (c.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            byte[] data;
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream(16_384)) {
                byte[] buffer = new byte[8_192];
                int total = 0;
                for (int n; (n = in.read(buffer)) >= 0;) {
                    total += n;
                    if (total > MAX_DOWNLOAD) return null;
                    out.write(buffer, 0, n);
                }
                data = out.toByteArray();
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = Math.max(1, Math.min(bounds.outWidth, bounds.outHeight) / (SIZE * 2));
            Bitmap raw = BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (raw == null) return null;
            float scale = Math.min(1f, (float) SIZE / Math.max(raw.getWidth(), raw.getHeight()));
            if (scale >= 1f) return raw;
            return Bitmap.createScaledBitmap(raw, Math.max(1, Math.round(raw.getWidth() * scale)),
                    Math.max(1, Math.round(raw.getHeight() * scale)), true);
        } finally {
            c.disconnect();
        }
    }
}
