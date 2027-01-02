package de.ronny.pololauncher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Big now-playing popup (long press on the media tile): the current station with logo and title, the favourites left and
 * right of it, the level display over the whole popup. Scrolling to another favourite and resting on it for a few seconds
 * starts it. The popup stays open until the person taps outside of it.
 */
final class RadioNowPlayingDialog {
    private static final long AUTO_START_MS = 3_000L;
    private static final long TITLE_REFRESH_MS = 1_000L;
    /** Distance of the popup to the screen edge, the same on all four sides. */
    private static final int SCREEN_MARGIN_DP = 40;

    private RadioNowPlayingDialog() {}

    static void show(Activity a, View source) {
        final float d = a.getResources().getDisplayMetrics().density;
        final PopupDialog dialog = new PopupDialog(a);
        final Handler handler = new Handler(Looper.getMainLooper());
        final List<WebStation> favorites = WebRadioStore.favorites(a);
        final WebStation current = WebRadioState.station();
        final String[] playingId = {current == null ? "" : current.id};

        // The current station leads the row even when it is not a favourite.
        final java.util.ArrayList<WebStation> stations = new java.util.ArrayList<>(favorites);
        int found = WebStationList.indexOf(stations, playingId[0]);
        if (found < 0 && current != null) { stations.add(0, current); found = 0; }
        final int start = Math.max(0, found);

        final FocusRow.Swiper swiper = new FocusRow.Swiper(a);
        FrameLayout shell = new FrameLayout(a) {
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
                if (swiper.handle(ev, e -> super.dispatchTouchEvent(e))) return true;
                return super.dispatchTouchEvent(ev);
            }
        };
        shell.setClickable(true);
        shell.setBackground(GlassSkin.panel(a, false));
        // Background in the colour of the playing station's logo; follows a station change.
        final java.util.function.Consumer<WebStation> retint = station -> {
            if (station == null) return;
            Bitmap logo = LogoCache.peek(station);
            if (logo != null && !logo.isRecycled()) {
                applyTint(a, shell, logo);
            } else {
                LogoCache.load(a, station, bitmap -> {
                    if (bitmap != null && !bitmap.isRecycled() && station.id.equals(playingId[0])) applyTint(a, shell, bitmap);
                });
            }
        };
        retint.accept(current);
        shell.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        shell.setClipToOutline(true);

