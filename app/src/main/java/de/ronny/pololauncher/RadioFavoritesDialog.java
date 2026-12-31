package de.ronny.pololauncher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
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
        final int[] focus = {0};
        for (int i = 0; i < favorites.size(); i++) if (favorites.get(i).id.equals(currentId)) { focus[0] = i; break; }
        final LinearLayout[] holder = new LinearLayout[1];
        final Runnable[] render = new Runnable[1];

        final android.view.GestureDetector swipe = new android.view.GestureDetector(a, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(android.view.MotionEvent e1, android.view.MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null || favorites.isEmpty()) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) < px(d, 60) || Math.abs(dx) < Math.abs(dy) * 1.5f) return false;
                int next = Math.max(0, Math.min(favorites.size() - 1, focus[0] + (dx < 0 ? 1 : -1)));
                if (next != focus[0]) { focus[0] = next; holder[0].post(render[0]); }
                return true;
            }
        });
        LinearLayout shell = new LinearLayout(a) {
            @Override public boolean onInterceptTouchEvent(android.view.MotionEvent ev) {
                swipe.onTouchEvent(ev);
                return false;
            }
        };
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

        render[0] = () -> {
            shell.removeAllViews();
            if (favorites.isEmpty()) {
                TextView empty = text(a, "Noch keine Favoriten.\nIm Webradio den Stern eines Senders antippen.", 15, GlassSkin.MUTED, Typeface.NORMAL);
                empty.setSingleLine(false);
                empty.setPadding(0, px(d, 8), 0, px(d, 8));
                shell.addView(empty);
                return;
            }
            int[] sizes = {56, 84, 130, 84, 56};
            float[] alphas = {0.4f, 0.7f, 1f, 0.7f, 0.4f};
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            for (int k = 0; k < 5; k++) {
                final int index = focus[0] + k - 2;
                int size = sizes[k];
                int box = k == 2 ? size + 10 : size;
                if (index < 0 || index >= favorites.size()) {
                    row.addView(new View(a), new LinearLayout.LayoutParams(px(d, box), px(d, box)));
                    continue;
                }
                final WebStation st = favorites.get(index);
                FrameLayout cell = new FrameLayout(a);
                if (k == 2) { cell.setBackground(GlassSkin.touch(a, true)); cell.setPadding(px(d, 5), px(d, 5), px(d, 5), px(d, 5)); }
                cell.setAlpha(alphas[k]);
                cell.addView(logo(a, d, st, k == 2 ? 34 : 20), new FrameLayout.LayoutParams(-1, -1));
                cell.setOnClickListener(v -> {
                    if (index != focus[0]) { focus[0] = index; render[0].run(); return; }
                    WebRadioService.play(a, st);
                    closer.onClick(v);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(d, box), px(d, box));
                if (k > 0) lp.leftMargin = px(d, k == 2 || k == 3 ? 20 : 12);
                row.addView(cell, lp);
            }
            shell.addView(row, new LinearLayout.LayoutParams(-1, px(d, 150)));

            WebStation shown = favorites.get(focus[0]);
            TextView name = text(a, shown.name, 24, GlassSkin.TEXT, Typeface.BOLD);
            name.setGravity(Gravity.CENTER);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(-1, -2);
            nameLp.topMargin = px(d, 12);
            shell.addView(name, nameLp);
            boolean playingNow = shown.id.equals(currentId) && WebRadioState.active();
            String line = playingNow && !WebRadioState.title().isEmpty() ? WebRadioState.title() : "Antippen zum Abspielen";
            TextView sub = text(a, line, 16, GlassSkin.MUTED, Typeface.NORMAL);
            sub.setGravity(Gravity.CENTER);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
            subLp.topMargin = px(d, 6);
            shell.addView(sub, subLp);
            TextView count = text(a, (focus[0] + 1) + " / " + favorites.size(), 13, GlassSkin.MUTED, Typeface.NORMAL);
            count.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(-1, -2);
            countLp.topMargin = px(d, 8);
            shell.addView(count, countLp);
        };
        render[0].run();

        // Ein Tipp neben die Sender schließt das Popup; Sender antippen wählt, Wischen blättert.
        shell.setOnClickListener(closer);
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

    /** White rounded tile with the logo, or the station initials while there is none. */
    private static View logo(Activity a, float d, WebStation s, int initialsSp) {
        FrameLayout box = new FrameLayout(a);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xfff2f5fa);
        bg.setCornerRadius(px(d, 14));
        box.setBackground(bg);
        TextView initials = text(a, s.initials(), initialsSp, 0xff1a2a44, Typeface.BOLD);
        initials.setGravity(Gravity.CENTER);
        box.addView(initials, new FrameLayout.LayoutParams(-1, -1));
        ImageView image = new ImageView(a);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setPadding(px(d, 5), px(d, 5), px(d, 5), px(d, 5));
        box.addView(image, new FrameLayout.LayoutParams(-1, -1));
        Bitmap cached = LogoCache.peek(s);
        if (cached != null) { image.setImageBitmap(cached); initials.setVisibility(View.GONE); }
        else LogoCache.load(a, s, bitmap -> { image.setImageBitmap(bitmap); initials.setVisibility(View.GONE); });
        return box;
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
