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
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Popup with the web radio favourites (opens from the media tile while the web radio is the source). */
final class RadioFavoritesDialog {
    private static final int COLUMNS = 4;

    private RadioFavoritesDialog() {}

    static void show(Activity a, View source) {
        final float d = a.getResources().getDisplayMetrics().density;
        final PopupDialog dialog = new PopupDialog(a);

        LinearLayout shell = new LinearLayout(a);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(px(d, 18), px(d, 14), px(d, 18), px(d, 14));
        shell.setBackground(GlassSkin.panel(a, false));
        // Hintergrund in der Farbe des laufenden Senders (wie die Medien-Kachel).
        WebStation playing = WebRadioState.station();
        Bitmap playingLogo = playing == null ? null : LogoCache.peek(playing);
        if (playingLogo != null && !playingLogo.isRecycled()) {
            try {
                int tint = MbuxTheme.dominantColor(playingLogo);
                if (tint != 0) shell.setBackground(MbuxTheme.coverTint(a, tint, 22));
            } catch (RuntimeException ignored) { /* keep the normal panel */ }
        }
        View.OnClickListener closer = v -> PopupAnim.closeDialog(dialog, shell, source);

        TextView title = text(a, "Webradio · Favoriten", 19, GlassSkin.TEXT, Typeface.BOLD);
        shell.addView(title, new LinearLayout.LayoutParams(-1, -2));

        List<WebStation> favorites = WebRadioStore.favorites(a);
        WebStation current = WebRadioState.station();
        String currentId = current == null ? "" : current.id;

        LinearLayout grid = new LinearLayout(a);
        grid.setOrientation(LinearLayout.VERTICAL);
        if (favorites.isEmpty()) {
            TextView empty = text(a, "Noch keine Favoriten.\nIm Webradio den Stern eines Senders antippen.", 15, GlassSkin.MUTED, Typeface.NORMAL);
            empty.setSingleLine(false);
            empty.setPadding(0, px(d, 16), 0, px(d, 8));
            grid.addView(empty);
        }
        LinearLayout row = null;
        for (int i = 0; i < favorites.size(); i++) {
            final WebStation s = favorites.get(i);
            if (i % COLUMNS == 0) {
                row = new LinearLayout(a);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, px(d, 104));
                rowLp.topMargin = px(d, 8);
                grid.addView(row, rowLp);
            }
            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -1, 1f);
            cellLp.leftMargin = i % COLUMNS == 0 ? 0 : px(d, 8);
            row.addView(tile(a, d, s, s.id.equals(currentId), v -> {
                WebRadioService.play(a, s);
                closer.onClick(v);
            }), cellLp);
        }
        for (int fill = favorites.size() % COLUMNS; fill != 0 && fill < COLUMNS; fill++)
            row.addView(new View(a), new LinearLayout.LayoutParams(0, -1, 1f));

        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(grid, new FrameLayout.LayoutParams(-1, -2));
        // Passt alles auf den Bildschirm, wird das Popup so hoch wie nötig; sonst scrollt die Liste.
        int rows = Math.max(1, (favorites.size() + COLUMNS - 1) / COLUMNS);
        int wanted = px(d, 112) * rows;
        int available = a.getResources().getDisplayMetrics().heightPixels - px(d, 40) - px(d, 90);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, favorites.isEmpty() ? -2 : Math.min(wanted, available)));

        // Ein Tipp auf den Rahmen oder daneben schließt das Popup; die Sender wählen und schließen.
        shell.setOnClickListener(closer);
        title.setOnClickListener(closer);
        grid.setOnClickListener(closer);
        scroll.setOnClickListener(closer);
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

    private static View tile(Activity a, float d, WebStation s, boolean current, View.OnClickListener click) {
        FrameLayout cell = new FrameLayout(a);
        cell.setBackground(GlassSkin.touch(a, current));
        cell.setOnClickListener(click);
        LinearLayout column = new LinearLayout(a);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(px(d, 6), px(d, 8), px(d, 6), px(d, 4));

        FrameLayout box = new FrameLayout(a);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xfff2f5fa);
        bg.setCornerRadius(px(d, 10));
        box.setBackground(bg);
        TextView initials = text(a, s.initials(), 18, 0xff1a2a44, Typeface.BOLD);
        initials.setGravity(Gravity.CENTER);
        box.addView(initials, new FrameLayout.LayoutParams(-1, -1));
        ImageView image = new ImageView(a);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setPadding(px(d, 4), px(d, 4), px(d, 4), px(d, 4));
        box.addView(image, new FrameLayout.LayoutParams(-1, -1));
        Bitmap cached = LogoCache.peek(s);
        if (cached != null) { image.setImageBitmap(cached); initials.setVisibility(View.GONE); }
        else LogoCache.load(a, s, bitmap -> { image.setImageBitmap(bitmap); initials.setVisibility(View.GONE); });
        column.addView(box, new LinearLayout.LayoutParams(px(d, 52), px(d, 52)));

        TextView name = text(a, s.name, 12, GlassSkin.TEXT, Typeface.BOLD);
        name.setSingleLine(false);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(-1, -2);
        nameLp.topMargin = px(d, 4);
        column.addView(name, nameLp);
        cell.addView(column, new FrameLayout.LayoutParams(-1, -1));
        return cell;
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
