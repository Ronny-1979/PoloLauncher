package de.ronny.pololauncher;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Auswahl der Offline-Karten: Länder antippen, dann die Regionen (z. B. Bundesländer) ein- oder abwählen. */
public final class RegionPickerActivity extends Activity {
    private static final long UNAVAILABLE = -1L;
    private static final long UNKNOWN = -2L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService probes = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "region-size-probe");
        t.setDaemon(true);
        return t;
    });
    private final Set<String> chosen = new LinkedHashSet<>();
    private final List<String> initial = new ArrayList<>();
    private final Set<String> expanded = new HashSet<>();
    private final Map<String, Long> sizes = new HashMap<>();
    private final Set<String> probing = new HashSet<>();
    private LinearLayout list;
    private TextView summary;
    private TextView probeInfo;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        initial.addAll(GermanyOfflineStore.selectedKeys(this));
        chosen.addAll(initial);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(GlassSkin.background(this));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(25), dp(18), dp(25), dp(24));
        scroll.addView(root);

        root.addView(text("KARTEN AUSWÄHLEN", 25, GlassSkin.TEXT, Typeface.BOLD));
        TextView hint = text("Land antippen, dann die Regionen wählen. Es wird nur geladen, was du wählst. "
                + "Wähle auch die Nachbarregionen deiner Strecken, sonst ist die Karte dort leer.", 14,
                GlassSkin.MUTED, Typeface.NORMAL);
        hint.setPadding(0, dp(4), 0, dp(8));
        root.addView(hint);

        probeInfo = text("", 14, GlassSkin.ACCENT, Typeface.NORMAL);
        probeInfo.setPadding(0, 0, 0, dp(4));
        root.addView(probeInfo);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list, new LinearLayout.LayoutParams(-1, -2));

        summary = text("", 15, GlassSkin.ACCENT, Typeface.BOLD);
        summary.setPadding(0, dp(12), 0, dp(4));
        root.addView(summary);
        addButton(root, "Übernehmen", this::apply);
        addButton(root, "Zurück", this::finish);
        setContentView(scroll);
        render();
        for (int i = 0; i < RegionCatalog.size(); i++) probe(RegionCatalog.at(i));
    }

    @Override protected void onDestroy() {
        probes.shutdownNow();
        super.onDestroy();
    }

    private void render() {
        list.removeAllViews();
        int pending = RegionCatalog.size() - sizes.size();
        boolean anyUnknown = false;
        for (Long v : sizes.values()) if (v != null && v == UNKNOWN) anyUnknown = true;
        boolean anyVisible = false;
        for (String country : RegionCatalog.COUNTRIES) {
            List<RegionCatalog.Entry> entries = new ArrayList<>();
            // Regions without a map file on the server (and not yet checked ones) are not shown at all.
            for (RegionCatalog.Entry e : RegionCatalog.ofCountry(country)) if (visible(e)) entries.add(e);
            if (entries.isEmpty()) continue;
            anyVisible = true;
            if (entries.size() == 1 && RegionCatalog.singleRegion(country)) {
                addRegionRow(entries.get(0), 0);
                continue;
            }
            int picked = 0;
            for (RegionCatalog.Entry e : entries) if (chosen.contains(e.key)) picked++;
            boolean open = expanded.contains(country);
            TextView header = text((open ? "▾  " : "▸  ") + country + "   ·   " + picked + " von "
                    + entries.size() + " gewählt", 17, picked > 0 ? GlassSkin.GREEN : GlassSkin.TEXT, Typeface.BOLD);
            header.setPadding(dp(14), 0, dp(14), 0);
            header.setBackground(GlassSkin.touch(this, false));
            header.setOnClickListener(v -> {
                if (!expanded.remove(country)) expanded.add(country);
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(54));
            lp.topMargin = dp(8);
            list.addView(header, lp);
            if (!open) continue;
            LinearLayout bar = new LinearLayout(this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            TextView all = smallButton("Alle wählen", () -> {
                for (RegionCatalog.Entry e : entries) chosen.add(e.key);
                render();
            });
            TextView none = smallButton("Keine", () -> {
                for (RegionCatalog.Entry e : entries) chosen.remove(e.key);
                render();
            });
            bar.addView(all, new LinearLayout.LayoutParams(0, dp(44), 1f));
            bar.addView(none, new LinearLayout.LayoutParams(0, dp(44), 1f));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
            blp.topMargin = dp(4);
            list.addView(bar, blp);
            for (RegionCatalog.Entry e : entries) addRegionRow(e, 20);
        }
        if (pending > 0) probeInfo.setText("Prüfe, welche Karten verfügbar sind …");
        else if (!anyVisible) probeInfo.setText("Keine Karten gefunden – bitte die Internetverbindung prüfen und die Seite neu öffnen.");
        else if (anyUnknown) probeInfo.setText("Ohne Internet: Größe und Verfügbarkeit konnten nicht geprüft werden.");
        else probeInfo.setText("");
        updateSummary();
    }

    private void addRegionRow(RegionCatalog.Entry e, int indentDp) {
        boolean on = chosen.contains(e.key);
        Long size = sizes.get(e.key);
        String sizeText = size == null || size <= 0L ? "" : "Karte " + GermanyOfflineStore.humanBytes(size);
        TextView row = text((on ? "✓  " : "○  ") + e.name + (sizeText.isEmpty() ? "" : "   ·   " + sizeText),
                16, on ? GlassSkin.GREEN : GlassSkin.TEXT, on ? Typeface.BOLD : Typeface.NORMAL);
        row.setPadding(dp(14 + indentDp), 0, dp(14), 0);
        row.setBackground(GlassSkin.touch(this, on));
        row.setOnClickListener(v -> {
            if (!chosen.remove(e.key)) chosen.add(e.key);
            render();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(50));
        lp.topMargin = dp(5);
        list.addView(row, lp);
    }

    /** Shown once the server confirmed a map file (or the check was impossible); installed regions always. */
    private boolean visible(RegionCatalog.Entry e) {
        if (initial.contains(e.key)) return true;
        Long size = sizes.get(e.key);
        return size != null && size != UNAVAILABLE;
    }

    /** Size and existence of the map file on the server, asked once per region in the background. */
    private void probe(RegionCatalog.Entry e) {
        if (sizes.containsKey(e.key) || !probing.add(e.key)) return;
        probes.execute(() -> {
            long result = UNKNOWN;
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(e.mapUrl()).openConnection();
                c.setRequestMethod("HEAD");
                c.setConnectTimeout(8_000);
                c.setReadTimeout(8_000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "PoloLauncher/" + BuildConfig.VERSION_NAME + " (region list)");
                int code = c.getResponseCode();
                if (code == 404 || code == 403 || code == 410) result = UNAVAILABLE;
                else if (code >= 200 && code < 300) {
                    long length = c.getContentLengthLong();
                    result = length > 0L ? length : UNKNOWN;
                }
            } catch (Throwable ignored) {
                result = UNKNOWN;
            } finally {
                if (c != null) c.disconnect();
            }
            final long value = result;
            handler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                sizes.put(e.key, value);
                render();
            });
        });
    }

    private void updateSummary() {
        long bytes = 0L;
        boolean partial = false;
        for (String key : chosen) {
            Long size = sizes.get(key);
            if (size != null && size > 0L) bytes += size; else partial = true;
        }
        long free = GermanyOfflineStore.freeBytes(this);
        summary.setText("Gewählt: " + chosen.size() + " Regionen"
                + (bytes > 0L ? " · Karten ca. " + GermanyOfflineStore.humanBytes(bytes) + (partial ? "+" : "") : "")
                + (free >= 0L ? " · frei: " + GermanyOfflineStore.humanBytes(free) : "")
                + "\nDazu kommen die Tempolimit- und Blitzer-Daten, die zusätzlich Platz brauchen.");
    }

    private void apply() {
        if (chosen.equals(new HashSet<>(initial))) {
            Toast.makeText(this, "Keine Änderung", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        List<String> removed = new ArrayList<>();
        int added = 0;
        for (String key : initial) if (!chosen.contains(key)) removed.add(GermanyOfflineStore.regionName(key));
        for (String key : chosen) if (!initial.contains(key)) added++;
        StringBuilder message = new StringBuilder();
        if (added > 0) message.append(added).append(" neue Region(en) werden im Hintergrund geladen.");
        if (!removed.isEmpty()) {
            if (message.length() > 0) message.append("\n\n");
            message.append("Gelöscht werden: ").append(String.join(", ", removed)).append(".");
        }
        GlassSkin.dialog(this)
                .setTitle("Auswahl übernehmen?")
                .setMessage(message.toString())
                .setNegativeButton("Abbrechen", null)
                .setPositiveButton("Übernehmen", (dialog, which) -> {
                    String result = GermanyOfflineStore.applySelection(this, chosen);
                    DiagLog.add("Kartenauswahl: " + chosen.size() + " Regionen · " + result);
                    Toast.makeText(this, result, Toast.LENGTH_LONG).show();
                    finish();
                }).show();
    }

    private TextView smallButton(String title, Runnable action) {
        TextView b = text(title, 15, GlassSkin.ACCENT, Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setBackground(GlassSkin.touch(this, false));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private TextView addButton(LinearLayout root, String title, Runnable action) {
        TextView button = text(title, 17, GlassSkin.TEXT, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setBackground(GlassSkin.touch(this, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(52));
        lp.topMargin = dp(9);
        root.addView(button, lp);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private TextView text(String value, float size, int color, int style) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(Typeface.create("sans-serif", style));
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
