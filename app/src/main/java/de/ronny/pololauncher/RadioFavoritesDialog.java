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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Popup with the web radio favourites (opens from the media tile while the web radio is the source). */
final class RadioFavoritesDialog {
    private RadioFavoritesDialog() {}

    static void show(Activity a, View source) {
        final float d = a.getResources().getDisplayMetrics().density;
        final PopupDialog dialog = new PopupDialog(a);

        final List<WebStation> favorites = WebRadioStore.favorites(a);
        final WebStation current = WebRadioState.station();
        final String currentId = current == null ? "" : current.id;
        final int start;
        {
            int found = 0;
            for (int i = 0; i < favorites.size(); i++) if (favorites.get(i).id.equals(currentId)) { found = i; break; }
            start = found;
        }
        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] ready = {false};
        final Runnable[] autoStart = {null};
        final LinearLayout[] holder = new LinearLayout[1];
        final FocusRow[] rowRef = new FocusRow[1];

        final FocusRow.Swiper swiper = new FocusRow.Swiper(a);
        LinearLayout shell = new LinearLayout(a) {
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
                if (swiper.handle(ev, e -> super.dispatchTouchEvent(e))) return true;
                return super.dispatchTouchEvent(ev);
            }
        };
        shell.setClickable(true);
        holder[0] = shell;
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(px(d, 18), px(d, 18), px(d, 18), px(d, 16));
        shell.setBackground(GlassSkin.panel(a, false));
        // Hintergrund in der Farbe des laufenden Senders (wie die Medien-Kachel).
        Bitmap playingLogo = current == null ? null : LogoCache.peek(current);
        if (playingLogo != null && !playingLogo.isRecycled()) {
            try {
                int tint = MbuxTheme.dominantColor(playingLogo);
                if (tint != 0) shell.setBackground(MbuxTheme.coverTint(a, tint, 22));
            } catch (RuntimeException ignored) { /* keep the normal panel */ }
        }
        final View.OnClickListener closer = v -> PopupAnim.closeDialog(dialog, shell, source);

        if (favorites.isEmpty()) {
            TextView empty = text(a, "Noch keine Favoriten.\nIm Webradio den Stern eines Senders antippen.", 15, GlassSkin.MUTED, Typeface.NORMAL);
            empty.setSingleLine(false);
            empty.setPadding(0, px(d, 8), 0, px(d, 8));
            shell.addView(empty);
        } else {
            final TextView name = text(a, "", 24, GlassSkin.TEXT, Typeface.BOLD);
            final TextView sub = text(a, "", 16, GlassSkin.MUTED, Typeface.NORMAL);
            final TextView count = text(a, "", 13, GlassSkin.MUTED, Typeface.NORMAL);
            FocusRow row = new FocusRow(a, new int[]{56, 84, 130, 84, 56}, false, new FocusRow.Listener() {
                @Override public void onPick(WebStation station, boolean center) {
                    WebRadioService.play(a, station);
                    closer.onClick(shell);
                }
                @Override public void onLong(WebStation station) { }
                @Override public void onFocus(int index) {
                    WebStation shown = favorites.get(index);
                    name.setText(shown.name);
                    boolean playingNow = shown.id.equals(currentId) && WebRadioState.active();
                    sub.setText(playingNow ? WebRadioState.title() : "");
                    count.setText((index + 1) + " / " + favorites.size());
                    // Resting on another station for 3 s starts it and closes the popup.
                    if (autoStart[0] != null) handler.removeCallbacks(autoStart[0]);
                    if (!ready[0] || playingNow) return;
                    autoStart[0] = () -> {
                        WebRadioService.play(a, shown);
                        closer.onClick(shell);
                    };
                    handler.postDelayed(autoStart[0], 3_000L);
                }
            });
            rowRef[0] = row;
            swiper.setRow(row);
            shell.addView(row, new LinearLayout.LayoutParams(-1, px(d, 150)));
            name.setGravity(Gravity.CENTER);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(-1, -2);
            nameLp.topMargin = px(d, 12);
            shell.addView(name, nameLp);
            sub.setGravity(Gravity.CENTER);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
            subLp.topMargin = px(d, 6);
            shell.addView(sub, subLp);
            count.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(-1, -2);
            countLp.topMargin = px(d, 8);
            shell.addView(count, countLp);
            row.setStations(favorites, start);
            ready[0] = true;
        }

        // Wischen blättert auf der ganzen Kachel; geschlossen wird beim Wählen eines Senders (oder mit Tipp außerhalb / Zurück).
        dialog.setOnDismissListener(di -> { if (autoStart[0] != null) handler.removeCallbacks(autoStart[0]); });
        dialog.setCanceledOnTouchOutside(true);
        dialog.setCancelAnimation(() -> PopupAnim.closeDialog(dialog, shell, source));
        dialog.setView(shell);
        dialog.show();
        PopupAnim.showDialog(dialog, shell, source);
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
