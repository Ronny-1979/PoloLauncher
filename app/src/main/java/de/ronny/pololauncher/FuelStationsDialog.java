package de.ronny.pololauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.TimeZone;

/** Popup with all petrol stations: current E10 price and yesterday's lowest price with its time. */
final class FuelStationsDialog {
    private FuelStationsDialog() {}

    static void show(Activity a) {
        final float d = a.getResources().getDisplayMetrics().density;
        final TimeZone zone = TimeZone.getDefault();
        final long now = WeatherStore.wallTimeMs();
        final AlertDialog dialog = GlassSkin.dialog(a).create();

        LinearLayout shell = new LinearLayout(a);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(px(d, 18), px(d, 14), px(d, 18), px(d, 14));
        shell.setBackground(GlassSkin.panel(a, false));

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(a, "Tankstellen · E10", 19, GlassSkin.TEXT, Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = text(a, "SCHLIESSEN", 13, GlassSkin.TEXT, Typeface.BOLD);
        close.setGravity(Gravity.CENTER);
        close.setPadding(px(d, 16), px(d, 8), px(d, 16), px(d, 8));
        close.setBackground(GlassSkin.chip(a));
        close.setOnClickListener(v -> dialog.dismiss());
        head.addView(close, new LinearLayout.LayoutParams(-2, px(d, 38)));
        shell.addView(head, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout cols = new LinearLayout(a);
        cols.setPadding(px(d, 10), px(d, 8), px(d, 10), px(d, 2));
        cols.addView(new View(a), new LinearLayout.LayoutParams(px(d, 44), 1));
        cols.addView(text(a, "Station", 12, GlassSkin.MUTED, Typeface.NORMAL), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView nowHead = text(a, "Jetzt", 12, GlassSkin.MUTED, Typeface.NORMAL);
        nowHead.setGravity(Gravity.RIGHT);
        cols.addView(nowHead, new LinearLayout.LayoutParams(px(d, 90), -2));
        TextView lowHead = text(a, "Vortag niedrigster", 12, GlassSkin.MUTED, Typeface.NORMAL);
        lowHead.setGravity(Gravity.RIGHT);
        cols.addView(lowHead, new LinearLayout.LayoutParams(px(d, 150), -2));
        shell.addView(cols, new LinearLayout.LayoutParams(-1, -2));

        int cheapest = -1;
        double best = Double.MAX_VALUE;
        int n = FuelPriceLogic.ALL_NAMES.length;
        for (int i = 0; i < n; i++) {
            double p = FuelPriceStore.price(a, i);
            if (FuelPriceLogic.hasPrice(p) && FuelPriceStore.open(a, i) && p < best) { best = p; cheapest = i; }
        }

        for (int i = 0; i < n; i++) {
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(px(d, 10), px(d, 7), px(d, 10), px(d, 7));
            row.setBackground(GlassSkin.chip(a));

            TextView badge = text(a, FuelPriceLogic.ALL_SHORT[i], 12, GlassSkin.TEXT, Typeface.BOLD);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(MbuxTheme.tile(a, 8));
            row.addView(badge, new LinearLayout.LayoutParams(px(d, 36), px(d, 36)));

            LinearLayout name = new LinearLayout(a);
            name.setOrientation(LinearLayout.VERTICAL);
            name.setPadding(px(d, 10), 0, 0, 0);
            name.addView(text(a, FuelPriceLogic.ALL_NAMES[i], 15, GlassSkin.TEXT, Typeface.BOLD));
            double price = FuelPriceStore.price(a, i);
            boolean hasPrice = FuelPriceLogic.hasPrice(price);
            boolean open = FuelPriceStore.open(a, i);
            boolean fetched = FuelPriceStore.fetchedAt(a, i) > 0L;
            String state = !fetched ? "noch keine Daten" : (hasPrice && open ? "geöffnet" : "geschlossen");
            name.addView(text(a, FuelPriceLogic.ALL_PLACES[i] + " · " + state, 11, GlassSkin.MUTED, Typeface.NORMAL));
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView current = text(a, hasPrice && open ? FuelPriceLogic.price(price) : "--", 17,
                    i == cheapest ? GlassSkin.GREEN : (hasPrice && open ? GlassSkin.TEXT : GlassSkin.MUTED), Typeface.BOLD);
            current.setGravity(Gravity.RIGHT);
            row.addView(current, new LinearLayout.LayoutParams(px(d, 90), -2));

            LinearLayout low = new LinearLayout(a);
            low.setOrientation(LinearLayout.VERTICAL);
            low.setGravity(Gravity.RIGHT);
            FuelHistory.Low l = FuelHistory.yesterdayLow(FuelPriceStore.history(a, i), now, zone);
            TextView lowPrice = text(a, l == null ? "--" : FuelPriceLogic.price(l.price), 14,
                    l == null ? GlassSkin.MUTED : GlassSkin.GREEN, Typeface.BOLD);
            lowPrice.setGravity(Gravity.RIGHT);
            low.addView(lowPrice);
            if (l != null) {
                TextView at = text(a, "gestern " + FuelHistory.clock(l.timeMs, zone), 11, GlassSkin.MUTED, Typeface.NORMAL);
                at.setGravity(Gravity.RIGHT);
                low.addView(at);
            }
            row.addView(low, new LinearLayout.LayoutParams(px(d, 150), -2));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = px(d, 6);
            shell.addView(row, lp);
        }

        TextView note = text(a, "Preise: Tankerkönig / MTS-K (CC BY 4.0)",
                11, GlassSkin.MUTED, Typeface.NORMAL);
        note.setPadding(px(d, 4), px(d, 10), px(d, 4), 0);
        shell.addView(note, new LinearLayout.LayoutParams(-1, -2));

        dialog.setView(shell);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            window.setLayout(px(d, 560), -2);
        }
    }

    private static TextView text(Activity a, String value, float sp, int color, int style) {
        TextView t = new TextView(a);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT, style);
        t.setSingleLine(true);
        return t;
    }

    private static int px(float density, int dp) { return Math.round(dp * density); }
}
