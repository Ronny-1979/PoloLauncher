package de.ronny.pololauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Large weather card: same animated background as the small tile, current weather and the next days. */
final class WeatherDialog {
    private static final int SOFT = 0xffe6eefc;

    private WeatherDialog() {}

    static void show(Activity a, WeatherForecast forecast, String place, View source) {
        final float d = a.getResources().getDisplayMetrics().density;
        final PopupDialog dialog = new PopupDialog(a);
        WeatherForecast.IconKind kind = WeatherForecast.iconKind(forecast.currentCode, forecast.daylight);

        FrameLayout frame = new FrameLayout(a);
        frame.setBackground(MbuxTheme.card(a, 28));
        frame.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        frame.setClipToOutline(true);
        final WeatherBackgroundView background = new WeatherBackgroundView(a);
        background.setKind(kind, forecast.daylight);
        background.setRunning(true);
        frame.addView(background, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(px(d, 20), px(d, 14), px(d, 20), px(d, 14));

        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(a, place == null || place.isEmpty() ? "Wetter" : place, 17, MbuxTheme.TEXT, Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        content.addView(top, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout now = new LinearLayout(a);
        now.setGravity(Gravity.CENTER_VERTICAL);
        now.setPadding(0, px(d, 6), 0, px(d, 8));
        ImageView icon = new ImageView(a);
        icon.setImageResource(MainActivity.weatherDrawable(kind));
        now.addView(icon, new LinearLayout.LayoutParams(px(d, 58), px(d, 58)));
        TextView temp = text(a, WeatherForecast.degrees(forecast.currentC, 0) + " °C", 44, MbuxTheme.TEXT, Typeface.BOLD);
        temp.setPadding(px(d, 12), 0, px(d, 22), 0);
        now.addView(temp, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout side = new LinearLayout(a);
        side.setOrientation(LinearLayout.VERTICAL);
        int descColor = WeatherBackgroundView.descriptionColor(kind, forecast.daylight, GlassSkin.MUTED);
        side.addView(text(a, WeatherForecast.description(forecast.currentCode), 16, descColor, Typeface.BOLD));
        side.addView(text(a, (forecast.hasTodayDetails() ? "↑ " + WeatherForecast.degrees(forecast.todayMaximumC, 0)
                + "°   ↓ " + WeatherForecast.degrees(forecast.todayMinimumC, 0) + "°" : "↑ --°   ↓ --°")
                + "   ☂ " + rain(forecast.todayPrecipitationProbability), 14, SOFT, Typeface.NORMAL));
        side.addView(text(a, "Sonnenaufgang " + clock(forecast.sunrise) + "  ·  Sonnenuntergang " + clock(forecast.sunset),
                12, SOFT, Typeface.NORMAL));
        now.addView(side, new LinearLayout.LayoutParams(0, -2, 1f));
        content.addView(now, new LinearLayout.LayoutParams(-1, -2));

        View line = new View(a);
        line.setBackgroundColor(0x33ffffff);
        content.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, Math.round(d))));

        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        WeatherForecast.Day[] week = forecast.weekOrFallback();
        for (int i = 0; i < week.length; i++) {
            WeatherForecast.Day day = week[i];
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, px(d, 3), 0, px(d, 3));
            String name = i == 0 ? "Heute" : (day.date.isEmpty() ? "--" : WeatherForecast.dayLabel(day.date));
            row.addView(text(a, name, 15, MbuxTheme.TEXT, Typeface.BOLD), new LinearLayout.LayoutParams(px(d, 70), -2));
            ImageView dayIcon = new ImageView(a);
            dayIcon.setImageResource(MainActivity.weatherDrawable(WeatherForecast.iconKind(day.weatherCode, true)));
            row.addView(dayIcon, new LinearLayout.LayoutParams(px(d, 34), px(d, 34)));
            TextView description = text(a, WeatherForecast.description(day.weatherCode), 14, SOFT, Typeface.NORMAL);
            description.setPadding(px(d, 12), 0, 0, 0);
            row.addView(description, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView rainView = text(a, "☂ " + rain(day.precipitation), 14, SOFT, Typeface.NORMAL);
            rainView.setGravity(Gravity.RIGHT);
            row.addView(rainView, new LinearLayout.LayoutParams(px(d, 80), -2));
            TextView range = text(a, "↑ " + WeatherForecast.degrees(day.maximumC, 0) + "°  ↓ "
                    + WeatherForecast.degrees(day.minimumC, 0) + "°", 15, MbuxTheme.TEXT, Typeface.BOLD);
            range.setGravity(Gravity.RIGHT);
            row.addView(range, new LinearLayout.LayoutParams(px(d, 120), -2));
            list.addView(row, new LinearLayout.LayoutParams(-1, px(d, 40)));
        }
        ScrollView scroll = new ScrollView(a);
        scroll.addView(list, new FrameLayout.LayoutParams(-1, -2));
        content.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        frame.addView(content, new FrameLayout.LayoutParams(-1, -1));

        TextView updated = text(a, "Aktualisiert " + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.GERMANY)
                .format(new java.util.Date(forecast.fetchedAtMs)), 11, SOFT, Typeface.NORMAL);
        FrameLayout.LayoutParams updatedLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        updatedLp.setMargins(0, 0, px(d, 22), px(d, 12));
        frame.addView(updated, updatedLp);

        View border = new View(a);
        border.setBackground(MbuxTheme.border(a, 28));
        frame.addView(border, new FrameLayout.LayoutParams(-1, -1));
        shadow(title, d);
        shadow(temp, d);

        // Ein Tipp irgendwo schließt die Karte (auch auf der scrollbaren Liste).
        View.OnClickListener closer = v -> PopupAnim.closeDialog(dialog, frame, source);
        frame.setOnClickListener(closer);
        content.setOnClickListener(closer);
        scroll.setOnClickListener(closer);
        list.setOnClickListener(closer);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setCancelAnimation(() -> PopupAnim.closeDialog(dialog, frame, source));
        dialog.setOnDismissListener(v -> background.setRunning(false));
        dialog.setView(frame);
        dialog.show();
        PopupAnim.showDialog(dialog, frame, source);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            int height = Math.min(px(d, 520), a.getResources().getDisplayMetrics().heightPixels - px(d, 30));
            window.setLayout(px(d, 620), height);
        }
    }

    private static String rain(int percent) { return percent >= 0 ? percent + " %" : "-- %"; }

    private static String clock(String value) { return value == null || value.isEmpty() ? "--:--" : value + " Uhr"; }

    private static void shadow(TextView t, float d) { t.setShadowLayer(2f * d, 0f, d, 0x73000000); }

    private static TextView text(Activity a, String value, float sp, int color, int style) {
        TextView t = new TextView(a);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT, style);
        t.setSingleLine(true);
        t.setShadowLayer(2f * a.getResources().getDisplayMetrics().density, 0f,
                a.getResources().getDisplayMetrics().density, 0x73000000);
        return t;
    }

    private static int px(float density, int dp) { return Math.round(dp * density); }
}