        // Level display behind everything, over the whole popup (same setting as the tile; off = nothing).
        final DabLevelView level = new DabLevelView(a);
        level.setFullHeight(true);
        level.setAlpha(0.8f);
        shell.addView(level, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(px(d, 18), px(d, 22), px(d, 18), px(d, 18));
        shell.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));

        final TextView name = text(a, "", 26, GlassSkin.TEXT, Typeface.BOLD);
        final TextView sub = text(a, "", 18, GlassSkin.MUTED, Typeface.NORMAL);
        final boolean[] ready = {false};
        final WebStation[] focused = {null};
        final Runnable[] autoStart = {null};

        final Runnable refreshSub = () -> {
            WebStation shown = focused[0];
            boolean playingNow = shown != null && shown.id.equals(playingId[0]) && WebRadioState.active();
            String title = playingNow ? WebRadioState.title() : "";
            if (!title.contentEquals(sub.getText())) sub.setText(title);
        };

        if (stations.isEmpty()) {
            TextView empty = text(a, "Noch keine Favoriten.\nIm Webradio den Stern eines Senders antippen.", 15, GlassSkin.MUTED, Typeface.NORMAL);
            empty.setSingleLine(false);
            content.addView(empty);
        } else {
            FocusRow row = new FocusRow(a, new int[]{80, 116, 164, 116, 80}, false, new FocusRow.Listener() {
                @Override public void onPick(WebStation station, boolean center) {
                    // Tap on the big logo starts it at once.
                    if (autoStart[0] != null) handler.removeCallbacks(autoStart[0]);
                    if (!(station.id.equals(playingId[0]) && WebRadioState.active())) {
                        playingId[0] = station.id;
                        WebRadioService.play(a, station);
                        retint.accept(station);
                    }
                }
                @Override public void onLong(WebStation station) { }
                @Override public void onFocus(int index) {
                    final WebStation shown = stations.get(index);
                    focused[0] = shown;
                    name.setText(shown.name);
                    refreshSub.run();
                    if (autoStart[0] != null) handler.removeCallbacks(autoStart[0]);
                    if (!ready[0]) return;
                    if (shown.id.equals(playingId[0]) && WebRadioState.active()) return;
                    autoStart[0] = () -> {
                        playingId[0] = shown.id;
                        WebRadioService.play(a, shown);
                        retint.accept(shown);
                    };
                    handler.postDelayed(autoStart[0], AUTO_START_MS);
                }
            });
            swiper.setRow(row);
            content.addView(row, new LinearLayout.LayoutParams(-1, px(d, 184)));
            // Dark plate behind the texts so they stay readable over the level display.
            LinearLayout plate = new LinearLayout(a);
            plate.setOrientation(LinearLayout.VERTICAL);
            plate.setGravity(Gravity.CENTER_HORIZONTAL);
            plate.setPadding(px(d, 22), px(d, 10), px(d, 22), px(d, 12));
            android.graphics.drawable.GradientDrawable plateBg = new android.graphics.drawable.GradientDrawable();
            plateBg.setColor(0xA6000000);
            plateBg.setCornerRadius(px(d, 18));
            plate.setBackground(plateBg);
            name.setTextColor(Color.WHITE);
            sub.setTextColor(Color.WHITE);
            for (TextView t : new TextView[] {name, sub}) {
                t.setShadowLayer(px(d, 4), 0f, px(d, 1), 0xFF000000);
                t.setGravity(Gravity.CENTER);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            }
            plate.addView(name, new LinearLayout.LayoutParams(-2, -2));
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
            subLp.topMargin = px(d, 4);
            plate.addView(sub, subLp);
            LinearLayout.LayoutParams plateLp = new LinearLayout.LayoutParams(-2, -2);
            plateLp.topMargin = px(d, 18);
            plateLp.gravity = Gravity.CENTER_HORIZONTAL;
            content.addView(plate, plateLp);
            row.setStations(stations, start);
            ready[0] = true;
        }

        // The live title follows the stream while the popup is open.
        final Runnable titleLoop = new Runnable() {
            @Override public void run() {
                refreshSub.run();
                handler.postDelayed(this, TITLE_REFRESH_MS);
            }
        };
        handler.postDelayed(titleLoop, TITLE_REFRESH_MS);
        dialog.setOnDismissListener(di -> {
            handler.removeCallbacks(titleLoop);
            if (autoStart[0] != null) handler.removeCallbacks(autoStart[0]);
            level.setRunning(false);
        });

        // Stays open until the person taps outside (or Back).
        dialog.setCanceledOnTouchOutside(true);
        dialog.setCancelAnimation(() -> PopupAnim.closeDialog(dialog, shell, source));
        dialog.setView(shell);
        dialog.show();
        PopupAnim.showDialog(dialog, shell, source);
        Window window = dialog.getWindow();
        if (window != null) {
            android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
            int margin = px(d, SCREEN_MARGIN_DP);
            int width = Math.max(px(d, 320), dm.widthPixels - 2 * margin);
            int height = Math.max(px(d, 240), dm.heightPixels - 2 * margin);
            shell.setMinimumHeight(height);
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            window.setLayout(width, height);
            window.setGravity(Gravity.CENTER);
        }
        int mode = MbuxTheme.levelMode(a);
        level.setMode(mode);
        level.setGain(LevelMeter.gainForStep(MbuxTheme.levelStep(a)));
        level.setRunning(mode != LevelMeter.MODE_OFF);
    }

    private static void applyTint(Activity a, View shell, Bitmap logo) {
        try {
            int tint = MbuxTheme.dominantColor(logo);
            if (tint != 0) shell.setBackground(MbuxTheme.coverTint(a, tint, 28));
        } catch (RuntimeException ignored) { /* keep the current background */ }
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
